package com.prism.docs.feature.viewer.formats

import android.content.Context
import android.graphics.Bitmap
import com.prism.docs.feature.viewer.PdfSearchMatcher
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/**
 * In-app offline DOCX parser (ZIP + OOXML XML):
 * - Parses `word/document.xml`, `word/_rels/document.xml.rels`, `word/numbering.xml`, and embedded
 *   embedded images in `word/media/` safely via [SafeZipReader].
 * - Extracts headings, paragraphs, bold/italic/underline/strikethrough, text colors/highlights,
 *   bullet & numbered lists, tables, images, and validated hyperlinks.
 * - Flags unsupported elements (SmartArt, charts, equations, comments/textboxes) without failing.
 */
object DocxParser {

  private data class RelTarget(val target: String, val isExternal: Boolean)

  suspend fun parse(context: Context, uriString: String): Result<ParsedDocxDocument> =
    withContext(Dispatchers.Default) {
      runCatching {
        val archive =
          SafeZipReader.readArchiveEntries(context, uriString) { path ->
            path == "word/document.xml" ||
              path == "word/_rels/document.xml.rels" ||
              path == "word/numbering.xml" ||
              path.startsWith("word/media/")
          }
        parseFromEntries(archive)
      }
    }

  fun parse(inputStream: InputStream): Result<ParsedDocxDocument> =
    runCatching {
      val archive =
        SafeZipReader.readArchiveEntries(inputStream) { path ->
          path == "word/document.xml" ||
            path == "word/_rels/document.xml.rels" ||
            path == "word/numbering.xml" ||
            path.startsWith("word/media/")
        }
      parseFromEntries(archive)
    }

  private fun parseFromEntries(archive: SafeZipReader.LoadedArchiveMap): ParsedDocxDocument {
    val docBytes =
      archive.entries["word/document.xml"]
        ?: throw IllegalArgumentException("Missing word/document.xml in DOCX archive")

    val rels = archive.entries["word/_rels/document.xml.rels"]?.let(::parseRelationships).orEmpty()
    val numberedNumIds = archive.entries["word/numbering.xml"]?.let(::parseNumberedListIds).orEmpty()
    val decodedBitmaps = HashMap<String, Bitmap>()
    val unsupportedReasons = LinkedHashSet<String>()
    if (archive.skippedOversizedOrUnsafe) {
      unsupportedReasons.add("Large or restricted archive entries skipped")
    }

    val blocks = ArrayList<DocxBlock>()
    val listCounters = HashMap<Pair<String, Int>, Int>()

    val parser = SafeZipReader.newSafeXmlParser(docBytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG) {
        when (parser.name) {
          "p" -> {
            parseParagraphBlock(
              parser = parser,
              rels = rels,
              numberedNumIds = numberedNumIds,
              listCounters = listCounters,
              archiveEntries = archive.entries,
              bitmapCache = decodedBitmaps,
              outBlocks = blocks,
              unsupportedReasons = unsupportedReasons,
            )
          }
          "tbl" -> {
            val table = parseTableBlock(parser, unsupportedReasons)
            if (table != null) blocks.add(table)
          }
          "oMath", "oMathPara" -> unsupportedReasons.add("Math equations")
          "chart" -> unsupportedReasons.add("Embedded charts")
          "relIds" -> unsupportedReasons.add("SmartArt diagrams")
        }
      }
      event = parser.next()
    }

    return ParsedDocxDocument(
      blocks = blocks,
      hasUnsupportedContent = unsupportedReasons.isNotEmpty(),
      unsupportedReasons = unsupportedReasons.toList(),
    )
  }

  private fun parseRelationships(bytes: ByteArray): Map<String, RelTarget> {
    val map = HashMap<String, RelTarget>()
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
        val id = parser.getAttributeValue(null, "Id")
        val target = parser.getAttributeValue(null, "Target")
        val mode = parser.getAttributeValue(null, "TargetMode")
        if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
          val isExternal =
            mode.equals("External", ignoreCase = true) ||
              target.startsWith("http://", ignoreCase = true) ||
              target.startsWith("https://", ignoreCase = true) ||
              target.startsWith("mailto:", ignoreCase = true)
          map[id] = RelTarget(target = target, isExternal = isExternal)
        }
      }
      event = parser.next()
    }
    return map
  }

  private fun parseNumberedListIds(bytes: ByteArray): Set<String> {
    val abstractOrdered = HashMap<String, Boolean>()
    val numIdToAbstract = HashMap<String, String>()
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var curAbstractId: String? = null
    var curNumId: String? = null
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "abstractNum" -> curAbstractId = attrVal(parser, "abstractNumId")
            "numFmt" -> {
              val fmt = attrVal(parser, "val")?.lowercase().orEmpty()
              val absId = curAbstractId
              if (absId != null && absId !in abstractOrdered) {
                abstractOrdered[absId] = fmt != "bullet" && fmt != "none"
              }
            }
            "num" -> curNumId = attrVal(parser, "numId")
            "abstractNumId" -> {
              val abs = attrVal(parser, "val")
              if (curNumId != null && abs != null) {
                numIdToAbstract[curNumId] = abs
              }
            }
          }
        }
        XmlPullParser.END_TAG -> {
          when (parser.name) {
            "abstractNum" -> curAbstractId = null
            "num" -> curNumId = null
          }
        }
      }
      event = parser.next()
    }
    val ordered = HashSet<String>()
    for ((numId, absId) in numIdToAbstract) {
      if (abstractOrdered[absId] == true) ordered.add(numId)
    }
    return ordered
  }

  private fun parseParagraphBlock(
    parser: XmlPullParser,
    rels: Map<String, RelTarget>,
    numberedNumIds: Set<String>,
    listCounters: HashMap<Pair<String, Int>, Int>,
    archiveEntries: Map<String, ByteArray>,
    bitmapCache: HashMap<String, Bitmap>,
    outBlocks: MutableList<DocxBlock>,
    unsupportedReasons: MutableSet<String>,
  ) {
    val startDepth = parser.depth
    var styleId = ""
    var numId: String? = null
    var indentLevel = 0
    val runs = ArrayList<DocxTextRun>()
    val imagesInParagraph = ArrayList<DocxBlock.ImageBlock>()

    var activeHyperlinkUrl: String? = null
    var inRun = false
    var runBold = false
    var runItalic = false
    var runUnderline = false
    var runStrike = false
    var runColorArgb: Long? = null
    var runHighlightArgb: Long? = null
    val runText = StringBuilder()

    fun flushRun() {
      if (runText.isNotEmpty()) {
        runs.add(
          DocxTextRun(
            text = runText.toString(),
            bold = runBold,
            italic = runItalic,
            underline = runUnderline || activeHyperlinkUrl != null,
            strikethrough = runStrike,
            colorArgb = runColorArgb,
            highlightArgb = runHighlightArgb,
            hyperlinkUrl = activeHyperlinkUrl,
          )
        )
        runText.clear()
      }
    }

    var event = parser.next()
    while (!(event == XmlPullParser.END_TAG && parser.name == "p" && parser.depth == startDepth) &&
      event != XmlPullParser.END_DOCUMENT
    ) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "pStyle" -> styleId = attrVal(parser, "val").orEmpty()
            "ilvl" -> indentLevel = attrVal(parser, "val")?.toIntOrNull()?.coerceIn(0, 6) ?: 0
            "numId" -> numId = attrVal(parser, "val")
            "hyperlink" -> {
              val rId = attrVal(parser, "id")
              val target = rId?.let { rels[it] }
              activeHyperlinkUrl =
                if (target != null && target.isExternal) SafeZipReader.sanitizeExternalUrl(target.target)
                else null
            }
            "r" -> {
              inRun = true
              runBold = false
              runItalic = false
              runUnderline = false
              runStrike = false
              runColorArgb = null
              runHighlightArgb = null
              runText.clear()
            }
            "b" -> if (inRun) runBold = attrVal(parser, "val") != "0" && attrVal(parser, "val") != "false"
            "i" -> if (inRun) runItalic = attrVal(parser, "val") != "0" && attrVal(parser, "val") != "false"
            "u" -> if (inRun) runUnderline = attrVal(parser, "val") != "none"
            "strike" -> if (inRun) runStrike = attrVal(parser, "val") != "0" && attrVal(parser, "val") != "false"
            "color" -> if (inRun) runColorArgb = parseHexColorArgb(attrVal(parser, "val"))
            "highlight" -> if (inRun) runHighlightArgb = parseHighlightNameArgb(attrVal(parser, "val"))
            "t", "instrText" -> {
              if (parser.name == "t" && inRun) {
                val txt = readElementText(parser)
                runText.append(txt)
              }
            }
            "tab" -> if (inRun) runText.append("    ")
            "br", "cr" -> if (inRun) runText.append("\n")
            "blip", "imagedata" -> {
              val embedId = attrVal(parser, "embed") ?: attrVal(parser, "id")
              val rel = embedId?.let { rels[it] }
              if (rel != null && !rel.isExternal) {
                val resolved = SafeZipReader.resolveRelativePath("word/document.xml", rel.target)
                if (resolved != null) {
                  val bmp =
                    bitmapCache[resolved]
                      ?: archiveEntries[resolved]?.let { bytes ->
                        SafeZipReader.decodeBitmapBounded(bytes, maxDimPx = 1200)?.also {
                          bitmapCache[resolved] = it
                        }
                      }
                  if (bmp != null) {
                    imagesInParagraph.add(DocxBlock.ImageBlock(bitmap = bmp))
                  } else {
                    unsupportedReasons.add("Unsupported embedded image format")
                  }
                }
              }
            }
            "oMath", "oMathPara" -> unsupportedReasons.add("Math equations")
            "chart" -> unsupportedReasons.add("Embedded charts")
            "txbxContent" -> unsupportedReasons.add("Floating text boxes")
            "relIds" -> unsupportedReasons.add("SmartArt diagrams")
          }
        }
        XmlPullParser.END_TAG -> {
          when (parser.name) {
            "r" -> {
              flushRun()
              inRun = false
            }
            "hyperlink" -> {
              flushRun()
              activeHyperlinkUrl = null
            }
          }
        }
      }
      event = parser.next()
    }
    flushRun()

    val hasText = runs.any { it.text.isNotBlank() }
    if (hasText) {
      val headingLevel = resolveHeadingLevel(styleId)
      when {
        headingLevel != null -> {
          outBlocks.add(DocxBlock.Heading(level = headingLevel, runs = runs))
        }
        numId != null && numId != "0" -> {
          val ordered = numId in numberedNumIds
          val marker =
            if (ordered) {
              val key = numId to indentLevel
              val nextCount = (listCounters[key] ?: 0) + 1
              listCounters[key] = nextCount
              "$nextCount."
            } else {
              if (indentLevel % 2 == 0) "•" else "◦"
            }
          outBlocks.add(DocxBlock.ListItem(marker = marker, indentLevel = indentLevel, runs = runs))
        }
        else -> {
          val isQuote = styleId.contains("quote", ignoreCase = true)
          outBlocks.add(DocxBlock.Paragraph(runs = runs, isQuote = isQuote))
        }
      }
    }
    imagesInParagraph.forEach { outBlocks.add(it) }
  }

  private fun parseTableBlock(
    parser: XmlPullParser,
    unsupportedReasons: MutableSet<String>,
  ): DocxBlock.Table? {
    val startDepth = parser.depth
    val rows = ArrayList<List<String>>()
    var currentRow: ArrayList<String>? = null
    var currentCell: StringBuilder? = null
    var event = parser.next()
    while (!(event == XmlPullParser.END_TAG && parser.name == "tbl" && parser.depth == startDepth) &&
      event != XmlPullParser.END_DOCUMENT
    ) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "tr" -> if (parser.depth == startDepth + 1) currentRow = ArrayList()
            "tc" -> if (parser.depth == startDepth + 2) currentCell = StringBuilder()
            "t" -> {
              val cell = currentCell
              if (cell != null) {
                cell.append(readElementText(parser))
              }
            }
            "p" -> {
              val cell = currentCell
              if (cell != null && cell.isNotEmpty() && !cell.endsWith("\n")) {
                cell.append("\n")
              }
            }
            "tbl" -> if (parser.depth > startDepth) unsupportedReasons.add("Nested tables")
          }
        }
        XmlPullParser.END_TAG -> {
          when (parser.name) {
            "tc" -> {
              if (parser.depth == startDepth + 2) {
                currentRow?.add(currentCell?.toString()?.trim().orEmpty())
                currentCell = null
              }
            }
            "tr" -> {
              if (parser.depth == startDepth + 1) {
                val r = currentRow
                if (r != null && r.isNotEmpty()) rows.add(r)
                currentRow = null
              }
            }
          }
        }
      }
      event = parser.next()
    }
    return if (rows.isNotEmpty()) DocxBlock.Table(rows = rows) else null
  }

  private fun resolveHeadingLevel(styleId: String): Int? {
    if (styleId.isBlank()) return null
    val lower = styleId.lowercase()
    return when {
      lower == "title" -> 1
      lower == "subtitle" -> 2
      lower.startsWith("heading") -> lower.removePrefix("heading").trim().toIntOrNull()?.coerceIn(1, 6) ?: 2
      Regex("^h[1-6]$").matches(lower) -> lower.drop(1).toIntOrNull()
      else -> null
    }
  }

  private fun readElementText(parser: XmlPullParser): String {
    val sb = StringBuilder()
    var event = parser.next()
    while (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) {
      sb.append(parser.text.orEmpty())
      event = parser.next()
    }
    return sb.toString()
  }

  private fun attrVal(parser: XmlPullParser, localName: String): String? {
    for (i in 0 until parser.attributeCount) {
      if (parser.getAttributeName(i) == localName) {
        return parser.getAttributeValue(i)
      }
    }
    return null
  }

  internal fun parseHexColorArgb(raw: String?): Long? {
    val hex = raw?.trim()?.removePrefix("#").orEmpty()
    if (hex.equals("auto", ignoreCase = true) || hex.length != 6) return null
    val rgb = hex.toLongOrNull(16) ?: return null
    return 0xFF000000L or rgb
  }

  private fun parseHighlightNameArgb(name: String?): Long? =
    when (name?.lowercase()) {
      "yellow" -> 0x66FACC15L
      "green" -> 0x664ADE80L
      "cyan" -> 0x6660A5FAL
      "magenta" -> 0x66F472B6L
      "red" -> 0x55EF4444L
      "lightgray", "gray" -> 0x4494A3B8L
      else -> null
    }

  fun search(document: ParsedDocxDocument, query: String): List<StructuredSearchHit> {
    if (query.isBlank()) return emptyList()
    val hits = ArrayList<StructuredSearchHit>()
    document.blocks.forEachIndexed { blockIdx, block ->
      when (block) {
        is DocxBlock.Heading -> {
          val text = block.plainText
          PdfSearchMatcher.findPlainTextMatches(text, query).forEach { range ->
            hits.add(
              StructuredSearchHit(
                primaryIndex = blockIdx,
                charRange = range,
                matchedText = text.substring(range.first, (range.last + 1).coerceAtMost(text.length)),
              )
            )
          }
        }
        is DocxBlock.Paragraph -> {
          val text = block.plainText
          PdfSearchMatcher.findPlainTextMatches(text, query).forEach { range ->
            hits.add(
              StructuredSearchHit(
                primaryIndex = blockIdx,
                charRange = range,
                matchedText = text.substring(range.first, (range.last + 1).coerceAtMost(text.length)),
              )
            )
          }
        }
        is DocxBlock.ListItem -> {
          val text = block.plainText
          PdfSearchMatcher.findPlainTextMatches(text, query).forEach { range ->
            hits.add(
              StructuredSearchHit(
                primaryIndex = blockIdx,
                charRange = range,
                matchedText = text.substring(range.first, (range.last + 1).coerceAtMost(text.length)),
              )
            )
          }
        }
        is DocxBlock.Table -> {
          block.rows.forEachIndexed { rIdx, row ->
            row.forEachIndexed { cIdx, cellText ->
              PdfSearchMatcher.findPlainTextMatches(cellText, query).forEach { range ->
                hits.add(
                  StructuredSearchHit(
                    primaryIndex = blockIdx,
                    secondaryIndex = rIdx,
                    tertiaryIndex = cIdx,
                    charRange = range,
                    matchedText = cellText.substring(range.first, (range.last + 1).coerceAtMost(cellText.length)),
                  )
                )
              }
            }
          }
        }
        is DocxBlock.ImageBlock -> Unit
      }
    }
    return hits
  }
}

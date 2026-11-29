package com.prism.docs.feature.viewer.formats

import android.content.Context
import android.graphics.Bitmap
import com.prism.docs.feature.viewer.PdfSearchMatcher
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/**
 * In-app offline PPTX parser (ZIP + PresentationML XML):
 * - Parses slide order and dimensions (`sldSz`) from `ppt/presentation.xml`.
 * - Extracts positioned text boxes, basic shapes (rectangle, rounded rect, ellipse, triangle,
 *   diamond, line, arrows), embedded images, background solid fill, and linked speaker notes
 *   from `ppt/notesSlides/notesSlide*.xml`.
 * - Flags unsupported slide features (charts, SmartArt, embedded video/audio, complex tables).
 */
object PptxParser {

  private const val DEFAULT_SLIDE_WIDTH_EMU = 9_144_000f // 10 in (16:9 or 4:3)
  private const val DEFAULT_SLIDE_HEIGHT_EMU = 5_143_500f // 5.625 in (16:9)

  private data class RelInfo(val target: String, val type: String)

  suspend fun parse(context: Context, uriString: String): Result<ParsedPptxPresentation> =
    withContext(Dispatchers.Default) {
      runCatching {
        val archive =
          SafeZipReader.readArchiveEntries(context, uriString) { path ->
            path.startsWith("ppt/") &&
              (path.endsWith(".xml") || path.endsWith(".rels") || path.startsWith("ppt/media/"))
          }
        parseFromEntries(archive)
      }
    }

  fun parse(inputStream: InputStream): Result<ParsedPptxPresentation> =
    runCatching {
      val archive =
        SafeZipReader.readArchiveEntries(inputStream) { path ->
          path.startsWith("ppt/") &&
            (path.endsWith(".xml") || path.endsWith(".rels") || path.startsWith("ppt/media/"))
        }
      parseFromEntries(archive)
    }

  private fun parseFromEntries(archive: SafeZipReader.LoadedArchiveMap): ParsedPptxPresentation {
    val presBytes =
      archive.entries["ppt/presentation.xml"]
        ?: throw IllegalArgumentException("Missing ppt/presentation.xml in PPTX archive")

    val unsupportedReasons = LinkedHashSet<String>()
    if (archive.skippedOversizedOrUnsafe) {
      unsupportedReasons.add("Large archive entries skipped")
    }
    if (archive.entries.keys.any { it.startsWith("ppt/charts/") }) {
      unsupportedReasons.add("Charts")
    }
    if (archive.entries.keys.any { it.startsWith("ppt/diagrams/") }) {
      unsupportedReasons.add("SmartArt diagrams")
    }

    val (slideRelIds, slideWidthEmu, slideHeightEmu) = parsePresentationMeta(presBytes)
    val aspectRatio = (slideWidthEmu / slideHeightEmu.coerceAtLeast(1f)).coerceIn(0.6f, 2.5f)
    val presRels = archive.entries["ppt/_rels/presentation.xml.rels"]?.let(::parseRels).orEmpty()
    val bitmapCache = HashMap<String, Bitmap>()

    val slides = ArrayList<PptxSlide>()
    for ((idx, rId) in slideRelIds.withIndex()) {
      val target = presRels[rId]?.target ?: "slides/slide${idx + 1}.xml"
      val slidePath = SafeZipReader.resolveRelativePath("ppt/presentation.xml", target) ?: continue
      val slideBytes = archive.entries[slidePath] ?: continue

      val relsPath = slidePath.substringBeforeLast('/') + "/_rels/" + slidePath.substringAfterLast('/') + ".rels"
      val slideRels = archive.entries[relsPath]?.let(::parseRels).orEmpty()

      // Resolve linked speaker notes slide if present
      val notesTarget =
        slideRels.values.firstOrNull { it.type.contains("notesSlide", ignoreCase = true) }?.target
      val speakerNotes =
        notesTarget?.let { nt ->
          val notesPath = SafeZipReader.resolveRelativePath(slidePath, nt)
          notesPath?.let { archive.entries[it] }?.let(::parseSpeakerNotes)
        }.orEmpty()

      val slide =
        parseSlideXml(
          slideIndex = idx,
          slidePath = slidePath,
          bytes = slideBytes,
          slideRels = slideRels,
          archiveEntries = archive.entries,
          bitmapCache = bitmapCache,
          slideWidthEmu = slideWidthEmu,
          slideHeightEmu = slideHeightEmu,
          speakerNotes = speakerNotes,
          unsupportedReasons = unsupportedReasons,
        )
      slides.add(slide)
    }

    return ParsedPptxPresentation(
      aspectRatio = aspectRatio,
      slides = slides,
      hasUnsupportedContent = unsupportedReasons.isNotEmpty(),
      unsupportedReasons = unsupportedReasons.toList(),
    )
  }

  private data class PresentationMeta(
    val slideRelIds: List<String>,
    val widthEmu: Float,
    val heightEmu: Float,
  )

  private fun parsePresentationMeta(bytes: ByteArray): PresentationMeta {
    val relIds = ArrayList<String>()
    var width = DEFAULT_SLIDE_WIDTH_EMU
    var height = DEFAULT_SLIDE_HEIGHT_EMU
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG) {
        when (parser.name) {
          "sldSz" -> {
            attrVal(parser, "cx")?.toFloatOrNull()?.takeIf { it > 0f }?.let { width = it }
            attrVal(parser, "cy")?.toFloatOrNull()?.takeIf { it > 0f }?.let { height = it }
          }
          "sldId" -> {
            val rId = attrVal(parser, "id")
            if (!rId.isNullOrBlank()) relIds.add(rId)
          }
        }
      }
      event = parser.next()
    }
    return PresentationMeta(relIds, width, height)
  }

  private fun parseRels(bytes: ByteArray): Map<String, RelInfo> {
    val map = HashMap<String, RelInfo>()
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
        val id = parser.getAttributeValue(null, "Id")
        val target = parser.getAttributeValue(null, "Target")
        val type = parser.getAttributeValue(null, "Type").orEmpty()
        if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
          map[id] = RelInfo(target = target, type = type)
        }
      }
      event = parser.next()
    }
    return map
  }

  private fun parseSpeakerNotes(bytes: ByteArray): String {
    val lines = ArrayList<String>()
    val curLine = StringBuilder()
    var inTxBody = false
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "txBody" -> inTxBody = true
            "p" -> if (inTxBody) curLine.clear()
            "t" -> if (inTxBody) curLine.append(readElementText(parser))
          }
        }
        XmlPullParser.END_TAG -> {
          when (parser.name) {
            "p" -> {
              if (inTxBody) {
                val trimmed = curLine.toString().trim()
                // Ignore pure slide-number placeholder digits
                if (trimmed.isNotEmpty() && !(trimmed.all { it.isDigit() } && trimmed.length <= 3)) {
                  lines.add(trimmed)
                }
              }
            }
            "txBody" -> inTxBody = false
          }
        }
      }
      event = parser.next()
    }
    return lines.joinToString("\n\n").trim()
  }

  private fun parseSlideXml(
    slideIndex: Int,
    slidePath: String,
    bytes: ByteArray,
    slideRels: Map<String, RelInfo>,
    archiveEntries: Map<String, ByteArray>,
    bitmapCache: HashMap<String, Bitmap>,
    slideWidthEmu: Float,
    slideHeightEmu: Float,
    speakerNotes: String,
    unsupportedReasons: MutableSet<String>,
  ): PptxSlide {
    val elements = ArrayList<PptxElement>()
    var slideBgColor: Long? = null
    var slideTitle: String? = null

    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var inBg = false
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "bg" -> inBg = true
            "srgbClr" -> {
              if (inBg && slideBgColor == null) {
                slideBgColor = DocxParser.parseHexColorArgb(attrVal(parser, "val"))
              }
            }
            "sp", "cxnSp" -> {
              val isConnector = parser.name == "cxnSp"
              val (element, extractedTitle) =
                parseShapeOrTextBox(
                  parser = parser,
                  isConnector = isConnector,
                  slideWidthEmu = slideWidthEmu,
                  slideHeightEmu = slideHeightEmu,
                  fallbackIndex = elements.size,
                )
              if (element != null) elements.add(element)
              if (slideTitle == null && !extractedTitle.isNullOrBlank()) {
                slideTitle = extractedTitle
              }
            }
            "pic" -> {
              val img =
                parsePictureElement(
                  parser = parser,
                  slidePath = slidePath,
                  slideRels = slideRels,
                  archiveEntries = archiveEntries,
                  bitmapCache = bitmapCache,
                  slideWidthEmu = slideWidthEmu,
                  slideHeightEmu = slideHeightEmu,
                  unsupportedReasons = unsupportedReasons,
                )
              if (img != null) elements.add(img)
            }
            "graphicFrame" -> unsupportedReasons.add("Embedded tables or charts")
            "videoFile", "audioFile" -> unsupportedReasons.add("Embedded slide media")
          }
        }
        XmlPullParser.END_TAG -> {
          if (parser.name == "bg") inBg = false
        }
      }
      event = parser.next()
    }

    val resolvedTitle =
      slideTitle
        ?: elements.firstNotNullOfOrNull { el ->
          when (el) {
            is PptxElement.TextBox -> el.plainText.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            is PptxElement.BasicShape -> el.plainText.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            is PptxElement.ImageBox -> null
          }
        }
        ?: "Slide ${slideIndex + 1}"

    return PptxSlide(
      index = slideIndex,
      title = resolvedTitle.take(80),
      elements = elements,
      backgroundColorArgb = slideBgColor,
      speakerNotes = speakerNotes,
    )
  }

  private fun parseShapeOrTextBox(
    parser: XmlPullParser,
    isConnector: Boolean,
    slideWidthEmu: Float,
    slideHeightEmu: Float,
    fallbackIndex: Int,
  ): Pair<PptxElement?, String?> {
    val tagName = parser.name
    val startDepth = parser.depth
    var isTitlePlaceholder = false
    var isTextBox = false
    var prstGeom: String? = if (isConnector) "line" else null
    var xEmu: Float? = null
    var yEmu: Float? = null
    var cxEmu: Float? = null
    var cyEmu: Float? = null
    var fillColor: Long? = null
    var strokeColor: Long? = null
    val paragraphs = ArrayList<PptxParagraph>()

    var inSpPr = false
    var inSolidFill = false
    var inLn = false
    var inTxBody = false
    var inParagraph = false
    var pBullet = false
    var pCenter = false
    var pRight = false
    val pRuns = ArrayList<PptxTextRun>()
    var inRun = false
    var rBold = false
    var rItalic = false
    var rSizePt = 16f
    var rColor: Long? = null
    val rText = StringBuilder()

    fun flushRun() {
      if (rText.isNotEmpty()) {
        pRuns.add(
          PptxTextRun(
            text = rText.toString(),
            bold = rBold,
            italic = rItalic,
            fontSizePt = rSizePt,
            colorArgb = rColor,
          )
        )
        rText.clear()
      }
    }

    var event = parser.next()
    while (!(event == XmlPullParser.END_TAG && parser.name == tagName && parser.depth == startDepth) &&
      event != XmlPullParser.END_DOCUMENT
    ) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "cNvSpPr" -> {
              if (attrVal(parser, "txBox") == "1" || attrVal(parser, "txBox").equals("true", ignoreCase = true)) {
                isTextBox = true
              }
            }
            "ph" -> {
              val phType = attrVal(parser, "type")?.lowercase().orEmpty()
              if (phType == "title" || phType == "ctrtitle") isTitlePlaceholder = true
            }
            "spPr" -> inSpPr = true
            "off" -> if (inSpPr) {
              xEmu = attrVal(parser, "x")?.toFloatOrNull()
              yEmu = attrVal(parser, "y")?.toFloatOrNull()
            }
            "ext" -> if (inSpPr) {
              cxEmu = attrVal(parser, "cx")?.toFloatOrNull()
              cyEmu = attrVal(parser, "cy")?.toFloatOrNull()
            }
            "prstGeom" -> if (inSpPr) prstGeom = attrVal(parser, "prst")
            "ln" -> if (inSpPr) inLn = true
            "solidFill" -> if (inSpPr || inRun) inSolidFill = true
            "srgbClr" -> {
              val parsed = DocxParser.parseHexColorArgb(attrVal(parser, "val"))
              if (parsed != null) {
                when {
                  inRun && inSolidFill -> rColor = parsed
                  inSpPr && inLn && inSolidFill -> strokeColor = parsed
                  inSpPr && !inLn && inSolidFill && fillColor == null -> fillColor = parsed
                }
              }
            }
            "txBody" -> inTxBody = true
            "p" -> if (inTxBody) {
              inParagraph = true
              pBullet = false
              pCenter = false
              pRight = false
              pRuns.clear()
            }
            "pPr" -> if (inParagraph) {
              val algn = attrVal(parser, "algn")
              pCenter = algn == "ctr"
              pRight = algn == "r"
            }
            "buChar", "buAutoNum" -> if (inParagraph) pBullet = true
            "buNone" -> if (inParagraph) pBullet = false
            "r" -> if (inParagraph) {
              inRun = true
              rBold = isTitlePlaceholder
              rItalic = false
              rSizePt = if (isTitlePlaceholder) 24f else 15f
              rColor = null
              rText.clear()
            }
            "rPr" -> if (inRun) {
              attrVal(parser, "b")?.let { rBold = it == "1" || it.equals("true", ignoreCase = true) }
              attrVal(parser, "i")?.let { rItalic = it == "1" || it.equals("true", ignoreCase = true) }
              attrVal(parser, "sz")?.toFloatOrNull()?.let { rSizePt = (it / 100f).coerceIn(8f, 54f) }
            }
            "t" -> if (inRun) rText.append(readElementText(parser))
            "br" -> if (inRun) rText.append("\n")
          }
        }
        XmlPullParser.END_TAG -> {
          when (parser.name) {
            "solidFill" -> inSolidFill = false
            "ln" -> inLn = false
            "spPr" -> inSpPr = false
            "r" -> {
              flushRun()
              inRun = false
            }
            "p" -> {
              if (inParagraph) {
                if (pRuns.any { it.text.isNotBlank() }) {
                  paragraphs.add(
                    PptxParagraph(
                      runs = pRuns.toList(),
                      isBullet = pBullet,
                      alignCenter = pCenter,
                      alignRight = pRight,
                    )
                  )
                }
                inParagraph = false
              }
            }
            "txBody" -> inTxBody = false
          }
        }
      }
      event = parser.next()
    }

    val hasText = paragraphs.isNotEmpty()
    val hasVisualShape = fillColor != null || strokeColor != null || isConnector ||
      (prstGeom != null && prstGeom != "rect" && !isTextBox)
    if (!hasText && !hasVisualShape) return null to null

    val xNorm = ((xEmu ?: (slideWidthEmu * 0.08f)) / slideWidthEmu).coerceIn(0f, 0.96f)
    val yNorm =
      ((yEmu ?: (slideHeightEmu * (0.10f + (fallbackIndex % 5) * 0.16f))) / slideHeightEmu)
        .coerceIn(0f, 0.94f)
    val wNorm = ((cxEmu ?: (slideWidthEmu * 0.84f)) / slideWidthEmu).coerceIn(0.04f, 1f - xNorm)
    val hNorm = ((cyEmu ?: (slideHeightEmu * 0.18f)) / slideHeightEmu).coerceIn(0.03f, 1f - yNorm)

    val extractedTitle =
      if (isTitlePlaceholder && hasText) paragraphs.first().plainText.trim() else null

    val shapeKind = mapPresetGeometry(prstGeom)
    val element: PptxElement =
      if (!isTextBox && shapeKind != null && (fillColor != null || strokeColor != null || shapeKind != PptxShapeKind.RECTANGLE)) {
        PptxElement.BasicShape(
          xNorm = xNorm,
          yNorm = yNorm,
          widthNorm = wNorm,
          heightNorm = hNorm,
          kind = shapeKind,
          fillColorArgb = fillColor,
          strokeColorArgb = strokeColor,
          paragraphs = paragraphs,
        )
      } else {
        PptxElement.TextBox(
          xNorm = xNorm,
          yNorm = yNorm,
          widthNorm = wNorm,
          heightNorm = hNorm,
          paragraphs = paragraphs,
          fillColorArgb = fillColor,
          strokeColorArgb = strokeColor,
        )
      }
    return element to extractedTitle
  }

  private fun parsePictureElement(
    parser: XmlPullParser,
    slidePath: String,
    slideRels: Map<String, RelInfo>,
    archiveEntries: Map<String, ByteArray>,
    bitmapCache: HashMap<String, Bitmap>,
    slideWidthEmu: Float,
    slideHeightEmu: Float,
    unsupportedReasons: MutableSet<String>,
  ): PptxElement.ImageBox? {
    val startDepth = parser.depth
    var embedId: String? = null
    var descr = ""
    var xEmu = slideWidthEmu * 0.12f
    var yEmu = slideHeightEmu * 0.18f
    var cxEmu = slideWidthEmu * 0.76f
    var cyEmu = slideHeightEmu * 0.62f

    var event = parser.next()
    while (!(event == XmlPullParser.END_TAG && parser.name == "pic" && parser.depth == startDepth) &&
      event != XmlPullParser.END_DOCUMENT
    ) {
      if (event == XmlPullParser.START_TAG) {
        when (parser.name) {
          "cNvPr" -> descr = attrVal(parser, "descr").orEmpty()
          "blip" -> embedId = attrVal(parser, "embed")
          "off" -> {
            attrVal(parser, "x")?.toFloatOrNull()?.let { xEmu = it }
            attrVal(parser, "y")?.toFloatOrNull()?.let { yEmu = it }
          }
          "ext" -> {
            attrVal(parser, "cx")?.toFloatOrNull()?.let { cxEmu = it }
            attrVal(parser, "cy")?.toFloatOrNull()?.let { cyEmu = it }
          }
        }
      }
      event = parser.next()
    }

    val relTarget = embedId?.let { slideRels[it]?.target } ?: return null
    val resolved = SafeZipReader.resolveRelativePath(slidePath, relTarget) ?: return null
    val bmp =
      bitmapCache[resolved]
        ?: archiveEntries[resolved]?.let { bytes ->
          SafeZipReader.decodeBitmapBounded(bytes, maxDimPx = 1200)?.also { bitmapCache[resolved] = it }
        }
    if (bmp == null) {
      unsupportedReasons.add("Unsupported slide image format")
      return null
    }
    val xNorm = (xEmu / slideWidthEmu).coerceIn(0f, 0.95f)
    val yNorm = (yEmu / slideHeightEmu).coerceIn(0f, 0.95f)
    return PptxElement.ImageBox(
      xNorm = xNorm,
      yNorm = yNorm,
      widthNorm = (cxEmu / slideWidthEmu).coerceIn(0.05f, 1f - xNorm),
      heightNorm = (cyEmu / slideHeightEmu).coerceIn(0.05f, 1f - yNorm),
      bitmap = bmp,
      description = descr,
    )
  }

  private fun mapPresetGeometry(prst: String?): PptxShapeKind? =
    when (prst?.lowercase()) {
      "rect" -> PptxShapeKind.RECTANGLE
      "roundrect", "snip1rect", "round1rect" -> PptxShapeKind.ROUND_RECT
      "ellipse", "oval" -> PptxShapeKind.ELLIPSE
      "triangle", "rttriangle" -> PptxShapeKind.TRIANGLE
      "diamond" -> PptxShapeKind.DIAMOND
      "line", "straightconnector1" -> PptxShapeKind.LINE
      "rightarrow", "chevron", "homeplate" -> PptxShapeKind.RIGHT_ARROW
      "leftarrow" -> PptxShapeKind.LEFT_ARROW
      else -> if (prst != null) PptxShapeKind.RECTANGLE else null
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

  fun search(presentation: ParsedPptxPresentation, query: String): List<StructuredSearchHit> {
    if (query.isBlank()) return emptyList()
    val hits = ArrayList<StructuredSearchHit>()
    presentation.slides.forEachIndexed { slideIdx, slide ->
      slide.elements.forEachIndexed { elIdx, element ->
        val text =
          when (element) {
            is PptxElement.TextBox -> element.plainText
            is PptxElement.BasicShape -> element.plainText
            is PptxElement.ImageBox -> ""
          }
        if (text.isNotEmpty()) {
          PdfSearchMatcher.findPlainTextMatches(text, query).forEach { range ->
            hits.add(
              StructuredSearchHit(
                primaryIndex = slideIdx,
                secondaryIndex = elIdx,
                charRange = range,
                matchedText = text.substring(range.first, (range.last + 1).coerceAtMost(text.length)),
              )
            )
          }
        }
      }
    }
    return hits
  }
}

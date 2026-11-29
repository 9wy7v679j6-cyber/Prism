package com.prism.docs.feature.viewer.formats

import android.content.Context
import android.graphics.Bitmap
import android.webkit.MimeTypeMap
import com.prism.docs.feature.viewer.PdfOutlineNode
import com.prism.docs.feature.viewer.PdfSearchMatcher
import com.prism.docs.feature.viewer.PdfTextAndOutlineExtractor
import com.prism.docs.feature.viewer.resolveViewerKind
import java.io.InputStream
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/**
 * In-app offline EPUB parser (ZIP + OPF + XHTML):
 * - Reads `META-INF/container.xml` -> OPF manifest & spine -> renders reflowable chapters natively
 *   in Jetpack Compose (zero WebView / zero JS execution).
 * - Flags DRM encryption (`META-INF/encryption.xml`), MathML, or scripts as unsupported content.
 */
object EpubParser {

  private data class OpfPackage(
    val title: String,
    val author: String,
    val manifest: Map<String, String>, // id -> resolved archive path
    val spineIds: List<String>,
  )

  suspend fun parse(context: Context, uriString: String): Result<ParsedEpubBook> =
    withContext(Dispatchers.Default) {
      runCatching {
        val archive = SafeZipReader.readArchiveEntries(context, uriString)
        parseFromEntries(archive)
      }
    }

  fun parse(inputStream: InputStream): Result<ParsedEpubBook> =
    runCatching {
      val archive = SafeZipReader.readArchiveEntries(inputStream)
      parseFromEntries(archive)
    }

  private fun parseFromEntries(archive: SafeZipReader.LoadedArchiveMap): ParsedEpubBook {
    val unsupportedReasons = LinkedHashSet<String>()
    if (archive.skippedOversizedOrUnsafe) {
      unsupportedReasons.add("Large archive entries skipped")
    }
    if ("META-INF/encryption.xml" in archive.entries) {
      unsupportedReasons.add("Encrypted or DRM-protected resources")
    }

    val containerBytes = archive.entries["META-INF/container.xml"]
    val opfPath =
      containerBytes?.let(::parseContainerOpfPath)
        ?: archive.entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
        ?: throw IllegalArgumentException("Missing OPF package in EPUB archive")

    val opfBytes =
      archive.entries[opfPath]
        ?: throw IllegalArgumentException("OPF file $opfPath not found in EPUB archive")

    val pkg = parseOpfPackage(opfPath, opfBytes)
    val bitmapCache = HashMap<String, Bitmap>()
    val chapters = ArrayList<EpubChapter>()
    val tocNodes = ArrayList<PdfOutlineNode>()

    val chapterPaths =
      if (pkg.spineIds.isNotEmpty()) {
        pkg.spineIds.mapNotNull { pkg.manifest[it] }
      } else {
        archive.entries.keys
          .filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true) }
          .sorted()
      }

    for (chapterPath in chapterPaths) {
      val bytes = archive.entries[chapterPath] ?: continue
      val (title, blocks) =
        parseXhtmlChapter(
          chapterPath = chapterPath,
          bytes = bytes,
          archiveEntries = archive.entries,
          bitmapCache = bitmapCache,
          unsupportedReasons = unsupportedReasons,
        )
      if (blocks.isNotEmpty()) {
        val idx = chapters.size
        val displayTitle = title.ifBlank { "Chapter ${idx + 1}" }
        chapters.add(EpubChapter(index = idx, title = displayTitle, blocks = blocks))
        tocNodes.add(PdfOutlineNode(title = displayTitle, pageIndex = idx, depth = 0))
      }
    }

    return ParsedEpubBook(
      title = pkg.title.ifBlank { "EPUB Book" },
      author = pkg.author,
      chapters = chapters,
      tocNodes = tocNodes,
      hasUnsupportedContent = unsupportedReasons.isNotEmpty(),
      unsupportedReasons = unsupportedReasons.toList(),
    )
  }

  private fun parseContainerOpfPath(bytes: ByteArray): String? {
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name == "rootfile") {
        val path = parser.getAttributeValue(null, "full-path")
        if (!path.isNullOrBlank()) return SafeZipReader.normalizeEntryPath(path)
      }
      event = parser.next()
    }
    return null
  }

  private fun parseOpfPackage(opfPath: String, bytes: ByteArray): OpfPackage {
    var title = ""
    var author = ""
    val manifest = LinkedHashMap<String, String>()
    val spineIds = ArrayList<String>()

    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG) {
        when (parser.name) {
          "title" -> if (title.isBlank()) title = readTextSafe(parser).trim()
          "creator" -> if (author.isBlank()) author = readTextSafe(parser).trim()
          "item" -> {
            val id = parser.getAttributeValue(null, "id")
            val href = parser.getAttributeValue(null, "href")
            if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
              val resolved = SafeZipReader.resolveRelativePath(opfPath, href.substringBefore('#'))
              if (resolved != null) manifest[id] = resolved
            }
          }
          "itemref" -> {
            val idref = parser.getAttributeValue(null, "idref")
            if (!idref.isNullOrBlank()) spineIds.add(idref)
          }
        }
      }
      event = parser.next()
    }
    return OpfPackage(title = title, author = author, manifest = manifest, spineIds = spineIds)
  }

  private fun parseXhtmlChapter(
    chapterPath: String,
    bytes: ByteArray,
    archiveEntries: Map<String, ByteArray>,
    bitmapCache: HashMap<String, Bitmap>,
    unsupportedReasons: MutableSet<String>,
  ): Pair<String, List<EpubBlock>> {
    val rawHtml = String(bytes, StandardCharsets.UTF_8)
    if (Regex("<(script|math|svg|audio|video)\\b", RegexOption.IGNORE_CASE).containsMatchIn(rawHtml)) {
      unsupportedReasons.add("Interactive or vector HTML elements")
    }

    // Try XML parsing first; fall back cleanly to regex HTML block extraction for non-strict HTML
    return runCatching {
      parseXhtmlStrict(chapterPath, bytes, archiveEntries, bitmapCache)
    }.getOrElse {
      parseHtmlFallback(rawHtml)
    }
  }

  private fun parseXhtmlStrict(
    chapterPath: String,
    bytes: ByteArray,
    archiveEntries: Map<String, ByteArray>,
    bitmapCache: HashMap<String, Bitmap>,
  ): Pair<String, List<EpubBlock>> {
    val blocks = ArrayList<EpubBlock>()
    var docTitle = ""
    var inBody = false
    var boldDepth = 0
    var italicDepth = 0
    var underlineDepth = 0
    var quoteDepth = 0
    var activeHeadingLevel = 0
    var activeLink: String? = null
    var inListItem = false
    val curRuns = ArrayList<DocxTextRun>()
    val curHeadingText = StringBuilder()

    fun flushBlock() {
      if (activeHeadingLevel > 0) {
        val text = curHeadingText.toString().replace(Regex("\\s+"), " ").trim()
        if (text.isNotEmpty()) {
          if (docTitle.isBlank()) docTitle = text
          blocks.add(EpubBlock.Heading(level = activeHeadingLevel, text = text))
        }
        curHeadingText.clear()
      } else if (curRuns.any { it.text.isNotBlank() }) {
        val merged = mergeWhitespaceRuns(curRuns)
        if (merged.isNotEmpty()) {
          if (inListItem) {
            blocks.add(EpubBlock.ListItem(marker = "•", runs = merged))
          } else {
            blocks.add(EpubBlock.Paragraph(runs = merged, isQuote = quoteDepth > 0))
          }
        }
        curRuns.clear()
      } else {
        curRuns.clear()
      }
    }

    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          val tag = parser.name.lowercase()
          when (tag) {
            "title" -> if (!inBody && docTitle.isBlank()) docTitle = readTextSafe(parser).trim()
            "body" -> inBody = true
            "h1", "h2", "h3", "h4", "h5", "h6" -> if (inBody) {
              flushBlock()
              activeHeadingLevel = tag.drop(1).toIntOrNull() ?: 2
            }
            "p", "div" -> if (inBody && activeHeadingLevel == 0) flushBlock()
            "li" -> if (inBody) {
              flushBlock()
              inListItem = true
            }
            "blockquote" -> if (inBody) {
              flushBlock()
              quoteDepth++
            }
            "b", "strong" -> boldDepth++
            "i", "em" -> italicDepth++
            "u" -> underlineDepth++
            "a" -> activeLink = SafeZipReader.sanitizeExternalUrl(parser.getAttributeValue(null, "href"))
            "br" -> if (inBody && activeHeadingLevel == 0) curRuns.add(DocxTextRun("\n"))
            "img", "image" -> if (inBody) {
              val src = parser.getAttributeValue(null, "src") ?: parser.getAttributeValue(null, "href")
              val alt = parser.getAttributeValue(null, "alt").orEmpty()
              val resolved = src?.let { SafeZipReader.resolveRelativePath(chapterPath, it) }
              if (resolved != null) {
                val bmp =
                  bitmapCache[resolved]
                    ?: archiveEntries[resolved]?.let { imgBytes ->
                      SafeZipReader.decodeBitmapBounded(imgBytes, maxDimPx = 1200)?.also {
                        bitmapCache[resolved] = it
                      }
                    }
                if (bmp != null) {
                  flushBlock()
                  blocks.add(EpubBlock.ImageBlock(bitmap = bmp, altText = alt))
                }
              }
            }
          }
        }
        XmlPullParser.TEXT -> {
          if (inBody) {
            val raw = parser.text.orEmpty()
            val cleaned = raw.replace(Regex("[\\r\\n\\t]+"), " ")
            if (cleaned.isNotEmpty()) {
              if (activeHeadingLevel > 0) {
                curHeadingText.append(cleaned)
              } else {
                curRuns.add(
                  DocxTextRun(
                    text = cleaned,
                    bold = boldDepth > 0,
                    italic = italicDepth > 0,
                    underline = underlineDepth > 0 || activeLink != null,
                    hyperlinkUrl = activeLink,
                  )
                )
              }
            }
          }
        }
        XmlPullParser.END_TAG -> {
          when (parser.name.lowercase()) {
            "body" -> {
              flushBlock()
              inBody = false
            }
            "h1", "h2", "h3", "h4", "h5", "h6" -> {
              flushBlock()
              activeHeadingLevel = 0
            }
            "p" -> flushBlock()
            "li" -> {
              flushBlock()
              inListItem = false
            }
            "blockquote" -> {
              flushBlock()
              quoteDepth = (quoteDepth - 1).coerceAtLeast(0)
            }
            "b", "strong" -> boldDepth = (boldDepth - 1).coerceAtLeast(0)
            "i", "em" -> italicDepth = (italicDepth - 1).coerceAtLeast(0)
            "u" -> underlineDepth = (underlineDepth - 1).coerceAtLeast(0)
            "a" -> activeLink = null
          }
        }
      }
      event = parser.next()
    }
    flushBlock()
    return docTitle to blocks
  }

  private fun parseHtmlFallback(html: String): Pair<String, List<EpubBlock>> {
    val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
      .find(html)?.groupValues?.getOrNull(1)?.let(::decodeHtmlEntities)?.trim().orEmpty()
    val body =
      Regex("<body[^>]*>(.*?)</body>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .find(html)?.groupValues?.getOrNull(1) ?: html
    val noScript = body.replace(Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
    val blocks = ArrayList<EpubBlock>()
    val chunks = noScript.split(Regex("</?(?:p|div|h[1-6]|li|blockquote|br)[^>]*>", RegexOption.IGNORE_CASE))
    for (chunk in chunks) {
      val plain = decodeHtmlEntities(chunk.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()
      if (plain.isNotEmpty()) {
        blocks.add(EpubBlock.Paragraph(runs = listOf(DocxTextRun(plain))))
      }
    }
    return title to blocks
  }

  private fun mergeWhitespaceRuns(runs: List<DocxTextRun>): List<DocxTextRun> {
    val result = ArrayList<DocxTextRun>(runs.size)
    for (r in runs) {
      val norm = r.text.replace(Regex(" {2,}"), " ")
      if (norm.isNotEmpty()) result.add(r.copy(text = norm))
    }
    if (result.isNotEmpty()) {
      result[0] = result[0].copy(text = result[0].text.trimStart())
      val lastIdx = result.lastIndex
      result[lastIdx] = result[lastIdx].copy(text = result[lastIdx].text.trimEnd())
    }
    return result.filter { it.text.isNotEmpty() }
  }

  private fun decodeHtmlEntities(input: String): String =
    input
      .replace("&nbsp;", " ")
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")

  private fun readTextSafe(parser: XmlPullParser): String {
    val sb = StringBuilder()
    var event = parser.next()
    while (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) {
      sb.append(parser.text.orEmpty())
      event = parser.next()
    }
    return sb.toString()
  }

  fun search(book: ParsedEpubBook, query: String): List<StructuredSearchHit> {
    if (query.isBlank()) return emptyList()
    val hits = ArrayList<StructuredSearchHit>()
    book.chapters.forEachIndexed { chIdx, chapter ->
      chapter.blocks.forEachIndexed { bIdx, block ->
        val text =
          when (block) {
            is EpubBlock.Heading -> block.text
            is EpubBlock.Paragraph -> block.plainText
            is EpubBlock.ListItem -> block.plainText
            is EpubBlock.ImageBlock -> ""
          }
        if (text.isNotEmpty()) {
          PdfSearchMatcher.findPlainTextMatches(text, query).forEach { range ->
            hits.add(
              StructuredSearchHit(
                primaryIndex = chIdx,
                secondaryIndex = bIdx,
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

/**
 * In-app offline ZIP archive inspector + safe single-entry extractor.
 */
object ZipArchiveParser {

  suspend fun parse(context: Context, uriString: String): Result<ParsedZipArchive> =
    listEntries(context, uriString)

  fun parse(inputStream: InputStream): Result<ParsedZipArchive> =
    listEntries(inputStream)

  suspend fun listEntries(context: Context, uriString: String): Result<ParsedZipArchive> =
    withContext(Dispatchers.IO) {
      runCatching {
        val stream =
          PdfTextAndOutlineExtractor.openInputStream(context, uriString)
            ?: throw IllegalStateException("Cannot open ZIP archive")
        stream.use { listEntries(it).getOrThrow() }
      }
    }

  fun listEntries(inputStream: InputStream): Result<ParsedZipArchive> =
    runCatching {
      val (rawEntries, skippedUnsafe) = SafeZipReader.listArchiveEntries(inputStream)
      val items =
        rawEntries
          .sortedWith(compareBy<SafeZipReader.ZipEntrySnapshot> { !it.isDirectory }.thenBy { it.normalizedPath.lowercase() })
          .map { snap ->
            val fileName = snap.normalizedPath.substringAfterLast('/')
            val parent = snap.normalizedPath.substringBeforeLast('/', "")
            val mime = inferMimeType(fileName)
            ZipArchiveEntryItem(
              normalizedPath = snap.normalizedPath,
              fileName = fileName,
              parentPath = parent,
              isDirectory = snap.isDirectory,
              uncompressedSize = snap.uncompressedSize,
              compressedSize = snap.compressedSize,
              lastModifiedEpochMs = snap.lastModifiedEpochMs,
              inferredMimeType = mime,
              inferredKind = resolveViewerKind(fileName, mime),
            )
          }
      ParsedZipArchive(
        entries = items,
        totalFiles = items.count { !it.isDirectory },
        totalUncompressedBytes = items.filter { !it.isDirectory }.sumOf { it.uncompressedSize },
        hasUnsupportedContent = skippedUnsafe,
      )
    }

  fun inferMimeType(fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return when (ext) {
      "pdf" -> "application/pdf"
      "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
      "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
      "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
      "epub" -> "application/epub+zip"
      "zip" -> "application/zip"
      "csv" -> "text/csv"
      "json" -> "application/json"
      "md" -> "text/markdown"
      "txt", "log" -> "text/plain"
      "mp3" -> "audio/mpeg"
      "m4a" -> "audio/mp4"
      "wav" -> "audio/wav"
      "mp4" -> "video/mp4"
      "webm" -> "video/webm"
      "png" -> "image/png"
      "jpg", "jpeg" -> "image/jpeg"
      "webp" -> "image/webp"
      else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
  }
}

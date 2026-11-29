package com.prism.docs.feature.viewer.formats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import com.prism.docs.feature.viewer.PdfTextAndOutlineExtractor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URI
import java.util.zip.ZipInputStream
import org.xmlpull.v1.XmlPullParser

/**
 * Security-hardened ZIP & XML reader for untrusted DOCX, XLSX, PPTX, EPUB, and ZIP files:
 * - Normalizes paths and blocks traversal (`..` / absolute paths / Zip Slip).
 * - Enforces strict entry-count, per-entry, and cumulative decompressed byte limits (anti Zip-bomb).
 * - Configures XmlPullParser with external DTD / entity expansion disabled (XXE-safe).
 * - Validates extracted hyperlinks against an explicit safe scheme allowlist (`http`, `https`, `mailto`).
 */
object SafeZipReader {

  private const val MAX_ENTRIES = 2_500
  private const val MAX_SINGLE_ENTRY_BYTES = 16L * 1024L * 1024L // 16 MB
  private const val MAX_TOTAL_BYTES = 48L * 1024L * 1024L // 48 MB
  private const val MAX_EXTRACT_ITEM_BYTES = 50L * 1024L * 1024L // 50 MB for single ZIP open

  data class ZipEntrySnapshot(
    val normalizedPath: String,
    val isDirectory: Boolean,
    val uncompressedSize: Long,
    val compressedSize: Long,
    val lastModifiedEpochMs: Long,
  )

  data class LoadedArchiveMap(
    val entries: Map<String, ByteArray>,
    val skippedOversizedOrUnsafe: Boolean,
  )

  /**
   * Normalizes an archive entry path to forward-slash relative form, or returns null if the path
   * attempts directory traversal or contains NUL bytes.
   */
  fun normalizeEntryPath(rawPath: String): String? {
    if (rawPath.isEmpty() || rawPath.indexOf('\u0000') >= 0) return null
    val cleaned = rawPath.replace('\\', '/').trimStart('/')
    if (cleaned.isEmpty()) return null
    val parts = ArrayList<String>()
    for (segment in cleaned.split('/')) {
      when (segment) {
        "", "." -> continue
        ".." -> return null // Reject Zip Slip / path traversal
        else -> parts.add(segment)
      }
    }
    if (parts.isEmpty()) return null
    return parts.joinToString("/")
  }

  /**
   * Resolves a relative reference (e.g. `../media/image1.png` relative to `word/document.xml`)
   * inside a ZIP archive safely, returning null on traversal escape.
   */
  fun resolveRelativePath(baseEntryPath: String, relativeTarget: String): String? {
    val trimmed = relativeTarget.trim().replace('\\', '/')
    if (trimmed.isEmpty() || trimmed.indexOf('\u0000') >= 0) return null
    if (trimmed.startsWith("/")) {
      return normalizeEntryPath(trimmed)
    }
    val baseDir = baseEntryPath.substringBeforeLast('/', "")
    val combined = if (baseDir.isEmpty()) trimmed else "$baseDir/$trimmed"
    val stack = ArrayDeque<String>()
    for (seg in combined.split('/')) {
      when (seg) {
        "", "." -> continue
        ".." -> {
          if (stack.isEmpty()) return null // Attempted escape above archive root
          stack.removeLast()
        }
        else -> stack.addLast(seg)
      }
    }
    if (stack.isEmpty()) return null
    return stack.joinToString("/")
  }

  /**
   * Reads selected entries (matching [entryPredicate]) from an archive stream into memory with
   * strict anti-Zip-bomb and path-traversal guards.
   */
  fun readArchiveEntries(
    inputStream: InputStream,
    maxTotalBytes: Long = MAX_TOTAL_BYTES,
    maxSingleEntryBytes: Long = MAX_SINGLE_ENTRY_BYTES,
    entryPredicate: (String) -> Boolean = { true },
  ): LoadedArchiveMap {
    val map = LinkedHashMap<String, ByteArray>()
    var totalBytes = 0L
    var entryCount = 0
    var skippedAny = false

    ZipInputStream(inputStream).use { zis ->
      val buffer = ByteArray(16 * 1024)
      while (true) {
        val entry = zis.nextEntry ?: break
        entryCount++
        if (entryCount > MAX_ENTRIES) {
          skippedAny = true
          break
        }
        if (entry.isDirectory) {
          zis.closeEntry()
          continue
        }
        val normPath = normalizeEntryPath(entry.name)
        if (normPath == null) {
          skippedAny = true
          zis.closeEntry()
          continue
        }
        if (!entryPredicate(normPath)) {
          zis.closeEntry()
          continue
        }
        val baos = ByteArrayOutputStream()
        var entryBytes = 0L
        var overflowed = false
        while (true) {
          val read = zis.read(buffer)
          if (read <= 0) break
          entryBytes += read
          totalBytes += read
          if (entryBytes > maxSingleEntryBytes || totalBytes > maxTotalBytes) {
            overflowed = true
            skippedAny = true
            break
          }
          baos.write(buffer, 0, read)
        }
        zis.closeEntry()
        if (!overflowed) {
          map[normPath] = baos.toByteArray()
        }
      }
    }
    return LoadedArchiveMap(entries = map, skippedOversizedOrUnsafe = skippedAny)
  }

  fun readArchiveEntries(
    context: Context,
    uriString: String,
    entryPredicate: (String) -> Boolean = { true },
  ): LoadedArchiveMap {
    val stream =
      PdfTextAndOutlineExtractor.openInputStream(context, uriString)
        ?: throw IllegalStateException("Cannot open archive stream")
    return stream.use { readArchiveEntries(it, entryPredicate = entryPredicate) }
  }

  fun listArchiveEntries(inputStream: InputStream): Pair<List<ZipEntrySnapshot>, Boolean> {
    val entries = ArrayList<ZipEntrySnapshot>()
    var count = 0
    var skippedAny = false
    ZipInputStream(inputStream).use { zis ->
      while (true) {
        val entry = zis.nextEntry ?: break
        count++
        if (count > MAX_ENTRIES) {
          skippedAny = true
          break
        }
        val norm = normalizeEntryPath(entry.name)
        if (norm == null) {
          skippedAny = true
          zis.closeEntry()
          continue
        }
        // If size is unknown (-1), safely count bytes without storing in RAM (capped)
        var size = entry.size
        if (size < 0 && !entry.isDirectory) {
          var counted = 0L
          val skipBuf = ByteArray(8192)
          while (counted <= MAX_EXTRACT_ITEM_BYTES) {
            val r = zis.read(skipBuf)
            if (r <= 0) break
            counted += r
          }
          size = counted
        }
        entries.add(
          ZipEntrySnapshot(
            normalizedPath = norm,
            isDirectory = entry.isDirectory,
            uncompressedSize = size.coerceAtLeast(0L),
            compressedSize = entry.compressedSize.coerceAtLeast(0L),
            lastModifiedEpochMs = entry.time.coerceAtLeast(0L),
          )
        )
        zis.closeEntry()
      }
    }
    return entries to skippedAny
  }

  /**
   * Safely extracts a single named entry from [uriString] into `context.cacheDir/zip_preview/`
   * verifying canonical path confinement (anti Zip-Slip) and size cap.
   */
  fun extractSingleEntryToCache(
    context: Context,
    uriString: String,
    targetNormalizedPath: String,
  ): Result<File> =
    runCatching {
      val safeTarget =
        normalizeEntryPath(targetNormalizedPath)
          ?: throw SecurityException("Unsafe archive path rejected")
      val baseDir = File(context.cacheDir, "zip_preview").apply { mkdirs() }
      val canonicalBase = baseDir.canonicalFile
      val fileName = safeTarget.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "item" }
      val hashedPrefix = Integer.toHexString((uriString + "|" + safeTarget).hashCode())
      val outFile = File(canonicalBase, "${hashedPrefix}_$fileName").canonicalFile
      if (!outFile.path.startsWith(canonicalBase.path + File.separator)) {
        throw SecurityException("Path traversal blocked")
      }

      val stream =
        PdfTextAndOutlineExtractor.openInputStream(context, uriString)
          ?: throw IllegalStateException("Cannot open archive stream")
      var found = false
      stream.use { input ->
        ZipInputStream(input).use { zis ->
          val buffer = ByteArray(16 * 1024)
          while (true) {
            val entry = zis.nextEntry ?: break
            val norm = normalizeEntryPath(entry.name)
            if (!entry.isDirectory && norm == safeTarget) {
              var written = 0L
              FileOutputStream(outFile).use { fos ->
                while (true) {
                  val r = zis.read(buffer)
                  if (r <= 0) break
                  written += r
                  if (written > MAX_EXTRACT_ITEM_BYTES) {
                    throw IllegalStateException("Archive item exceeds safe preview size limit")
                  }
                  fos.write(buffer, 0, r)
                }
              }
              found = true
              zis.closeEntry()
              break
            }
            zis.closeEntry()
          }
        }
      }
      if (!found) {
        outFile.delete()
        throw IllegalStateException("Archive entry not found")
      }
      outFile
    }

  /**
   * Creates an XXE-safe [XmlPullParser] backed by [bytes] with namespace processing enabled and
   * external DTD/docdecl processing disabled.
   */
  fun newSafeXmlParser(bytes: ByteArray): XmlPullParser {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
    parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
    return parser
  }

  /**
   * Decodes an embedded image byte array safely downsampled to [maxDimPx] so large embedded photos
   * in DOCX/PPTX/EPUB never trigger OOM.
   */
  fun decodeBitmapBounded(bytes: ByteArray, maxDimPx: Int = 1280): Bitmap? {
    if (bytes.isEmpty()) return null
    return runCatching {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
      val w = bounds.outWidth
      val h = bounds.outHeight
      if (w <= 0 || h <= 0) return null
      var sample = 1
      while (w / sample > maxDimPx || h / sample > maxDimPx) {
        sample *= 2
      }
      val decodeOpts =
        BitmapFactory.Options().apply {
          inSampleSize = sample
          inPreferredConfig = Bitmap.Config.ARGB_8888
        }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.also { bmp ->
        runCatching { bmp.prepareToDraw() }
      }
    }.getOrNull()
  }

  /**
   * Validates external hyperlinks extracted from untrusted documents. Only allows `http`, `https`,
   * and `mailto` schemes, blocking `javascript:`, `file:`, `content:`, `intent:`, etc.
   */
  fun sanitizeExternalUrl(rawUrl: String?): String? {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed.length > 2048) return null
    val scheme = runCatching { URI(trimmed).scheme?.lowercase() }.getOrNull() ?: return null
    return if (scheme in setOf("http", "https", "mailto")) trimmed else null
  }
}

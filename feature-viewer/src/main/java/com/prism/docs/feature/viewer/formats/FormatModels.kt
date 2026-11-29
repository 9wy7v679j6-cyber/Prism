package com.prism.docs.feature.viewer.formats

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.prism.docs.feature.viewer.PdfOutlineNode
import com.prism.docs.feature.viewer.ViewerDocumentKind

/**
 * Unified search hit across structured read-only formats (DOCX, XLSX, PPTX, EPUB):
 * - DOCX: [primaryIndex] = blockIndex, [secondaryIndex] = tableRow (-1 if non-table), [tertiaryIndex] = tableCol
 * - XLSX: [primaryIndex] = sheetIndex, [secondaryIndex] = rowIndex, [tertiaryIndex] = colIndex
 * - PPTX: [primaryIndex] = slideIndex, [secondaryIndex] = elementIndex, [tertiaryIndex] = -1
 * - EPUB: [primaryIndex] = chapterIndex, [secondaryIndex] = blockIndex, [tertiaryIndex] = -1
 */
@Immutable
data class StructuredSearchHit(
  val primaryIndex: Int,
  val secondaryIndex: Int = -1,
  val tertiaryIndex: Int = -1,
  val charRange: IntRange,
  val matchedText: String,
)

// --------------------------- DOCX MODELS ---------------------------

@Immutable
data class DocxTextRun(
  val text: String,
  val bold: Boolean = false,
  val italic: Boolean = false,
  val underline: Boolean = false,
  val strikethrough: Boolean = false,
  val colorArgb: Long? = null,
  val highlightArgb: Long? = null,
  val hyperlinkUrl: String? = null,
)

@Immutable
sealed interface DocxBlock {
  @Immutable
  data class Heading(
    val level: Int,
    val runs: List<DocxTextRun>,
  ) : DocxBlock {
    val plainText: String get() = runs.joinToString("") { it.text }
  }

  @Immutable
  data class Paragraph(
    val runs: List<DocxTextRun>,
    val isQuote: Boolean = false,
  ) : DocxBlock {
    val plainText: String get() = runs.joinToString("") { it.text }
  }

  @Immutable
  data class ListItem(
    val marker: String,
    val indentLevel: Int,
    val runs: List<DocxTextRun>,
  ) : DocxBlock {
    val plainText: String get() = runs.joinToString("") { it.text }
  }

  @Immutable
  data class Table(
    val rows: List<List<String>>,
  ) : DocxBlock

  @Immutable
  data class ImageBlock(
    val bitmap: Bitmap,
    val description: String = "",
  ) : DocxBlock
}

@Immutable
data class ParsedDocxDocument(
  val blocks: List<DocxBlock>,
  val hasUnsupportedContent: Boolean = false,
  val unsupportedReasons: List<String> = emptyList(),
)

// --------------------------- XLSX MODELS ---------------------------

@Immutable
data class XlsxCell(
  val rowIndex: Int,
  val colIndex: Int,
  val displayValue: String,
  val formula: String? = null,
  val isNumeric: Boolean = false,
  val isError: Boolean = false,
)

@Immutable
data class XlsxSheet(
  val name: String,
  val columnCount: Int,
  val rowCount: Int,
  val rows: List<List<XlsxCell>>,
)

@Immutable
data class ParsedXlsxWorkbook(
  val sheets: List<XlsxSheet>,
  val hasUnsupportedContent: Boolean = false,
  val unsupportedReasons: List<String> = emptyList(),
)

// --------------------------- PPTX MODELS ---------------------------

enum class PptxShapeKind {
  RECTANGLE,
  ROUND_RECT,
  ELLIPSE,
  TRIANGLE,
  DIAMOND,
  LINE,
  RIGHT_ARROW,
  LEFT_ARROW,
}

@Immutable
data class PptxTextRun(
  val text: String,
  val bold: Boolean = false,
  val italic: Boolean = false,
  val fontSizePt: Float = 16f,
  val colorArgb: Long? = null,
)

@Immutable
data class PptxParagraph(
  val runs: List<PptxTextRun>,
  val isBullet: Boolean = false,
  val alignCenter: Boolean = false,
  val alignRight: Boolean = false,
) {
  val plainText: String get() = runs.joinToString("") { it.text }
}

@Immutable
sealed interface PptxElement {
  val xNorm: Float
  val yNorm: Float
  val widthNorm: Float
  val heightNorm: Float

  @Immutable
  data class TextBox(
    override val xNorm: Float,
    override val yNorm: Float,
    override val widthNorm: Float,
    override val heightNorm: Float,
    val paragraphs: List<PptxParagraph>,
    val fillColorArgb: Long? = null,
    val strokeColorArgb: Long? = null,
  ) : PptxElement {
    val plainText: String get() = paragraphs.joinToString("\n") { it.plainText }
  }

  @Immutable
  data class BasicShape(
    override val xNorm: Float,
    override val yNorm: Float,
    override val widthNorm: Float,
    override val heightNorm: Float,
    val kind: PptxShapeKind,
    val fillColorArgb: Long? = null,
    val strokeColorArgb: Long? = null,
    val paragraphs: List<PptxParagraph> = emptyList(),
  ) : PptxElement {
    val plainText: String get() = paragraphs.joinToString("\n") { it.plainText }
  }

  @Immutable
  data class ImageBox(
    override val xNorm: Float,
    override val yNorm: Float,
    override val widthNorm: Float,
    override val heightNorm: Float,
    val bitmap: Bitmap,
    val description: String = "",
  ) : PptxElement
}

@Immutable
data class PptxSlide(
  val index: Int,
  val title: String,
  val elements: List<PptxElement>,
  val backgroundColorArgb: Long? = null,
  val speakerNotes: String = "",
)

@Immutable
data class ParsedPptxPresentation(
  val aspectRatio: Float,
  val slides: List<PptxSlide>,
  val hasUnsupportedContent: Boolean = false,
  val unsupportedReasons: List<String> = emptyList(),
)

// --------------------------- EPUB MODELS ---------------------------

@Immutable
sealed interface EpubBlock {
  @Immutable
  data class Heading(val level: Int, val text: String) : EpubBlock

  @Immutable
  data class Paragraph(val runs: List<DocxTextRun>, val isQuote: Boolean = false) : EpubBlock {
    val plainText: String get() = runs.joinToString("") { it.text }
  }

  @Immutable
  data class ListItem(val marker: String, val runs: List<DocxTextRun>) : EpubBlock {
    val plainText: String get() = runs.joinToString("") { it.text }
  }

  @Immutable
  data class ImageBlock(val bitmap: Bitmap, val altText: String = "") : EpubBlock
}

@Immutable
data class EpubChapter(
  val index: Int,
  val title: String,
  val blocks: List<EpubBlock>,
)

@Immutable
data class ParsedEpubBook(
  val title: String,
  val author: String,
  val chapters: List<EpubChapter>,
  val tocNodes: List<PdfOutlineNode>,
  val hasUnsupportedContent: Boolean = false,
  val unsupportedReasons: List<String> = emptyList(),
)

// --------------------------- ZIP ARCHIVE MODELS ---------------------------

@Immutable
data class ZipArchiveEntryItem(
  val normalizedPath: String,
  val fileName: String,
  val parentPath: String,
  val isDirectory: Boolean,
  val uncompressedSize: Long,
  val compressedSize: Long,
  val lastModifiedEpochMs: Long,
  val inferredMimeType: String,
  val inferredKind: ViewerDocumentKind,
)

@Immutable
data class ParsedZipArchive(
  val entries: List<ZipArchiveEntryItem>,
  val totalFiles: Int,
  val totalUncompressedBytes: Long,
  val hasUnsupportedContent: Boolean = false,
)

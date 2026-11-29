package com.prism.docs.feature.viewer.formats

import android.content.Context
import com.prism.docs.feature.viewer.PdfSearchMatcher
import java.io.InputStream
import java.text.DecimalFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/**
 * In-app offline XLSX parser (ZIP + SpreadsheetML XML):
 * - Parses workbook sheets, shared strings, styles (`numFmts` + `cellXfs`), and sheet cells.
 * - Resolves computed values (`<v>`), inline strings (`<is>`), booleans, errors, and basic Excel
 *   date/currency/percentage/number formatting (1900 & 1904 date systems).
 * - Flags unsupported workbook elements (charts, pivot tables, drawings, uncached formulas).
 */
object XlsxParser {

  private const val MAX_PREVIEW_ROWS = 2_000
  private const val MAX_PREVIEW_COLS = 120

  private data class SheetRef(val name: String, val relId: String)

  private data class StylesInfo(
    val customNumFmts: Map<Int, String>,
    val cellXfNumFmtIds: List<Int>,
  )

  suspend fun parse(context: Context, uriString: String): Result<ParsedXlsxWorkbook> =
    withContext(Dispatchers.Default) {
      runCatching {
        val archive =
          SafeZipReader.readArchiveEntries(context, uriString) { path ->
            path.startsWith("xl/") && (path.endsWith(".xml") || path.endsWith(".rels"))
          }
        parseFromEntries(archive)
      }
    }

  fun parse(inputStream: InputStream): Result<ParsedXlsxWorkbook> =
    runCatching {
      val archive =
        SafeZipReader.readArchiveEntries(inputStream) { path ->
          path.startsWith("xl/") && (path.endsWith(".xml") || path.endsWith(".rels"))
        }
      parseFromEntries(archive)
    }

  private fun parseFromEntries(archive: SafeZipReader.LoadedArchiveMap): ParsedXlsxWorkbook {
    val workbookBytes =
      archive.entries["xl/workbook.xml"]
        ?: throw IllegalArgumentException("Missing xl/workbook.xml in XLSX archive")

    val unsupportedReasons = LinkedHashSet<String>()
    if (archive.skippedOversizedOrUnsafe) {
      unsupportedReasons.add("Large archive entries skipped")
    }
    if (archive.entries.keys.any { it.startsWith("xl/charts/") }) {
      unsupportedReasons.add("Charts")
    }
    if (archive.entries.keys.any { it.startsWith("xl/pivotTables/") }) {
      unsupportedReasons.add("Pivot tables")
    }
    if (archive.entries.keys.any { it.startsWith("xl/drawings/") }) {
      unsupportedReasons.add("Embedded drawings")
    }

    val (sheetRefs, isDate1904) = parseWorkbookMeta(workbookBytes)
    val rels = archive.entries["xl/_rels/workbook.xml.rels"]?.let(::parseWorkbookRels).orEmpty()
    val sharedStrings = archive.entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings).orEmpty()
    val styles =
      archive.entries["xl/styles.xml"]?.let(::parseStyles)
        ?: StylesInfo(emptyMap(), emptyList())

    val sheets = ArrayList<XlsxSheet>()
    for ((idx, ref) in sheetRefs.withIndex()) {
      val target = rels[ref.relId] ?: "worksheets/sheet${idx + 1}.xml"
      val resolved = SafeZipReader.resolveRelativePath("xl/workbook.xml", target)
      val sheetBytes = resolved?.let { archive.entries[it] } ?: continue
      sheets.add(
        parseWorksheet(
          name = ref.name,
          bytes = sheetBytes,
          sharedStrings = sharedStrings,
          styles = styles,
          isDate1904 = isDate1904,
          unsupportedReasons = unsupportedReasons,
        )
      )
    }

    return ParsedXlsxWorkbook(
      sheets = sheets,
      hasUnsupportedContent = unsupportedReasons.isNotEmpty(),
      unsupportedReasons = unsupportedReasons.toList(),
    )
  }

  private fun parseWorkbookMeta(bytes: ByteArray): Pair<List<SheetRef>, Boolean> {
    val refs = ArrayList<SheetRef>()
    var date1904 = false
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG) {
        when (parser.name) {
          "workbookPr" -> {
            val d1904 = attrVal(parser, "date1904")
            date1904 = d1904 == "1" || d1904.equals("true", ignoreCase = true)
          }
          "sheet" -> {
            val name = attrVal(parser, "name") ?: "Sheet ${refs.size + 1}"
            val rId = attrVal(parser, "id").orEmpty()
            refs.add(SheetRef(name = name, relId = rId))
          }
        }
      }
      event = parser.next()
    }
    return refs to date1904
  }

  private fun parseWorkbookRels(bytes: ByteArray): Map<String, String> {
    val map = HashMap<String, String>()
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
        val id = parser.getAttributeValue(null, "Id")
        val target = parser.getAttributeValue(null, "Target")
        if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
          map[id] = target
        }
      }
      event = parser.next()
    }
    return map
  }

  private fun parseSharedStrings(bytes: ByteArray): List<String> {
    val strings = ArrayList<String>()
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var cur: StringBuilder? = null
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "si" -> cur = StringBuilder()
            "t" -> if (cur != null) cur.append(readElementText(parser))
          }
        }
        XmlPullParser.END_TAG -> {
          if (parser.name == "si" && cur != null) {
            strings.add(cur.toString())
            cur = null
          }
        }
      }
      event = parser.next()
    }
    return strings
  }

  private fun parseStyles(bytes: ByteArray): StylesInfo {
    val numFmts = HashMap<Int, String>()
    val cellXfNumFmtIds = ArrayList<Int>()
    var inCellXfs = false
    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "numFmt" -> {
              val id = attrVal(parser, "numFmtId")?.toIntOrNull()
              val code = attrVal(parser, "formatCode")
              if (id != null && code != null) numFmts[id] = code
            }
            "cellXfs" -> inCellXfs = true
            "xf" -> if (inCellXfs) {
              cellXfNumFmtIds.add(attrVal(parser, "numFmtId")?.toIntOrNull() ?: 0)
            }
          }
        }
        XmlPullParser.END_TAG -> {
          if (parser.name == "cellXfs") inCellXfs = false
        }
      }
      event = parser.next()
    }
    return StylesInfo(customNumFmts = numFmts, cellXfNumFmtIds = cellXfNumFmtIds)
  }

  private fun parseWorksheet(
    name: String,
    bytes: ByteArray,
    sharedStrings: List<String>,
    styles: StylesInfo,
    isDate1904: Boolean,
    unsupportedReasons: MutableSet<String>,
  ): XlsxSheet {
    val sparseRows = LinkedHashMap<Int, HashMap<Int, XlsxCell>>()
    var maxRow = -1
    var maxCol = -1
    var truncated = false

    val parser = SafeZipReader.newSafeXmlParser(bytes)
    var currentRowIdx = 0
    var autoColIdx = 0
    var cellColIdx = 0
    var cellType = ""
    var cellStyleIdx = -1
    var cellValue: String? = null
    var cellFormula: String? = null
    val inlineText = StringBuilder()
    var inCell = false
    var inInlineStr = false

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (parser.name) {
            "row" -> {
              val rAttr = attrVal(parser, "r")?.toIntOrNull()
              currentRowIdx = if (rAttr != null && rAttr > 0) rAttr - 1 else currentRowIdx
              autoColIdx = 0
            }
            "c" -> {
              inCell = true
              val ref = attrVal(parser, "r")
              val parsedRef = ref?.let(::parseCellReference)
              if (parsedRef != null) {
                currentRowIdx = parsedRef.first
                cellColIdx = parsedRef.second
              } else {
                cellColIdx = autoColIdx
              }
              autoColIdx = cellColIdx + 1
              cellType = attrVal(parser, "t").orEmpty()
              cellStyleIdx = attrVal(parser, "s")?.toIntOrNull() ?: -1
              cellValue = null
              cellFormula = null
              inlineText.clear()
              inInlineStr = false
            }
            "is" -> if (inCell) inInlineStr = true
            "t" -> if (inCell && inInlineStr) inlineText.append(readElementText(parser))
            "v" -> if (inCell) cellValue = readElementText(parser)
            "f" -> if (inCell) cellFormula = readElementText(parser)
            "drawing", "sparklineGroups" -> unsupportedReasons.add("Embedded visual elements")
          }
        }
        XmlPullParser.END_TAG -> {
          when (parser.name) {
            "is" -> inInlineStr = false
            "c" -> {
              if (inCell) {
                if (currentRowIdx < MAX_PREVIEW_ROWS && cellColIdx < MAX_PREVIEW_COLS) {
                  val formatted =
                    formatCellValue(
                      rawValue = cellValue,
                      inlineString = inlineText.toString(),
                      cellType = cellType,
                      styleIdx = cellStyleIdx,
                      formula = cellFormula,
                      sharedStrings = sharedStrings,
                      styles = styles,
                      isDate1904 = isDate1904,
                      unsupportedReasons = unsupportedReasons,
                    )
                  if (formatted.displayValue.isNotEmpty() || formatted.formula != null) {
                    val rowMap = sparseRows.getOrPut(currentRowIdx) { HashMap() }
                    rowMap[cellColIdx] =
                      XlsxCell(
                        rowIndex = currentRowIdx,
                        colIndex = cellColIdx,
                        displayValue = formatted.displayValue,
                        formula = formatted.formula,
                        isNumeric = formatted.isNumeric,
                        isError = formatted.isError,
                      )
                    if (currentRowIdx > maxRow) maxRow = currentRowIdx
                    if (cellColIdx > maxCol) maxCol = cellColIdx
                  }
                } else {
                  truncated = true
                }
                inCell = false
              }
            }
            "row" -> currentRowIdx++
          }
        }
      }
      event = parser.next()
    }

    if (truncated) {
      unsupportedReasons.add("Large sheet truncated to preview bounds")
    }

    val finalRowsCount = (maxRow + 1).coerceIn(0, MAX_PREVIEW_ROWS)
    val finalColsCount = (maxCol + 1).coerceIn(0, MAX_PREVIEW_COLS)
    val denseRows = ArrayList<List<XlsxCell>>(finalRowsCount)
    for (r in 0 until finalRowsCount) {
      val rowMap = sparseRows[r]
      val rowList = ArrayList<XlsxCell>(finalColsCount)
      for (c in 0 until finalColsCount) {
        rowList.add(
          rowMap?.get(c)
            ?: XlsxCell(rowIndex = r, colIndex = c, displayValue = "")
        )
      }
      denseRows.add(rowList)
    }

    return XlsxSheet(
      name = name,
      columnCount = finalColsCount,
      rowCount = finalRowsCount,
      rows = denseRows,
    )
  }

  private data class FormattedCell(
    val displayValue: String,
    val formula: String?,
    val isNumeric: Boolean,
    val isError: Boolean,
  )

  private fun formatCellValue(
    rawValue: String?,
    inlineString: String,
    cellType: String,
    styleIdx: Int,
    formula: String?,
    sharedStrings: List<String>,
    styles: StylesInfo,
    isDate1904: Boolean,
    unsupportedReasons: MutableSet<String>,
  ): FormattedCell {
    val cleanFormula = formula?.takeIf { it.isNotBlank() }
    return when (cellType) {
      "s" -> {
        val idx = rawValue?.trim()?.toIntOrNull()
        val str = if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else rawValue.orEmpty()
        FormattedCell(displayValue = str, formula = cleanFormula, isNumeric = false, isError = false)
      }
      "inlineStr" -> {
        FormattedCell(displayValue = inlineString, formula = cleanFormula, isNumeric = false, isError = false)
      }
      "str" -> {
        FormattedCell(displayValue = rawValue.orEmpty(), formula = cleanFormula, isNumeric = false, isError = false)
      }
      "b" -> {
        val boolText = if (rawValue?.trim() == "1") "TRUE" else "FALSE"
        FormattedCell(displayValue = boolText, formula = cleanFormula, isNumeric = false, isError = false)
      }
      "e" -> {
        FormattedCell(displayValue = rawValue.orEmpty().ifBlank { "#ERR" }, formula = cleanFormula, isNumeric = false, isError = true)
      }
      else -> {
        val raw = rawValue?.trim()
        if (raw.isNullOrEmpty()) {
          if (cleanFormula != null) {
            unsupportedReasons.add("Uncached formula values")
            FormattedCell(displayValue = "=$cleanFormula", formula = cleanFormula, isNumeric = false, isError = false)
          } else {
            FormattedCell(displayValue = "", formula = null, isNumeric = false, isError = false)
          }
        } else {
          val num = raw.toDoubleOrNull()
          if (num != null) {
            val numFmtId = styles.cellXfNumFmtIds.getOrNull(styleIdx) ?: 0
            val fmtCode = styles.customNumFmts[numFmtId]
            val display = formatExcelNumber(num, numFmtId, fmtCode, isDate1904)
            FormattedCell(displayValue = display, formula = cleanFormula, isNumeric = true, isError = false)
          } else {
            FormattedCell(displayValue = raw, formula = cleanFormula, isNumeric = false, isError = false)
          }
        }
      }
    }
  }

  internal fun formatExcelNumber(
    value: Double,
    numFmtId: Int,
    customFormatCode: String?,
    isDate1904: Boolean = false,
  ): String {
    val isBuiltInDate = numFmtId in 14..22 || numFmtId in 45..47
    val isCustomDate =
      customFormatCode != null &&
        !customFormatCode.contains("#") &&
        !customFormatCode.contains("0.0") &&
        Regex("(?i)(yyyy|yy|mm|dd)").containsMatchIn(customFormatCode)

    if ((isBuiltInDate || isCustomDate) && value >= 0.0 && value < 2958466.0) {
      return formatExcelSerialDate(value, isDate1904, includeTime = numFmtId == 22 || customFormatCode?.contains("h", ignoreCase = true) == true)
    }

    val isPercent = numFmtId == 9 || numFmtId == 10 || customFormatCode?.contains('%') == true
    if (isPercent) {
      val pct = value * 100.0
      return if (numFmtId == 9 || (customFormatCode != null && !customFormatCode.contains('.'))) {
        "${pct.roundToLong()}%"
      } else {
        String.format(Locale.US, "%.2f%%", pct)
      }
    }

    val currencySymbol =
      when {
        customFormatCode == null -> null
        customFormatCode.contains("€") -> "€"
        customFormatCode.contains("£") -> "£"
        customFormatCode.contains("₹") -> "₹"
        customFormatCode.contains("¥") -> "¥"
        customFormatCode.contains("$") -> "$"
        else -> null
      }
    if (currencySymbol != null) {
      val df = DecimalFormat("#,##0.00")
      return if (value < 0) "-$currencySymbol${df.format(abs(value))}" else "$currencySymbol${df.format(value)}"
    }

    val hasThousands = numFmtId in setOf(3, 4, 37, 38, 39, 40) || customFormatCode?.contains(',') == true
    val isWhole = abs(value - value.roundToLong()) < 1e-9
    return when {
      numFmtId == 1 || numFmtId == 3 -> {
        if (hasThousands) DecimalFormat("#,##0").format(value.roundToLong()) else value.roundToLong().toString()
      }
      numFmtId == 2 || numFmtId == 4 -> {
        val pattern = if (hasThousands) "#,##0.00" else "0.00"
        DecimalFormat(pattern).format(value)
      }
      isWhole -> {
        if (hasThousands) DecimalFormat("#,##0").format(value.roundToLong()) else value.roundToLong().toString()
      }
      else -> {
        val pattern = if (hasThousands) "#,##0.####" else "0.####"
        DecimalFormat(pattern).format(value)
      }
    }
  }

  internal fun formatExcelSerialDate(
    serial: Double,
    isDate1904: Boolean,
    includeTime: Boolean = false,
  ): String {
    val wholeDays = floor(serial).toLong()
    val date =
      if (isDate1904) {
        LocalDate.of(1904, 1, 1).plusDays(wholeDays)
      } else {
        // Excel 1900 leap year bug: serial 60 is nonexistent 1900-02-29, so day 1 = 1899-12-31, day >= 61 shifts by -1
        val adjusted = if (wholeDays >= 60) wholeDays - 1 else wholeDays
        LocalDate.of(1899, 12, 31).plusDays(adjusted)
      }
    val dateStr = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
    if (!includeTime) return dateStr
    val fracDay = (serial - wholeDays).coerceIn(0.0, 0.999999)
    val totalMinutes = (fracDay * 24.0 * 60.0).roundToLong()
    val hh = (totalMinutes / 60L) % 24L
    val mm = totalMinutes % 60L
    return String.format(Locale.US, "%s %02d:%02d", dateStr, hh, mm)
  }

  /** Converts 0-based column index to Excel column letters (0 -> "A", 25 -> "Z", 26 -> "AA"). */
  fun columnIndexToLetters(colIndex: Int): String {
    var n = colIndex + 1
    val sb = StringBuilder()
    while (n > 0) {
      val rem = (n - 1) % 26
      sb.append(('A'.code + rem).toChar())
      n = (n - 1) / 26
    }
    return sb.reverse().toString()
  }

  /** Parses cell ref like "C12" into 0-based (rowIndex = 11, colIndex = 2). */
  internal fun parseCellReference(ref: String): Pair<Int, Int>? {
    var i = 0
    while (i < ref.length && ref[i].isLetter()) i++
    if (i == 0 || i >= ref.length) return null
    val colPart = ref.substring(0, i).uppercase(Locale.US)
    val rowNum = ref.substring(i).toIntOrNull() ?: return null
    if (rowNum <= 0) return null
    var col = 0
    for (ch in colPart) {
      col = col * 26 + (ch.code - 'A'.code + 1)
    }
    return (rowNum - 1) to (col - 1)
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

  fun search(workbook: ParsedXlsxWorkbook, query: String): List<StructuredSearchHit> {
    if (query.isBlank()) return emptyList()
    val hits = ArrayList<StructuredSearchHit>()
    workbook.sheets.forEachIndexed { sheetIdx, sheet ->
      sheet.rows.forEachIndexed { rowIdx, row ->
        row.forEachIndexed { colIdx, cell ->
          if (cell.displayValue.isNotEmpty()) {
            PdfSearchMatcher.findPlainTextMatches(cell.displayValue, query).forEach { range ->
              hits.add(
                StructuredSearchHit(
                  primaryIndex = sheetIdx,
                  secondaryIndex = rowIdx,
                  tertiaryIndex = colIdx,
                  charRange = range,
                  matchedText =
                    cell.displayValue.substring(
                      range.first,
                      (range.last + 1).coerceAtMost(cell.displayValue.length),
                    ),
                )
              )
            }
          }
        }
      }
    }
    return hits
  }
}

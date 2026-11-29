package com.prism.docs.feature.viewer.formats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens
import com.prism.docs.feature.viewer.R
import com.prism.docs.feature.viewer.ReaderPaperMode
import com.prism.docs.feature.viewer.ViewerSolidSurface
import com.prism.docs.feature.viewer.paperSurfaceColor

private val RowNumColWidth = 46.dp
private val DataCellWidth = 118.dp
private val HeaderRowHeight = 34.dp
private val DataRowHeight = 36.dp

/**
 * Interactive read-only XLSX spreadsheet preview:
 * - Sheet tab selector at top.
 * - Scrollable 2D grid with column letters (A, B, C...) and row numbers (1, 2, 3...).
 * - Frozen row 1 header pinned directly below column letters (toggleable).
 * - Tap any cell to inspect its full value and source formula in the formula bar.
 * - Full in-workbook search highlighting (yellow for all matches, orange outline for active hit)
 *   with automatic sheet switching and row scrolling.
 */
@Composable
internal fun XlsxDocumentViewer(
  workbook: ParsedXlsxWorkbook,
  paperMode: ReaderPaperMode,
  searchHits: List<StructuredSearchHit>,
  currentHitIndex: Int,
  topContentPadding: Dp,
  bottomContentPadding: Dp,
  nestedScrollConnection: NestedScrollConnection,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()
  val paperBg = paperSurfaceColor(paperMode)
  val isDarkPaper = paperMode == ReaderPaperMode.DARK
  val ink =
    when (paperMode) {
      ReaderPaperMode.LIGHT -> Color(0xFF171A21)
      ReaderPaperMode.SEPIA -> Color(0xFF3A2C1E)
      ReaderPaperMode.DARK -> Color(0xFFE6EAF2)
    }
  val gridLine =
    when (paperMode) {
      ReaderPaperMode.LIGHT -> Color(0xFFD5DCE6)
      ReaderPaperMode.SEPIA -> Color(0xFFCBBBA0)
      ReaderPaperMode.DARK -> Color(0xFF2D3546)
    }
  val headerBg =
    when (paperMode) {
      ReaderPaperMode.LIGHT -> Color(0xFFEEF2F8)
      ReaderPaperMode.SEPIA -> Color(0xFFE8DEC8)
      ReaderPaperMode.DARK -> Color(0xFF232938)
    }
  val frozenBg =
    when (paperMode) {
      ReaderPaperMode.LIGHT -> Color(0xFFE4EDFA)
      ReaderPaperMode.SEPIA -> Color(0xFFE1D5BC)
      ReaderPaperMode.DARK -> Color(0xFF1E2A3D)
    }

  var activeSheetIdx by remember(workbook) { mutableIntStateOf(0) }
  var freezeHeaderRow by remember(workbook) { mutableStateOf(true) }
  var bannerDismissed by remember(workbook) { mutableStateOf(false) }
  var selectedCell by remember(workbook, activeSheetIdx) { mutableStateOf<XlsxCell?>(null) }

  val safeSheetIdx = activeSheetIdx.coerceIn(0, (workbook.sheets.size - 1).coerceAtLeast(0))
  val sheet = workbook.sheets.getOrNull(safeSheetIdx)

  val listState = rememberLazyListState()
  val hScroll = rememberScrollState()

  val hitsInSheet = remember(searchHits, safeSheetIdx) {
    searchHits
      .withIndex()
      .filter { it.value.primaryIndex == safeSheetIdx }
      .groupBy(
        keySelector = { it.value.secondaryIndex to it.value.tertiaryIndex },
        valueTransform = { it.index to it.value },
      )
  }

  LaunchedEffect(currentHitIndex, searchHits) {
    val active = searchHits.getOrNull(currentHitIndex) ?: return@LaunchedEffect
    if (active.primaryIndex != safeSheetIdx) {
      activeSheetIdx = active.primaryIndex
    }
    val targetRow = if (freezeHeaderRow) (active.secondaryIndex - 1).coerceAtLeast(0) else active.secondaryIndex.coerceAtLeast(0)
    listState.animateScrollToItem(targetRow)
  }

  Column(
    modifier =
      modifier
        .fillMaxSize()
        .background(paperBg)
        .padding(top = topContentPadding + 4.dp)
        .testTag("viewer_xlsx_canvas"),
  ) {
    // Unsupported banner if charts/pivots/etc. exist
    if (workbook.hasUnsupportedContent && !bannerDismissed) {
      ViewerUnsupportedContentBanner(
        visible = true,
        onDismiss = { bannerDismissed = true },
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
      )
    }

    // Sheet tabs + Freeze header row toggle
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      LazyRow(
        modifier = Modifier.weight(1f).testTag("xlsx_sheet_tabs"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        itemsIndexed(workbook.sheets) { idx, sh ->
          val isSelected = idx == safeSheetIdx
          Box(
            modifier =
              Modifier.defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
                .clip(CircleShape)
                .background(if (isSelected) colorScheme.primaryContainer else colorScheme.surfaceVariant)
                .border(
                  width = if (isSelected) 1.5.dp else 1.dp,
                  color = if (isSelected) colorScheme.primary else colorScheme.outlineVariant,
                  shape = CircleShape,
                )
                .clickable(role = Role.Tab) {
                  haptics.segmentTick()
                  activeSheetIdx = idx
                }
                .semantics { selected = isSelected }
                .testTag("xlsx_sheet_tab_$idx")
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = sh.name,
              style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
              ),
              color = if (isSelected) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
              maxLines = 1,
            )
          }
        }
      }

      Box(
        modifier =
          Modifier.defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
            .clip(CircleShape)
            .background(if (freezeHeaderRow) colorScheme.secondaryContainer else colorScheme.surfaceVariant)
            .border(1.dp, colorScheme.outlineVariant, CircleShape)
            .clickable(role = Role.Switch) {
              haptics.tap()
              freezeHeaderRow = !freezeHeaderRow
            }
            .testTag("xlsx_freeze_toggle")
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.PushPin,
            contentDescription = null,
            tint = if (freezeHeaderRow) colorScheme.primary else colorScheme.onSurfaceVariant,
            modifier = Modifier.size(15.dp),
          )
          Text(
            text = stringResource(R.string.viewer_xlsx_frozen_header),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (freezeHeaderRow) colorScheme.onSecondaryContainer else colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
      }
    }

    // Active cell inspector bar (shows cell ref + value + formula if present)
    selectedCell?.let { cell ->
      val ref = "${XlsxParser.columnIndexToLetters(cell.colIndex)}${cell.rowIndex + 1}"
      ViewerSolidSurface(
        cornerRadius = 12.dp,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("xlsx_cell_inspector"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier =
              Modifier.clip(RoundedCornerShape(6.dp))
                .background(colorScheme.primaryContainer)
                .padding(horizontal = 8.dp, vertical = 3.dp),
          ) {
            Text(
              text = ref,
              style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
              color = colorScheme.onPrimaryContainer,
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = cell.displayValue.ifEmpty { stringResource(R.string.viewer_empty_dash) },
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
              color = colorScheme.onSurface,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            if (!cell.formula.isNullOrBlank()) {
              Text(
                text =
                  stringResource(
                    R.string.viewer_xlsx_formula_prefix,
                    stringResource(R.string.viewer_xlsx_formula_value_format, cell.formula),
                  ),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }

    if (sheet == null || sheet.rows.isEmpty() || sheet.columnCount == 0) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
          text = stringResource(R.string.viewer_xlsx_empty_sheet),
          style = MaterialTheme.typography.bodyMedium,
          color = ink.copy(alpha = 0.65f),
        )
      }
      return@Column
    }

    val colCount = sheet.columnCount
    val hasFrozenFirstRow = freezeHeaderRow && sheet.rows.isNotEmpty()
    val bodyRows = if (hasFrozenFirstRow) sheet.rows.drop(1) else sheet.rows

    // Column Letters Header Row (pinned at top, horizontally synced)
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .background(headerBg)
          .border(0.5.dp, gridLine),
    ) {
      Box(
        modifier =
          Modifier.width(RowNumColWidth)
            .height(HeaderRowHeight)
            .border(0.5.dp, gridLine),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = stringResource(R.string.viewer_xlsx_row_header_symbol),
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
          color = ink.copy(alpha = 0.6f),
        )
      }
      Row(modifier = Modifier.horizontalScroll(hScroll)) {
        for (c in 0 until colCount) {
          Box(
            modifier =
              Modifier.width(DataCellWidth)
                .height(HeaderRowHeight)
                .border(0.5.dp, gridLine),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = XlsxParser.columnIndexToLetters(c),
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
              color = ink.copy(alpha = 0.78f),
              maxLines = 1,
            )
          }
        }
      }
    }

    // Frozen Row 1 (pinned directly beneath column letters when enabled)
    if (hasFrozenFirstRow) {
      val headerRow = sheet.rows.first()
      SpreadsheetDataRow(
        rowNumber = 1,
        cells = headerRow,
        isFrozenHeader = true,
        isEvenRow = false,
        hScroll = hScroll,
        ink = ink,
        gridLine = gridLine,
        rowBg = frozenBg,
        headerNumBg = headerBg,
        isDarkPaper = isDarkPaper,
        selectedCell = selectedCell,
        hitsInSheet = hitsInSheet,
        activeGlobalHitIndex = currentHitIndex,
        onSelectCell = { selectedCell = it },
      )
    }

    // Scrollable Data Grid
    LazyColumn(
      state = listState,
      contentPadding = PaddingValues(bottom = bottomContentPadding + 20.dp),
      modifier = Modifier.fillMaxSize().nestedScroll(nestedScrollConnection),
    ) {
      itemsIndexed(bodyRows, key = { idx, row -> "row_${safeSheetIdx}_${row.firstOrNull()?.rowIndex ?: idx}" }) { idx, row ->
        val actualRowIndex = if (hasFrozenFirstRow) idx + 1 else idx
        val stripeBg =
          if (actualRowIndex % 2 == 1) {
            if (isDarkPaper) Color(0xFF1D222D) else Color(0xFFF8FAFD)
          } else {
            paperBg
          }
        SpreadsheetDataRow(
          rowNumber = actualRowIndex + 1,
          cells = row,
          isFrozenHeader = false,
          isEvenRow = actualRowIndex % 2 == 0,
          hScroll = hScroll,
          ink = ink,
          gridLine = gridLine,
          rowBg = stripeBg,
          headerNumBg = headerBg,
          isDarkPaper = isDarkPaper,
          selectedCell = selectedCell,
          hitsInSheet = hitsInSheet,
          activeGlobalHitIndex = currentHitIndex,
          onSelectCell = { selectedCell = it },
        )
      }
    }
  }
}

@Composable
private fun SpreadsheetDataRow(
  rowNumber: Int,
  cells: List<XlsxCell>,
  isFrozenHeader: Boolean,
  isEvenRow: Boolean,
  hScroll: androidx.compose.foundation.ScrollState,
  ink: Color,
  gridLine: Color,
  rowBg: Color,
  headerNumBg: Color,
  isDarkPaper: Boolean,
  selectedCell: XlsxCell?,
  hitsInSheet: Map<Pair<Int, Int>, List<Pair<Int, StructuredSearchHit>>>,
  activeGlobalHitIndex: Int,
  onSelectCell: (XlsxCell) -> Unit,
) {
  val colorScheme = MaterialTheme.colorScheme
  Row(modifier = Modifier.fillMaxWidth().background(rowBg)) {
    Box(
      modifier =
        Modifier.width(RowNumColWidth)
          .height(DataRowHeight)
          .background(headerNumBg)
          .border(0.5.dp, gridLine),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = stringResource(R.string.viewer_number_format, rowNumber),
        style = MaterialTheme.typography.labelSmall.copy(
          fontFamily = FontFamily.Monospace,
          fontWeight = if (isFrozenHeader) FontWeight.Bold else FontWeight.Medium,
        ),
        color = ink.copy(alpha = 0.72f),
        maxLines = 1,
      )
    }

    Row(modifier = Modifier.horizontalScroll(hScroll)) {
      cells.forEach { cell ->
        val cellHits = hitsInSheet[cell.rowIndex to cell.colIndex].orEmpty()
        val isActiveHit = cellHits.any { it.first == activeGlobalHitIndex }
        val isAnyHit = cellHits.isNotEmpty()
        val isSelected = selectedCell?.rowIndex == cell.rowIndex && selectedCell.colIndex == cell.colIndex

        val cellBg =
          when {
            isActiveHit -> SearchMatchOrangeBg
            isAnyHit -> SearchMatchYellowBg
            isSelected -> colorScheme.primaryContainer.copy(alpha = 0.45f)
            else -> Color.Transparent
          }
        val cellBorderColor =
          when {
            isActiveHit -> Color(0xFFEA580C)
            isSelected -> colorScheme.primary
            else -> gridLine
          }
        val borderWidth = if (isActiveHit || isSelected) 1.5.dp else 0.5.dp

        Box(
          modifier =
            Modifier.width(DataCellWidth)
              .height(DataRowHeight)
              .background(cellBg)
              .border(borderWidth, cellBorderColor)
              .clickable { onSelectCell(cell) }
              .padding(horizontal = 8.dp),
          contentAlignment = if (cell.isNumeric && !isFrozenHeader) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
          val textColor =
            when {
              cell.isError -> colorScheme.error
              isAnyHit && isDarkPaper -> Color(0xFF111827)
              else -> ink
            }
          Text(
            text = cell.displayValue,
            style = MaterialTheme.typography.bodySmall.copy(
              fontSize = 12.5.sp,
              fontFamily = if (cell.isNumeric && !isFrozenHeader) FontFamily.Monospace else FontFamily.Default,
              fontWeight = if (isFrozenHeader) FontWeight.Bold else FontWeight.Normal,
            ),
            color = textColor,
            textAlign = if (cell.isNumeric && !isFrozenHeader) TextAlign.End else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

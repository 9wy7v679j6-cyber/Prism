package com.prism.docs.feature.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.docs.core.data.db.DocumentBookmarkEntity
import com.prism.docs.core.ui.glass.ConnectedGlassCardSlice
import com.prism.docs.core.ui.glass.GlassBottomSheet
import com.prism.docs.core.ui.glass.GlassSegmentedControl
import com.prism.docs.core.ui.glass.GlassSheetDetent
import com.prism.docs.core.ui.glass.glassClickable
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens

@Composable
internal fun ViewerReaderOptionsSheet(
  visible: Boolean,
  detent: GlassSheetDetent,
  onDetentChange: (GlassSheetDetent) -> Unit,
  onDismiss: () -> Unit,
  kind: ViewerDocumentKind,
  currentPage: Int,
  isBookmarked: Boolean,
  scrollMode: PdfScrollMode,
  paperMode: ReaderPaperMode,
  hasExternalOpener: Boolean,
  onPaperModeChange: (ReaderPaperMode) -> Unit,
  onScrollModeChange: (PdfScrollMode) -> Unit,
  onToggleBookmark: () -> Unit,
  onOpenOutline: () -> Unit,
  onOpenAnnotate: () -> Unit,
  onOpenExternal: () -> Unit,
) {
  if (visible) {
    BackHandler(onBack = onDismiss)
  }
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()

  GlassBottomSheet(
    visible = visible,
    detent = detent,
    onDetentChange = onDetentChange,
    onDismiss = onDismiss,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = stringResource(R.string.viewer_options_title),
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        color = colorScheme.onSurface,
      )
      TextButton(
        onClick = {
          haptics.tap()
          onDismiss()
        },
        modifier = Modifier.defaultMinSize(minWidth = 56.dp, minHeight = PrismDimens.TouchTargetMin),
      ) {
        Text(stringResource(R.string.viewer_options_done))
      }
    }

    Spacer(Modifier.height(12.dp))

    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      if (kind == ViewerDocumentKind.PDF || kind != ViewerDocumentKind.IMAGE) {
        Text(
          text = stringResource(R.string.viewer_section_paper_theme),
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
          color = colorScheme.onSurfaceVariant,
        )
        GlassSegmentedControl(
          options =
            listOf(
              stringResource(R.string.viewer_paper_light),
              stringResource(R.string.viewer_paper_sepia),
              stringResource(R.string.viewer_paper_dark),
            ),
          selectedIndex = paperMode.ordinal,
          onSelect = { idx ->
            onPaperModeChange(ReaderPaperMode.entries.getOrElse(idx) { ReaderPaperMode.LIGHT })
          },
          modifier = Modifier.fillMaxWidth().testTag("viewer_paper_mode_segmented"),
        )
      }

      if (kind == ViewerDocumentKind.PDF) {
        Text(
          text = stringResource(R.string.viewer_section_layout),
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
          color = colorScheme.onSurfaceVariant,
        )
        GlassSegmentedControl(
          options =
            listOf(
              stringResource(R.string.viewer_layout_continuous),
              stringResource(R.string.viewer_layout_paged),
            ),
          selectedIndex = scrollMode.ordinal,
          onSelect = { idx ->
            onScrollModeChange(PdfScrollMode.entries.getOrElse(idx) { PdfScrollMode.CONTINUOUS })
          },
          modifier = Modifier.fillMaxWidth().testTag("viewer_scroll_mode_segmented"),
        )

        Column {
          ConnectedGlassCardSlice(
            isFirst = true,
            isLast = false,
            modifier =
              Modifier.fillMaxWidth()
                .glassClickable(role = Role.Button) {
                  onToggleBookmark()
                  onDismiss()
                }
                .testTag("viewer_toggle_bookmark_row"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                contentDescription = null,
                tint = colorScheme.primary,
              )
              Text(
                text =
                  if (isBookmarked) stringResource(R.string.viewer_action_remove_bookmark_page, currentPage + 1)
                  else stringResource(R.string.viewer_action_bookmark_page, currentPage + 1),
                style = MaterialTheme.typography.bodyLarge,
                color = colorScheme.onSurface,
                modifier = Modifier.weight(1f),
              )
            }
          }
          ConnectedGlassCardSlice(
            isFirst = false,
            isLast = false,
            modifier =
              Modifier.fillMaxWidth()
                .glassClickable(role = Role.Button) {
                  onDismiss()
                  onOpenOutline()
                }
                .testTag("viewer_open_outline_row"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                contentDescription = null,
                tint = colorScheme.primary,
              )
              Text(
                text = stringResource(R.string.viewer_action_outline),
                style = MaterialTheme.typography.bodyLarge,
                color = colorScheme.onSurface,
                modifier = Modifier.weight(1f),
              )
            }
          }
          ConnectedGlassCardSlice(
            isFirst = false,
            isLast = !hasExternalOpener,
            modifier =
              Modifier.fillMaxWidth()
                .glassClickable(role = Role.Button) {
                  onDismiss()
                  onOpenAnnotate()
                }
                .testTag("viewer_editor_route_button"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.EditNote,
                contentDescription = null,
                tint = colorScheme.primary,
              )
              Text(
                text = stringResource(R.string.viewer_action_annotate),
                style = MaterialTheme.typography.bodyLarge,
                color = colorScheme.onSurface,
                modifier = Modifier.weight(1f),
              )
            }
          }
          if (hasExternalOpener) {
            ConnectedGlassCardSlice(
              isFirst = false,
              isLast = true,
              modifier =
                Modifier.fillMaxWidth()
                  .glassClickable(role = Role.Button) {
                    onDismiss()
                    onOpenExternal()
                  }
                  .testTag("viewer_open_external_button"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                  contentDescription = null,
                  tint = colorScheme.onSurfaceVariant,
                )
                Text(
                  text = stringResource(R.string.viewer_action_open_external),
                  style = MaterialTheme.typography.bodyLarge,
                  color = colorScheme.onSurface,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }
      } else if (hasExternalOpener) {
        ConnectedGlassCardSlice(
          isFirst = true,
          isLast = true,
          modifier =
            Modifier.fillMaxWidth()
              .glassClickable(role = Role.Button) {
                onDismiss()
                onOpenExternal()
              }
              .testTag("viewer_open_external_button"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
              contentDescription = null,
              tint = colorScheme.primary,
            )
            Text(
              text = stringResource(R.string.viewer_action_open_external),
              style = MaterialTheme.typography.bodyLarge,
              color = colorScheme.onSurface,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
      Spacer(Modifier.height(12.dp))
    }
  }
}

@Composable
internal fun ViewerOutlineBookmarksSheet(
  visible: Boolean,
  detent: GlassSheetDetent,
  onDetentChange: (GlassSheetDetent) -> Unit,
  onDismiss: () -> Unit,
  outlineNodes: List<PdfOutlineNode>,
  bookmarks: List<DocumentBookmarkEntity>,
  currentPage: Int,
  currentPageBookmarked: Boolean,
  onToggleCurrentBookmark: () -> Unit,
  onRemoveBookmark: (Long) -> Unit,
  onJumpToPage: (Int) -> Unit,
  showBookmarksTab: Boolean = true,
) {
  if (visible) {
    BackHandler(onBack = onDismiss)
  }
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()
  var selectedTab by remember(showBookmarksTab) {
    mutableIntStateOf(if (showBookmarksTab && outlineNodes.isEmpty() && bookmarks.isNotEmpty()) 1 else 0)
  }

  GlassBottomSheet(
    visible = visible,
    detent = detent,
    onDetentChange = onDetentChange,
    onDismiss = onDismiss,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = stringResource(R.string.viewer_outline_title),
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        color = colorScheme.onSurface,
        modifier = Modifier.weight(1f),
      )
      if (showBookmarksTab) {
        IconButton(
          onClick = {
            haptics.segmentTick()
            onToggleCurrentBookmark()
          },
          modifier =
            Modifier.size(PrismDimens.TouchTargetMin)
              .defaultMinSize(PrismDimens.TouchTargetMin, PrismDimens.TouchTargetMin)
              .testTag("viewer_sheet_bookmark_button"),
        ) {
          Icon(
            imageVector = if (currentPageBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
            contentDescription =
              if (currentPageBookmarked) stringResource(R.string.viewer_bookmark_remove_cd)
              else stringResource(R.string.viewer_bookmark_add_cd),
            tint = if (currentPageBookmarked) colorScheme.primary else colorScheme.onSurface,
          )
        }
      }
      TextButton(
        onClick = {
          haptics.tap()
          onDismiss()
        },
        modifier = Modifier.defaultMinSize(minWidth = 56.dp, minHeight = PrismDimens.TouchTargetMin),
      ) {
        Text(stringResource(R.string.viewer_options_done))
      }
    }

    Spacer(Modifier.height(10.dp))

    if (showBookmarksTab) {
      GlassSegmentedControl(
        options =
          listOf(
            stringResource(R.string.viewer_outline_tab_toc),
            stringResource(R.string.viewer_outline_tab_bookmarks),
          ),
        selectedIndex = selectedTab,
        onSelect = { selectedTab = it },
        modifier = Modifier.fillMaxWidth().testTag("viewer_outline_tabs"),
      )

      Spacer(Modifier.height(12.dp))
    }

    if (!showBookmarksTab || selectedTab == 0) {
      if (outlineNodes.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = stringResource(R.string.viewer_outline_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
          )
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxWidth().weight(1f, fill = false).testTag("viewer_outline_list"),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          items(outlineNodes) { node ->
            val isCurrent = node.pageIndex == currentPage
            ConnectedGlassCardSlice(
              isFirst = true,
              isLast = true,
              accentTint = if (isCurrent) colorScheme.primary else null,
              modifier =
                Modifier.fillMaxWidth().glassClickable(role = Role.Button) {
                  onJumpToPage(node.pageIndex)
                  onDismiss()
                },
            ) {
              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .padding(start = (16 + node.depth * 14).dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(
                  text = node.title,
                  style =
                    MaterialTheme.typography.bodyMedium.copy(
                      fontWeight = if (node.depth == 0 || isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                  color = if (isCurrent) colorScheme.primary else colorScheme.onSurface,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Text(
                  text = stringResource(R.string.viewer_number_format, node.pageIndex + 1),
                  style = MaterialTheme.typography.labelMedium,
                  color = colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    } else {
      if (bookmarks.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = stringResource(R.string.viewer_bookmarks_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
          )
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxWidth().weight(1f, fill = false).testTag("viewer_bookmarks_list"),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          items(bookmarks, key = { it.id }) { bm ->
            ConnectedGlassCardSlice(
              isFirst = true,
              isLast = true,
              accentTint = if (bm.pageIndex == currentPage) colorScheme.primary else null,
              modifier =
                Modifier.fillMaxWidth().glassClickable(role = Role.Button) {
                  onJumpToPage(bm.pageIndex)
                  onDismiss()
                },
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Bookmark,
                  contentDescription = null,
                  tint = colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = bm.label,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colorScheme.onSurface,
                  )
                  Text(
                    text = stringResource(R.string.viewer_page_single_format, bm.pageIndex + 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                  )
                }
                IconButton(
                  onClick = {
                    haptics.tap()
                    onRemoveBookmark(bm.id)
                  },
                  modifier = Modifier.size(PrismDimens.TouchTargetMin),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.viewer_bookmark_remove_cd),
                    tint = colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

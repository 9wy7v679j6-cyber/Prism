package com.prism.docs.feature.viewer.annotations

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens
import com.prism.docs.feature.viewer.PdfDocumentController
import com.prism.docs.feature.viewer.R
import com.prism.docs.feature.viewer.ReaderPaperMode
import com.prism.docs.feature.viewer.ViewerSolidSurface
import com.prism.docs.feature.viewer.ViewerThumbnailStripRow

/**
 * Unified PDF bottom dock matching the Viewer mockup:
 * - Floating row above dock: left Undo/Redo (+ Shape picker when Shapes is active),
 *   right Colour Row Pill (Yellow, Green, Pink, Blue).
 * - Main rounded dock: top half page thumbnail strip, bottom half 6 annotation tools
 *   (Pen, Highlighter, Text Note, Signature, Shapes, Eraser) with elevated circular active pill.
 */
@Composable
internal fun ViewerPdfAnnotationDock(
  pageCount: Int,
  currentPage: Int,
  bookmarkedPages: Set<Int>,
  annotatedPages: Set<Int>,
  pdfController: PdfDocumentController,
  paperMode: ReaderPaperMode,
  isScrubbing: Boolean,
  activeTool: AnnotationTool?,
  selectedColorArgb: Long,
  selectedShapeKind: AnnotationShapeKind,
  canUndo: Boolean,
  canRedo: Boolean,
  onSelectPage: (Int) -> Unit,
  onSelectTool: (AnnotationTool) -> Unit,
  onSelectColor: (Long) -> Unit,
  onSelectShapeKind: (AnnotationShapeKind) -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (pageCount <= 0) return
  val colorScheme = MaterialTheme.colorScheme
  val motion = LocalGlassMotion.current
  val haptics = rememberPrismHaptics()

  val showColorRow = activeTool != null && activeTool != AnnotationTool.ERASER
  val showUndoRedo = activeTool != null || canUndo || canRedo

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    // Floating pill row above dock: Undo/Redo + Shape picker on left, 4-color swatch pill on right
    if (showUndoRedo || showColorRow) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          AnimatedVisibility(
            visible = showUndoRedo,
            enter =
              if (motion) scaleIn(initialScale = 0.88f) + fadeIn(tween(130))
              else EnterTransition.None,
            exit =
              if (motion) scaleOut(targetScale = 0.88f) + fadeOut(tween(110))
              else ExitTransition.None,
          ) {
            ViewerSolidSurface(
              cornerRadius = 24.dp,
              shape = CircleShape,
              shadowElevation = 8.dp,
              modifier = Modifier.testTag("viewer_annotation_undo_redo_pill"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                IconButton(
                  onClick = {
                    haptics.tap()
                    onUndo()
                  },
                  enabled = canUndo,
                  modifier =
                    Modifier.size(PrismDimens.TouchTargetMin)
                      .testTag("viewer_annotation_undo"),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = stringResource(R.string.viewer_annotation_undo_cd),
                    tint = if (canUndo) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp),
                  )
                }
                IconButton(
                  onClick = {
                    haptics.tap()
                    onRedo()
                  },
                  enabled = canRedo,
                  modifier =
                    Modifier.size(PrismDimens.TouchTargetMin)
                      .testTag("viewer_annotation_redo"),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = stringResource(R.string.viewer_annotation_redo_cd),
                    tint = if (canRedo) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp),
                  )
                }
              }
            }
          }

          AnimatedVisibility(
            visible = activeTool == AnnotationTool.SHAPES,
            enter =
              if (motion) slideInVertically { it / 2 } + fadeIn(tween(130))
              else EnterTransition.None,
            exit =
              if (motion) slideOutVertically { it / 2 } + fadeOut(tween(110))
              else ExitTransition.None,
          ) {
            ViewerSolidSurface(
              cornerRadius = 22.dp,
              shape = CircleShape,
              shadowElevation = 8.dp,
              modifier = Modifier.testTag("viewer_annotation_shape_picker"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                ShapeMiniButton(
                  icon = Icons.Rounded.CropSquare,
                  contentDescription = stringResource(R.string.viewer_annotation_shape_rect),
                  active = selectedShapeKind == AnnotationShapeKind.RECTANGLE,
                  testTag = "viewer_shape_rect",
                  onClick = { onSelectShapeKind(AnnotationShapeKind.RECTANGLE) },
                )
                ShapeMiniButton(
                  icon = Icons.Rounded.Circle,
                  contentDescription = stringResource(R.string.viewer_annotation_shape_oval),
                  active = selectedShapeKind == AnnotationShapeKind.OVAL,
                  testTag = "viewer_shape_oval",
                  onClick = { onSelectShapeKind(AnnotationShapeKind.OVAL) },
                )
                ShapeMiniButton(
                  icon = Icons.Rounded.NorthEast,
                  contentDescription = stringResource(R.string.viewer_annotation_shape_arrow),
                  active = selectedShapeKind == AnnotationShapeKind.ARROW,
                  testTag = "viewer_shape_arrow",
                  onClick = { onSelectShapeKind(AnnotationShapeKind.ARROW) },
                )
                ShapeMiniButton(
                  icon = Icons.Rounded.HorizontalRule,
                  contentDescription = stringResource(R.string.viewer_annotation_shape_line),
                  active = selectedShapeKind == AnnotationShapeKind.LINE,
                  testTag = "viewer_shape_line",
                  onClick = { onSelectShapeKind(AnnotationShapeKind.LINE) },
                )
              }
            }
          }
        }

        // Right-aligned Colour Row Pill (Yellow, Green, Pink, Blue) matching mockup
        AnimatedVisibility(
          visible = showColorRow,
          enter =
            if (motion) scaleIn(initialScale = 0.88f) + fadeIn(tween(140))
            else EnterTransition.None,
          exit =
            if (motion) scaleOut(targetScale = 0.88f) + fadeOut(tween(110))
            else ExitTransition.None,
        ) {
          ViewerSolidSurface(
            cornerRadius = 26.dp,
            shape = CircleShape,
            shadowElevation = 10.dp,
            modifier = Modifier.testTag("viewer_annotation_color_row"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              horizontalArrangement = Arrangement.spacedBy(4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              AnnotationPalette.swatches.forEach { swatch ->
                val isSelected = selectedColorArgb == swatch.argb
                val labelRes =
                  when (swatch.id) {
                    "yellow" -> R.string.viewer_annotation_color_yellow_cd
                    "green" -> R.string.viewer_annotation_color_green_cd
                    "pink" -> R.string.viewer_annotation_color_pink_cd
                    else -> R.string.viewer_annotation_color_blue_cd
                  }
                val cd = stringResource(labelRes)
                val ringScale by
                  animateFloatAsState(
                    targetValue = if (isSelected) 1.08f else 0.94f,
                    animationSpec = if (motion) spring(dampingRatio = 0.65f, stiffness = 480f) else snap(),
                    label = "swatch_scale_${swatch.id}",
                  )
                Box(
                  modifier =
                    Modifier.size(PrismDimens.TouchTargetMin)
                      .clip(CircleShape)
                      .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = true, color = Color(swatch.argb)),
                        role = Role.RadioButton,
                        onClick = {
                          haptics.segmentTick()
                          onSelectColor(swatch.argb)
                        },
                      )
                      .semantics {
                        selected = isSelected
                        contentDescription = cd
                      }
                      .testTag("viewer_color_${swatch.id}"),
                  contentAlignment = Alignment.Center,
                ) {
                  Box(
                    modifier =
                      Modifier.size(30.dp)
                        .graphicsLayer {
                          scaleX = ringScale
                          scaleY = ringScale
                        }
                        .then(
                          if (isSelected) {
                            Modifier.border(2.2.dp, colorScheme.onSurface, CircleShape)
                              .padding(3.dp)
                          } else {
                            Modifier.padding(2.dp)
                          }
                        )
                        .clip(CircleShape)
                        .background(Color(swatch.argb)),
                  )
                }
              }
            }
          }
        }
      }
    }

    // Main unified rounded bottom dock: Thumbnail Strip + 6 Annotation Tools
    ViewerSolidSurface(
      cornerRadius = 28.dp,
      shadowElevation = 12.dp,
      modifier = Modifier.fillMaxWidth().testTag("viewer_annotation_dock"),
    ) {
      Column(modifier = Modifier.fillMaxWidth()) {
        ViewerThumbnailStripRow(
          pageCount = pageCount,
          currentPage = currentPage,
          bookmarkedPages = bookmarkedPages,
          annotatedPages = annotatedPages,
          pdfController = pdfController,
          paperMode = paperMode,
          isScrubbing = isScrubbing,
          onSelectPage = onSelectPage,
          modifier = Modifier.fillMaxWidth().testTag("glass_page_thumbnail_strip"),
        )

        HorizontalDivider(
          color = colorScheme.outlineVariant.copy(alpha = 0.55f),
          modifier = Modifier.padding(horizontal = 16.dp),
        )

        Row(
          modifier =
            Modifier.fillMaxWidth()
              .padding(horizontal = 10.dp, vertical = 8.dp)
              .testTag("viewer_annotation_toolbar"),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          AnnotationToolButton(
            icon = Icons.Rounded.Edit,
            contentDescription = stringResource(R.string.viewer_annotation_pen_cd),
            active = activeTool == AnnotationTool.PEN,
            testTag = "viewer_tool_pen",
            onClick = { onSelectTool(AnnotationTool.PEN) },
          )
          AnnotationToolButton(
            icon = Icons.Rounded.BorderColor,
            contentDescription = stringResource(R.string.viewer_annotation_highlighter_cd),
            active = activeTool == AnnotationTool.HIGHLIGHTER,
            testTag = "viewer_tool_highlighter",
            onClick = { onSelectTool(AnnotationTool.HIGHLIGHTER) },
          )
          AnnotationToolButton(
            icon = Icons.Rounded.Title,
            contentDescription = stringResource(R.string.viewer_annotation_text_note_cd),
            active = activeTool == AnnotationTool.TEXT_NOTE,
            testTag = "viewer_tool_text_note",
            onClick = { onSelectTool(AnnotationTool.TEXT_NOTE) },
          )
          AnnotationToolButton(
            icon = Icons.Rounded.Draw,
            contentDescription = stringResource(R.string.viewer_annotation_signature_cd),
            active = activeTool == AnnotationTool.SIGNATURE,
            testTag = "viewer_tool_signature",
            onClick = { onSelectTool(AnnotationTool.SIGNATURE) },
          )
          AnnotationToolButton(
            icon = Icons.Rounded.Category,
            contentDescription = stringResource(R.string.viewer_annotation_shapes_cd),
            active = activeTool == AnnotationTool.SHAPES,
            testTag = "viewer_tool_shapes",
            onClick = { onSelectTool(AnnotationTool.SHAPES) },
          )
          AnnotationToolButton(
            icon = Icons.Rounded.AutoFixOff,
            contentDescription = stringResource(R.string.viewer_annotation_eraser_cd),
            active = activeTool == AnnotationTool.ERASER,
            testTag = "viewer_tool_eraser",
            onClick = { onSelectTool(AnnotationTool.ERASER) },
          )
        }
      }
    }
  }
}

@Composable
private fun AnnotationToolButton(
  icon: ImageVector,
  contentDescription: String,
  active: Boolean,
  testTag: String,
  onClick: () -> Unit,
) {
  val colorScheme = MaterialTheme.colorScheme
  val motion = LocalGlassMotion.current
  val haptics = rememberPrismHaptics()

  val bgColor by
    animateColorAsState(
      targetValue = if (active) colorScheme.primaryContainer else Color.Transparent,
      animationSpec = if (motion) tween(140) else snap(),
      label = "tool_bg_$testTag",
    )
  val tint by
    animateColorAsState(
      targetValue = if (active) colorScheme.primary else colorScheme.onSurface,
      animationSpec = if (motion) tween(140) else snap(),
      label = "tool_tint_$testTag",
    )
  val scale by
    animateFloatAsState(
      targetValue = if (active) 1.06f else 1f,
      animationSpec = if (motion) spring(dampingRatio = 0.68f, stiffness = 460f) else snap(),
      label = "tool_scale_$testTag",
    )

  Box(
    modifier =
      Modifier.size(50.dp)
        .defaultMinSize(PrismDimens.TouchTargetMin, PrismDimens.TouchTargetMin)
        .graphicsLayer {
          scaleX = scale
          scaleY = scale
        }
        .then(if (active) Modifier.shadow(4.dp, CircleShape) else Modifier)
        .clip(CircleShape)
        .background(bgColor)
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = ripple(bounded = true, color = colorScheme.primary),
          role = Role.Button,
          onClick = {
            haptics.segmentTick()
            onClick()
          },
        )
        .semantics {
          selected = active
          this.contentDescription = contentDescription
        }
        .testTag(testTag),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = tint,
      modifier = Modifier.size(22.dp),
    )
  }
}

@Composable
private fun ShapeMiniButton(
  icon: ImageVector,
  contentDescription: String,
  active: Boolean,
  testTag: String,
  onClick: () -> Unit,
) {
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()
  Box(
    modifier =
      Modifier.size(40.dp)
        .clip(CircleShape)
        .background(if (active) colorScheme.primaryContainer else Color.Transparent)
        .clickable(
          role = Role.Button,
          onClick = {
            haptics.segmentTick()
            onClick()
          },
        )
        .semantics {
          selected = active
          this.contentDescription = contentDescription
        }
        .testTag(testTag),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = if (active) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
      modifier = Modifier.size(18.dp),
    )
  }
}

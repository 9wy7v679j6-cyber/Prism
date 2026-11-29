package com.prism.docs.feature.viewer.annotations

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.GlassBottomSheet
import com.prism.docs.core.ui.glass.GlassSheetDetent
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens
import com.prism.docs.feature.viewer.PdfDocumentController
import com.prism.docs.feature.viewer.R
import com.prism.docs.feature.viewer.ReaderPaperMode
import com.prism.docs.feature.viewer.ViewerSolidSurface
import com.prism.docs.feature.viewer.ViewerThumbnailStripRow
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Immutable
internal sealed interface LiveAnnotationDraft {
  data class StrokeDraft(
    val tool: AnnotationTool,
    val colorArgb: Long,
    val points: List<NormPoint>,
  ) : LiveAnnotationDraft

  data class ShapeDraft(
    val shapeKind: AnnotationShapeKind,
    val colorArgb: Long,
    val start: NormPoint,
    val end: NormPoint,
  ) : LiveAnnotationDraft
}

/**
 * Draw-phase vector renderer for persisted page annotations (strokes, snapped highlights,
 * shapes, signatures, and sticky text-note badges).
 */
internal fun DrawScope.drawPageAnnotations(
  annotations: List<PageAnnotation>,
  draft: LiveAnnotationDraft?,
) {
  annotations.forEach { ann ->
    drawSingleAnnotation(ann)
  }
  when (draft) {
    is LiveAnnotationDraft.StrokeDraft -> {
      val isHighlighter = draft.tool == AnnotationTool.HIGHLIGHTER
      val strokePx = (if (isHighlighter) 0.022f else 0.0055f) * size.width
      val alpha = if (isHighlighter) 0.36f else 0.94f
      drawSmoothPolyline(
        points = draft.points,
        color = Color(draft.colorArgb).copy(alpha = alpha),
        strokeWidthPx = strokePx,
        isHighlighter = isHighlighter,
      )
    }
    is LiveAnnotationDraft.ShapeDraft -> {
      drawShapeVector(
        kind = draft.shapeKind,
        startX = draft.start.x,
        startY = draft.start.y,
        endX = draft.end.x,
        endY = draft.end.y,
        color = Color(draft.colorArgb).copy(alpha = 0.92f),
        strokeWidthPx = (0.0055f * size.width).coerceAtLeast(2.5f),
      )
    }
    null -> Unit
  }
}

private fun DrawScope.drawSingleAnnotation(ann: PageAnnotation) {
  val baseColor = Color(ann.colorArgb).copy(alpha = ann.opacity.coerceIn(0.15f, 1f))
  val strokePx = (ann.strokeWidthNorm * size.width).coerceAtLeast(2f)
  when (val payload = ann.payload) {
    is AnnotationPayload.FreehandStroke -> {
      drawSmoothPolyline(
        points = payload.points,
        color = baseColor,
        strokeWidthPx = strokePx,
        isHighlighter = ann.tool == AnnotationTool.HIGHLIGHTER,
      )
    }
    is AnnotationPayload.SnappedHighlight -> {
      val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
      payload.rects.forEach { r ->
        val left = r.left * size.width
        val top = r.top * size.height
        val rw = ((r.right - r.left) * size.width).coerceAtLeast(4f)
        val rh = ((r.bottom - r.top) * size.height).coerceAtLeast(6f)
        drawRoundRect(
          color = baseColor,
          topLeft = Offset(left, top),
          size = Size(rw, rh),
          cornerRadius = radius,
        )
      }
    }
    is AnnotationPayload.Shape -> {
      drawShapeVector(
        kind = payload.shapeKind,
        startX = payload.startX,
        startY = payload.startY,
        endX = payload.endX,
        endY = payload.endY,
        color = baseColor,
        strokeWidthPx = strokePx,
      )
    }
    is AnnotationPayload.SignatureStamp -> {
      val sigStrokePx = (0.0045f * size.width).coerceAtLeast(2f)
      payload.strokes.forEach { stroke ->
        val mapped =
          stroke.map { pt ->
            NormPoint(
              x = payload.left + pt.x * payload.width,
              y = payload.top + pt.y * payload.height,
            )
          }
        drawSmoothPolyline(
          points = mapped,
          color = baseColor,
          strokeWidthPx = sigStrokePx,
          isHighlighter = false,
        )
      }
    }
    is AnnotationPayload.TextNote -> {
      val cx = payload.x * size.width
      val cy = payload.y * size.height
      val badgeR = 12.dp.toPx()
      drawCircle(
        color = Color(0x33000000),
        radius = badgeR + 1.5.dp.toPx(),
        center = Offset(cx, cy + 1.dp.toPx()),
      )
      drawCircle(
        color = Color(ann.colorArgb),
        radius = badgeR,
        center = Offset(cx, cy),
      )
      drawCircle(
        color = Color(0xFF1F2937),
        radius = badgeR,
        center = Offset(cx, cy),
        style = Stroke(width = 1.5.dp.toPx()),
      )
      // Miniature note lines inside badge
      val lineHalf = badgeR * 0.45f
      val inkColor = Color(0xFF1F2937)
      drawLine(
        color = inkColor,
        start = Offset(cx - lineHalf, cy - 3.dp.toPx()),
        end = Offset(cx + lineHalf, cy - 3.dp.toPx()),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round,
      )
      drawLine(
        color = inkColor,
        start = Offset(cx - lineHalf, cy + 0.5.dp.toPx()),
        end = Offset(cx + lineHalf * 0.8f, cy + 0.5.dp.toPx()),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round,
      )
      drawLine(
        color = inkColor,
        start = Offset(cx - lineHalf, cy + 4.dp.toPx()),
        end = Offset(cx + lineHalf * 0.5f, cy + 4.dp.toPx()),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round,
      )
    }
  }
}

private fun DrawScope.drawSmoothPolyline(
  points: List<NormPoint>,
  color: Color,
  strokeWidthPx: Float,
  isHighlighter: Boolean,
) {
  if (points.isEmpty()) return
  if (points.size == 1) {
    drawCircle(
      color = color,
      radius = strokeWidthPx * 0.5f,
      center = Offset(points[0].x * size.width, points[0].y * size.height),
    )
    return
  }
  val path = Path()
  val firstX = points[0].x * size.width
  val firstY = points[0].y * size.height
  path.moveTo(firstX, firstY)
  for (i in 1 until points.size) {
    val prevX = points[i - 1].x * size.width
    val prevY = points[i - 1].y * size.height
    val curX = points[i].x * size.width
    val curY = points[i].y * size.height
    val midX = (prevX + curX) * 0.5f
    val midY = (prevY + curY) * 0.5f
    path.quadraticTo(prevX, prevY, midX, midY)
  }
  val last = points.last()
  path.lineTo(last.x * size.width, last.y * size.height)

  drawPath(
    path = path,
    color = color,
    style =
      Stroke(
        width = strokeWidthPx,
        cap = if (isHighlighter) StrokeCap.Square else StrokeCap.Round,
        join = StrokeJoin.Round,
      ),
  )
}

private fun DrawScope.drawShapeVector(
  kind: AnnotationShapeKind,
  startX: Float,
  startY: Float,
  endX: Float,
  endY: Float,
  color: Color,
  strokeWidthPx: Float,
) {
  val sx = startX * size.width
  val sy = startY * size.height
  val ex = endX * size.width
  val ey = endY * size.height
  val stroke = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)

  when (kind) {
    AnnotationShapeKind.RECTANGLE -> {
      val left = min(sx, ex)
      val top = min(sy, ey)
      val rw = (max(sx, ex) - left).coerceAtLeast(4f)
      val rh = (max(sy, ey) - top).coerceAtLeast(4f)
      drawRoundRect(
        color = color.copy(alpha = 0.12f),
        topLeft = Offset(left, top),
        size = Size(rw, rh),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
      )
      drawRoundRect(
        color = color,
        topLeft = Offset(left, top),
        size = Size(rw, rh),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
        style = stroke,
      )
    }
    AnnotationShapeKind.OVAL -> {
      val left = min(sx, ex)
      val top = min(sy, ey)
      val rw = (max(sx, ex) - left).coerceAtLeast(4f)
      val rh = (max(sy, ey) - top).coerceAtLeast(4f)
      drawOval(
        color = color.copy(alpha = 0.12f),
        topLeft = Offset(left, top),
        size = Size(rw, rh),
      )
      drawOval(
        color = color,
        topLeft = Offset(left, top),
        size = Size(rw, rh),
        style = stroke,
      )
    }
    AnnotationShapeKind.LINE -> {
      drawLine(
        color = color,
        start = Offset(sx, sy),
        end = Offset(ex, ey),
        strokeWidth = strokeWidthPx,
        cap = StrokeCap.Round,
      )
    }
    AnnotationShapeKind.ARROW -> {
      drawLine(
        color = color,
        start = Offset(sx, sy),
        end = Offset(ex, ey),
        strokeWidth = strokeWidthPx,
        cap = StrokeCap.Round,
      )
      val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
      val headLen = (strokeWidthPx * 4.5f).coerceIn(14f, 36f)
      val spread = PI / 6.0
      val p1 = Offset(
        x = ex - (headLen * cos(angle - spread)).toFloat(),
        y = ey - (headLen * sin(angle - spread)).toFloat(),
      )
      val p2 = Offset(
        x = ex - (headLen * cos(angle + spread)).toFloat(),
        y = ey - (headLen * sin(angle + spread)).toFloat(),
      )
      drawLine(color = color, start = Offset(ex, ey), end = p1, strokeWidth = strokeWidthPx, cap = StrokeCap.Round)
      drawLine(color = color, start = Offset(ex, ey), end = p2, strokeWidth = strokeWidthPx, cap = StrokeCap.Round)
    }
  }
}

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

/**
 * Dialog for adding, viewing, editing, or deleting a sidecar Text Note annotation.
 */
@Composable
internal fun TextNoteEditorDialog(
  initialText: String,
  isEditingExisting: Boolean,
  onSave: (String) -> Unit,
  onDelete: (() -> Unit)?,
  onDismiss: () -> Unit,
) {
  var noteText by remember(initialText) { mutableStateOf(initialText) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = stringResource(R.string.viewer_annotation_note_dialog_title),
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
      )
    },
    text = {
      OutlinedTextField(
        value = noteText,
        onValueChange = { noteText = it },
        placeholder = { Text(stringResource(R.string.viewer_annotation_note_placeholder)) },
        minLines = 3,
        maxLines = 6,
        modifier = Modifier.fillMaxWidth().testTag("viewer_text_note_input"),
      )
    },
    dismissButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isEditingExisting && onDelete != null) {
          TextButton(
            onClick = onDelete,
            modifier = Modifier.testTag("viewer_text_note_delete"),
          ) {
            Text(
              text = stringResource(R.string.viewer_annotation_note_delete),
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
        TextButton(onClick = onDismiss) {
          Text(stringResource(R.string.viewer_annotation_note_cancel))
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val trimmed = noteText.trim()
          if (trimmed.isNotEmpty()) onSave(trimmed) else onDismiss()
        },
        modifier = Modifier.testTag("viewer_text_note_save"),
      ) {
        Text(stringResource(R.string.viewer_annotation_note_save))
      }
    },
  )
}

/**
 * Modal drawing sheet for capturing a vector signature that can then be stamped onto any PDF page.
 */
@Composable
internal fun SignaturePadSheet(
  visible: Boolean,
  detent: GlassSheetDetent,
  onDetentChange: (GlassSheetDetent) -> Unit,
  onSaveSignature: (List<List<NormPoint>>) -> Unit,
  onDismiss: () -> Unit,
) {
  if (visible) {
    BackHandler(onBack = onDismiss)
  }
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()
  val strokes = remember(visible) { mutableStateListOf<List<NormPoint>>() }
  var activeStroke by remember(visible) { mutableStateOf<List<NormPoint>>(emptyList()) }

  GlassBottomSheet(
    visible = visible,
    detent = detent,
    onDetentChange = onDetentChange,
    onDismiss = onDismiss,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().testTag("viewer_signature_pad_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = stringResource(R.string.viewer_annotation_signature_title),
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        color = colorScheme.onSurface,
      )
      Text(
        text = stringResource(R.string.viewer_annotation_signature_hint),
        style = MaterialTheme.typography.bodySmall,
        color = colorScheme.onSurfaceVariant,
      )

      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White)
            .border(BorderStroke(1.5.dp, colorScheme.outlineVariant), RoundedCornerShape(18.dp))
            .pointerInput(visible) {
              detectDragGestures(
                onDragStart = { start ->
                  val nx = (start.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  val ny = (start.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  activeStroke = listOf(NormPoint(nx, ny))
                },
                onDrag = { change, _ ->
                  change.consume()
                  val nx = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  val ny = (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  activeStroke = activeStroke + NormPoint(nx, ny)
                },
                onDragEnd = {
                  if (activeStroke.isNotEmpty()) {
                    strokes.add(activeStroke)
                    activeStroke = emptyList()
                  }
                },
                onDragCancel = {
                  activeStroke = emptyList()
                },
              )
            }
            .testTag("viewer_signature_canvas"),
      ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          // Baseline guide
          val baselineY = size.height * 0.78f
          drawLine(
            color = Color(0xFFD1D5DB),
            start = Offset(24.dp.toPx(), baselineY),
            end = Offset(size.width - 24.dp.toPx(), baselineY),
            strokeWidth = 1.dp.toPx(),
          )
          val inkColor = Color(0xFF111827)
          val widthPx = 3.dp.toPx()
          strokes.forEach { s ->
            drawSmoothPolyline(s, inkColor, widthPx, isHighlighter = false)
          }
          if (activeStroke.isNotEmpty()) {
            drawSmoothPolyline(activeStroke, inkColor, widthPx, isHighlighter = false)
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = {
            haptics.tap()
            strokes.clear()
            activeStroke = emptyList()
          },
          modifier =
            Modifier.weight(1f)
              .defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
              .testTag("viewer_signature_clear"),
        ) {
          Text(stringResource(R.string.viewer_annotation_signature_clear))
        }
        Button(
          onClick = {
            haptics.confirm()
            onSaveSignature(strokes.toList())
            onDismiss()
          },
          enabled = strokes.isNotEmpty(),
          modifier =
            Modifier.weight(1f)
              .defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
              .testTag("viewer_signature_save"),
        ) {
          Text(stringResource(R.string.viewer_annotation_signature_save))
        }
      }
      Spacer(Modifier.height(6.dp))
    }
  }
}

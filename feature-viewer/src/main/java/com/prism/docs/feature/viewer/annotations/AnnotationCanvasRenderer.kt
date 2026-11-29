package com.prism.docs.feature.viewer.annotations

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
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

internal fun DrawScope.drawSmoothPolyline(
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

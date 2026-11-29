package com.prism.docs.feature.viewer.annotations

import androidx.compose.runtime.Immutable
import com.prism.docs.core.data.db.DocumentAnnotationEntity
import com.prism.docs.feature.viewer.NormalizedRect
import com.prism.docs.feature.viewer.PdfPageTextData
import com.prism.docs.feature.viewer.PdfSearchMatcher
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class AnnotationTool {
  PEN,
  HIGHLIGHTER,
  TEXT_NOTE,
  SIGNATURE,
  SHAPES,
  ERASER,
}

enum class AnnotationShapeKind {
  RECTANGLE,
  OVAL,
  ARROW,
  LINE,
}

@Immutable
data class AnnotationColorSwatch(
  val id: String,
  val argb: Long,
)

object AnnotationPalette {
  val Yellow = AnnotationColorSwatch(id = "yellow", argb = 0xFFFACC15L)
  val Green = AnnotationColorSwatch(id = "green", argb = 0xFF4ADE80L)
  val Pink = AnnotationColorSwatch(id = "pink", argb = 0xFFF472B6L)
  val Blue = AnnotationColorSwatch(id = "blue", argb = 0xFF60A5FAL)

  val swatches: List<AnnotationColorSwatch> = listOf(Yellow, Green, Pink, Blue)
}

@Immutable
@Serializable
data class NormPoint(
  val x: Float,
  val y: Float,
)

@Immutable
@Serializable
data class NormRect(
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
) {
  fun toNormalizedRect(): NormalizedRect = NormalizedRect(left, top, right, bottom)

  companion object {
    fun from(rect: NormalizedRect): NormRect =
      NormRect(rect.left, rect.top, rect.right, rect.bottom)
  }
}

@Immutable
@Serializable
sealed class AnnotationPayload {
  @Immutable
  @Serializable
  @SerialName("freehand")
  data class FreehandStroke(
    val points: List<NormPoint>,
  ) : AnnotationPayload()

  @Immutable
  @Serializable
  @SerialName("snapped_highlight")
  data class SnappedHighlight(
    val rects: List<NormRect>,
  ) : AnnotationPayload()

  @Immutable
  @Serializable
  @SerialName("text_note")
  data class TextNote(
    val x: Float,
    val y: Float,
    val text: String,
  ) : AnnotationPayload()

  @Immutable
  @Serializable
  @SerialName("shape")
  data class Shape(
    val shapeKind: AnnotationShapeKind,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
  ) : AnnotationPayload()

  @Immutable
  @Serializable
  @SerialName("signature")
  data class SignatureStamp(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val strokes: List<List<NormPoint>>,
  ) : AnnotationPayload()
}

@Immutable
data class PageAnnotation(
  val id: String,
  val pageIndex: Int,
  val tool: AnnotationTool,
  val colorArgb: Long,
  val strokeWidthNorm: Float,
  val opacity: Float,
  val payload: AnnotationPayload,
  val createdAtEpochMs: Long = System.currentTimeMillis(),
) {
  fun toEntity(uriString: String): DocumentAnnotationEntity =
    DocumentAnnotationEntity(
      id = id,
      uriString = uriString,
      pageIndex = pageIndex,
      toolType = tool.name,
      colorArgb = colorArgb,
      strokeWidthNorm = strokeWidthNorm,
      opacity = opacity,
      payloadJson = AnnotationCodec.encode(payload),
      createdAtEpochMs = createdAtEpochMs,
      updatedAtEpochMs = System.currentTimeMillis(),
    )

  companion object {
    fun fromEntity(entity: DocumentAnnotationEntity): PageAnnotation? {
      val tool = runCatching { AnnotationTool.valueOf(entity.toolType) }.getOrNull() ?: return null
      val payload = AnnotationCodec.decode(entity.payloadJson) ?: return null
      return PageAnnotation(
        id = entity.id,
        pageIndex = entity.pageIndex,
        tool = tool,
        colorArgb = entity.colorArgb,
        strokeWidthNorm = entity.strokeWidthNorm,
        opacity = entity.opacity,
        payload = payload,
        createdAtEpochMs = entity.createdAtEpochMs,
      )
    }
  }
}

object AnnotationCodec {
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  fun encode(payload: AnnotationPayload): String = json.encodeToString(payload)

  fun decode(raw: String): AnnotationPayload? =
    runCatching { json.decodeFromString<AnnotationPayload>(raw) }.getOrNull()
}

/**
 * Snaps a highlighter stroke (or selected text rects) cleanly onto PDF text lines using
 * extracted character bounding boxes, falling back to freehand when no text layer is hit.
 */
object TextLineHighlightSnapper {

  fun snapFromSelection(rects: List<NormalizedRect>): List<NormRect> {
    if (rects.isEmpty()) return emptyList()
    return rects.map { r ->
      val padY = ((r.bottom - r.top) * 0.08f).coerceAtMost(0.004f)
      NormRect(
        left = (r.left - 0.003f).coerceIn(0f, 1f),
        top = (r.top - padY).coerceIn(0f, 1f),
        right = (r.right + 0.003f).coerceIn(0f, 1f),
        bottom = (r.bottom + padY).coerceIn(0f, 1f),
      )
    }
  }

  fun snapStrokeToTextLines(
    pageData: PdfPageTextData?,
    strokePoints: List<NormPoint>,
    verticalTolerance: Float = 0.014f,
  ): List<NormRect> {
    if (pageData == null || !pageData.hasTextLayer || pageData.charBoxes.isEmpty() || strokePoints.isEmpty()) {
      return emptyList()
    }
    val boxes = pageData.charBoxes
    val hitIndices = ArrayList<Int>(32)

    // Precompute stroke bounding box to fast-skip non-overlapping boxes
    var strokeMinX = 1f
    var strokeMaxX = 0f
    var strokeMinY = 1f
    var strokeMaxY = 0f
    for (pt in strokePoints) {
      if (pt.x < strokeMinX) strokeMinX = pt.x
      if (pt.x > strokeMaxX) strokeMaxX = pt.x
      if (pt.y < strokeMinY) strokeMinY = pt.y
      if (pt.y > strokeMaxY) strokeMaxY = pt.y
    }
    strokeMinX = (strokeMinX - 0.01f).coerceAtLeast(0f)
    strokeMaxX = (strokeMaxX + 0.01f).coerceAtMost(1f)
    strokeMinY = (strokeMinY - verticalTolerance).coerceAtLeast(0f)
    strokeMaxY = (strokeMaxY + verticalTolerance).coerceAtMost(1f)

    for (i in boxes.indices) {
      val b = boxes[i]
      if (b.right <= b.left || b.bottom <= b.top) continue
      if (b.right < strokeMinX || b.left > strokeMaxX || b.bottom < strokeMinY || b.top > strokeMaxY) {
        continue
      }
      val midX = (b.left + b.right) * 0.5f
      val midY = (b.top + b.bottom) * 0.5f
      val hit =
        strokePoints.any { pt ->
          pt.x in (b.left - 0.008f)..(b.right + 0.008f) &&
            pt.y in (b.top - verticalTolerance)..(b.bottom + verticalTolerance)
        } ||
          (strokePoints.size >= 2 &&
            isPointNearPolyline(midX, midY, strokePoints, threshold = max(verticalTolerance, (b.bottom - b.top) * 0.65f)))
      if (hit) {
        hitIndices.add(i)
      }
    }

    if (hitIndices.isEmpty()) return emptyList()

    // Merge contiguous index runs into crisp line rectangles via PdfSearchMatcher
    val mergedRects = ArrayList<NormRect>()
    var runStart = hitIndices.first()
    var runPrev = runStart
    for (k in 1 until hitIndices.size) {
      val idx = hitIndices[k]
      if (idx <= runPrev + 2) {
        runPrev = idx
      } else {
        PdfSearchMatcher.mergeCharacterRects(boxes, runStart, runPrev + 1)
          .forEach { mergedRects.add(NormRect.from(it)) }
        runStart = idx
        runPrev = idx
      }
    }
    PdfSearchMatcher.mergeCharacterRects(boxes, runStart, runPrev + 1)
      .forEach { mergedRects.add(NormRect.from(it)) }

    return snapFromSelection(mergedRects.map { it.toNormalizedRect() })
  }

  private fun isPointNearPolyline(
    px: Float,
    py: Float,
    pts: List<NormPoint>,
    threshold: Float,
  ): Boolean {
    val threshSq = threshold * threshold
    for (i in 0 until pts.lastIndex) {
      val dSq = AnnotationHitTester.distanceSquaredToSegment(px, py, pts[i].x, pts[i].y, pts[i + 1].x, pts[i + 1].y)
      if (dSq <= threshSq) return true
    }
    return false
  }
}

/**
 * Hit-testing utility for the Eraser tool and tapping existing Text Notes.
 */
object AnnotationHitTester {

  fun findHitTextNote(
    annotations: List<PageAnnotation>,
    xNorm: Float,
    yNorm: Float,
    radiusNorm: Float = 0.045f,
  ): PageAnnotation? {
    for (i in annotations.lastIndex downTo 0) {
      val ann = annotations[i]
      val note = ann.payload as? AnnotationPayload.TextNote ?: continue
      if (hypot((xNorm - note.x).toDouble(), (yNorm - note.y).toDouble()) <= radiusNorm) {
        return ann
      }
    }
    return null
  }

  fun findHitAnnotation(
    annotations: List<PageAnnotation>,
    xNorm: Float,
    yNorm: Float,
    hitRadiusNorm: Float = 0.035f,
  ): PageAnnotation? {
    val radiusSq = hitRadiusNorm * hitRadiusNorm
    for (i in annotations.lastIndex downTo 0) {
      val ann = annotations[i]
      val hit =
        when (val payload = ann.payload) {
          is AnnotationPayload.FreehandStroke -> {
            val pts = payload.points
            if (pts.isEmpty()) false
            else if (pts.size == 1) {
              val dx = xNorm - pts[0].x
              val dy = yNorm - pts[0].y
              dx * dx + dy * dy <= radiusSq
            } else {
              var found = false
              for (k in 0 until pts.lastIndex) {
                if (distanceSquaredToSegment(xNorm, yNorm, pts[k].x, pts[k].y, pts[k + 1].x, pts[k + 1].y) <= radiusSq) {
                  found = true
                  break
                }
              }
              found
            }
          }
          is AnnotationPayload.SnappedHighlight -> {
            payload.rects.any { r ->
              xNorm in (r.left - 0.012f)..(r.right + 0.012f) &&
                yNorm in (r.top - 0.012f)..(r.bottom + 0.012f)
            }
          }
          is AnnotationPayload.TextNote -> {
            hypot((xNorm - payload.x).toDouble(), (yNorm - payload.y).toDouble()) <= hitRadiusNorm * 1.4f
          }
          is AnnotationPayload.Shape -> {
            when (payload.shapeKind) {
              AnnotationShapeKind.LINE,
              AnnotationShapeKind.ARROW -> {
                distanceSquaredToSegment(
                  xNorm, yNorm, payload.startX, payload.startY, payload.endX, payload.endY,
                ) <= radiusSq
              }
              AnnotationShapeKind.RECTANGLE,
              AnnotationShapeKind.OVAL -> {
                val left = min(payload.startX, payload.endX)
                val right = max(payload.startX, payload.endX)
                val top = min(payload.startY, payload.endY)
                val bottom = max(payload.startY, payload.endY)
                val nearHorizontal =
                  xNorm in (left - hitRadiusNorm)..(right + hitRadiusNorm) &&
                    (abs(yNorm - top) <= hitRadiusNorm || abs(yNorm - bottom) <= hitRadiusNorm)
                val nearVertical =
                  yNorm in (top - hitRadiusNorm)..(bottom + hitRadiusNorm) &&
                    (abs(xNorm - left) <= hitRadiusNorm || abs(xNorm - right) <= hitRadiusNorm)
                nearHorizontal || nearVertical || (xNorm in left..right && yNorm in top..bottom)
              }
            }
          }
          is AnnotationPayload.SignatureStamp -> {
            xNorm in (payload.left - 0.015f)..(payload.left + payload.width + 0.015f) &&
              yNorm in (payload.top - 0.015f)..(payload.top + payload.height + 0.015f)
          }
        }
      if (hit) return ann
    }
    return null
  }

  internal fun distanceSquaredToSegment(
    px: Float,
    py: Float,
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
  ): Float {
    val dx = bx - ax
    val dy = by - ay
    val lenSq = dx * dx + dy * dy
    if (lenSq <= 1e-8f) {
      val ox = px - ax
      val oy = py - ay
      return ox * ox + oy * oy
    }
    val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = ax + t * dx
    val projY = ay + t * dy
    val rx = px - projX
    val ry = py - projY
    return rx * rx + ry * ry
  }
}

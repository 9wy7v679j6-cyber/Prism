package com.prism.docs.feature.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.prism.docs.feature.viewer.annotations.AnnotationHitTester
import com.prism.docs.feature.viewer.annotations.AnnotationShapeKind
import com.prism.docs.feature.viewer.annotations.AnnotationTool
import com.prism.docs.feature.viewer.annotations.LiveAnnotationDraft
import com.prism.docs.feature.viewer.annotations.NormPoint
import com.prism.docs.feature.viewer.annotations.PageAnnotation
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Pass 1 (Initial): intercepts 2-finger pinch before LazyColumn / HorizontalPager starts scrolling.
 */
internal fun Modifier.pdfPinchZoomGesture(
  key: Any,
  getZoom: () -> Float,
  getPanOffset: () -> Offset,
  getIsPinching: () -> Boolean,
  setIsPinching: (Boolean) -> Unit,
  onFirstDown: (Offset) -> Unit,
  onZoomPanChanged: (Float, Offset) -> Unit,
): Modifier =
  pointerInput(key) {
    awaitEachGesture {
      val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      onFirstDown(down.position)
      var prevPointerCount = 1
      do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val pointerCount = event.changes.count { it.pressed }
        val pinchingNow = pointerCount >= 2
        if (getIsPinching() != pinchingNow) {
          setIsPinching(pinchingNow)
        }
        if (pointerCount != prevPointerCount) {
          prevPointerCount = pointerCount
          if (pinchingNow) {
            event.changes.forEach { if (it.pressed) it.consume() }
          }
          continue
        }
        if (pinchingNow) {
          val zoomChange = event.calculateZoom()
          val panChange = event.calculatePan()
          val centroid = event.calculateCentroid(useCurrent = true)
          val oldZoom = getZoom()
          val newZoom = (oldZoom * zoomChange).coerceIn(1f, 5f)
          val w = size.width.toFloat().coerceAtLeast(1f)
          val h = size.height.toFloat().coerceAtLeast(1f)
          if (
            zoomChange.isFinite() &&
            zoomChange in 0.25f..4f &&
            centroid.isSpecified &&
            panChange.x.isFinite() &&
            panChange.y.isFinite() &&
            oldZoom > 0f
          ) {
            val focusX = centroid.x.coerceIn(0f, w)
            val focusY = centroid.y.coerceIn(0f, h)
            val factor = newZoom / oldZoom
            val maxPanX = (w * (newZoom - 1f)).coerceAtLeast(0f)
            val maxPanY = (h * (newZoom - 1f)).coerceAtLeast(0f)
            val currentPan = getPanOffset()
            val adjustedPanX = (currentPan.x - focusX) * factor + focusX + panChange.x
            val adjustedPanY = (currentPan.y - focusY) * factor + focusY + panChange.y
            val nextPan =
              if (newZoom <= 1.01f) Offset.Zero
              else Offset(
                x = adjustedPanX.coerceIn(-maxPanX, 0f),
                y = adjustedPanY.coerceIn(-maxPanY, 0f),
              )
            onZoomPanChanged(newZoom, nextPan)
          }
          event.changes.forEach { if (it.positionChanged() || it.pressed) it.consume() }
        }
      } while (event.changes.any { it.pressed })
      if (getIsPinching()) setIsPinching(false)
    }
  }

/**
 * Pass 2 (Main): handles smooth 1-finger pan, inertial fling, and continuous vertical page
 * overflow while zoomed in.
 */
internal fun Modifier.pdfZoomedPanAndFlingGesture(
  key: Any,
  scrollMode: PdfScrollMode,
  activeAnnotationTool: AnnotationTool?,
  listState: LazyListState,
  scope: CoroutineScope,
  getZoom: () -> Float,
  getPanOffset: () -> Offset,
  setPanOffset: (Offset) -> Unit,
  getIsPinching: () -> Boolean,
  onCancelFling: () -> Unit,
  onLaunchFling: (Job) -> Unit,
): Modifier =
  pointerInput(key, scrollMode, activeAnnotationTool) {
    awaitEachGesture {
      awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
      if (activeAnnotationTool != null) return@awaitEachGesture
      onCancelFling()
      val velocityTracker = VelocityTracker()
      var totalDrag = Offset.Zero
      var pastTouchSlop = false
      val touchSlop = viewConfiguration.touchSlop
      do {
        val event = awaitPointerEvent(PointerEventPass.Main)
        val pressedChanges = event.changes.filter { it.pressed }
        val currentZoom = getZoom()
        if (pressedChanges.size != 1 || getIsPinching() || currentZoom <= 1.02f || event.changes.any { it.isConsumed }) {
          if (pressedChanges.size >= 2 || getIsPinching()) {
            pastTouchSlop = false
            velocityTracker.resetTracking()
          }
          continue
        }
        val change = pressedChanges.first()
        val delta = change.positionChange()
        if (!pastTouchSlop) {
          totalDrag += delta
          if (totalDrag.getDistance() >= touchSlop) {
            pastTouchSlop = true
            velocityTracker.resetTracking()
          }
        }
        if (pastTouchSlop && (abs(delta.x) > 0.01f || abs(delta.y) > 0.01f)) {
          velocityTracker.addPosition(change.uptimeMillis, change.position)
          val w = size.width.toFloat().coerceAtLeast(1f)
          val h = size.height.toFloat().coerceAtLeast(1f)
          val maxPanX = (w * (currentZoom - 1f)).coerceAtLeast(0f)
          val maxPanY = (h * (currentZoom - 1f)).coerceAtLeast(0f)
          val currentPan = getPanOffset()
          val candX = currentPan.x + delta.x
          val candY = currentPan.y + delta.y
          val clampedX = candX.coerceIn(-maxPanX, 0f)
          val clampedY = candY.coerceIn(-maxPanY, 0f)
          val overflowY = candY - clampedY
          setPanOffset(Offset(clampedX, clampedY))
          if (scrollMode == PdfScrollMode.CONTINUOUS && abs(overflowY) > 0.05f) {
            listState.dispatchRawDelta(-overflowY / currentZoom)
          }
          change.consume()
        }
      } while (event.changes.any { it.pressed })

      val settledZoomNow = getZoom()
      if (pastTouchSlop && !getIsPinching() && settledZoomNow > 1.02f) {
        val vel = velocityTracker.calculateVelocity()
        if (abs(vel.x) > 80f || abs(vel.y) > 80f) {
          val w = size.width.toFloat().coerceAtLeast(1f)
          val h = size.height.toFloat().coerceAtLeast(1f)
          val job =
            scope.launch {
              val decay = exponentialDecay<Float>(frictionMultiplier = 1.5f)
              val initialPan = getPanOffset()
              val animX = Animatable(initialPan.x).apply {
                val maxX = (w * (getZoom() - 1f)).coerceAtLeast(0f)
                updateBounds(lowerBound = -maxX, upperBound = 0f)
              }
              val animY = Animatable(initialPan.y).apply {
                if (scrollMode == PdfScrollMode.PAGED) {
                  val maxY = (h * (getZoom() - 1f)).coerceAtLeast(0f)
                  updateBounds(lowerBound = -maxY, upperBound = 0f)
                }
              }
              launch {
                animX.animateDecay(vel.x, decay) {
                  val maxX = (w * (getZoom() - 1f)).coerceAtLeast(0f)
                  setPanOffset(getPanOffset().copy(x = value.coerceIn(-maxX, 0f)))
                }
              }
              var prevY = initialPan.y
              animY.animateDecay(vel.y, decay) {
                val stepDy = value - prevY
                prevY = value
                val z = getZoom()
                val maxY = (h * (z - 1f)).coerceAtLeast(0f)
                val candY = getPanOffset().y + stepDy
                val clampedY = candY.coerceIn(-maxY, 0f)
                val overflowY = candY - clampedY
                setPanOffset(getPanOffset().copy(y = clampedY))
                if (scrollMode == PdfScrollMode.CONTINUOUS && abs(overflowY) > 0.05f) {
                  listState.dispatchRawDelta(-overflowY / z)
                }
              }
            }
          onLaunchFling(job)
        }
      }
    }
  }

/**
 * Per-page pointer handling: switches between reading gestures (tap, double-tap, long-press
 * selection, tapping existing text notes) and active annotation tool drawing/erasing gestures.
 */
internal fun Modifier.pdfPageInteractionGesture(
  pageIndex: Int,
  pageWidthPx: Float,
  pageHeightPx: Float,
  activeAnnotationTool: AnnotationTool?,
  getAnnotations: () -> List<PageAnnotation>,
  getColorArgb: () -> Long,
  getShapeKind: () -> AnnotationShapeKind,
  getIsPinching: () -> Boolean,
  getLiveDraft: () -> LiveAnnotationDraft?,
  setLiveDraft: (LiveAnnotationDraft?) -> Unit,
  onTapPage: () -> Unit,
  onDoubleTapPage: () -> Unit,
  onLongPressAt: (Float, Float) -> Unit,
  onCommitStroke: (AnnotationTool, List<NormPoint>) -> Unit,
  onCommitShape: (AnnotationShapeKind, NormPoint, NormPoint) -> Unit,
  onTapForTextNote: (Float, Float) -> Unit,
  onTapExistingTextNote: (PageAnnotation) -> Unit,
  onTapForSignature: (Float, Float) -> Unit,
  onEraseAt: (Float, Float) -> Unit,
): Modifier =
  if (activeAnnotationTool == null) {
    pointerInput(pageIndex, pageWidthPx, pageHeightPx) {
      detectTapGestures(
        onTap = { offset ->
          val nx = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
          val ny = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
          val hitNote = AnnotationHitTester.findHitTextNote(getAnnotations(), nx, ny)
          if (hitNote != null) {
            onTapExistingTextNote(hitNote)
          } else {
            onTapPage()
          }
        },
        onDoubleTap = { onDoubleTapPage() },
        onLongPress = { offset ->
          val xNorm = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
          val yNorm = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
          onLongPressAt(xNorm, yNorm)
        },
      )
    }
  } else {
    pointerInput(pageIndex, activeAnnotationTool, pageWidthPx, pageHeightPx) {
      when (activeAnnotationTool) {
        AnnotationTool.PEN,
        AnnotationTool.HIGHLIGHTER -> {
          detectDragGestures(
            onDragStart = { start ->
              if (getIsPinching()) return@detectDragGestures
              val pt = NormPoint(
                (start.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                (start.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
              )
              setLiveDraft(LiveAnnotationDraft.StrokeDraft(activeAnnotationTool, getColorArgb(), listOf(pt)))
            },
            onDrag = { change, _ ->
              if (getIsPinching()) {
                setLiveDraft(null)
                return@detectDragGestures
              }
              change.consume()
              val cur = getLiveDraft() as? LiveAnnotationDraft.StrokeDraft ?: return@detectDragGestures
              val pt = NormPoint(
                (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
              )
              val last = cur.points.lastOrNull()
              if (last == null || abs(pt.x - last.x) > 0.0025f || abs(pt.y - last.y) > 0.0025f) {
                setLiveDraft(cur.copy(points = cur.points + pt))
              }
            },
            onDragEnd = {
              val cur = getLiveDraft() as? LiveAnnotationDraft.StrokeDraft
              setLiveDraft(null)
              if (cur != null && cur.points.isNotEmpty()) {
                onCommitStroke(cur.tool, cur.points)
              }
            },
            onDragCancel = { setLiveDraft(null) },
          )
        }
        AnnotationTool.SHAPES -> {
          detectDragGestures(
            onDragStart = { start ->
              if (getIsPinching()) return@detectDragGestures
              val pt = NormPoint(
                (start.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                (start.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
              )
              setLiveDraft(LiveAnnotationDraft.ShapeDraft(getShapeKind(), getColorArgb(), pt, pt))
            },
            onDrag = { change, _ ->
              if (getIsPinching()) {
                setLiveDraft(null)
                return@detectDragGestures
              }
              change.consume()
              val cur = getLiveDraft() as? LiveAnnotationDraft.ShapeDraft ?: return@detectDragGestures
              val pt = NormPoint(
                (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
              )
              setLiveDraft(cur.copy(end = pt))
            },
            onDragEnd = {
              val cur = getLiveDraft() as? LiveAnnotationDraft.ShapeDraft
              setLiveDraft(null)
              if (cur != null) {
                onCommitShape(cur.shapeKind, cur.start, cur.end)
              }
            },
            onDragCancel = { setLiveDraft(null) },
          )
        }
        AnnotationTool.ERASER -> {
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            if (getIsPinching()) return@awaitEachGesture
            down.consume()
            val sx = (down.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
            val sy = (down.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
            onEraseAt(sx, sy)
            do {
              val event = awaitPointerEvent()
              val pressed = event.changes.filter { it.pressed }
              if (pressed.size == 1 && !getIsPinching()) {
                val ch = pressed.first()
                if (ch.positionChanged()) {
                  ch.consume()
                  val nx = (ch.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  val ny = (ch.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  onEraseAt(nx, ny)
                }
              }
            } while (event.changes.any { it.pressed })
          }
        }
        AnnotationTool.TEXT_NOTE -> {
          detectTapGestures(
            onTap = { offset ->
              val nx = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
              val ny = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
              val hitNote = AnnotationHitTester.findHitTextNote(getAnnotations(), nx, ny)
              if (hitNote != null) onTapExistingTextNote(hitNote)
              else onTapForTextNote(nx, ny)
            },
          )
        }
        AnnotationTool.SIGNATURE -> {
          detectTapGestures(
            onTap = { offset ->
              val nx = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
              val ny = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
              onTapForSignature(nx, ny)
            },
          )
        }
      }
    }
  }

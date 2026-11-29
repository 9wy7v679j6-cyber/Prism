package com.prism.docs.feature.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.feature.viewer.annotations.AnnotationPalette
import com.prism.docs.feature.viewer.annotations.AnnotationShapeKind
import com.prism.docs.feature.viewer.annotations.AnnotationTool
import com.prism.docs.feature.viewer.annotations.NormPoint
import com.prism.docs.feature.viewer.annotations.PageAnnotation
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
@Composable
internal fun PdfViewerCanvas(
  pdfController: PdfDocumentController,
  pageCount: Int,
  currentPage: Int,
  initialScrollOffsetFraction: Float,
  initialZoom: Float,
  zoomResetNonce: Int,
  isScrubbing: Boolean,
  scrollMode: PdfScrollMode,
  paperMode: ReaderPaperMode,
  bookmarkedPages: Set<Int>,
  searchMatches: List<PdfSearchMatch>,
  currentMatchIndex: Int,
  selection: TextSelectionRange?,
  currentPageHasTextLayer: Boolean?,
  topContentPadding: Dp,
  bottomContentPadding: Dp,
  bottomOverlayOffset: Dp,
  continuousPageState: MutableFloatState,
  liveZoomState: MutableFloatState,
  nestedScrollConnection: NestedScrollConnection,
  jumpEvents: SharedFlow<ViewerJumpEvent>,
  onVisiblePageChanged: (Int, Float) -> Unit,
  onZoomSettled: (Float) -> Unit,
  onActiveScrollChanged: (Boolean) -> Unit,
  onToggleChrome: () -> Unit,
  onLongPressSelectAt: (Int, Float, Float) -> Unit,
  onDragSelectionHandle: (Boolean, Int, Float, Float) -> Unit,
  onClearSelection: () -> Unit,
  onCopySelection: () -> Unit,
  onShareSelection: () -> Unit,
  onSearchSelection: () -> Unit,
  onScannedOcrChipClick: () -> Unit,
  modifier: Modifier = Modifier,
  annotationsByPage: Map<Int, List<PageAnnotation>> = emptyMap(),
  activeAnnotationTool: AnnotationTool? = null,
  selectedAnnotationColorArgb: Long = AnnotationPalette.Yellow.argb,
  selectedShapeKind: AnnotationShapeKind = AnnotationShapeKind.RECTANGLE,
  onCommitStroke: (Int, AnnotationTool, List<NormPoint>) -> Unit = { _, _, _ -> },
  onCommitShape: (Int, AnnotationShapeKind, NormPoint, NormPoint) -> Unit = { _, _, _, _ -> },
  onTapForTextNote: (Int, Float, Float) -> Unit = { _, _, _ -> },
  onTapExistingTextNote: (PageAnnotation) -> Unit = {},
  onTapForSignature: (Int, Float, Float) -> Unit = { _, _, _ -> },
  onEraseAt: (Int, Float, Float) -> Unit = { _, _, _ -> },
  onHighlightSelection: () -> Unit = {},
) {
  if (pageCount <= 0) return

  val density = LocalDensity.current
  val motion = LocalGlassMotion.current
  val haptics = rememberPrismHaptics()
  val scope = rememberCoroutineScope()

  var appliedSavedZoom by remember(pdfController) { mutableStateOf(false) }
  var zoom by remember(pdfController) { mutableFloatStateOf(initialZoom.coerceIn(1f, 5f)) }
  var panOffset by remember(pdfController) { mutableStateOf(Offset.Zero) }
  var settledZoom by remember(pdfController) { mutableFloatStateOf(initialZoom.coerceIn(1f, 5f)) }
  var settleEpoch by remember(pdfController) { mutableIntStateOf(0) }
  var isPinching by remember(pdfController) { mutableStateOf(false) }
  var isDraggingHandle by remember { mutableStateOf(false) }
  val isZoomed by remember(pdfController) { derivedStateOf { zoom > 1.02f } }

  LaunchedEffect(pdfController) {
    liveZoomState.floatValue = zoom
  }

  LaunchedEffect(pdfController, initialZoom) {
    if (!appliedSavedZoom && initialZoom > 1.01f) {
      appliedSavedZoom = true
      val clamped = initialZoom.coerceIn(1f, 5f)
      zoom = clamped
      liveZoomState.floatValue = clamped
      settledZoom = clamped
      settleEpoch++
    }
  }

  val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPage.coerceIn(0, pageCount - 1))
  val pagerState = rememberPagerState(initialPage = currentPage.coerceIn(0, pageCount - 1), pageCount = { pageCount })

  var viewportSize by remember { mutableStateOf(IntSize.Zero) }
  val viewportCoordsRef = remember { PdfLayoutCoordsRef() }
  var lastDownScreenOffset by remember(pdfController) { mutableStateOf(Offset.Zero) }
  var flingJob by remember(pdfController) { mutableStateOf<Job?>(null) }

  // Smoothly animate zoom back to 1x when user taps the Zoom Reset pill
  LaunchedEffect(zoomResetNonce) {
    if (zoomResetNonce > 0) {
      flingJob?.cancel()
      if (!motion) {
        zoom = 1f
        liveZoomState.floatValue = 1f
        panOffset = Offset.Zero
      } else {
        val startZoom = zoom
        val startPan = panOffset
        val anim = Animatable(0f)
        anim.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 420f)) {
          val nextZoom = startZoom + (1f - startZoom) * value
          zoom = nextZoom
          liveZoomState.floatValue = nextZoom
          panOffset = Offset(startPan.x * (1f - value), startPan.y * (1f - value))
        }
        zoom = 1f
        liveZoomState.floatValue = 1f
        panOffset = Offset.Zero
      }
    }
  }

  // Pulse animation when navigating to a new search hit (read strictly in draw phase)
  val matchPulseAnim = remember { Animatable(0f) }
  LaunchedEffect(currentMatchIndex) {
    if (currentMatchIndex >= 0 && motion) {
      matchPulseAnim.snapTo(1f)
      matchPulseAnim.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 300f))
    } else {
      matchPulseAnim.snapTo(0f)
    }
  }

  // Smooth double-tap zoom helper
  fun animateZoomTo(targetZoom: Float, targetPan: Offset) {
    flingJob?.cancel()
    if (!motion) {
      zoom = targetZoom
      liveZoomState.floatValue = targetZoom
      panOffset = targetPan
      return
    }
    flingJob = scope.launch {
      val startZoom = zoom
      val startPan = panOffset
      val anim = Animatable(0f)
      anim.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = 440f)) {
        val nextZoom = startZoom + (targetZoom - startZoom) * value
        zoom = nextZoom
        liveZoomState.floatValue = nextZoom
        panOffset = Offset(
          x = startPan.x + (targetPan.x - startPan.x) * value,
          y = startPan.y + (targetPan.y - startPan.y) * value,
        )
      }
      zoom = targetZoom
      liveZoomState.floatValue = targetZoom
      panOffset = targetPan
    }
  }

  fun handleDoubleTapPage() {
    if (zoom > 1.15f) {
      animateZoomTo(1f, Offset.Zero)
    } else {
      val targetZoom = 2.4f
      val w = viewportSize.width.toFloat().coerceAtLeast(1f)
      val h = viewportSize.height.toFloat().coerceAtLeast(1f)
      val fx = lastDownScreenOffset.x.coerceIn(0f, w)
      val fy = lastDownScreenOffset.y.coerceIn(0f, h)
      animateZoomTo(
        targetZoom,
        Offset(
          x = (fx - fx * targetZoom).coerceIn(-(w * (targetZoom - 1f)), 0f),
          y = (fy - fy * targetZoom).coerceIn(-(h * (targetZoom - 1f)), 0f),
        ),
      )
    }
  }

  // Track active scroll momentum so scrubber & top page pill react synchronously
  LaunchedEffect(listState, pagerState, scrollMode) {
    snapshotFlow {
      if (scrollMode == PdfScrollMode.CONTINUOUS) listState.isScrollInProgress
      else pagerState.isScrollInProgress
    }
      .distinctUntilChanged()
      .collectLatest { scrolling ->
        onActiveScrollChanged(scrolling)
      }
  }

  // Debounce zoom, pan, and scroll settle so sharp tile re-render triggers only once gestures settle
  LaunchedEffect(pdfController, scrollMode) {
    snapshotFlow {
      val scrolling =
        if (scrollMode == PdfScrollMode.CONTINUOUS) listState.isScrollInProgress
        else pagerState.isScrollInProgress
      val firstIdx =
        if (scrollMode == PdfScrollMode.CONTINUOUS) listState.firstVisibleItemIndex
        else pagerState.currentPage
      val firstOff =
        if (scrollMode == PdfScrollMode.CONTINUOUS) listState.firstVisibleItemScrollOffset
        else 0
      listOf(zoom, panOffset.x, panOffset.y, isPinching, scrolling, firstIdx, firstOff)
    }
      .debounce(150L)
      .collectLatest { values ->
        val z = values[0] as Float
        val activePinch = values[3] as Boolean
        val activeScroll = values[4] as Boolean
        if (!activePinch && !activeScroll) {
          settledZoom = z
          settleEpoch++
          onZoomSettled(z)
        }
      }
  }

  // Group search matches per page only when searchMatches changes (zero per-frame allocation)
  val matchesByPage = remember(searchMatches) {
    searchMatches.withIndex().groupBy(
      keySelector = { it.value.pageIndex },
      valueTransform = { it.index to it.value },
    )
  }

  // Handle jump commands (from search hit, outline, bookmark, scrubber, thumbnail strip, or resume)
  LaunchedEffect(jumpEvents, scrollMode, pageCount) {
    jumpEvents.collectLatest { event ->
      when (event) {
        is ViewerJumpEvent.JumpToPage -> {
          val target = event.pageIndex.coerceIn(0, pageCount - 1)
          if (scrollMode == PdfScrollMode.CONTINUOUS) {
            val yFrac = event.yFraction ?: 0f
            val estPageHeightPx =
              if (viewportSize.width > 0) {
                (viewportSize.width / pdfController.aspectRatioForPage(target)).roundToInt()
              } else 0
            val offsetPx = (estPageHeightPx * yFrac * zoom).roundToInt().coerceAtLeast(0)
            val distance = abs(target - listState.firstVisibleItemIndex)
            if (motion && !isScrubbing && distance in 1..5 && offsetPx == 0) {
              listState.animateScrollToItem(target, scrollOffset = offsetPx)
            } else {
              listState.scrollToItem(target, scrollOffset = offsetPx)
            }
          } else {
            val distance = abs(target - pagerState.currentPage)
            if (motion && !isScrubbing && distance in 1..3) {
              pagerState.animateScrollToPage(target)
            } else {
              pagerState.scrollToPage(target)
            }
          }
        }
      }
    }
  }

  // Update continuous page float for draw-phase progress bars & scrubber without recomposing shell
  LaunchedEffect(scrollMode, pageCount, listState, pagerState) {
    if (scrollMode == PdfScrollMode.CONTINUOUS) {
      snapshotFlow {
        val layout = listState.layoutInfo
        val visible = layout.visibleItemsInfo
        if (visible.isEmpty()) {
          listState.firstVisibleItemIndex.toFloat()
        } else {
          val first = visible.first()
          val frac =
            if (first.size > 0) ((-first.offset).toFloat() / first.size.toFloat()).coerceIn(0f, 0.99f)
            else 0f
          (first.index + frac).coerceIn(0f, (pageCount - 1).coerceAtLeast(0).toFloat())
        }
      }
        .collectLatest { continuous ->
          continuousPageState.floatValue = continuous
        }
    } else {
      snapshotFlow {
        (pagerState.currentPage + pagerState.currentPageOffsetFraction)
          .coerceIn(0f, (pageCount - 1).coerceAtLeast(0).toFloat())
      }
        .collectLatest { continuous ->
          continuousPageState.floatValue = continuous
        }
    }
  }

  // Track visible page cleanly without causing unnecessary parent recompositions during fling
  LaunchedEffect(scrollMode, pageCount, listState, pagerState) {
    if (scrollMode == PdfScrollMode.CONTINUOUS) {
      snapshotFlow {
        val layout = listState.layoutInfo
        val visible = layout.visibleItemsInfo
        if (visible.isEmpty()) {
          listState.firstVisibleItemIndex to 0f
        } else {
          val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
          val best =
            visible.minByOrNull { item ->
              val itemMid = item.offset + item.size / 2
              abs(itemMid - center)
            } ?: visible.first()
          val offsetFrac =
            if (best.size > 0) {
              ((-best.offset).toFloat() / best.size.toFloat()).coerceIn(0f, 1f)
            } else 0f
          best.index to offsetFrac
        }
      }
        .distinctUntilChanged()
        .collectLatest { (idx, frac) ->
          onVisiblePageChanged(idx, frac)
        }
    } else {
      snapshotFlow { pagerState.settledPage }
        .distinctUntilChanged()
        .collectLatest { page ->
          onVisiblePageChanged(page, 0f)
        }
    }
  }

  // Restore exact intra-page scroll fraction on initial open
  var appliedInitialOffset by remember(pdfController) { mutableStateOf(false) }
  LaunchedEffect(viewportSize.width, initialScrollOffsetFraction) {
    if (!appliedInitialOffset && viewportSize.width > 0 && initialScrollOffsetFraction > 0.01f) {
      appliedInitialOffset = true
      if (scrollMode == PdfScrollMode.CONTINUOUS) {
        val estH = (viewportSize.width / pdfController.aspectRatioForPage(currentPage)).roundToInt()
        listState.scrollToItem(
          currentPage.coerceIn(0, pageCount - 1),
          scrollOffset = (estH * initialScrollOffsetFraction).roundToInt(),
        )
      }
    }
  }

  val toolbarDragAlpha by
    animateFloatAsState(
      targetValue = if (isDraggingHandle) 0.25f else 1f,
      animationSpec = if (motion) tween(130) else snap(),
      label = "selection_toolbar_drag_alpha",
    )

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .viewerFocusBackdrop(paperMode)
        .onGloballyPositioned { coords ->
          viewportSize = coords.size
          viewportCoordsRef.coords = coords
        }
        .pdfPinchZoomGesture(
          key = pdfController,
          getZoom = { zoom },
          getPanOffset = { panOffset },
          getIsPinching = { isPinching },
          setIsPinching = { isPinching = it },
          onFirstDown = { downPos ->
            lastDownScreenOffset = downPos
            flingJob?.cancel()
          },
          onZoomPanChanged = { nextZoom, nextPan ->
            zoom = nextZoom
            liveZoomState.floatValue = nextZoom
            panOffset = nextPan
          },
        )
        .pdfZoomedPanAndFlingGesture(
          key = pdfController,
          scrollMode = scrollMode,
          activeAnnotationTool = activeAnnotationTool,
          listState = listState,
          scope = scope,
          getZoom = { zoom },
          getPanOffset = { panOffset },
          setPanOffset = { panOffset = it },
          getIsPinching = { isPinching },
          onCancelFling = { flingJob?.cancel() },
          onLaunchFling = { job -> flingJob = job },
        )
        .testTag("viewer_document_canvas"),
  ) {
    val horizontalPad = if (maxWidth > 680.dp) 40.dp else 10.dp
    val pageWidthPx = with(density) { (maxWidth - horizontalPad * 2).toPx().roundToInt().coerceIn(300, 2400) }
    val pageTargetRenderPx = (pageWidthPx * density.density.coerceIn(1.5f, 2.75f)).roundToInt().coerceIn(720, 2400)

    LaunchedEffect(currentPage, pageTargetRenderPx, pdfController) {
      pdfController.prefetchAround(centerPage = currentPage, targetWidthPx = pageTargetRenderPx)
    }

    val zoomedLayerModifier =
      Modifier.fillMaxSize().graphicsLayer {
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = zoom
        scaleY = zoom
        translationX = panOffset.x
        translationY = panOffset.y
      }

    if (scrollMode == PdfScrollMode.CONTINUOUS) {
      LazyColumn(
        state = listState,
        userScrollEnabled = !isZoomed && !isPinching && activeAnnotationTool == null,
        contentPadding =
          PaddingValues(
            top = topContentPadding + 8.dp,
            bottom = bottomContentPadding + 16.dp,
            start = horizontalPad,
            end = horizontalPad,
          ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = zoomedLayerModifier.nestedScroll(nestedScrollConnection),
      ) {
        items(
          count = pageCount,
          key = { pageIdx -> "pdf_page_$pageIdx" },
          contentType = { "pdf_page" },
        ) { pageIdx ->
          val pageModifier =
            Modifier.graphicsLayer {
              if (motion && zoom <= 1.03f) {
                val layout = listState.layoutInfo
                val item = layout.visibleItemsInfo.firstOrNull { it.index == pageIdx }
                if (item != null && layout.viewportSize.height > 0) {
                  val vpCenter = (layout.viewportStartOffset + layout.viewportEndOffset) * 0.5f
                  val itemCenter = item.offset + item.size * 0.5f
                  val normDist = (abs(itemCenter - vpCenter) / (layout.viewportSize.height * 0.72f)).coerceIn(0f, 1f)
                  val s = 1f - normDist * 0.032f
                  scaleX = s
                  scaleY = s
                  alpha = 1f - normDist * 0.12f
                }
              }
            }
          PdfPageSurfaceItem(
            pdfController = pdfController,
            pageIndex = pageIdx,
            pageRenderWidthPx = pageTargetRenderPx,
            viewportCoordsRef = viewportCoordsRef,
            settledZoom = settledZoom,
            settleEpoch = settleEpoch,
            paperMode = paperMode,
            isBookmarked = pageIdx in bookmarkedPages,
            matches = matchesByPage[pageIdx].orEmpty(),
            currentGlobalMatchIndex = currentMatchIndex,
            matchPulseProgress = { matchPulseAnim.value },
            selection = selection?.takeIf { it.pageIndex == pageIdx },
            annotations = annotationsByPage[pageIdx].orEmpty(),
            activeAnnotationTool = activeAnnotationTool,
            selectedAnnotationColorArgb = selectedAnnotationColorArgb,
            selectedShapeKind = selectedShapeKind,
            isPinching = isPinching,
            modifier = pageModifier,
            onTapPage = {
              if (selection != null) onClearSelection() else onToggleChrome()
            },
            onDoubleTapPage = ::handleDoubleTapPage,
            onLongPressAt = { xNorm, yNorm ->
              haptics.longPress()
              onLongPressSelectAt(pageIdx, xNorm, yNorm)
            },
            onDragSelectionHandle = { isStart, xNorm, yNorm ->
              onDragSelectionHandle(isStart, pageIdx, xNorm, yNorm)
            },
            onHandleDragStateChanged = { dragging -> isDraggingHandle = dragging },
            onCommitStroke = { tool, pts -> onCommitStroke(pageIdx, tool, pts) },
            onCommitShape = { kind, s, e -> onCommitShape(pageIdx, kind, s, e) },
            onTapForTextNote = { x, y -> onTapForTextNote(pageIdx, x, y) },
            onTapExistingTextNote = onTapExistingTextNote,
            onTapForSignature = { x, y -> onTapForSignature(pageIdx, x, y) },
            onEraseAt = { x, y -> onEraseAt(pageIdx, x, y) },
          )
        }
      }
    } else {
      HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 2,
        userScrollEnabled = !isZoomed && !isPinching && activeAnnotationTool == null,
        contentPadding = PaddingValues(horizontal = horizontalPad),
        pageSpacing = 12.dp,
        modifier = zoomedLayerModifier,
      ) { pageIdx ->
        Box(
          modifier =
            Modifier.fillMaxSize()
              .graphicsLayer {
                if (motion && zoom <= 1.03f) {
                  val offsetFraction =
                    ((pagerState.currentPage - pageIdx) + pagerState.currentPageOffsetFraction)
                      .coerceIn(-1f, 1f)
                  val absOffset = abs(offsetFraction)
                  val s = 1f - absOffset * 0.055f
                  scaleX = s
                  scaleY = s
                  alpha = 1f - absOffset * 0.18f
                  rotationY = -offsetFraction * 3.5f
                  cameraDistance = 16f * density.density
                }
              }
              .padding(top = topContentPadding + 8.dp, bottom = bottomContentPadding + 16.dp),
          contentAlignment = Alignment.Center,
        ) {
          PdfPageSurfaceItem(
            pdfController = pdfController,
            pageIndex = pageIdx,
            pageRenderWidthPx = pageTargetRenderPx,
            viewportCoordsRef = viewportCoordsRef,
            settledZoom = settledZoom,
            settleEpoch = settleEpoch,
            paperMode = paperMode,
            isBookmarked = pageIdx in bookmarkedPages,
            matches = matchesByPage[pageIdx].orEmpty(),
            currentGlobalMatchIndex = currentMatchIndex,
            matchPulseProgress = { matchPulseAnim.value },
            selection = selection?.takeIf { it.pageIndex == pageIdx },
            annotations = annotationsByPage[pageIdx].orEmpty(),
            activeAnnotationTool = activeAnnotationTool,
            selectedAnnotationColorArgb = selectedAnnotationColorArgb,
            selectedShapeKind = selectedShapeKind,
            isPinching = isPinching,
            onTapPage = {
              if (selection != null) onClearSelection() else onToggleChrome()
            },
            onDoubleTapPage = ::handleDoubleTapPage,
            onLongPressAt = { xNorm, yNorm ->
              haptics.longPress()
              onLongPressSelectAt(pageIdx, xNorm, yNorm)
            },
            onDragSelectionHandle = { isStart, xNorm, yNorm ->
              onDragSelectionHandle(isStart, pageIdx, xNorm, yNorm)
            },
            onHandleDragStateChanged = { dragging -> isDraggingHandle = dragging },
            onCommitStroke = { tool, pts -> onCommitStroke(pageIdx, tool, pts) },
            onCommitShape = { kind, s, e -> onCommitShape(pageIdx, kind, s, e) },
            onTapForTextNote = { x, y -> onTapForTextNote(pageIdx, x, y) },
            onTapExistingTextNote = onTapExistingTextNote,
            onTapForSignature = { x, y -> onTapForSignature(pageIdx, x, y) },
            onEraseAt = { x, y -> onEraseAt(pageIdx, x, y) },
          )
        }
      }
    }

    PdfScannedPageOcrChip(
      visible = currentPageHasTextLayer == false && selection == null,
      onClick = onScannedOcrChipClick,
      modifier =
        Modifier.align(Alignment.BottomStart)
          .padding(start = 16.dp, bottom = bottomOverlayOffset + 12.dp),
    )

    PdfSelectionFloatingToolbar(
      visible = selection != null,
      toolbarDragAlpha = toolbarDragAlpha,
      onCopySelection = onCopySelection,
      onHighlightSelection = onHighlightSelection,
      onShareSelection = onShareSelection,
      onSearchSelection = onSearchSelection,
      modifier =
        Modifier.align(Alignment.BottomCenter)
          .padding(horizontal = 16.dp, vertical = bottomOverlayOffset + 12.dp),
    )
  }
}

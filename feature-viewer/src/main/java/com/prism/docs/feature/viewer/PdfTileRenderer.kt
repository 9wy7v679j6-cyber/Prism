package com.prism.docs.feature.viewer

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.feature.viewer.annotations.AnnotationShapeKind
import com.prism.docs.feature.viewer.annotations.AnnotationTool
import com.prism.docs.feature.viewer.annotations.LiveAnnotationDraft
import com.prism.docs.feature.viewer.annotations.NormPoint
import com.prism.docs.feature.viewer.annotations.PageAnnotation
import com.prism.docs.feature.viewer.annotations.drawPageAnnotations
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal fun paperModeColorFilter(mode: ReaderPaperMode): ColorFilter? =
  when (mode) {
    ReaderPaperMode.LIGHT -> null
    ReaderPaperMode.SEPIA ->
      ColorFilter.colorMatrix(
        ColorMatrix(
          floatArrayOf(
            0.96f, 0f, 0f, 0f, 0f,
            0f, 0.90f, 0f, 0f, 0f,
            0f, 0f, 0.78f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
          )
        )
      )
    ReaderPaperMode.DARK ->
      ColorFilter.colorMatrix(
        ColorMatrix(
          floatArrayOf(
            -0.88f, 0f, 0f, 0f, 232f,
            0f, -0.88f, 0f, 0f, 234f,
            0f, 0f, -0.85f, 0f, 240f,
            0f, 0f, 0f, 1f, 0f,
          )
        )
      )
  }

internal fun paperSurfaceColor(mode: ReaderPaperMode): Color =
  when (mode) {
    ReaderPaperMode.LIGHT -> Color.White
    ReaderPaperMode.SEPIA -> Color(0xFFF4ECD8)
    ReaderPaperMode.DARK -> Color(0xFF171A21)
  }

internal class PdfLayoutCoordsRef(var coords: LayoutCoordinates? = null)

private data class RenderedPdfTile(
  val spec: TileRenderSpec,
  val bitmap: Bitmap,
)

internal fun computeVisibleTileSpec(
  viewportCoords: LayoutCoordinates?,
  pageCoords: LayoutCoordinates?,
  settledZoom: Float,
  pageRenderWidthPx: Int,
  aspectRatio: Float,
): TileRenderSpec? {
  if (settledZoom <= 1.25f) return null
  val vp = viewportCoords?.takeIf { it.isAttached } ?: return null
  val pg = pageCoords?.takeIf { it.isAttached } ?: return null
  val vpSize = vp.size
  val pgSize = pg.size
  if (vpSize.width <= 0 || vpSize.height <= 0 || pgSize.width <= 0 || pgSize.height <= 0) return null

  val vpTopLeft = vp.localToWindow(Offset.Zero)
  val vpBottomRight = vp.localToWindow(Offset(vpSize.width.toFloat(), vpSize.height.toFloat()))
  val pgTopLeft = pg.localToWindow(Offset.Zero)
  val pgBottomRight = pg.localToWindow(Offset(pgSize.width.toFloat(), pgSize.height.toFloat()))

  val pw = (pgBottomRight.x - pgTopLeft.x).coerceAtLeast(1f)
  val ph = (pgBottomRight.y - pgTopLeft.y).coerceAtLeast(1f)

  val rawLeft = ((vpTopLeft.x - pgTopLeft.x) / pw).coerceIn(0f, 1f)
  val rawRight = ((vpBottomRight.x - pgTopLeft.x) / pw).coerceIn(0f, 1f)
  val rawTop = ((vpTopLeft.y - pgTopLeft.y) / ph).coerceIn(0f, 1f)
  val rawBottom = ((vpBottomRight.y - pgTopLeft.y) / ph).coerceIn(0f, 1f)

  if (rawRight - rawLeft < 0.01f || rawBottom - rawTop < 0.01f) return null

  val left = (floor((rawLeft - 0.08f).coerceAtLeast(0f) * 50f) / 50f).coerceIn(0f, 0.95f)
  val right = (ceil((rawRight + 0.08f).coerceAtMost(1f) * 50f) / 50f).coerceIn(left + 0.05f, 1f)
  val top = (floor((rawTop - 0.08f).coerceAtLeast(0f) * 50f) / 50f).coerceIn(0f, 0.95f)
  val bottom = (ceil((rawBottom + 0.08f).coerceAtMost(1f) * 50f) / 50f).coerceIn(top + 0.05f, 1f)

  val regionW = (right - left).coerceIn(0.05f, 1f)
  val regionH = (bottom - top).coerceIn(0.05f, 1f)
  val idealW = pageRenderWidthPx * settledZoom * regionW
  val idealH = (pageRenderWidthPx / aspectRatio) * settledZoom * regionH
  val downscale = (2048f / maxOf(idealW, idealH, 1f)).coerceAtMost(1f)

  return TileRenderSpec(
    scaleFactor = (settledZoom * 10f).roundToInt() / 10f,
    regionLeftFraction = left,
    regionTopFraction = top,
    regionRightFraction = right,
    regionBottomFraction = bottom,
    targetWidthPx = (idealW * downscale).roundToInt().coerceIn(64, 2048),
    targetHeightPx = (idealH * downscale).roundToInt().coerceIn(64, 2048),
  )
}

@Composable
internal fun PdfPageSurfaceItem(
  pdfController: PdfDocumentController,
  pageIndex: Int,
  pageRenderWidthPx: Int,
  viewportCoordsRef: PdfLayoutCoordsRef,
  settledZoom: Float,
  settleEpoch: Int,
  paperMode: ReaderPaperMode,
  isBookmarked: Boolean,
  matches: List<Pair<Int, PdfSearchMatch>>,
  currentGlobalMatchIndex: Int,
  matchPulseProgress: () -> Float,
  selection: TextSelectionRange?,
  annotations: List<PageAnnotation>,
  activeAnnotationTool: AnnotationTool?,
  selectedAnnotationColorArgb: Long,
  selectedShapeKind: AnnotationShapeKind,
  isPinching: Boolean,
  onTapPage: () -> Unit,
  onDoubleTapPage: () -> Unit,
  onLongPressAt: (Float, Float) -> Unit,
  onDragSelectionHandle: (Boolean, Float, Float) -> Unit,
  onHandleDragStateChanged: (Boolean) -> Unit,
  onCommitStroke: (AnnotationTool, List<NormPoint>) -> Unit,
  onCommitShape: (AnnotationShapeKind, NormPoint, NormPoint) -> Unit,
  onTapForTextNote: (Float, Float) -> Unit,
  onTapExistingTextNote: (PageAnnotation) -> Unit,
  onTapForSignature: (Float, Float) -> Unit,
  onEraseAt: (Float, Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val motion = LocalGlassMotion.current
  val colorScheme = MaterialTheme.colorScheme
  val paperBg by
    animateColorAsState(
      targetValue = paperSurfaceColor(paperMode),
      animationSpec = if (motion) tween(220) else snap(),
      label = "pdf_page_paper_bg",
    )
  val colorFilter = remember(paperMode) { paperModeColorFilter(paperMode) }

  var aspectRatio by remember(pageIndex) {
    mutableFloatStateOf(pdfController.aspectRatioForPage(pageIndex))
  }

  val initialCached = remember(pageIndex, pageRenderWidthPx, pdfController) {
    pdfController.peekCachedPage(pageIndex, pageRenderWidthPx)
  }

  // Base display-scale bitmap — automatically cancelled when page scrolls out of LazyColumn
  val baseBitmap by
    produceState<Bitmap?>(
      initialValue = initialCached,
      key1 = pageIndex,
      key2 = pageRenderWidthPx,
      key3 = pdfController,
    ) {
      val cached = pdfController.peekCachedPage(pageIndex, pageRenderWidthPx)
      if (cached != null) {
        value = cached
        aspectRatio = pdfController.aspectRatioForPage(pageIndex)
      } else {
        val rendered = pdfController.renderPage(pageIndex, pageRenderWidthPx)
        value = rendered
        aspectRatio = pdfController.aspectRatioForPage(pageIndex)
      }
    }

  val pageFadeAlpha by
    animateFloatAsState(
      targetValue = if (baseBitmap != null) 1f else 0f,
      animationSpec = if (motion && initialCached == null) tween(140) else snap(),
      label = "pdf_page_bitmap_fade",
    )

  // Non-state coordinates ref so measuring never causes recomposition during scroll or zoom
  val pageCoordsRef = remember { PdfLayoutCoordsRef() }
  var renderedTile by remember(pageIndex, pdfController) { mutableStateOf<RenderedPdfTile?>(null) }

  LaunchedEffect(pageIndex, settledZoom, settleEpoch, aspectRatio, pageRenderWidthPx, pdfController) {
    val spec =
      computeVisibleTileSpec(
        viewportCoords = viewportCoordsRef.coords,
        pageCoords = pageCoordsRef.coords,
        settledZoom = settledZoom,
        pageRenderWidthPx = pageRenderWidthPx,
        aspectRatio = aspectRatio,
      )
    if (spec == null) {
      renderedTile = null
    } else if (renderedTile?.spec != spec) {
      val bmp = pdfController.renderPage(pageIndex, pageRenderWidthPx, spec)
      if (bmp != null) {
        renderedTile = RenderedPdfTile(spec, bmp)
      }
    }
  }

  val latestOnTap by rememberUpdatedState(onTapPage)
  val latestOnDoubleTap by rememberUpdatedState(onDoubleTapPage)
  val latestOnLongPress by rememberUpdatedState(onLongPressAt)
  val latestOnDragHandle by rememberUpdatedState(onDragSelectionHandle)
  val latestOnHandleDragState by rememberUpdatedState(onHandleDragStateChanged)
  val latestAnnotations by rememberUpdatedState(annotations)
  val latestColorArgb by rememberUpdatedState(selectedAnnotationColorArgb)
  val latestShapeKind by rememberUpdatedState(selectedShapeKind)
  val latestIsPinching by rememberUpdatedState(isPinching)
  val latestOnCommitStroke by rememberUpdatedState(onCommitStroke)
  val latestOnCommitShape by rememberUpdatedState(onCommitShape)
  val latestOnTapForTextNote by rememberUpdatedState(onTapForTextNote)
  val latestOnTapExistingTextNote by rememberUpdatedState(onTapExistingTextNote)
  val latestOnTapForSignature by rememberUpdatedState(onTapForSignature)
  val latestOnEraseAt by rememberUpdatedState(onEraseAt)

  var liveDraft by remember(pageIndex, activeAnnotationTool) { mutableStateOf<LiveAnnotationDraft?>(null) }

  val pageBorderColor =
    when (paperMode) {
      ReaderPaperMode.LIGHT -> colorScheme.outline.copy(alpha = 0.35f)
      ReaderPaperMode.SEPIA -> colorScheme.outline.copy(alpha = 0.42f)
      ReaderPaperMode.DARK -> colorScheme.primary.copy(alpha = 0.24f)
    }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxWidth()
        .shadow(
          elevation = if (paperMode == ReaderPaperMode.DARK) 6.dp else 12.dp,
          shape = RoundedCornerShape(8.dp),
          clip = false,
        )
        .clip(RoundedCornerShape(8.dp))
        .background(paperBg)
        .border(BorderStroke(1.dp, pageBorderColor), RoundedCornerShape(8.dp))
        .onGloballyPositioned { pageCoordsRef.coords = it }
        .testTag("pdf_page_${pageIndex + 1}"),
  ) {
    val pageWidthPx = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
    val pageHeightPx = (pageWidthPx / aspectRatio).coerceAtLeast(120f)
    val pageHeightDp = with(density) { pageHeightPx.toDp() }

    val gestureModifier =
      Modifier.pdfPageInteractionGesture(
        pageIndex = pageIndex,
        pageWidthPx = pageWidthPx,
        pageHeightPx = pageHeightPx,
        activeAnnotationTool = activeAnnotationTool,
        getAnnotations = { latestAnnotations },
        getColorArgb = { latestColorArgb },
        getShapeKind = { latestShapeKind },
        getIsPinching = { latestIsPinching },
        getLiveDraft = { liveDraft },
        setLiveDraft = { liveDraft = it },
        onTapPage = { latestOnTap() },
        onDoubleTapPage = { latestOnDoubleTap() },
        onLongPressAt = { nx, ny -> latestOnLongPress(nx, ny) },
        onCommitStroke = { tool, pts -> latestOnCommitStroke(tool, pts) },
        onCommitShape = { kind, s, e -> latestOnCommitShape(kind, s, e) },
        onTapForTextNote = { nx, ny -> latestOnTapForTextNote(nx, ny) },
        onTapExistingTextNote = { note -> latestOnTapExistingTextNote(note) },
        onTapForSignature = { nx, ny -> latestOnTapForSignature(nx, ny) },
        onEraseAt = { nx, ny -> latestOnEraseAt(nx, ny) },
      )

    Box(
      modifier =
        Modifier.fillMaxWidth()
          .height(pageHeightDp)
          .then(gestureModifier),
      contentAlignment = Alignment.Center,
    ) {
      val base = baseBitmap
      val tile = renderedTile
      if (base != null || tile != null) {
        if (base != null) {
          Image(
            bitmap = base.asImageBitmap(),
            contentDescription = stringResource(R.string.viewer_pdf_page_cd, pageIndex + 1),
            contentScale = ContentScale.FillBounds,
            filterQuality = FilterQuality.High,
            colorFilter = colorFilter,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = pageFadeAlpha },
          )
        }
        if (tile != null) {
          val spec = tile.spec
          val tileLeftPx = spec.regionLeftFraction * pageWidthPx
          val tileTopPx = spec.regionTopFraction * pageHeightPx
          val tileDrawWidthDp =
            with(density) { ((spec.regionRightFraction - spec.regionLeftFraction) * pageWidthPx).toDp() }
          val tileDrawHeightDp =
            with(density) { ((spec.regionBottomFraction - spec.regionTopFraction) * pageHeightPx).toDp() }
          Image(
            bitmap = tile.bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.viewer_pdf_page_hires_cd, pageIndex + 1),
            contentScale = ContentScale.FillBounds,
            filterQuality = FilterQuality.High,
            colorFilter = colorFilter,
            modifier =
              Modifier.align(Alignment.TopStart)
                .graphicsLayer {
                  translationX = tileLeftPx
                  translationY = tileTopPx
                }
                .width(tileDrawWidthDp)
                .height(tileDrawHeightDp),
          )
        }
      } else {
        CircularProgressIndicator(
          modifier = Modifier.size(28.dp),
          strokeWidth = 2.5.dp,
        )
      }

      // Bookmark corner badge on bookmarked pages
      if (isBookmarked) {
        Box(
          modifier =
            Modifier.align(Alignment.TopEnd)
              .padding(top = 8.dp, end = 8.dp)
              .clip(CircleShape)
              .background(colorScheme.primary)
              .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Bookmark,
            contentDescription = stringResource(R.string.viewer_bookmarked_badge),
            tint = colorScheme.onPrimary,
            modifier = Modifier.size(14.dp),
          )
        }
      }

      // Vector overlay: persisted annotations, live draft strokes, search highlights & selection (draw-phase only)
      if (annotations.isNotEmpty() || liveDraft != null || matches.isNotEmpty() || selection != null) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          if (annotations.isNotEmpty() || liveDraft != null) {
            drawPageAnnotations(annotations = annotations, draft = liveDraft)
          }

          val w = size.width
          val h = size.height
          val pulse = matchPulseProgress().coerceIn(0f, 1f)
          val matchRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
          val allMatchFill = Color(0x66FACC15)
          val activeMatchFill = Color(0x99F97316)
          val activeMatchOutline = Color(0xFFEA580C)
          val activeStroke = Stroke(width = (2f + pulse * 2f).dp.toPx())
          val selectionFill = Color(0x553B82F6)

          matches.forEach { (globalIdx, match) ->
            val isActive = globalIdx == currentGlobalMatchIndex
            val fill = if (isActive) activeMatchFill else allMatchFill
            val padPx = if (isActive) pulse * 2.5.dp.toPx() else 0f
            match.rects.forEach { r ->
              val left = r.left * w - padPx
              val top = r.top * h - padPx
              val rw = ((r.right - r.left) * w).coerceAtLeast(4f) + padPx * 2f
              val rh = ((r.bottom - r.top) * h).coerceAtLeast(6f) + padPx * 2f
              drawRoundRect(
                color = fill,
                topLeft = Offset(left, top),
                size = Size(rw, rh),
                cornerRadius = matchRadius,
              )
              if (isActive) {
                drawRoundRect(
                  color = activeMatchOutline,
                  topLeft = Offset(left, top),
                  size = Size(rw, rh),
                  cornerRadius = matchRadius,
                  style = activeStroke,
                )
              }
            }
          }

          selection?.rects?.forEach { r ->
            val left = r.left * w
            val top = r.top * h
            val rw = ((r.right - r.left) * w).coerceAtLeast(4f)
            val rh = ((r.bottom - r.top) * h).coerceAtLeast(6f)
            drawRoundRect(
              color = selectionFill,
              topLeft = Offset(left, top),
              size = Size(rw, rh),
              cornerRadius = matchRadius,
            )
          }
        }
      }

      // Draggable text selection handles
      if (selection != null) {
        selection.startAnchor?.let { anchor ->
          PdfSelectionDragHandle(
            xNorm = anchor.left,
            yNorm = anchor.bottom,
            pageWidthPx = pageWidthPx,
            pageHeightPx = pageHeightPx,
            isStart = true,
            onDragNormalized = { nx, ny -> latestOnDragHandle(true, nx, ny) },
            onDragStateChanged = latestOnHandleDragState,
            modifier = Modifier.align(Alignment.TopStart).testTag("viewer_selection_start_handle"),
          )
        }
        selection.endAnchor?.let { anchor ->
          PdfSelectionDragHandle(
            xNorm = anchor.right,
            yNorm = anchor.bottom,
            pageWidthPx = pageWidthPx,
            pageHeightPx = pageHeightPx,
            isStart = false,
            onDragNormalized = { nx, ny -> latestOnDragHandle(false, nx, ny) },
            onDragStateChanged = latestOnHandleDragState,
            modifier = Modifier.align(Alignment.TopStart).testTag("viewer_selection_end_handle"),
          )
        }
      }
    }
  }
}

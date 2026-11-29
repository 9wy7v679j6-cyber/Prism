package com.prism.docs.feature.viewer.formats

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.SpeakerNotes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.docs.core.ui.glass.GlassBottomSheet
import com.prism.docs.core.ui.glass.GlassSheetDetent
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens
import com.prism.docs.feature.viewer.R
import com.prism.docs.feature.viewer.ReaderPaperMode
import com.prism.docs.feature.viewer.ViewerSolidSurface
import com.prism.docs.feature.viewer.viewerFocusBackdrop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Interactive read-only PPTX slide presentation viewer:
 * - Aspect-ratio-preserving [HorizontalPager] rendering text boxes, images, and basic shapes.
 * - Bottom slide thumbnails strip with miniature live slide preview and active outline.
 * - Speaker notes button + modal sheet displaying the current slide's notes.
 * - In-deck search highlights with automatic slide jump.
 */
@Composable
internal fun PptxDocumentViewer(
  presentation: ParsedPptxPresentation,
  currentSlideIndex: Int,
  paperMode: ReaderPaperMode,
  searchHits: List<StructuredSearchHit>,
  currentHitIndex: Int,
  topContentPadding: Dp,
  onSlideChanged: (Int) -> Unit,
  onToggleChrome: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()
  val motion = LocalGlassMotion.current
  val scope = rememberCoroutineScope()

  var bannerDismissed by remember(presentation) { mutableStateOf(false) }
  var showNotesSheet by remember { mutableStateOf(false) }
  var notesDetent by remember { mutableStateOf(GlassSheetDetent.HALF) }

  if (presentation.slides.isEmpty()) {
    Box(
      modifier = modifier.fillMaxSize().viewerFocusBackdrop(paperMode).testTag("viewer_pptx_canvas"),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = stringResource(R.string.viewer_pptx_empty_deck),
        style = MaterialTheme.typography.bodyMedium,
        color = colorScheme.onSurfaceVariant,
      )
    }
    return
  }

  val pagerState =
    rememberPagerState(
      initialPage = currentSlideIndex.coerceIn(0, presentation.slides.lastIndex),
      pageCount = { presentation.slides.size },
    )
  val thumbListState = rememberLazyListState()

  LaunchedEffect(pagerState) {
    snapshotFlow { pagerState.currentPage }
      .distinctUntilChanged()
      .collect { page ->
        onSlideChanged(page)
        thumbListState.animateScrollToItem(page)
      }
  }

  LaunchedEffect(currentHitIndex, searchHits) {
    val active = searchHits.getOrNull(currentHitIndex) ?: return@LaunchedEffect
    if (active.primaryIndex in presentation.slides.indices && active.primaryIndex != pagerState.currentPage) {
      pagerState.animateScrollToPage(active.primaryIndex)
    }
  }

  val hitsBySlideAndElement = remember(searchHits) {
    searchHits.withIndex().groupBy(
      keySelector = { it.value.primaryIndex to it.value.secondaryIndex },
      valueTransform = { it.index to it.value },
    )
  }

  val activeSlide = presentation.slides[pagerState.currentPage.coerceIn(0, presentation.slides.lastIndex)]

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .viewerFocusBackdrop(paperMode)
        .testTag("viewer_pptx_canvas"),
  ) {
    Column(
      modifier = Modifier.fillMaxSize().padding(top = topContentPadding + 4.dp),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      if (presentation.hasUnsupportedContent && !bannerDismissed) {
        ViewerUnsupportedContentBanner(
          visible = true,
          onDismiss = { bannerDismissed = true },
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
      }

      // Main Slide Pager
      HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 1,
        contentPadding = PaddingValues(horizontal = 16.dp),
        pageSpacing = 14.dp,
        modifier =
          Modifier.weight(1f)
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures(onTap = { onToggleChrome() }) },
      ) { slideIdx ->
        val slide = presentation.slides[slideIdx]
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          PptxSlideCanvasCard(
            slide = slide,
            aspectRatio = presentation.aspectRatio,
            isThumbnail = false,
            hitsProvider = { elIdx -> hitsBySlideAndElement[slideIdx to elIdx].orEmpty() },
            activeGlobalHitIndex = currentHitIndex,
            modifier =
              Modifier.widthIn(max = 760.dp)
                .fillMaxWidth()
                .shadow(12.dp, RoundedCornerShape(12.dp), clip = false)
                .testTag("pptx_slide_${slideIdx + 1}"),
          )
        }
      }

      // Bottom Slide Strip + Speaker Notes trigger
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Row(
          modifier = Modifier.widthIn(max = 660.dp).fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          val hasNotes = activeSlide.speakerNotes.isNotBlank()
          ViewerSolidSurface(
            cornerRadius = 20.dp,
            shape = CircleShape,
            emphasized = hasNotes,
            shadowElevation = 6.dp,
            onClick = { showNotesSheet = true },
            clickRole = Role.Button,
            modifier =
              Modifier.defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
                .testTag("pptx_speaker_notes_button"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.SpeakerNotes,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = stringResource(R.string.viewer_pptx_notes_button),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
              )
            }
          }
        }

        ViewerSolidSurface(
          cornerRadius = 22.dp,
          shadowElevation = 10.dp,
          modifier = Modifier.widthIn(max = 660.dp).fillMaxWidth().testTag("pptx_thumbnail_strip"),
        ) {
          LazyRow(
            state = thumbListState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            itemsIndexed(presentation.slides, key = { idx, _ -> "slide_thumb_$idx" }) { idx, slide ->
              val isActive = idx == pagerState.currentPage
              val borderColor by
                animateColorAsState(
                  targetValue = if (isActive) colorScheme.primary else colorScheme.outlineVariant,
                  label = "pptx_thumb_border_$idx",
                )
              val scale by
                animateFloatAsState(
                  targetValue = if (isActive) 1.06f else 0.96f,
                  animationSpec = if (motion) spring(dampingRatio = 0.72f, stiffness = 460f) else snap(),
                  label = "pptx_thumb_scale_$idx",
                )
              Box(
                modifier =
                  Modifier.width(84.dp)
                    .aspectRatio(presentation.aspectRatio)
                    .graphicsLayer {
                      scaleX = scale
                      scaleY = scale
                    }
                    .clip(RoundedCornerShape(8.dp))
                    .border(if (isActive) 2.5.dp else 1.dp, borderColor, RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) {
                      haptics.segmentTick()
                      scope.launch { pagerState.animateScrollToPage(idx) }
                    }
                    .semantics { selected = isActive }
                    .testTag("pptx_thumb_${idx + 1}"),
              ) {
                PptxSlideCanvasCard(
                  slide = slide,
                  aspectRatio = presentation.aspectRatio,
                  isThumbnail = true,
                  hitsProvider = { emptyList() },
                  activeGlobalHitIndex = -1,
                  modifier = Modifier.fillMaxSize(),
                )
                Box(
                  modifier =
                    Modifier.align(Alignment.BottomEnd)
                      .padding(3.dp)
                      .clip(CircleShape)
                      .background(if (isActive) colorScheme.primary else colorScheme.surfaceVariant.copy(alpha = 0.92f))
                      .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                  Text(
                    text = stringResource(R.string.viewer_number_format, idx + 1),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = if (isActive) colorScheme.onPrimary else colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }

    // Speaker Notes bottom sheet
    if (showNotesSheet) {
      BackHandler { showNotesSheet = false }
    }
    GlassBottomSheet(
      visible = showNotesSheet,
      detent = notesDetent,
      onDetentChange = { notesDetent = it },
      onDismiss = { showNotesSheet = false },
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.viewer_pptx_notes_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.viewer_slide_subtitle_format, activeSlide.index + 1, presentation.slides.size),
            style = MaterialTheme.typography.labelMedium,
            color = colorScheme.primary,
          )
        }
        TextButton(
          onClick = { showNotesSheet = false },
          modifier = Modifier.defaultMinSize(minWidth = 56.dp, minHeight = PrismDimens.TouchTargetMin),
        ) {
          Text(stringResource(R.string.viewer_options_done))
        }
      }
      Spacer(Modifier.height(10.dp))
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
            .testTag("pptx_speaker_notes_content"),
      ) {
        Text(
          text = activeSlide.speakerNotes.ifBlank { stringResource(R.string.viewer_pptx_notes_empty) },
          style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
          color = if (activeSlide.speakerNotes.isNotBlank()) colorScheme.onSurface else colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun PptxSlideCanvasCard(
  slide: PptxSlide,
  aspectRatio: Float,
  isThumbnail: Boolean,
  hitsProvider: (Int) -> List<Pair<Int, StructuredSearchHit>>,
  activeGlobalHitIndex: Int,
  modifier: Modifier = Modifier,
) {
  val slideBg = slide.backgroundColorArgb?.let { Color(it) } ?: Color.White
  val isDarkBg = (slideBg.red * 0.299f + slideBg.green * 0.587f + slideBg.blue * 0.114f) < 0.45f
  val defaultInk = if (isDarkBg) Color(0xFFF8FAFC) else Color(0xFF111827)
  val density = LocalDensity.current

  BoxWithConstraints(
    modifier =
      modifier
        .aspectRatio(aspectRatio)
        .clip(RoundedCornerShape(if (isThumbnail) 6.dp else 12.dp))
        .background(slideBg)
        .border(BorderStroke(1.dp, Color(0x28000000)), RoundedCornerShape(if (isThumbnail) 6.dp else 12.dp)),
  ) {
    val wDp = maxWidth
    val hDp = maxHeight
    val fontScale = (with(density) { wDp.toPx() } / 960f).coerceIn(if (isThumbnail) 0.14f else 0.42f, 1.35f)

    slide.elements.forEachIndexed { elIdx, el ->
      val leftDp = wDp * el.xNorm
      val topDp = hDp * el.yNorm
      val boxW = (wDp * el.widthNorm).coerceAtLeast(8.dp)
      val boxH = (hDp * el.heightNorm).coerceAtLeast(6.dp)
      val elMod = Modifier.offset(x = leftDp, y = topDp).size(width = boxW, height = boxH)

      when (el) {
        is PptxElement.ImageBox -> {
          val defaultSlideImgCd = stringResource(R.string.viewer_pptx_slide_image_cd)
          Image(
            bitmap = el.bitmap.asImageBitmap(),
            contentDescription = if (isThumbnail) null else el.description.ifBlank { defaultSlideImgCd },
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            modifier = elMod,
          )
        }

        is PptxElement.BasicShape -> {
          Box(modifier = elMod, contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
              val fill = el.fillColorArgb?.let { Color(it) }
              val stroke = el.strokeColorArgb?.let { Color(it) } ?: if (fill == null) defaultInk.copy(alpha = 0.5f) else null
              val strokeWidth = if (isThumbnail) 1.dp.toPx() else 2.dp.toPx()
              drawPptxBasicShape(el.kind, fill, stroke, strokeWidth, size)
            }
            if (el.paragraphs.isNotEmpty() && !isThumbnail) {
              PptxParagraphsText(
                paragraphs = el.paragraphs,
                defaultInk = defaultInk,
                fontScale = fontScale,
                hits = hitsProvider(elIdx),
                activeGlobalHitIndex = activeGlobalHitIndex,
                modifier = Modifier.padding(6.dp),
              )
            }
          }
        }

        is PptxElement.TextBox -> {
          Box(
            modifier =
              elMod
                .then(el.fillColorArgb?.let { Modifier.background(Color(it), RoundedCornerShape(4.dp)) } ?: Modifier)
                .then(el.strokeColorArgb?.let { Modifier.border(1.dp, Color(it), RoundedCornerShape(4.dp)) } ?: Modifier)
                .padding(if (isThumbnail) 1.dp else 4.dp),
          ) {
            PptxParagraphsText(
              paragraphs = el.paragraphs,
              defaultInk = defaultInk,
              fontScale = fontScale,
              hits = if (isThumbnail) emptyList() else hitsProvider(elIdx),
              activeGlobalHitIndex = activeGlobalHitIndex,
              maxLines = if (isThumbnail) 2 else Int.MAX_VALUE,
            )
          }
        }
      }
    }
  }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPptxBasicShape(
  kind: PptxShapeKind,
  fill: Color?,
  stroke: Color?,
  strokeWidth: Float,
  sz: Size,
) {
  val strokeStyle = Stroke(width = strokeWidth)
  when (kind) {
    PptxShapeKind.RECTANGLE -> {
      if (fill != null) drawRect(color = fill, size = sz)
      if (stroke != null) drawRect(color = stroke, size = sz, style = strokeStyle)
    }
    PptxShapeKind.ROUND_RECT -> {
      val r = CornerRadius(minOf(sz.width, sz.height) * 0.16f)
      if (fill != null) drawRoundRect(color = fill, size = sz, cornerRadius = r)
      if (stroke != null) drawRoundRect(color = stroke, size = sz, cornerRadius = r, style = strokeStyle)
    }
    PptxShapeKind.ELLIPSE -> {
      if (fill != null) drawOval(color = fill, size = sz)
      if (stroke != null) drawOval(color = stroke, size = sz, style = strokeStyle)
    }
    PptxShapeKind.TRIANGLE -> {
      val p = Path().apply {
        moveTo(sz.width * 0.5f, 0f)
        lineTo(sz.width, sz.height)
        lineTo(0f, sz.height)
        close()
      }
      if (fill != null) drawPath(p, color = fill)
      if (stroke != null) drawPath(p, color = stroke, style = strokeStyle)
    }
    PptxShapeKind.DIAMOND -> {
      val p = Path().apply {
        moveTo(sz.width * 0.5f, 0f)
        lineTo(sz.width, sz.height * 0.5f)
        lineTo(sz.width * 0.5f, sz.height)
        lineTo(0f, sz.height * 0.5f)
        close()
      }
      if (fill != null) drawPath(p, color = fill)
      if (stroke != null) drawPath(p, color = stroke, style = strokeStyle)
    }
    PptxShapeKind.LINE -> {
      drawLine(
        color = stroke ?: fill ?: Color(0xFF334155),
        start = Offset(0f, sz.height * 0.5f),
        end = Offset(sz.width, sz.height * 0.5f),
        strokeWidth = strokeWidth,
      )
    }
    PptxShapeKind.RIGHT_ARROW -> {
      val p = Path().apply {
        moveTo(0f, sz.height * 0.25f)
        lineTo(sz.width * 0.65f, sz.height * 0.25f)
        lineTo(sz.width * 0.65f, 0f)
        lineTo(sz.width, sz.height * 0.5f)
        lineTo(sz.width * 0.65f, sz.height)
        lineTo(sz.width * 0.65f, sz.height * 0.75f)
        lineTo(0f, sz.height * 0.75f)
        close()
      }
      if (fill != null) drawPath(p, color = fill)
      if (stroke != null) drawPath(p, color = stroke, style = strokeStyle)
    }
    PptxShapeKind.LEFT_ARROW -> {
      val p = Path().apply {
        moveTo(sz.width, sz.height * 0.25f)
        lineTo(sz.width * 0.35f, sz.height * 0.25f)
        lineTo(sz.width * 0.35f, 0f)
        lineTo(0f, sz.height * 0.5f)
        lineTo(sz.width * 0.35f, sz.height)
        lineTo(sz.width * 0.35f, sz.height * 0.75f)
        lineTo(sz.width, sz.height * 0.75f)
        close()
      }
      if (fill != null) drawPath(p, color = fill)
      if (stroke != null) drawPath(p, color = stroke, style = strokeStyle)
    }
  }
}

@Composable
private fun PptxParagraphsText(
  paragraphs: List<PptxParagraph>,
  defaultInk: Color,
  fontScale: Float,
  hits: List<Pair<Int, StructuredSearchHit>>,
  activeGlobalHitIndex: Int,
  modifier: Modifier = Modifier,
  maxLines: Int = Int.MAX_VALUE,
) {
  val annotated =
    remember(paragraphs, defaultInk, fontScale, hits, activeGlobalHitIndex) {
      buildAnnotatedString {
        var cursor = 0
        paragraphs.forEachIndexed { pIdx, p ->
          if (pIdx > 0) {
            append("\n")
            cursor++
          }
          val prefix = if (p.isBullet) "• " else ""
          if (prefix.isNotEmpty()) {
            append(prefix)
            cursor += prefix.length
          }
          for (run in p.runs) {
            val start = cursor
            append(run.text)
            val end = cursor + run.text.length
            cursor = end
            addStyle(
              style =
                SpanStyle(
                  fontWeight = if (run.bold) FontWeight.Bold else null,
                  fontStyle = if (run.italic) FontStyle.Italic else null,
                  fontSize = (run.fontSizePt * fontScale).coerceIn(4f, 38f).sp,
                  color = run.colorArgb?.let { Color(it) } ?: defaultInk,
                ),
              start = start,
              end = end,
            )
          }
        }
        // Apply search highlights mapped over plainText (offset adjusted for bullets if needed)
        val totalLen = length
        hits.forEach { (globalIdx, hit) ->
          val s = hit.charRange.first.coerceIn(0, totalLen)
          val e = (hit.charRange.last + 1).coerceIn(s, totalLen)
          if (e > s) {
            addStyle(
              style =
                SpanStyle(
                  background = if (globalIdx == activeGlobalHitIndex) SearchMatchOrangeBg else SearchMatchYellowBg,
                  color = Color(0xFF111827),
                ),
              start = s,
              end = e,
            )
          }
        }
      }
    }

  val firstAlign =
    when {
      paragraphs.firstOrNull()?.alignCenter == true -> TextAlign.Center
      paragraphs.firstOrNull()?.alignRight == true -> TextAlign.End
      else -> TextAlign.Start
    }

  Text(
    text = annotated,
    textAlign = firstAlign,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier.fillMaxWidth(),
  )
}

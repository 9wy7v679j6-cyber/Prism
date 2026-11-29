package com.prism.docs.feature.viewer

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens
import kotlin.math.roundToInt

/**
 * Floating solid bottom thumbnail strip rendering real lazy PDF page bitmaps via
 * [PdfDocumentController]. Auto-centers the active page smoothly whenever scrolled,
 * scrubbed, or jumped via search/outline, and highlights bookmarked and annotated pages.
 */
@Composable
internal fun ViewerThumbnailStripBar(
  pageCount: Int,
  currentPage: Int,
  bookmarkedPages: Set<Int>,
  pdfController: PdfDocumentController,
  paperMode: ReaderPaperMode,
  isScrubbing: Boolean,
  onSelectPage: (Int) -> Unit,
  modifier: Modifier = Modifier,
  annotatedPages: Set<Int> = emptySet(),
) {
  if (pageCount <= 0) return
  ViewerSolidSurface(
    cornerRadius = 24.dp,
    shadowElevation = 10.dp,
    modifier = modifier.fillMaxWidth().testTag("glass_page_thumbnail_strip"),
  ) {
    ViewerThumbnailStripRow(
      pageCount = pageCount,
      currentPage = currentPage,
      bookmarkedPages = bookmarkedPages,
      annotatedPages = annotatedPages,
      pdfController = pdfController,
      paperMode = paperMode,
      isScrubbing = isScrubbing,
      onSelectPage = onSelectPage,
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

@Composable
internal fun ViewerThumbnailStripRow(
  pageCount: Int,
  currentPage: Int,
  bookmarkedPages: Set<Int>,
  annotatedPages: Set<Int>,
  pdfController: PdfDocumentController,
  paperMode: ReaderPaperMode,
  isScrubbing: Boolean,
  onSelectPage: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (pageCount <= 0) return
  val colorScheme = MaterialTheme.colorScheme
  val motion = LocalGlassMotion.current
  val haptics = rememberPrismHaptics()
  val rowState = rememberLazyListState()
  val density = LocalDensity.current

  LaunchedEffect(currentPage, pageCount, isScrubbing) {
    if (currentPage in 0 until pageCount) {
      val info = rowState.layoutInfo
      val centerPx = (info.viewportSize.width / 2 - with(density) { 24.dp.toPx() }).roundToInt().coerceAtLeast(0)
      if (!motion || isScrubbing) {
        rowState.scrollToItem(currentPage, scrollOffset = -centerPx)
      } else {
        rowState.animateScrollToItem(currentPage, scrollOffset = -centerPx)
      }
    }
  }

  LazyRow(
    state = rowState,
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier = modifier,
  ) {
    items(count = pageCount, key = { it }) { pageIdx ->
      val pageNumber = pageIdx + 1
      val isActive = pageIdx == currentPage
      val isBookmarked = pageIdx in bookmarkedPages
      val hasAnnotations = pageIdx in annotatedPages
      val pageItemCd = stringResource(R.string.viewer_page_subtitle_format, pageNumber, pageCount)
      val borderColor by
        animateColorAsState(
          targetValue = if (isActive) colorScheme.primary else colorScheme.outlineVariant,
          label = "viewer_thumb_border_$pageIdx",
        )
      val thumbScale by
        animateFloatAsState(
          targetValue = if (isActive) 1.09f else 0.96f,
          animationSpec = if (motion) spring(dampingRatio = 0.68f, stiffness = 460f) else snap(),
          label = "viewer_thumb_scale_$pageIdx",
        )
      val thumbAlpha by
        animateFloatAsState(
          targetValue = if (isActive) 1f else 0.88f,
          animationSpec = if (motion) tween(160) else snap(),
          label = "viewer_thumb_alpha_$pageIdx",
        )

      val thumbBitmap by
        produceState<Bitmap?>(initialValue = pdfController.peekCachedThumbnail(pageIdx), pageIdx, pdfController) {
          value = pdfController.peekCachedThumbnail(pageIdx) ?: pdfController.renderThumbnail(pageIdx)
        }

      Box(
        modifier =
          Modifier.size(width = 50.dp, height = 68.dp)
            .defaultMinSize(PrismDimens.TouchTargetMin, PrismDimens.TouchTargetMin)
            .graphicsLayer {
              scaleX = thumbScale
              scaleY = thumbScale
              alpha = thumbAlpha
            }
            .clip(RoundedCornerShape(10.dp))
            .background(paperSurfaceColor(paperMode))
            .border(
              width = if (isActive) 2.5.dp else 1.dp,
              color = borderColor,
              shape = RoundedCornerShape(10.dp),
            )
            .clickable(
              interactionSource = remember { MutableInteractionSource() },
              indication = ripple(color = colorScheme.primary),
              role = Role.Button,
              onClick = {
                haptics.segmentTick()
                onSelectPage(pageIdx)
              },
            )
            .semantics {
              selected = isActive
              contentDescription = pageItemCd
            }
            .testTag("thumbnail_page_$pageNumber"),
        contentAlignment = Alignment.Center,
      ) {
        val bmp = thumbBitmap
        if (bmp != null) {
          Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            colorFilter = paperModeColorFilter(paperMode),
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            repeat(4) { lineIdx ->
              Box(
                modifier =
                  Modifier.fillMaxWidth(if (lineIdx == 3) 0.55f else 0.88f)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(colorScheme.onSurfaceVariant.copy(alpha = 0.22f)),
              )
            }
          }
        }
        if (hasAnnotations) {
          Box(
            modifier =
              Modifier.align(Alignment.TopStart)
                .padding(4.dp)
                .size(width = 14.dp, height = 5.dp)
                .clip(CircleShape)
                .background(Color(0xFFFACC15)),
          )
        }
        if (isBookmarked) {
          Box(
            modifier =
              Modifier.align(Alignment.TopEnd)
                .padding(3.dp)
                .size(13.dp)
                .clip(CircleShape)
                .background(colorScheme.primary),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.Bookmark,
              contentDescription = null,
              tint = colorScheme.onPrimary,
              modifier = Modifier.size(8.dp),
            )
          }
        }
        Box(
          modifier =
            Modifier.align(Alignment.BottomEnd)
              .padding(3.dp)
              .clip(CircleShape)
              .background(
                if (isActive) colorScheme.primary
                else colorScheme.surfaceVariant.copy(alpha = 0.94f),
              )
              .padding(horizontal = 5.dp, vertical = 1.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = stringResource(R.string.viewer_number_format, pageNumber),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = if (isActive) colorScheme.onPrimary else colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
      }
    }
  }
}

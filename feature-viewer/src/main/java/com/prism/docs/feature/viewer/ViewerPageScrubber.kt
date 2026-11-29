package com.prism.docs.feature.viewer

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import kotlin.math.roundToInt

/**
 * Right-edge solid scrubber track that reads [continuousPageState] directly inside `graphicsLayer`
 * and `drawBehind` for zero-recomposition 120fps tracking during PDF scroll, displays a live page
 * pill while scrolling, and pops open a rich solid preview card (with miniature thumbnail, page/%,
 * and chapter name) while dragging with haptic ticks per page.
 */
@Composable
internal fun ViewerRightEdgeScrubber(
  pageCount: Int,
  currentPage: Int,
  continuousPageState: State<Float>,
  pdfController: PdfDocumentController,
  paperMode: ReaderPaperMode,
  currentChapter: String?,
  isActivelyScrolling: Boolean,
  isBookmarked: Boolean,
  onSelectPage: (Int) -> Unit,
  onScrubbingChanged: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (pageCount <= 1) return
  val colorScheme = MaterialTheme.colorScheme
  val motion = LocalGlassMotion.current
  val haptics = rememberPrismHaptics()
  val density = LocalDensity.current

  var isDragging by remember { mutableStateOf(false) }
  var dragFraction by remember { mutableFloatStateOf(0f) }

  val handleWidth by
    animateDpAsState(
      targetValue = when {
        isDragging -> 32.dp
        isActivelyScrolling -> 28.dp
        else -> 24.dp
      },
      animationSpec = if (motion) spring(dampingRatio = 0.70f, stiffness = 440f) else snap(),
      label = "scrubber_handle_width",
    )

  val handleScale by
    animateFloatAsState(
      targetValue = if (isDragging) 1.08f else 1f,
      animationSpec = if (motion) spring(dampingRatio = 0.65f, stiffness = 440f) else snap(),
      label = "scrubber_handle_scale",
    )

  val railColor by
    animateColorAsState(
      targetValue =
        if (isDragging || isActivelyScrolling) colorScheme.primary.copy(alpha = 0.28f)
        else colorScheme.outlineVariant,
      label = "scrubber_rail_color",
    )

  val latestPageCount by rememberUpdatedState(pageCount)
  val latestOnSelectPage by rememberUpdatedState(onSelectPage)
  val latestOnScrubbingChanged by rememberUpdatedState(onScrubbingChanged)
  val scrubberCd = stringResource(R.string.viewer_scrubber_cd)
  val percentInt = ((currentPage.toFloat() / (pageCount - 1).coerceAtLeast(1)) * 100f).roundToInt().coerceIn(0, 100)

  BoxWithConstraints(
    modifier = modifier.fillMaxHeight().widthIn(min = 56.dp),
    contentAlignment = Alignment.TopEnd,
  ) {
    val trackHeightPx = with(density) { (maxHeight - 44.dp).coerceAtLeast(48.dp).toPx() }
    val thumbSizePx = with(density) { 44.dp.toPx() }
    val usableSpan = (trackHeightPx - thumbSizePx).coerceAtLeast(1f)
    val maxBubbleY = (usableSpan - with(density) { 44.dp.toPx() }).coerceAtLeast(0f)

    fun currentFraction(): Float {
      return if (isDragging) {
        dragFraction
      } else {
        (continuousPageState.value / (pageCount - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
      }
    }

    // Compact live floating page pill while actively scrolling (before user grabs scrubber)
    AnimatedVisibility(
      visible = isActivelyScrolling && !isDragging,
      enter =
        if (motion) fadeIn(tween(110)) + scaleIn(initialScale = 0.85f)
        else EnterTransition.None,
      exit =
        if (motion) fadeOut(tween(160)) + scaleOut(targetScale = 0.85f)
        else ExitTransition.None,
      modifier =
        Modifier.align(Alignment.TopEnd)
          .graphicsLayer {
            translationX = -with(density) { 46.dp.toPx() }
            translationY = (currentFraction() * usableSpan + thumbSizePx * 0.12f).coerceIn(0f, usableSpan)
          },
    ) {
      ViewerSolidSurface(
        cornerRadius = 16.dp,
        shape = CircleShape,
        emphasized = true,
        shadowElevation = 6.dp,
      ) {
        Text(
          text = stringResource(R.string.viewer_number_format, currentPage + 1),
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
          color = colorScheme.onPrimaryContainer,
          modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
        )
      }
    }

    // Rich solid floating preview card with miniature page thumbnail while dragging scrubber
    AnimatedVisibility(
      visible = isDragging,
      enter =
        if (motion) fadeIn(tween(90)) + scaleIn(initialScale = 0.88f)
        else EnterTransition.None,
      exit =
        if (motion) fadeOut(tween(120)) + scaleOut(targetScale = 0.88f)
        else ExitTransition.None,
      modifier =
        Modifier.align(Alignment.TopEnd)
          .graphicsLayer {
            translationX = -with(density) { 54.dp.toPx() }
            translationY = (currentFraction() * usableSpan).coerceIn(0f, maxBubbleY)
          },
    ) {
      val previewThumb by
        produceState<Bitmap?>(
          initialValue = pdfController.peekCachedThumbnail(currentPage),
          currentPage,
          pdfController,
        ) {
          value = pdfController.peekCachedThumbnail(currentPage) ?: pdfController.renderThumbnail(currentPage)
        }

      ViewerSolidSurface(
        cornerRadius = 20.dp,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 12.dp,
        modifier = Modifier.testTag("viewer_scrubber_bubble"),
      ) {
        Row(
          modifier = Modifier.padding(10.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // Miniature crisp live page preview
          Box(
            modifier =
              Modifier.size(width = 40.dp, height = 54.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(paperSurfaceColor(paperMode))
                .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
          ) {
            val bmp = previewThumb
            if (bmp != null) {
              Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                colorFilter = paperModeColorFilter(paperMode),
                modifier = Modifier.fillMaxSize(),
              )
            }
          }

          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = stringResource(R.string.viewer_page_subtitle_format, currentPage + 1, pageCount),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = colorScheme.onSurface,
                maxLines = 1,
              )
              Box(
                modifier =
                  Modifier.clip(CircleShape)
                    .background(colorScheme.primaryContainer)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
              ) {
                Text(
                  text = stringResource(R.string.viewer_page_percent_format, percentInt),
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                  color = colorScheme.onPrimaryContainer,
                )
              }
              if (isBookmarked) {
                Icon(
                  imageVector = Icons.Rounded.Bookmark,
                  contentDescription = null,
                  tint = colorScheme.primary,
                  modifier = Modifier.size(14.dp),
                )
              }
            }
            if (!currentChapter.isNullOrBlank()) {
              Text(
                text = currentChapter,
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
              )
            }
            Box(
              modifier =
                Modifier.width(110.dp)
                  .height(4.dp)
                  .clip(CircleShape)
                  .background(colorScheme.surfaceVariant),
            ) {
              Box(
                modifier =
                  Modifier.fillMaxWidth(currentFraction().coerceIn(0.04f, 1f))
                    .fillMaxHeight()
                    .background(colorScheme.primary),
              )
            }
          }
        }
      }
    }

    // Vertical touch-safe scrubber rail + solid handle
    Box(
      modifier =
        Modifier.width(48.dp)
          .fillMaxHeight()
          .semantics { contentDescription = scrubberCd }
          .pointerInput(pageCount) {
            var lastTickPage = -1
            detectVerticalDragGestures(
              onDragStart = { offset ->
                isDragging = true
                latestOnScrubbingChanged(true)
                val f = ((offset.y - thumbSizePx * 0.5f) / usableSpan).coerceIn(0f, 1f)
                dragFraction = f
                val target = (f * (latestPageCount - 1)).roundToInt().coerceIn(0, latestPageCount - 1)
                lastTickPage = target
                haptics.dragStart()
                latestOnSelectPage(target)
              },
              onDragEnd = {
                isDragging = false
                latestOnScrubbingChanged(false)
              },
              onDragCancel = {
                isDragging = false
                latestOnScrubbingChanged(false)
              },
              onVerticalDrag = { change, _ ->
                change.consume()
                val f = ((change.position.y - thumbSizePx * 0.5f) / usableSpan).coerceIn(0f, 1f)
                dragFraction = f
                val target = (f * (latestPageCount - 1)).roundToInt().coerceIn(0, latestPageCount - 1)
                if (target != lastTickPage) {
                  lastTickPage = target
                  haptics.segmentTick()
                  latestOnSelectPage(target)
                }
              },
            )
          }
          .testTag("viewer_page_scrubber"),
      contentAlignment = Alignment.TopEnd,
    ) {
      // Track rail with active continuous progress fill (drawn in draw phase)
      Box(
        modifier =
          Modifier.align(Alignment.CenterEnd)
            .padding(end = 10.dp)
            .width(5.dp)
            .fillMaxHeight()
            .clip(CircleShape)
            .background(railColor)
            .drawBehind {
              val f = currentFraction()
              drawRoundRect(
                color = colorScheme.primary,
                topLeft = Offset.Zero,
                size = Size(size.width, (size.height * f).coerceAtLeast(6f)),
                cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
              )
            },
      )

      // Solid elevated drag handle pill (positioned in graphicsLayer for zero recomposition)
      ViewerSolidSurface(
        cornerRadius = 16.dp,
        shape = CircleShape,
        emphasized = isDragging || isActivelyScrolling,
        shadowElevation = 6.dp,
        modifier =
          Modifier.align(Alignment.TopEnd)
            .padding(end = 2.dp)
            .graphicsLayer {
              translationY = currentFraction() * usableSpan
              scaleX = handleScale
              scaleY = handleScale
            }
            .size(width = handleWidth, height = 44.dp),
      ) {
        Column(
          modifier = Modifier.align(Alignment.Center),
          verticalArrangement = Arrangement.spacedBy(3.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          repeat(3) {
            Box(
              modifier =
                Modifier.width(10.dp)
                  .height(2.dp)
                  .clip(CircleShape)
                  .background(
                    if (isDragging || isActivelyScrolling) colorScheme.onPrimaryContainer
                    else colorScheme.onSurfaceVariant,
                  ),
            )
          }
        }
      }
    }
  }
}

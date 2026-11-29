package com.prism.docs.feature.viewer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens
import kotlin.math.roundToInt

/**
 * Solid high-contrast floating viewer top bar with scroll-driven morphing choreography:
 * - Renders 100% opaque Material 3 surfaces (zero translucent blur bleed over PDF text).
 * - Smoothly tracks scroll progress (`collapseProgress` 0f..1f) without ghost overlap so downward
 *   scrolling folds the expanded bar into compact solid corner pills while `continuousPageState`
 *   drives the live reading progress underline in the draw phase (zero recomposition).
 */
@Composable
internal fun ViewerCollapsingTopBar(
  title: String,
  subtitle: String,
  compactPageText: String,
  pageCount: Int,
  currentPage: Int,
  collapseProgress: Float,
  continuousPageState: State<Float>,
  currentChapter: String?,
  liveZoomState: State<Float>,
  isActivelyScrolling: Boolean,
  isSearchActive: Boolean,
  isBookmarked: Boolean,
  showRotateAction: Boolean,
  onNavigateBack: () -> Unit,
  onExpandFromMinimized: () -> Unit,
  onOpenOutline: () -> Unit,
  onToggleSearch: () -> Unit,
  onShare: () -> Unit,
  onRotateImage: () -> Unit,
  onOpenOptions: () -> Unit,
  onResetZoom: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  val motion = LocalGlassMotion.current
  val haptics = rememberPrismHaptics()

  val clampedCollapse = collapseProgress.coerceIn(0f, 1f)
  val isZoomed by remember(liveZoomState) { derivedStateOf { liveZoomState.value > 1.05f } }
  val minimizedPillPulse by
    animateFloatAsState(
      targetValue = if (isActivelyScrolling) 1.05f else 1f,
      animationSpec = if (motion) spring(dampingRatio = 0.62f, stiffness = 460f) else snap(),
      label = "viewer_min_pill_pulse",
    )

  val progressTrackColor = colorScheme.primary.copy(alpha = 0.16f)
  val progressFillColor = colorScheme.primary
  val percentInt =
    if (pageCount > 1) ((currentPage.toFloat() / (pageCount - 1).toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    else if (pageCount == 1) 100 else 0

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Box(modifier = Modifier.fillMaxWidth()) {
      // Full Solid Top Bar (folds smoothly upward & fades out cleanly by 0.46f)
      if (clampedCollapse < 0.48f) {
        val expAlpha = (1f - clampedCollapse / 0.46f).coerceIn(0f, 1f)
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .graphicsLayer {
                alpha = expAlpha
                translationY = -clampedCollapse * 28.dp.toPx()
                val s = 1f - clampedCollapse * 0.12f
                scaleX = s
                scaleY = s
              }
              .testTag("viewer_expanded_top_bar"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          // Left solid Back orb
          ViewerSolidSurface(
            cornerRadius = 24.dp,
            shape = CircleShape,
            shadowElevation = 8.dp,
            onClick = onNavigateBack,
            clickRole = Role.Button,
            modifier =
              Modifier.size(PrismDimens.TouchTargetMin)
                .defaultMinSize(PrismDimens.TouchTargetMin, PrismDimens.TouchTargetMin)
                .testTag("viewer_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.viewer_back_cd),
              tint = colorScheme.onSurface,
              modifier = Modifier.align(Alignment.Center).size(21.dp),
            )
          }

          // Centered solid Title + animated Page/Chapter subtitle + continuous reading progress track
          ViewerSolidSurface(
            cornerRadius = 24.dp,
            shape = CircleShape,
            shadowElevation = 8.dp,
            onClick = onOpenOutline,
            clickRole = Role.Button,
            modifier =
              Modifier.weight(1f)
                .height(PrismDimens.TouchTargetMin)
                .testTag("viewer_title_pill"),
          ) {
            Box(
              modifier =
                Modifier.fillMaxSize().drawBehind {
                  if (pageCount > 0) {
                    val liveFraction =
                      if (pageCount > 1) {
                        (continuousPageState.value / (pageCount - 1).toFloat()).coerceIn(0f, 1f)
                      } else 1f
                    val barHeight = 3.dp.toPx()
                    val y = size.height - barHeight
                    drawRect(
                      color = progressTrackColor,
                      topLeft = Offset(0f, y),
                      size = Size(size.width, barHeight),
                    )
                    drawRect(
                      color = progressFillColor,
                      topLeft = Offset(0f, y),
                      size = Size(size.width * liveFraction, barHeight),
                    )
                  }
                },
            ) {
              Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
              ) {
                Text(
                  text = title,
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                  color = colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  textAlign = TextAlign.Center,
                )
                val fullSubtitle =
                  if (!currentChapter.isNullOrBlank()) {
                    stringResource(R.string.viewer_subtitle_chapter_format, subtitle, currentChapter)
                  } else {
                    subtitle
                  }
                AnimatedContent(
                  targetState = fullSubtitle,
                  transitionSpec = {
                    if (motion) {
                      (slideInVertically(tween(150)) { it / 2 } + fadeIn(tween(130)))
                        .togetherWith(slideOutVertically(tween(120)) { -it / 2 } + fadeOut(tween(100)))
                    } else {
                      EnterTransition.None togetherWith ExitTransition.None
                    }
                  },
                  label = "viewer_subtitle_roll",
                ) { displaySub ->
                  Text(
                    text = displaySub,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("viewer_page_subtitle"),
                  )
                }
              }
            }
          }

          // Right solid grouped action pill
          val actions =
            buildList {
              add(
                ViewerToolbarAction(
                  icon = Icons.Rounded.Search,
                  contentDescription = stringResource(R.string.viewer_search_cd),
                  testTag = "viewer_search_button",
                  active = isSearchActive,
                  onClick = onToggleSearch,
                )
              )
              if (showRotateAction) {
                add(
                  ViewerToolbarAction(
                    icon = Icons.Rounded.Rotate90DegreesCw,
                    contentDescription = stringResource(R.string.viewer_image_rotate_cd),
                    testTag = "viewer_rotate_button",
                    onClick = onRotateImage,
                  )
                )
              }
              add(
                ViewerToolbarAction(
                  icon = Icons.Rounded.Share,
                  contentDescription = stringResource(R.string.viewer_share_cd),
                  testTag = "viewer_share_button",
                  onClick = onShare,
                )
              )
              add(
                ViewerToolbarAction(
                  icon = Icons.Rounded.Tune,
                  contentDescription = stringResource(R.string.viewer_options_cd),
                  testTag = "viewer_options_button",
                  active = isBookmarked,
                  onClick = onOpenOptions,
                )
              )
            }
          ViewerSolidToolbarGroup(actions = actions)
        }
      }

      // Minimized high-contrast solid corner pills when scrolling down (clean handoff at 0.42f..1f)
      if (clampedCollapse > 0.42f) {
        val minProgress = ((clampedCollapse - 0.42f) / 0.58f).coerceIn(0f, 1f)
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .graphicsLayer {
                alpha = minProgress
                translationY = (1f - minProgress) * -14.dp.toPx()
                val s = 0.92f + 0.08f * minProgress
                scaleX = s
                scaleY = s
              }
              .testTag("viewer_minimized_top_bar"),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          ViewerSolidSurface(
            cornerRadius = 24.dp,
            shape = CircleShape,
            shadowElevation = 8.dp,
            onClick = {
              haptics.tap()
              onNavigateBack()
            },
            hapticOnClick = false,
            clickRole = Role.Button,
            modifier =
              Modifier.defaultMinSize(minWidth = PrismDimens.TouchTargetMin, minHeight = PrismDimens.TouchTargetMin)
                .size(PrismDimens.TouchTargetMin)
                .testTag("viewer_minimized_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.viewer_back_cd),
              tint = colorScheme.onSurface,
              modifier = Modifier.align(Alignment.Center).size(20.dp),
            )
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AnimatedVisibility(
              visible = isZoomed,
              enter =
                if (motion) scaleIn(initialScale = 0.85f) + fadeIn(tween(140))
                else EnterTransition.None,
              exit =
                if (motion) scaleOut(targetScale = 0.85f) + fadeOut(tween(110))
                else ExitTransition.None,
            ) {
              ViewerZoomResetPill(
                zoomState = liveZoomState,
                onResetZoom = onResetZoom,
              )
            }

            ViewerSolidSurface(
              cornerRadius = 24.dp,
              shape = CircleShape,
              shadowElevation = 8.dp,
              onClick = {
                haptics.tap()
                onExpandFromMinimized()
              },
              hapticOnClick = false,
              clickRole = Role.Button,
              modifier =
                Modifier.defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
                  .height(PrismDimens.TouchTargetMin)
                  .graphicsLayer {
                    scaleX = minimizedPillPulse
                    scaleY = minimizedPillPulse
                  }
                  .testTag("viewer_minimized_page_pill"),
            ) {
              Box(
                modifier =
                  Modifier.fillMaxHeight().drawBehind {
                    if (pageCount > 0) {
                      val liveFraction =
                        if (pageCount > 1) {
                          (continuousPageState.value / (pageCount - 1).toFloat()).coerceIn(0f, 1f)
                        } else 1f
                      val barHeight = 3.dp.toPx()
                      val y = size.height - barHeight
                      drawRect(
                        color = progressTrackColor,
                        topLeft = Offset(0f, y),
                        size = Size(size.width, barHeight),
                      )
                      drawRect(
                        color = progressFillColor,
                        topLeft = Offset(0f, y),
                        size = Size(size.width * liveFraction, barHeight),
                      )
                    }
                  },
              ) {
                Row(
                  modifier = Modifier.align(Alignment.Center).padding(horizontal = 14.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                  if (isBookmarked) {
                    Icon(
                      imageVector = Icons.Rounded.Bookmark,
                      contentDescription = null,
                      tint = colorScheme.primary,
                      modifier = Modifier.size(15.dp),
                    )
                  }
                  AnimatedContent(
                    targetState = compactPageText,
                    transitionSpec = {
                      if (motion) {
                        (slideInVertically(tween(130)) { it / 2 } + fadeIn(tween(110)))
                          .togetherWith(slideOutVertically(tween(100)) { -it / 2 } + fadeOut(tween(90)))
                      } else {
                        EnterTransition.None togetherWith ExitTransition.None
                      }
                    },
                    label = "viewer_compact_page_roll",
                  ) { pageLabel ->
                    Text(
                      text = pageLabel,
                      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                      color = colorScheme.onSurface,
                      maxLines = 1,
                    )
                  }
                  if (pageCount > 1) {
                    Box(
                      modifier =
                        Modifier.clip(CircleShape)
                          .background(colorScheme.primaryContainer)
                          .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                      Text(
                        text = stringResource(R.string.viewer_page_percent_format, percentInt),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colorScheme.onPrimaryContainer,
                        maxLines = 1,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }

    // Zoom reset pill when top bar is expanded and document is zoomed in
    if (clampedCollapse <= 0.42f && isZoomed && !isSearchActive) {
      Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        ViewerZoomResetPill(
          zoomState = liveZoomState,
          onResetZoom = onResetZoom,
        )
      }
    }
  }
}

@Composable
internal fun ViewerZoomResetPill(
  zoomState: State<Float>,
  onResetZoom: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()
  val resetCd = stringResource(R.string.viewer_reset_zoom_cd)
  val displayZoom by remember(zoomState) {
    derivedStateOf { (zoomState.value * 10f).roundToInt() / 10f }
  }

  ViewerSolidSurface(
    cornerRadius = 22.dp,
    shape = CircleShape,
    emphasized = true,
    shadowElevation = 8.dp,
    onClick = {
      haptics.segmentTick()
      onResetZoom()
    },
    hapticOnClick = false,
    clickRole = Role.Button,
    modifier =
      modifier
        .defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
        .height(44.dp)
        .semantics { contentDescription = resetCd }
        .testTag("viewer_zoom_reset_pill"),
  ) {
    Row(
      modifier = Modifier.align(Alignment.Center).padding(horizontal = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.ZoomOutMap,
        contentDescription = null,
        tint = colorScheme.onPrimaryContainer,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = stringResource(R.string.viewer_zoom_reset_format, displayZoom),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = colorScheme.onPrimaryContainer,
        maxLines = 1,
      )
    }
  }
}

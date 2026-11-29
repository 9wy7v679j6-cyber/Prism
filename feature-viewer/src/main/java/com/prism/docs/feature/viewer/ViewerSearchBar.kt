package com.prism.docs.feature.viewer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens

/**
 * Floating high-contrast in-document search bar with animated match counter ("2 of 7"),
 * previous/next navigation, and indexing progress bar for large documents.
 */
@Composable
internal fun ViewerSearchSolidBar(
  query: String,
  matchCount: Int,
  currentMatchIndex: Int,
  isSearching: Boolean,
  indexedPages: Int,
  totalPages: Int,
  onQueryChange: (String) -> Unit,
  onPrevMatch: () -> Unit,
  onNextMatch: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  val motion = LocalGlassMotion.current
  val haptics = rememberPrismHaptics()
  val focusRequester = remember { FocusRequester() }

  LaunchedEffect(Unit) {
    runCatching { focusRequester.requestFocus() }
  }

  val counterText =
    if (query.isBlank()) {
      ""
    } else if (matchCount == 0) {
      stringResource(R.string.viewer_search_no_matches)
    } else {
      stringResource(
        R.string.viewer_search_match_counter,
        (currentMatchIndex + 1).coerceIn(1, matchCount),
        matchCount,
      )
    }

  ViewerSolidSurface(
    cornerRadius = 24.dp,
    shadowElevation = 10.dp,
    modifier = modifier.fillMaxWidth().testTag("viewer_search_bar"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Search,
          contentDescription = null,
          tint = colorScheme.primary,
          modifier = Modifier.size(20.dp),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
          if (query.isEmpty()) {
            Text(
              text = stringResource(R.string.viewer_search_placeholder),
              style = MaterialTheme.typography.bodyMedium,
              color = colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colorScheme.onSurface),
            cursorBrush = SolidColor(colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onNextMatch() }),
            modifier =
              Modifier.fillMaxWidth()
                .focusRequester(focusRequester)
                .testTag("viewer_search_input"),
          )
        }
        if (counterText.isNotEmpty()) {
          AnimatedContent(
            targetState = counterText,
            transitionSpec = {
              if (motion) {
                (slideInVertically(tween(120)) { it / 2 } + fadeIn(tween(100)))
                  .togetherWith(slideOutVertically(tween(100)) { -it / 2 } + fadeOut(tween(80)))
              } else {
                EnterTransition.None togetherWith ExitTransition.None
              }
            },
            label = "viewer_search_counter_roll",
          ) { animatedCounter ->
            Box(
              modifier =
                Modifier.clip(CircleShape)
                  .background(
                    if (matchCount > 0) colorScheme.primaryContainer
                    else colorScheme.surfaceVariant,
                  )
                  .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
              Text(
                text = animatedCounter,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color =
                  if (matchCount > 0) colorScheme.onPrimaryContainer
                  else colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.testTag("viewer_search_counter"),
              )
            }
          }
        }
        IconButton(
          onClick = {
            haptics.tap()
            onPrevMatch()
          },
          enabled = matchCount > 0,
          modifier =
            Modifier.size(PrismDimens.TouchTargetMin)
              .defaultMinSize(PrismDimens.TouchTargetMin, PrismDimens.TouchTargetMin)
              .testTag("viewer_search_prev"),
        ) {
          Icon(
            imageVector = Icons.Rounded.KeyboardArrowUp,
            contentDescription = stringResource(R.string.viewer_search_prev_cd),
            tint = if (matchCount > 0) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
          )
        }
        IconButton(
          onClick = {
            haptics.tap()
            onNextMatch()
          },
          enabled = matchCount > 0,
          modifier =
            Modifier.size(PrismDimens.TouchTargetMin)
              .defaultMinSize(PrismDimens.TouchTargetMin, PrismDimens.TouchTargetMin)
              .testTag("viewer_search_next"),
        ) {
          Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = stringResource(R.string.viewer_search_next_cd),
            tint = if (matchCount > 0) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
          )
        }
        IconButton(
          onClick = {
            haptics.tap()
            onClose()
          },
          modifier =
            Modifier.size(PrismDimens.TouchTargetMin)
              .defaultMinSize(PrismDimens.TouchTargetMin, PrismDimens.TouchTargetMin)
              .testTag("viewer_search_close"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.viewer_search_close_cd),
            tint = colorScheme.onSurface,
          )
        }
      }

      if (isSearching && totalPages > 1) {
        val progress = (indexedPages.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
        LinearProgressIndicator(
          progress = { progress },
          modifier = Modifier.fillMaxWidth().height(2.5.dp).padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(4.dp))
      }
    }
  }
}

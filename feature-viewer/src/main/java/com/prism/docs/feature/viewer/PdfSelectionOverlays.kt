package com.prism.docs.feature.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens

@Composable
internal fun PdfScannedPageOcrChip(
  visible: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val motion = LocalGlassMotion.current
  AnimatedVisibility(
    visible = visible,
    enter =
      if (motion) slideInVertically(spring(dampingRatio = 0.8f, stiffness = 420f)) { it / 2 } + fadeIn(tween(150))
      else EnterTransition.None,
    exit =
      if (motion) slideOutVertically(tween(120)) { it / 2 } + fadeOut(tween(110))
      else ExitTransition.None,
    modifier = modifier,
  ) {
    ViewerSolidSurface(
      cornerRadius = 18.dp,
      shape = CircleShape,
      shadowElevation = 8.dp,
      onClick = onClick,
      clickRole = Role.Button,
      modifier =
        Modifier.defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
          .testTag("viewer_scanned_ocr_chip"),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.DocumentScanner,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = stringResource(R.string.viewer_scanned_ocr_chip),
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
    }
  }
}

@Composable
internal fun PdfSelectionFloatingToolbar(
  visible: Boolean,
  toolbarDragAlpha: Float,
  onCopySelection: () -> Unit,
  onHighlightSelection: () -> Unit,
  onShareSelection: () -> Unit,
  onSearchSelection: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val motion = LocalGlassMotion.current
  AnimatedVisibility(
    visible = visible,
    enter =
      if (motion) scaleIn(initialScale = 0.88f) + fadeIn(tween(140))
      else EnterTransition.None,
    exit =
      if (motion) scaleOut(targetScale = 0.88f) + fadeOut(tween(110))
      else ExitTransition.None,
    modifier = modifier.graphicsLayer { alpha = toolbarDragAlpha },
  ) {
    ViewerSolidSurface(
      cornerRadius = 24.dp,
      shape = CircleShape,
      shadowElevation = 10.dp,
      modifier = Modifier.testTag("viewer_selection_toolbar"),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        SelectionToolbarActionButton(
          icon = Icons.Rounded.ContentCopy,
          label = stringResource(R.string.viewer_selection_copy),
          testTag = "viewer_selection_copy",
          onClick = onCopySelection,
        )
        SelectionToolbarActionButton(
          icon = Icons.Rounded.BorderColor,
          label = stringResource(R.string.viewer_selection_highlight),
          testTag = "viewer_selection_highlight",
          onClick = onHighlightSelection,
        )
        SelectionToolbarActionButton(
          icon = Icons.Rounded.Share,
          label = stringResource(R.string.viewer_selection_share),
          testTag = "viewer_selection_share",
          onClick = onShareSelection,
        )
        SelectionToolbarActionButton(
          icon = Icons.Rounded.Search,
          label = stringResource(R.string.viewer_selection_search),
          testTag = "viewer_selection_search",
          onClick = onSearchSelection,
        )
      }
    }
  }
}

@Composable
private fun SelectionToolbarActionButton(
  icon: ImageVector,
  label: String,
  testTag: String,
  onClick: () -> Unit,
) {
  val haptics = rememberPrismHaptics()
  val colorScheme = MaterialTheme.colorScheme
  Row(
    modifier =
      Modifier.defaultMinSize(minWidth = PrismDimens.TouchTargetMin, minHeight = PrismDimens.TouchTargetMin)
        .clip(CircleShape)
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = ripple(color = colorScheme.primary),
          role = Role.Button,
          onClick = {
            haptics.tap()
            onClick()
          },
        )
        .testTag(testTag)
        .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = colorScheme.primary,
      modifier = Modifier.size(18.dp),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
      color = colorScheme.onSurface,
    )
  }
}

@Composable
internal fun PdfSelectionDragHandle(
  xNorm: Float,
  yNorm: Float,
  pageWidthPx: Float,
  pageHeightPx: Float,
  isStart: Boolean,
  onDragNormalized: (Float, Float) -> Unit,
  onDragStateChanged: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val handleSizePx = with(density) { 48.dp.toPx() }
  val centerX = xNorm * pageWidthPx
  val centerY = yNorm * pageHeightPx
  var dragX by remember(xNorm) { mutableFloatStateOf(centerX) }
  var dragY by remember(yNorm) { mutableFloatStateOf(centerY) }

  Box(
    modifier =
      modifier
        .size(PrismDimens.TouchTargetMin)
        .graphicsLayer {
          translationX = (centerX - handleSizePx * 0.5f).coerceIn(-12f, pageWidthPx - handleSizePx * 0.5f)
          translationY = (centerY - 4f).coerceIn(0f, pageHeightPx - handleSizePx * 0.4f)
        }
        .pointerInput(isStart, pageWidthPx, pageHeightPx) {
          detectDragGestures(
            onDragStart = {
              dragX = centerX
              dragY = centerY
              onDragStateChanged(true)
            },
            onDragEnd = { onDragStateChanged(false) },
            onDragCancel = { onDragStateChanged(false) },
            onDrag = { change, dragAmount ->
              change.consume()
              dragX = (dragX + dragAmount.x).coerceIn(0f, pageWidthPx)
              dragY = (dragY + dragAmount.y).coerceIn(0f, pageHeightPx)
              onDragNormalized(
                (dragX / pageWidthPx).coerceIn(0f, 1f),
                (dragY / pageHeightPx).coerceIn(0f, 1f),
              )
            },
          )
        },
    contentAlignment = Alignment.TopCenter,
  ) {
    val handleShape =
      RoundedCornerShape(
        topStart = if (isStart) 6.dp else 1.5.dp,
        topEnd = if (isStart) 1.5.dp else 6.dp,
        bottomStart = 6.dp,
        bottomEnd = 6.dp,
      )
    Box(
      modifier =
        Modifier.padding(top = 1.dp)
          .size(width = 11.dp, height = 13.dp)
          .shadow(2.dp, handleShape)
          .clip(handleShape)
          .background(MaterialTheme.colorScheme.primary)
          .border(BorderStroke(1.2.dp, MaterialTheme.colorScheme.surface), handleShape),
    )
  }
}

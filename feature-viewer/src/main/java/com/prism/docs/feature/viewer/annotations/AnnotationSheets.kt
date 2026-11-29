package com.prism.docs.feature.viewer.annotations

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.prism.docs.core.ui.glass.GlassBottomSheet
import com.prism.docs.core.ui.glass.GlassSheetDetent
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.PrismDimens
import com.prism.docs.feature.viewer.R

/**
 * Dialog for adding, viewing, editing, or deleting a sidecar Text Note annotation.
 */
@Composable
internal fun TextNoteEditorDialog(
  initialText: String,
  isEditingExisting: Boolean,
  onSave: (String) -> Unit,
  onDelete: (() -> Unit)?,
  onDismiss: () -> Unit,
) {
  var noteText by remember(initialText) { mutableStateOf(initialText) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = stringResource(R.string.viewer_annotation_note_dialog_title),
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
      )
    },
    text = {
      OutlinedTextField(
        value = noteText,
        onValueChange = { noteText = it },
        placeholder = { Text(stringResource(R.string.viewer_annotation_note_placeholder)) },
        minLines = 3,
        maxLines = 6,
        modifier = Modifier.fillMaxWidth().testTag("viewer_text_note_input"),
      )
    },
    dismissButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isEditingExisting && onDelete != null) {
          TextButton(
            onClick = onDelete,
            modifier = Modifier.testTag("viewer_text_note_delete"),
          ) {
            Text(
              text = stringResource(R.string.viewer_annotation_note_delete),
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
        TextButton(onClick = onDismiss) {
          Text(stringResource(R.string.viewer_annotation_note_cancel))
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val trimmed = noteText.trim()
          if (trimmed.isNotEmpty()) onSave(trimmed) else onDismiss()
        },
        modifier = Modifier.testTag("viewer_text_note_save"),
      ) {
        Text(stringResource(R.string.viewer_annotation_note_save))
      }
    },
  )
}

/**
 * Modal drawing sheet for capturing a vector signature that can then be stamped onto any PDF page.
 */
@Composable
internal fun SignaturePadSheet(
  visible: Boolean,
  detent: GlassSheetDetent,
  onDetentChange: (GlassSheetDetent) -> Unit,
  onSaveSignature: (List<List<NormPoint>>) -> Unit,
  onDismiss: () -> Unit,
) {
  if (visible) {
    BackHandler(onBack = onDismiss)
  }
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()
  val strokes = remember(visible) { mutableStateListOf<List<NormPoint>>() }
  var activeStroke by remember(visible) { mutableStateOf<List<NormPoint>>(emptyList()) }

  GlassBottomSheet(
    visible = visible,
    detent = detent,
    onDetentChange = onDetentChange,
    onDismiss = onDismiss,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().testTag("viewer_signature_pad_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = stringResource(R.string.viewer_annotation_signature_title),
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        color = colorScheme.onSurface,
      )
      Text(
        text = stringResource(R.string.viewer_annotation_signature_hint),
        style = MaterialTheme.typography.bodySmall,
        color = colorScheme.onSurfaceVariant,
      )

      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White)
            .border(BorderStroke(1.5.dp, colorScheme.outlineVariant), RoundedCornerShape(18.dp))
            .pointerInput(visible) {
              detectDragGestures(
                onDragStart = { start ->
                  val nx = (start.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  val ny = (start.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  activeStroke = listOf(NormPoint(nx, ny))
                },
                onDrag = { change, _ ->
                  change.consume()
                  val nx = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  val ny = (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                  activeStroke = activeStroke + NormPoint(nx, ny)
                },
                onDragEnd = {
                  if (activeStroke.isNotEmpty()) {
                    strokes.add(activeStroke)
                    activeStroke = emptyList()
                  }
                },
                onDragCancel = {
                  activeStroke = emptyList()
                },
              )
            }
            .testTag("viewer_signature_canvas"),
      ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          // Baseline guide
          val baselineY = size.height * 0.78f
          drawLine(
            color = Color(0xFFD1D5DB),
            start = Offset(24.dp.toPx(), baselineY),
            end = Offset(size.width - 24.dp.toPx(), baselineY),
            strokeWidth = 1.dp.toPx(),
          )
          val inkColor = Color(0xFF111827)
          val widthPx = 3.dp.toPx()
          strokes.forEach { s ->
            drawSmoothPolyline(s, inkColor, widthPx, isHighlighter = false)
          }
          if (activeStroke.isNotEmpty()) {
            drawSmoothPolyline(activeStroke, inkColor, widthPx, isHighlighter = false)
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = {
            haptics.tap()
            strokes.clear()
            activeStroke = emptyList()
          },
          modifier =
            Modifier.weight(1f)
              .defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
              .testTag("viewer_signature_clear"),
        ) {
          Text(stringResource(R.string.viewer_annotation_signature_clear))
        }
        Button(
          onClick = {
            haptics.confirm()
            onSaveSignature(strokes.toList())
            onDismiss()
          },
          enabled = strokes.isNotEmpty(),
          modifier =
            Modifier.weight(1f)
              .defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
              .testTag("viewer_signature_save"),
        ) {
          Text(stringResource(R.string.viewer_annotation_signature_save))
        }
      }
      Spacer(Modifier.height(6.dp))
    }
  }
}

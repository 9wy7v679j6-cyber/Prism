package com.prism.docs.feature.viewer.formats

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.prism.docs.core.ui.glass.GlassElevation
import com.prism.docs.core.ui.glass.GlassSurface
import com.prism.docs.core.ui.glass.LocalGlassMotion
import com.prism.docs.core.ui.glass.rememberPrismHaptics
import com.prism.docs.core.ui.theme.GlassEnvironment
import com.prism.docs.core.ui.theme.LocalGlassEnvironment
import com.prism.docs.core.ui.theme.PrismDimens
import com.prism.docs.feature.viewer.R
import com.prism.docs.feature.viewer.ReaderPaperMode
import com.prism.docs.feature.viewer.ViewerDocumentKind
import com.prism.docs.feature.viewer.ViewerSolidSurface
import com.prism.docs.feature.viewer.viewerFocusBackdrop
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Offline ZIP archive explorer: lists contained files & folders cleanly and lets the user
 * tap any file to safely extract & open it inside the Viewer.
 */
@Composable
internal fun ZipArchiveViewer(
  archive: ParsedZipArchive,
  paperMode: ReaderPaperMode,
  topContentPadding: Dp,
  bottomContentPadding: Dp,
  nestedScrollConnection: NestedScrollConnection,
  onOpenEntry: (ZipArchiveEntryItem) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  val haptics = rememberPrismHaptics()
  var bannerDismissed by remember(archive) { mutableStateOf(false) }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .viewerFocusBackdrop(paperMode)
        .nestedScroll(nestedScrollConnection)
        .testTag("viewer_zip_canvas"),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      contentPadding =
        PaddingValues(
          top = topContentPadding + 10.dp,
          bottom = bottomContentPadding + 24.dp,
          start = 14.dp,
          end = 14.dp,
        ),
      verticalArrangement = Arrangement.spacedBy(8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize(),
    ) {
      item(key = "zip_summary") {
        Column(
          modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ViewerUnsupportedContentBanner(
            visible = archive.hasUnsupportedContent && !bannerDismissed,
            onDismiss = { bannerDismissed = true },
          )
          ViewerSolidSurface(
            cornerRadius = 18.dp,
            emphasized = true,
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.FolderZip,
                contentDescription = null,
                tint = colorScheme.onPrimaryContainer,
                modifier = Modifier.size(24.dp),
              )
              Text(
                text =
                  stringResource(
                    R.string.viewer_zip_summary_format,
                    archive.totalFiles,
                    formatReadableBytes(archive.totalUncompressedBytes),
                  ),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = colorScheme.onPrimaryContainer,
              )
            }
          }
        }
      }

      if (archive.entries.isEmpty()) {
        item(key = "zip_empty") {
          Text(
            text = stringResource(R.string.viewer_zip_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(32.dp),
          )
        }
      } else {
        items(archive.entries, key = { it.normalizedPath }) { entry ->
          ViewerSolidSurface(
            cornerRadius = 16.dp,
            shadowElevation = 3.dp,
            onClick =
              if (!entry.isDirectory) {
                {
                  haptics.tap()
                  onOpenEntry(entry)
                }
              } else {
                null
              },
            clickRole = Role.Button,
            modifier =
              Modifier.widthIn(max = 680.dp)
                .fillMaxWidth()
                .testTag("zip_entry_${entry.normalizedPath}"),
          ) {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .defaultMinSize(minHeight = PrismDimens.TouchTargetMin)
                  .padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                      if (entry.isDirectory) colorScheme.secondaryContainer
                      else colorScheme.primaryContainer.copy(alpha = 0.72f),
                    ),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = iconForZipEntry(entry),
                  contentDescription = null,
                  tint = if (entry.isDirectory) colorScheme.onSecondaryContainer else colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(20.dp),
                )
              }
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = entry.fileName,
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                val subtitle =
                  buildString {
                    if (entry.parentPath.isNotEmpty()) {
                      append(entry.parentPath)
                      append(" • ")
                    }
                    if (entry.isDirectory) {
                      append(stringResource(R.string.viewer_zip_folder_label))
                    } else {
                      append(formatReadableBytes(entry.uncompressedSize))
                    }
                  }
                Text(
                  text = subtitle,
                  style = MaterialTheme.typography.labelSmall,
                  color = colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }
    }
  }
}

private fun iconForZipEntry(entry: ZipArchiveEntryItem): ImageVector =
  when {
    entry.isDirectory -> Icons.Rounded.Folder
    entry.inferredKind == ViewerDocumentKind.PDF -> Icons.Rounded.PictureAsPdf
    entry.inferredKind == ViewerDocumentKind.XLSX || entry.inferredKind == ViewerDocumentKind.CSV -> Icons.Rounded.TableChart
    entry.inferredKind == ViewerDocumentKind.PPTX -> Icons.Rounded.Slideshow
    entry.inferredKind == ViewerDocumentKind.IMAGE -> Icons.Rounded.Image
    entry.inferredKind == ViewerDocumentKind.AUDIO -> Icons.Rounded.AudioFile
    entry.inferredKind == ViewerDocumentKind.VIDEO -> Icons.Rounded.VideoFile
    entry.inferredKind == ViewerDocumentKind.ZIP -> Icons.Rounded.FolderZip
    entry.inferredKind == ViewerDocumentKind.CODE || entry.inferredKind == ViewerDocumentKind.JSON -> Icons.Rounded.Code
    else -> Icons.Rounded.Description
  }

internal fun formatReadableBytes(bytes: Long): String {
  if (bytes < 1024L) return "$bytes B"
  val kb = bytes / 1024.0
  if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
  val mb = kb / 1024.0
  if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
  return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

/**
 * Local Audio & Video preview powered by Media3 [ExoPlayer] with a floating **Liquid Glass**
 * player bar (play/pause, -10s/+10s, scrub slider, playback speed toggle, mute).
 */
@Composable
internal fun Media3DocumentViewer(
  uriString: String,
  displayName: String,
  isVideo: Boolean,
  glassEnv: GlassEnvironment,
  paperMode: ReaderPaperMode,
  onToggleChrome: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val colorScheme = MaterialTheme.colorScheme
  val motion = LocalGlassMotion.current
  val haptics = rememberPrismHaptics()

  var isPlaying by remember(uriString) { mutableStateOf(false) }
  var durationMs by remember(uriString) { mutableLongStateOf(0L) }
  var positionMs by remember(uriString) { mutableLongStateOf(0L) }
  var isMuted by remember(uriString) { mutableStateOf(false) }
  var speedIndex by remember(uriString) { mutableStateOf(1) } // 1.0x
  var controlsVisible by remember(uriString) { mutableStateOf(true) }
  val speeds = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }

  val player = remember(uriString) {
    runCatching {
      ExoPlayer.Builder(context).build().apply {
        setMediaItem(MediaItem.fromUri(Uri.parse(uriString)))
        prepare()
      }
    }.getOrNull()
  }

  DisposableEffect(player, lifecycleOwner) {
    val listener =
      object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
          isPlaying = playing
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
          val dur = player?.duration ?: 0L
          if (dur > 0L) durationMs = dur
        }
      }
    player?.addListener(listener)

    val lifecycleObserver = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_STOP) {
        player?.pause()
      }
    }
    lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

    onDispose {
      lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
      player?.removeListener(listener)
      player?.release()
    }
  }

  LaunchedEffect(player, isPlaying) {
    while (player != null) {
      val pos = player.currentPosition.coerceAtLeast(0L)
      val dur = player.duration.coerceAtLeast(0L)
      positionMs = pos
      if (dur > 0L) durationMs = dur
      delay(if (isPlaying) 200L else 600L)
    }
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .then(
          if (isVideo) Modifier.background(Color(0xFF0A0D14))
          else Modifier.viewerFocusBackdrop(paperMode)
        )
        .pointerInput(isVideo) {
          detectTapGestures(
            onTap = {
              if (isVideo) controlsVisible = !controlsVisible
              onToggleChrome()
            }
          )
        }
        .testTag(if (isVideo) "viewer_video_canvas" else "viewer_audio_canvas"),
  ) {
    if (isVideo && player != null) {
      AndroidView(
        factory = { ctx ->
          PlayerView(ctx).apply {
            this.player = player
            useController = false
            layoutParams =
              FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              )
          }
        },
        update = { view ->
          if (view.player !== player) view.player = player
        },
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      // Audio visualization stage
      AudioAmbientStage(
        title = displayName,
        isPlaying = isPlaying,
        motion = motion,
        modifier = Modifier.fillMaxSize().padding(bottom = 140.dp),
      )
    }

    // Floating Liquid Glass Player Bar (explicitly uses real glass environment!)
    CompositionLocalProvider(LocalGlassEnvironment provides glassEnv) {
      AnimatedVisibility(
        visible = controlsVisible || !isVideo,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(180)),
        modifier =
          Modifier.align(Alignment.BottomCenter)
            .widthIn(max = 620.dp)
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
      ) {
        GlassSurface(
          cornerRadius = 26.dp,
          elevation = GlassElevation.FLOATING,
          allowLiquidGlass = true,
          enableRefraction = true,
          modifier = Modifier.fillMaxWidth().testTag("viewer_media_glass_player_bar"),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            val maxSec = durationMs.coerceAtLeast(1L).toFloat()
            val sliderVal = (positionMs.toFloat() / maxSec).coerceIn(0f, 1f)
            var scrubbingFraction by remember { mutableFloatStateOf(-1f) }
            val shownFraction = if (scrubbingFraction >= 0f) scrubbingFraction else sliderVal

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = formatMediaTime(if (scrubbingFraction >= 0f) (scrubbingFraction * maxSec).toLong() else positionMs),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                color = colorScheme.onSurface,
              )
              Slider(
                value = shownFraction,
                onValueChange = { scrubbingFraction = it },
                onValueChangeFinished = {
                  if (scrubbingFraction >= 0f) {
                    val target = (scrubbingFraction * maxSec).toLong()
                    player?.seekTo(target)
                    positionMs = target
                    scrubbingFraction = -1f
                  }
                },
                colors =
                  SliderDefaults.colors(
                    thumbColor = colorScheme.primary,
                    activeTrackColor = colorScheme.primary,
                    inactiveTrackColor = colorScheme.onSurface.copy(alpha = 0.22f),
                  ),
                modifier = Modifier.weight(1f).testTag("media_seek_slider"),
              )
              Text(
                text = formatMediaTime(durationMs),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = colorScheme.onSurfaceVariant,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              // Playback speed chip
              Box(
                modifier =
                  Modifier.defaultMinSize(minWidth = PrismDimens.TouchTargetMin, minHeight = PrismDimens.TouchTargetMin)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                      haptics.segmentTick()
                      speedIndex = (speedIndex + 1) % speeds.size
                      player?.setPlaybackSpeed(speeds[speedIndex])
                    }
                    .testTag("media_speed_button"),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = stringResource(R.string.viewer_media_speed_format, speeds[speedIndex].toString()),
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                  color = colorScheme.primary,
                )
              }

              // Transport controls: -10s / Play-Pause / +10s
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                IconButton(
                  onClick = {
                    haptics.tap()
                    val target = (positionMs - 10_000L).coerceAtLeast(0L)
                    player?.seekTo(target)
                    positionMs = target
                  },
                  modifier = Modifier.size(PrismDimens.TouchTargetMin).testTag("media_rewind_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Replay10,
                    contentDescription = stringResource(R.string.viewer_media_rewind_cd),
                    tint = colorScheme.onSurface,
                  )
                }

                Box(
                  modifier =
                    Modifier.size(54.dp)
                      .clip(CircleShape)
                      .background(colorScheme.primary)
                      .clickable(role = Role.Button) {
                        haptics.tap()
                        val p = player ?: return@clickable
                        if (p.isPlaying) {
                          p.pause()
                        } else {
                          if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
                          p.play()
                        }
                      }
                      .testTag("media_play_pause_button"),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription =
                      if (isPlaying) stringResource(R.string.viewer_media_pause_cd)
                      else stringResource(R.string.viewer_media_play_cd),
                    tint = colorScheme.onPrimary,
                    modifier = Modifier.size(28.dp),
                  )
                }

                IconButton(
                  onClick = {
                    haptics.tap()
                    val target = (positionMs + 10_000L).coerceAtMost(durationMs.coerceAtLeast(positionMs + 10_000L))
                    player?.seekTo(target)
                    positionMs = target
                  },
                  modifier = Modifier.size(PrismDimens.TouchTargetMin).testTag("media_forward_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Forward10,
                    contentDescription = stringResource(R.string.viewer_media_forward_cd),
                    tint = colorScheme.onSurface,
                  )
                }
              }

              // Mute toggle
              IconButton(
                onClick = {
                  haptics.tap()
                  isMuted = !isMuted
                  player?.volume = if (isMuted) 0f else 1f
                },
                modifier = Modifier.size(PrismDimens.TouchTargetMin).testTag("media_mute_button"),
              ) {
                Icon(
                  imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                  contentDescription = stringResource(R.string.viewer_media_mute_cd),
                  tint = if (isMuted) colorScheme.error else colorScheme.onSurface,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AudioAmbientStage(
  title: String,
  isPlaying: Boolean,
  motion: Boolean,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  val phase =
    if (isPlaying && motion) {
      val transition = rememberInfiniteTransition(label = "audio_wave")
      val v by
        transition.animateFloat(
          initialValue = 0f,
          targetValue = (2.0 * PI).toFloat(),
          animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
          label = "audio_wave_phase",
        )
      v
    } else {
      0.8f
    }

  Column(
    modifier = modifier.padding(horizontal = 28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Box(
      modifier =
        Modifier.size(148.dp)
          .clip(RoundedCornerShape(36.dp))
          .background(
            Brush.linearGradient(
              listOf(colorScheme.primaryContainer, colorScheme.secondaryContainer),
            )
          ),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Rounded.MusicNote,
        contentDescription = null,
        tint = colorScheme.primary,
        modifier = Modifier.size(64.dp),
      )
    }

    Spacer(Modifier.height(22.dp))

    Text(
      text = title,
      style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
      color = colorScheme.onBackground,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
    Text(
      text = stringResource(R.string.viewer_media_audio_subtitle),
      style = MaterialTheme.typography.labelLarge,
      color = colorScheme.primary,
    )

    Spacer(Modifier.height(26.dp))

    // Animated waveform bars (draw-phase only)
    val barColor = colorScheme.primary
    Canvas(modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().height(44.dp)) {
      val count = 24
      val gap = size.width / count
      val barW = (gap * 0.52f).coerceAtLeast(3.dp.toPx())
      for (i in 0 until count) {
        val norm = abs(sin(phase + i * 0.45f)).coerceIn(0.18f, 1f)
        val barH = size.height * if (isPlaying) norm else (0.24f + (i % 4) * 0.12f)
        drawRoundRect(
          color = barColor.copy(alpha = 0.45f + 0.55f * norm),
          topLeft = Offset(i * gap + (gap - barW) * 0.5f, (size.height - barH) * 0.5f),
          size = Size(barW, barH),
          cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
        )
      }
    }
  }
}

private fun formatMediaTime(ms: Long): String {
  val totalSec = (ms / 1000L).coerceAtLeast(0L)
  val hrs = totalSec / 3600L
  val mins = (totalSec % 3600L) / 60L
  val secs = totalSec % 60L
  return if (hrs > 0) String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
  else String.format(Locale.US, "%02d:%02d", mins, secs)
}

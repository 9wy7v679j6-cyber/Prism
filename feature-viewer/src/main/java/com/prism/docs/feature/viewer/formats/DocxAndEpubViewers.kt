package com.prism.docs.feature.viewer.formats

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.docs.core.ui.theme.PrismDimens
import com.prism.docs.feature.viewer.R
import com.prism.docs.feature.viewer.ReaderPaperMode
import com.prism.docs.feature.viewer.ViewerSolidSurface
import com.prism.docs.feature.viewer.paperSurfaceColor
import com.prism.docs.feature.viewer.viewerFocusBackdrop

internal val SearchMatchYellowBg = Color(0x66FACC15)
internal val SearchMatchOrangeBg = Color(0x99F97316)

/**
 * Compact, non-blocking banner shown when a file contains advanced/unsupported elements
 * (e.g., SmartArt, embedded charts, equations, DRM) so the user can keep reading cleanly.
 */
@Composable
internal fun ViewerUnsupportedContentBanner(
  visible: Boolean,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  AnimatedVisibility(visible = visible, modifier = modifier) {
    ViewerSolidSurface(
      cornerRadius = 16.dp,
      containerColor = colorScheme.secondaryContainer,
      contentColor = colorScheme.onSecondaryContainer,
      borderColor = colorScheme.outlineVariant,
      shadowElevation = 3.dp,
      modifier = Modifier.fillMaxWidth().testTag("viewer_unsupported_content_banner"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Info,
          contentDescription = null,
          tint = colorScheme.onSecondaryContainer,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = stringResource(R.string.viewer_unsupported_content_banner),
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
          color = colorScheme.onSecondaryContainer,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        IconButton(
          onClick = onDismiss,
          modifier =
            Modifier.size(PrismDimens.TouchTargetMin)
              .defaultMinSize(PrismDimens.TouchTargetMin, PrismDimens.TouchTargetMin)
              .testTag("viewer_unsupported_banner_dismiss"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.viewer_unsupported_content_dismiss_cd),
            tint = colorScheme.onSecondaryContainer,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

private fun readerInkColor(paperMode: ReaderPaperMode): Color =
  when (paperMode) {
    ReaderPaperMode.LIGHT -> Color(0xFF171A21)
    ReaderPaperMode.SEPIA -> Color(0xFF3A2C1E)
    ReaderPaperMode.DARK -> Color(0xFFE6EAF2)
  }

private fun readerSubtleInkColor(paperMode: ReaderPaperMode): Color =
  when (paperMode) {
    ReaderPaperMode.LIGHT -> Color(0xFF5B6474)
    ReaderPaperMode.SEPIA -> Color(0xFF7B654E)
    ReaderPaperMode.DARK -> Color(0xFF9AA5B8)
  }

internal fun buildHighlightedRunsAnnotatedString(
  runs: List<DocxTextRun>,
  linkColor: Color,
  hits: List<Pair<Int, StructuredSearchHit>>,
  activeGlobalHitIndex: Int,
): AnnotatedString = buildAnnotatedString {
  var cursor = 0
  for (run in runs) {
    val start = cursor
    append(run.text)
    val end = cursor + run.text.length
    cursor = end

    val deco =
      when {
        run.underline && run.strikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
        run.underline -> TextDecoration.Underline
        run.strikethrough -> TextDecoration.LineThrough
        else -> null
      }
    val spanColor =
      when {
        run.hyperlinkUrl != null -> linkColor
        run.colorArgb != null -> Color(run.colorArgb)
        else -> Color.Unspecified
      }
    addStyle(
      style =
        SpanStyle(
          fontWeight = if (run.bold) FontWeight.Bold else null,
          fontStyle = if (run.italic) FontStyle.Italic else null,
          textDecoration = deco,
          color = spanColor,
          background = run.highlightArgb?.let { Color(it) } ?: Color.Unspecified,
        ),
      start = start,
      end = end,
    )
    if (run.hyperlinkUrl != null) {
      addStringAnnotation(tag = "URL", annotation = run.hyperlinkUrl, start = start, end = end)
    }
  }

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

internal fun buildHighlightedPlainString(
  text: String,
  hits: List<Pair<Int, StructuredSearchHit>>,
  activeGlobalHitIndex: Int,
): AnnotatedString = buildAnnotatedString {
  append(text)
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

@Suppress("DEPRECATION")
@Composable
internal fun DocxDocumentViewer(
  document: ParsedDocxDocument,
  paperMode: ReaderPaperMode,
  fontSizeSp: Float,
  searchHits: List<StructuredSearchHit>,
  currentHitIndex: Int,
  topContentPadding: Dp,
  bottomContentPadding: Dp,
  nestedScrollConnection: NestedScrollConnection,
  onFontSizeDelta: (Float) -> Unit,
  onToggleChrome: () -> Unit,
  onStatusMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val colorScheme = MaterialTheme.colorScheme
  val paperBg = paperSurfaceColor(paperMode)
  val ink = readerInkColor(paperMode)
  val subtleInk = readerSubtleInkColor(paperMode)
  val invalidLinkMsg = stringResource(R.string.viewer_hyperlink_invalid)

  var bannerDismissed by remember(document) { mutableStateOf(false) }
  val listState = rememberLazyListState()

  val hitsByBlock = remember(searchHits) {
    searchHits.withIndex().groupBy(
      keySelector = { it.value.primaryIndex },
      valueTransform = { it.index to it.value },
    )
  }

  LaunchedEffect(currentHitIndex, searchHits) {
    val active = searchHits.getOrNull(currentHitIndex) ?: return@LaunchedEffect
    // +1 accounts for the top reading bar item in LazyColumn
    val itemIdx = (active.primaryIndex + 1).coerceIn(0, document.blocks.size)
    listState.animateScrollToItem(itemIdx)
  }

  fun openValidatedLink(url: String) {
    val safe = SafeZipReader.sanitizeExternalUrl(url)
    if (safe == null) {
      onStatusMessage(invalidLinkMsg)
      return
    }
    runCatching {
      context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)))
    }
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .viewerFocusBackdrop(paperMode)
        .nestedScroll(nestedScrollConnection)
        .pointerInput(Unit) { detectTapGestures(onTap = { onToggleChrome() }) }
        .testTag("viewer_docx_canvas"),
    contentAlignment = Alignment.TopCenter,
  ) {
    SelectionContainer(modifier = Modifier.fillMaxSize()) {
      LazyColumn(
        state = listState,
        contentPadding =
          PaddingValues(
            top = topContentPadding + 8.dp,
            bottom = bottomContentPadding + 24.dp,
            start = 12.dp,
            end = 12.dp,
          ),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
      ) {
        item(key = "docx_header_controls") {
          Column(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            ViewerUnsupportedContentBanner(
              visible = document.hasUnsupportedContent && !bannerDismissed,
              onDismiss = { bannerDismissed = true },
            )
            ReaderFontSizeToolbar(
              label = stringResource(R.string.viewer_docx_toolbar_label),
              fontSizeSp = fontSizeSp,
              onDelta = onFontSizeDelta,
            )
          }
        }

        if (document.blocks.isEmpty()) {
          item(key = "docx_empty") {
            Box(
              modifier =
                Modifier.widthIn(max = 720.dp)
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(16.dp))
                  .background(paperBg)
                  .padding(32.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = stringResource(R.string.viewer_docx_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = subtleInk,
              )
            }
          }
        } else {
          itemsIndexed(document.blocks, key = { idx, _ -> "docx_block_$idx" }) { idx, block ->
            val isFirst = idx == 0
            val isLast = idx == document.blocks.lastIndex
            val blockShape =
              RoundedCornerShape(
                topStart = if (isFirst) 16.dp else 0.dp,
                topEnd = if (isFirst) 16.dp else 0.dp,
                bottomStart = if (isLast) 16.dp else 0.dp,
                bottomEnd = if (isLast) 16.dp else 0.dp,
              )
            val blockHits = hitsByBlock[idx].orEmpty()

            Box(
              modifier =
                Modifier.widthIn(max = 720.dp)
                  .fillMaxWidth()
                  .shadow(elevation = if (isFirst || isLast) 2.dp else 0.dp, shape = blockShape, clip = false)
                  .clip(blockShape)
                  .background(paperBg)
                  .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = if (isFirst) 22.dp else 5.dp,
                    bottom = if (isLast) 24.dp else 5.dp,
                  ),
            ) {
              when (block) {
                is DocxBlock.Heading -> {
                  val headingSize =
                    when (block.level) {
                      1 -> (fontSizeSp + 9f).sp
                      2 -> (fontSizeSp + 6f).sp
                      3 -> (fontSizeSp + 3.5f).sp
                      else -> (fontSizeSp + 1.5f).sp
                    }
                  val annotated =
                    remember(block, blockHits, currentHitIndex, colorScheme.primary) {
                      buildHighlightedRunsAnnotatedString(block.runs, colorScheme.primary, blockHits, currentHitIndex)
                    }
                  Text(
                    text = annotated,
                    style =
                      MaterialTheme.typography.titleLarge.copy(
                        fontSize = headingSize,
                        lineHeight = (headingSize.value * 1.28f).sp,
                        fontWeight = FontWeight.Bold,
                      ),
                    color = ink,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                  )
                }

                is DocxBlock.Paragraph -> {
                  val annotated =
                    remember(block, blockHits, currentHitIndex, colorScheme.primary) {
                      buildHighlightedRunsAnnotatedString(block.runs, colorScheme.primary, blockHits, currentHitIndex)
                    }
                  val hasLinks = remember(block) { block.runs.any { it.hyperlinkUrl != null } }
                  val paraMod =
                    if (block.isQuote) {
                      Modifier.fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .border(BorderStroke(0.dp, Color.Transparent))
                        .background(colorScheme.primaryContainer.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                    } else {
                      Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    }
                  val bodyStyle =
                    MaterialTheme.typography.bodyLarge.copy(
                      fontSize = fontSizeSp.sp,
                      lineHeight = (fontSizeSp * 1.55f).sp,
                      color = ink,
                    )
                  if (hasLinks) {
                    ClickableText(
                      text = annotated,
                      style = bodyStyle,
                      modifier = paraMod,
                      onClick = { offset ->
                        val url = annotated.getStringAnnotations("URL", offset, offset).firstOrNull()?.item
                        if (url != null) openValidatedLink(url) else onToggleChrome()
                      },
                    )
                  } else {
                    Text(
                      text = annotated,
                      style = bodyStyle,
                      color = ink,
                      modifier = paraMod,
                    )
                  }
                }

                is DocxBlock.ListItem -> {
                  val annotated =
                    remember(block, blockHits, currentHitIndex, colorScheme.primary) {
                      buildHighlightedRunsAnnotatedString(block.runs, colorScheme.primary, blockHits, currentHitIndex)
                    }
                  Row(
                    modifier =
                      Modifier.fillMaxWidth()
                        .padding(start = (block.indentLevel * 16).dp, top = 2.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                  ) {
                    Text(
                      text = block.marker,
                      style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = fontSizeSp.sp,
                        fontWeight = FontWeight.SemiBold,
                      ),
                      color = colorScheme.primary,
                    )
                    Text(
                      text = annotated,
                      style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.50f).sp,
                      ),
                      color = ink,
                      modifier = Modifier.weight(1f),
                    )
                  }
                }

                is DocxBlock.Table -> {
                  DocxTableBlockView(
                    table = block,
                    fontSizeSp = (fontSizeSp - 1f).coerceAtLeast(11f),
                    ink = ink,
                    subtleInk = subtleInk,
                    blockHits = blockHits,
                    activeGlobalHitIndex = currentHitIndex,
                  )
                }

                is DocxBlock.ImageBlock -> {
                  val ratio =
                    (block.bitmap.width.toFloat() / block.bitmap.height.toFloat().coerceAtLeast(1f))
                      .coerceIn(0.4f, 3.0f)
                  val defaultDocxImageCd = stringResource(R.string.viewer_docx_embedded_image_cd)
                  Image(
                    bitmap = block.bitmap.asImageBitmap(),
                    contentDescription = block.description.ifBlank { defaultDocxImageCd },
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier =
                      Modifier.fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .aspectRatio(ratio),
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

@Composable
private fun DocxTableBlockView(
  table: DocxBlock.Table,
  fontSizeSp: Float,
  ink: Color,
  subtleInk: Color,
  blockHits: List<Pair<Int, StructuredSearchHit>>,
  activeGlobalHitIndex: Int,
) {
  val hScroll = rememberScrollState()
  val borderColor = subtleInk.copy(alpha = 0.28f)
  val headerBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.30f)

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .padding(vertical = 8.dp)
        .clip(RoundedCornerShape(10.dp))
        .border(1.dp, borderColor, RoundedCornerShape(10.dp))
        .horizontalScroll(hScroll),
  ) {
    table.rows.forEachIndexed { rIdx, row ->
      val isHeader = rIdx == 0
      Row(
        modifier =
          Modifier.background(
            when {
              isHeader -> headerBg
              rIdx % 2 == 1 -> subtleInk.copy(alpha = 0.05f)
              else -> Color.Transparent
            }
          )
            .border(0.5.dp, borderColor),
      ) {
        row.forEachIndexed { cIdx, cellText ->
          val cellHits =
            remember(blockHits, rIdx, cIdx) {
              blockHits.filter { (_, h) -> h.secondaryIndex == rIdx && h.tertiaryIndex == cIdx }
            }
          val annotated =
            remember(cellText, cellHits, activeGlobalHitIndex) {
              if (cellHits.isEmpty()) null
              else buildHighlightedPlainString(cellText, cellHits, activeGlobalHitIndex)
            }
          Box(
            modifier =
              Modifier.widthIn(min = 100.dp, max = 220.dp)
                .border(0.5.dp, borderColor)
                .padding(horizontal = 10.dp, vertical = 8.dp),
          ) {
            if (annotated != null) {
              Text(
                text = annotated,
                style = MaterialTheme.typography.bodyMedium.copy(
                  fontSize = fontSizeSp.sp,
                  fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                ),
                color = ink,
              )
            } else {
              Text(
                text = cellText.ifEmpty { " " },
                style = MaterialTheme.typography.bodyMedium.copy(
                  fontSize = fontSizeSp.sp,
                  fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                ),
                color = ink,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun EpubDocumentViewer(
  book: ParsedEpubBook,
  currentChapterIndex: Int,
  paperMode: ReaderPaperMode,
  fontSizeSp: Float,
  searchHits: List<StructuredSearchHit>,
  currentHitIndex: Int,
  topContentPadding: Dp,
  bottomContentPadding: Dp,
  nestedScrollConnection: NestedScrollConnection,
  onSelectChapter: (Int) -> Unit,
  onFontSizeDelta: (Float) -> Unit,
  onToggleChrome: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colorScheme = MaterialTheme.colorScheme
  val paperBg = paperSurfaceColor(paperMode)
  val ink = readerInkColor(paperMode)
  val subtleInk = readerSubtleInkColor(paperMode)

  var bannerDismissed by remember(book) { mutableStateOf(false) }
  val safeChapterIdx = currentChapterIndex.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
  val activeChapter = book.chapters.getOrNull(safeChapterIdx)
  val listState = rememberLazyListState()

  val chapterHitsByBlock = remember(searchHits, safeChapterIdx) {
    searchHits
      .withIndex()
      .filter { it.value.primaryIndex == safeChapterIdx }
      .groupBy(keySelector = { it.value.secondaryIndex }, valueTransform = { it.index to it.value })
  }

  LaunchedEffect(safeChapterIdx) {
    listState.scrollToItem(0)
  }

  LaunchedEffect(currentHitIndex, searchHits) {
    val active = searchHits.getOrNull(currentHitIndex) ?: return@LaunchedEffect
    if (active.primaryIndex != safeChapterIdx) {
      onSelectChapter(active.primaryIndex)
    }
    if (active.secondaryIndex >= 0) {
      listState.animateScrollToItem((active.secondaryIndex + 1).coerceAtLeast(0))
    }
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .viewerFocusBackdrop(paperMode)
        .nestedScroll(nestedScrollConnection)
        .pointerInput(Unit) { detectTapGestures(onTap = { onToggleChrome() }) }
        .testTag("viewer_epub_canvas"),
    contentAlignment = Alignment.TopCenter,
  ) {
    SelectionContainer(modifier = Modifier.fillMaxSize()) {
      LazyColumn(
        state = listState,
        contentPadding =
          PaddingValues(
            top = topContentPadding + 8.dp,
            bottom = bottomContentPadding + 24.dp,
            start = 12.dp,
            end = 12.dp,
          ),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
      ) {
        item(key = "epub_controls") {
          Column(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            ViewerUnsupportedContentBanner(
              visible = book.hasUnsupportedContent && !bannerDismissed,
              onDismiss = { bannerDismissed = true },
            )
            ReaderFontSizeToolbar(
              label = activeChapter?.title ?: book.title,
              fontSizeSp = fontSizeSp,
              onDelta = onFontSizeDelta,
            )
          }
        }

        if (activeChapter == null || activeChapter.blocks.isEmpty()) {
          item(key = "epub_empty") {
            Box(
              modifier =
                Modifier.widthIn(max = 720.dp)
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(16.dp))
                  .background(paperBg)
                  .padding(32.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = stringResource(R.string.viewer_epub_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = subtleInk,
              )
            }
          }
        } else {
          itemsIndexed(activeChapter.blocks, key = { idx, _ -> "epub_${safeChapterIdx}_$idx" }) { idx, block ->
            val isFirst = idx == 0
            val isLast = idx == activeChapter.blocks.lastIndex
            val blockShape =
              RoundedCornerShape(
                topStart = if (isFirst) 16.dp else 0.dp,
                topEnd = if (isFirst) 16.dp else 0.dp,
                bottomStart = if (isLast) 16.dp else 0.dp,
                bottomEnd = if (isLast) 16.dp else 0.dp,
              )
            val blockHits = chapterHitsByBlock[idx].orEmpty()

            Box(
              modifier =
                Modifier.widthIn(max = 720.dp)
                  .fillMaxWidth()
                  .clip(blockShape)
                  .background(paperBg)
                  .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = if (isFirst) 22.dp else 5.dp,
                    bottom = if (isLast) 24.dp else 5.dp,
                  ),
            ) {
              when (block) {
                is EpubBlock.Heading -> {
                  val annotated =
                    remember(block, blockHits, currentHitIndex) {
                      buildHighlightedPlainString(block.text, blockHits, currentHitIndex)
                    }
                  val hSize = (fontSizeSp + (8 - block.level).coerceIn(2, 8)).sp
                  Text(
                    text = annotated,
                    style = MaterialTheme.typography.titleLarge.copy(
                      fontSize = hSize,
                      lineHeight = (hSize.value * 1.3f).sp,
                      fontWeight = FontWeight.Bold,
                    ),
                    color = ink,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                  )
                }

                is EpubBlock.Paragraph -> {
                  val annotated =
                    remember(block, blockHits, currentHitIndex, colorScheme.primary) {
                      buildHighlightedRunsAnnotatedString(block.runs, colorScheme.primary, blockHits, currentHitIndex)
                    }
                  val mod =
                    if (block.isQuote) {
                      Modifier.fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(colorScheme.primaryContainer.copy(alpha = 0.20f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                    } else {
                      Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    }
                  Text(
                    text = annotated,
                    style = MaterialTheme.typography.bodyLarge.copy(
                      fontSize = fontSizeSp.sp,
                      lineHeight = (fontSizeSp * 1.6f).sp,
                    ),
                    color = ink,
                    modifier = mod,
                  )
                }

                is EpubBlock.ListItem -> {
                  val annotated =
                    remember(block, blockHits, currentHitIndex, colorScheme.primary) {
                      buildHighlightedRunsAnnotatedString(block.runs, colorScheme.primary, blockHits, currentHitIndex)
                    }
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                      text = block.marker,
                      style = MaterialTheme.typography.bodyLarge.copy(fontSize = fontSizeSp.sp, fontWeight = FontWeight.Bold),
                      color = colorScheme.primary,
                    )
                    Text(
                      text = annotated,
                      style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.55f).sp,
                      ),
                      color = ink,
                      modifier = Modifier.weight(1f),
                    )
                  }
                }

                is EpubBlock.ImageBlock -> {
                  val ratio =
                    (block.bitmap.width.toFloat() / block.bitmap.height.toFloat().coerceAtLeast(1f))
                      .coerceIn(0.4f, 3.0f)
                  val defaultEpubImageCd = stringResource(R.string.viewer_epub_image_cd)
                  Image(
                    bitmap = block.bitmap.asImageBitmap(),
                    contentDescription = block.altText.ifBlank { defaultEpubImageCd },
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier =
                      Modifier.fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .aspectRatio(ratio),
                  )
                }
              }
            }
          }
        }

        if (book.chapters.size > 1) {
          item(key = "epub_chapter_footer") {
            Row(
              modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(top = 14.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              ViewerSolidSurface(
                cornerRadius = 20.dp,
                shape = CircleShape,
                onClick = if (safeChapterIdx > 0) ({ onSelectChapter(safeChapterIdx - 1) }) else null,
                modifier = Modifier.defaultMinSize(minHeight = PrismDimens.TouchTargetMin).testTag("epub_prev_chapter"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                  Text(
                    text = stringResource(R.string.viewer_epub_prev_chapter),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (safeChapterIdx > 0) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                  )
                }
              }
              Text(
                text = stringResource(R.string.viewer_page_compact_format, safeChapterIdx + 1, book.chapters.size),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = colorScheme.onSurfaceVariant,
              )
              ViewerSolidSurface(
                cornerRadius = 20.dp,
                shape = CircleShape,
                onClick = if (safeChapterIdx < book.chapters.lastIndex) ({ onSelectChapter(safeChapterIdx + 1) }) else null,
                modifier = Modifier.defaultMinSize(minHeight = PrismDimens.TouchTargetMin).testTag("epub_next_chapter"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Text(
                    text = stringResource(R.string.viewer_epub_next_chapter),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (safeChapterIdx < book.chapters.lastIndex) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                  )
                  Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ReaderFontSizeToolbar(
  label: String,
  fontSizeSp: Float,
  onDelta: (Float) -> Unit,
) {
  val colorScheme = MaterialTheme.colorScheme
  ViewerSolidSurface(
    cornerRadius = 18.dp,
    shadowElevation = 4.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      IconButton(
        onClick = { onDelta(-1.5f) },
        modifier = Modifier.size(PrismDimens.TouchTargetMin).testTag("viewer_rich_font_decrease"),
      ) {
        Icon(
          imageVector = Icons.Rounded.TextDecrease,
          contentDescription = stringResource(R.string.viewer_text_font_decrease_cd),
          tint = colorScheme.onSurface,
        )
      }
      Text(
        text = stringResource(R.string.viewer_font_size_sp_format, fontSizeSp.toInt()),
        style = MaterialTheme.typography.labelMedium,
        color = colorScheme.onSurfaceVariant,
      )
      IconButton(
        onClick = { onDelta(1.5f) },
        modifier = Modifier.size(PrismDimens.TouchTargetMin).testTag("viewer_rich_font_increase"),
      ) {
        Icon(
          imageVector = Icons.Rounded.TextIncrease,
          contentDescription = stringResource(R.string.viewer_text_font_increase_cd),
          tint = colorScheme.onSurface,
        )
      }
    }
  }
}

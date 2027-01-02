package dev.chat.feature.timeline.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowBendUpLeft
import com.adamglin.phosphoricons.bold.Check
import com.adamglin.phosphoricons.bold.Checks
import com.adamglin.phosphoricons.fill.Pause
import com.adamglin.phosphoricons.fill.Play
import com.adamglin.phosphoricons.regular.ChatCircleText
import com.adamglin.phosphoricons.regular.Clock
import com.adamglin.phosphoricons.regular.FileText
import com.adamglin.phosphoricons.regular.WarningCircle
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.SpoilerSpanPill
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.VoiceWaveformCanvas
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.model.LinkPreviewUi
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.ReactionUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.SendStateUi
import dev.chat.core.rust.model.SpanKindUi
import dev.chat.core.rust.model.StyledSpanUi
import dev.chat.core.rust.model.ThreadSummaryUi
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.core.rust.repo.LinkPreviewUrl
import dev.chat.feature.timeline.audio.VoicePlaybackState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StickerBubbleContent(
    content: MessageContentUi.Sticker,
    isOwn: Boolean,
    timeLabel: String,
    sendState: SendStateUi = SendStateUi.Sent,
    groupReadCount: Int = 0,
    resolveLottieStickerJson: (suspend (MatrixMediaRequest) -> String?)? = null,
    onDoubleTapReact: () -> Unit,
    onLongPress: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val stickerReq = remember(content.mxcUri, content.encryptedFileJson) {
        if (content.mxcUri.startsWith("mxc://")) {
            MatrixMediaRequest(
                mxcUri = content.mxcUri,
                encryptedFileJson = content.encryptedFileJson,
                isThumbnail = false,
            )
        } else {
            null
        }
    }
    val stickerImageModel = rememberAnimatedImageRequest(
        data = stickerReq,
        reducedMotion = reduced,
    )
    Column(
        horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
        modifier = Modifier
            .combinedClickable(
                onClick = {},
                onDoubleClick = onDoubleTapReact,
                onLongClick = onLongPress,
            )
            .padding(4.dp),
    ) {
        if (stickerReq != null && content.isLottieTgs && resolveLottieStickerJson != null) {
            LottieStickerView(
                request = stickerReq,
                fallbackEmoji = content.emoji,
                resolveLottieStickerJson = resolveLottieStickerJson,
                modifier = Modifier.size(148.dp),
            )
        } else if (stickerImageModel != null) {
            AsyncImage(
                model = stickerImageModel,
                contentDescription = content.shortcode,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(148.dp),
            )
        } else {
            Text(text = content.emoji, fontSize = 86.sp)
        }
        Spacer(Modifier.height(4.dp))
        Surface(
            shape = CircleShape,
            color = palette.subtleSurface.copy(alpha = 0.85f),
        ) {
            DeliveryStatusRow(
                timeLabel = timeLabel,
                isOwn = isOwn,
                sendState = sendState,
                metaColor = palette.secondaryText,
                groupReadCount = groupReadCount,
                onDarkSurface = false,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoNoteBubbleContent(
    content: MessageContentUi.VideoNote,
    isOwn: Boolean = false,
    timeLabel: String = "",
    sendState: SendStateUi = SendStateUi.Sent,
    groupReadCount: Int = 0,
    resolveVideoThumbnailFile: (suspend (MatrixMediaRequest) -> java.io.File?)? = null,
    onClick: () -> Unit,
    onDoubleTapReact: () -> Unit,
    onLongPress: () -> Unit,
) {
    val palette = LocalChatPalette.current
    var thumbFile by remember(content.mxcUri, content.encryptedFileJson) {
        mutableStateOf<java.io.File?>(null)
    }
    LaunchedEffect(content.mxcUri, content.encryptedFileJson, resolveVideoThumbnailFile) {
        if (resolveVideoThumbnailFile != null && content.mxcUri.startsWith("mxc://")) {
            thumbFile = resolveVideoThumbnailFile(
                MatrixMediaRequest(
                    mxcUri = content.mxcUri,
                    encryptedFileJson = content.encryptedFileJson,
                    isThumbnail = false,
                ),
            )
        }
    }

    Column(
        horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .size(196.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0xFF473E36), Color(0xFF231E1A)),
                    ),
                )
                .border(2.dp, palette.cardBorder, CircleShape)
                .combinedClickable(
                    onClick = onClick,
                    onDoubleClick = onDoubleTapReact,
                    onLongClick = onLongPress,
                ),
            contentAlignment = Alignment.Center,
        ) {
            thumbFile?.let { file ->
                AsyncImage(
                    model = file,
                    contentDescription = "Video note preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.22f)),
                )
            }
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .coralGlow(CircleShape, strength = 0.7f, radius = 14.dp)
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Fill.Play,
                    contentDescription = "Play video note",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp),
                )
            }
            Text(
                text = content.durationLabel,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall.tabular(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 9.dp, vertical = 2.dp),
            )
        }
        if (timeLabel.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Surface(
                shape = CircleShape,
                color = palette.subtleSurface.copy(alpha = 0.85f),
            ) {
                DeliveryStatusRow(
                    timeLabel = timeLabel,
                    isOwn = isOwn,
                    sendState = sendState,
                    metaColor = palette.secondaryText,
                    groupReadCount = groupReadCount,
                    onDarkSurface = false,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
internal fun ReplyQuoteHeader(
    reply: ReplyPreviewUi,
    isOwn: Boolean,
    textColor: Color,
    onClick: () -> Unit = {},
) {
    val palette = LocalChatPalette.current
    val pillBg = if (isOwn) Color.White.copy(alpha = 0.10f) else palette.subtleSurface
    val labelTint = if (isOwn) Color(0xFFF79B7D) else palette.accentContent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(pillBg)
            .tactileClickable(onClick = onClick, feedback = TactileFeedback.Tap, pressedScale = 0.98f)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = PhosphorIcons.Bold.ArrowBendUpLeft,
            contentDescription = null,
            tint = labelTint,
            modifier = Modifier.size(14.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = reply.senderName,
                style = MaterialTheme.typography.labelSmall,
                color = labelTint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = reply.snippet,
                style = MaterialTheme.typography.bodySmall,
                color = textColor.copy(alpha = 0.80f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val SAFE_URL_REGEX = Regex("""https?://[^\s<>()\[\]"']+""", RegexOption.IGNORE_CASE)
private val INLINE_MENTION_REGEX = Regex(
    """(?<=^|\s)@[\p{L}\p{N}._=-]{1,48}(?::[A-Za-z0-9.-]{1,64})?""",
)

private fun AnnotatedString.Builder.appendPlainWithMentions(
    segment: String,
    mentionStyle: SpanStyle,
) {
    if (!segment.contains('@')) {
        append(segment)
        return
    }
    var cursor = 0
    for (match in INLINE_MENTION_REGEX.findAll(segment)) {
        if (match.range.first > cursor) {
            append(segment.substring(cursor, match.range.first))
        }
        val raw = match.value
        val trimmed = raw.trimEnd('.', ':', '-', '=')
        if (trimmed.length >= 2) {
            pushStyle(mentionStyle)
            append(trimmed)
            pop()
            if (trimmed.length < raw.length) {
                append(raw.substring(trimmed.length))
            }
        } else {
            append(raw)
        }
        cursor = match.range.last + 1
    }
    if (cursor < segment.length) {
        append(segment.substring(cursor))
    }
}

private fun sanitizeClickableUrl(raw: String?, trimTrailingPunct: Boolean): String? {
    val base = raw?.trim() ?: return null
    val candidate = if (trimTrailingPunct) {
        base.trimEnd('.', ',', ';', '!', '?', ')', ':')
    } else {
        base
    }
    if (candidate.isEmpty()) return null
    if (candidate.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val parsed = try {
        android.net.Uri.parse(candidate)
    } catch (_: Exception) {
        return null
    }
    val scheme = parsed.scheme?.lowercase() ?: return null
    if (scheme != "https" && scheme != "http") return null
    val host = parsed.host?.trim().orEmpty()
    if (host.isEmpty()) return null
    return candidate
}

private fun isSpoofedLinkLabel(label: String, targetUrl: String): Boolean {
    val trimmed = label.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return false
    }
    val labelHost = try {
        android.net.Uri.parse(trimmed).host?.lowercase()
    } catch (_: Exception) {
        null
    }
    val targetHost = try {
        android.net.Uri.parse(targetUrl).host?.lowercase()
    } catch (_: Exception) {
        null
    }
    return labelHost != null && targetHost != null && labelHost != targetHost
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RichTextContent(
    spans: List<StyledSpanUi>,
    textColor: Color,
    isOwn: Boolean,
) {
    val palette = LocalChatPalette.current
    val uriHandler = LocalUriHandler.current
    val codeBg = if (isOwn) Color.White.copy(alpha = 0.14f) else palette.subtleSurface
    val linkTint = if (isOwn) Color(0xFFF7A688) else palette.accentContent
    val hasSpoiler = remember(spans) { spans.any { it.kind == SpanKindUi.Spoiler } }

    if (!hasSpoiler) {
        val annotated = remember(spans, textColor, codeBg, linkTint) {
            val linkStyles = TextLinkStyles(
                style = SpanStyle(
                    color = linkTint,
                    textDecoration = TextDecoration.Underline,
                    fontWeight = FontWeight.Medium,
                ),
            )
            val mentionStyle = SpanStyle(
                color = linkTint,
                fontWeight = FontWeight.SemiBold,
            )
            buildAnnotatedString {
                spans.forEach { span ->
                    when (span.kind) {
                        SpanKindUi.Bold -> {
                            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                            append(span.text)
                            pop()
                        }

                        SpanKindUi.Italic -> {
                            pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                            append(span.text)
                            pop()
                        }

                        SpanKindUi.Strikethrough -> {
                            pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                            append(span.text)
                            pop()
                        }

                        SpanKindUi.InlineCode, SpanKindUi.CodeBlock -> {
                            pushStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.5.sp,
                                    background = codeBg,
                                ),
                            )
                            append(span.text)
                            pop()
                        }

                        SpanKindUi.Link -> {
                            val safeHref = sanitizeClickableUrl(
                                raw = span.href ?: span.text,
                                trimTrailingPunct = span.href == null,
                            )
                            if (safeHref != null && !isSpoofedLinkLabel(span.text, safeHref)) {
                                pushLink(
                                    LinkAnnotation.Url(
                                        url = safeHref,
                                        styles = linkStyles,
                                        linkInteractionListener = {
                                            try {
                                                uriHandler.openUri(safeHref)
                                            } catch (_: Exception) {
                                            }
                                        },
                                    ),
                                )
                                append(span.text)
                                pop()
                            } else {
                                append(span.text)
                            }
                        }

                        SpanKindUi.UserMention -> {
                            pushStyle(mentionStyle)
                            append(span.text)
                            pop()
                        }

                        SpanKindUi.BlockQuote -> {
                            pushStyle(
                                SpanStyle(
                                    fontStyle = FontStyle.Italic,
                                    color = textColor.copy(alpha = 0.78f),
                                ),
                            )
                            val atLineStart = length == 0 || toAnnotatedString().text.endsWith('\n')
                            val formattedQuote = formatBlockQuoteText(span.text, atLineStart)
                            append(formattedQuote)
                            pop()
                        }

                        else -> {
                            var cursor = 0
                            for (match in SAFE_URL_REGEX.findAll(span.text)) {
                                if (match.range.first > cursor) {
                                    appendPlainWithMentions(
                                        span.text.substring(cursor, match.range.first),
                                        mentionStyle,
                                    )
                                }
                                val matchedText = match.value
                                val safeUrl = sanitizeClickableUrl(matchedText, trimTrailingPunct = true)
                                if (safeUrl != null) {
                                    pushLink(
                                        LinkAnnotation.Url(
                                            url = safeUrl,
                                            styles = linkStyles,
                                            linkInteractionListener = {
                                                try {
                                                    uriHandler.openUri(safeUrl)
                                                } catch (_: Exception) {
                                                }
                                            },
                                        ),
                                    )
                                    append(safeUrl)
                                    pop()
                                    if (safeUrl.length < matchedText.length) {
                                        append(matchedText.substring(safeUrl.length))
                                    }
                                } else {
                                    append(matchedText)
                                }
                                cursor = match.range.last + 1
                            }
                            if (cursor < span.text.length) {
                                appendPlainWithMentions(
                                    span.text.substring(cursor),
                                    mentionStyle,
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            text = annotated,
            color = textColor,
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        spans.forEach { span ->
            when (span.kind) {
                SpanKindUi.Spoiler -> SpoilerSpanPill(
                    text = span.text,
                    textColor = textColor,
                )

                SpanKindUi.Bold -> Text(
                    text = span.text,
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )

                SpanKindUi.Italic -> Text(
                    text = span.text,
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = FontStyle.Italic,
                )

                SpanKindUi.Strikethrough -> Text(
                    text = span.text,
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = TextDecoration.LineThrough,
                )

                SpanKindUi.InlineCode, SpanKindUi.CodeBlock -> Text(
                    text = span.text,
                    color = textColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(codeBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )

                SpanKindUi.Link -> {
                    val safeHref = sanitizeClickableUrl(
                        raw = span.href ?: span.text,
                        trimTrailingPunct = span.href == null,
                    )
                    if (safeHref != null && !isSpoofedLinkLabel(span.text, safeHref)) {
                        Text(
                            text = span.text,
                            color = linkTint,
                            style = MaterialTheme.typography.bodyLarge,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.tactileClickable(
                                onClick = {
                                    try {
                                        uriHandler.openUri(safeHref)
                                    } catch (_: Exception) {
                                    }
                                },
                                pressedScale = 0.96f,
                            ),
                        )
                    } else {
                        Text(
                            text = span.text,
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }

                SpanKindUi.UserMention -> Text(
                    text = span.text,
                    color = linkTint,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                SpanKindUi.BlockQuote -> Text(
                    text = formatBlockQuoteText(span.text, atLineStart = true),
                    color = textColor.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = FontStyle.Italic,
                )

                else -> {
                    val plainAnnotated = remember(span.text, linkTint) {
                        buildAnnotatedString {
                            appendPlainWithMentions(
                                span.text,
                                SpanStyle(color = linkTint, fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                    Text(
                        text = plainAnnotated,
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

private fun formatBlockQuoteText(raw: String, atLineStart: Boolean): String {
    if (raw.isEmpty()) return raw
    val hasTrailingNewline = raw.endsWith('\n')
    val body = if (hasTrailingNewline) raw.dropLast(1) else raw
    val prefixedBody = body.replace("\n", "\n│ ")
    return buildString(prefixedBody.length + 4) {
        if (atLineStart) append("│ ")
        append(prefixedBody)
        if (hasTrailingNewline) append('\n')
    }
}

/**
 * Returns `(canonicalPreviewKey, originalClickableUrl)` for the first non-spoiler, non-code,
 * non-mention `https://` URL in [spans]. The canonical key strips `#fragment` secrets before
 * querying the homeserver, while `originalClickableUrl` preserves `#fragment` when tapped.
 */
internal fun extractFirstPreviewableHttpsUrl(spans: List<StyledSpanUi>): Pair<String, String>? {
    for (span in spans) {
        when (span.kind) {
            SpanKindUi.Spoiler,
            SpanKindUi.InlineCode,
            SpanKindUi.CodeBlock,
            SpanKindUi.UserMention,
            -> continue
            SpanKindUi.Link -> {
                val safe = sanitizeClickableUrl(span.href ?: span.text, trimTrailingPunct = span.href == null)
                if (safe != null && safe.startsWith("https://", ignoreCase = true) && !isSpoofedLinkLabel(span.text, safe)) {
                    val canonical = LinkPreviewUrl.canonicalize(safe) ?: continue
                    return canonical to safe
                }
            }
            else -> {
                for (match in SAFE_URL_REGEX.findAll(span.text)) {
                    val safe = sanitizeClickableUrl(match.value, trimTrailingPunct = true)
                    if (safe != null && safe.startsWith("https://", ignoreCase = true)) {
                        val canonical = LinkPreviewUrl.canonicalize(safe) ?: continue
                        return canonical to safe
                    }
                }
            }
        }
    }
    return null
}

@Composable
internal fun LinkPreviewCard(
    preview: LinkPreviewUi,
    isOwn: Boolean,
    textColor: Color,
    metaColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val cardBg = if (isOwn) Color.White.copy(alpha = 0.10f) else palette.subtleSurface
    val accentBar = if (isOwn) Color(0xFFF79B7D) else palette.accent
    val hostLabel = remember(preview.url, preview.siteName) {
        preview.siteName?.takeIf { it.isNotBlank() }
            ?: runCatching { android.net.Uri.parse(preview.url).host?.removePrefix("www.") }.getOrNull()
            ?: preview.url
    }
    val thumbReq = remember(preview.imageMxc) {
        preview.imageMxc?.takeIf { it.startsWith("mxc://") }?.let { mxc ->
            MatrixMediaRequest(mxcUri = mxc, encryptedFileJson = null, widthPx = 180, heightPx = 180, isThumbnail = true)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .tactileClickable(onClick = onClick, feedback = TactileFeedback.Tap, pressedScale = 0.98f)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(42.dp)
                .clip(CircleShape)
                .background(accentBar),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = hostLabel,
                style = MaterialTheme.typography.labelSmall,
                color = accentBar,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            preview.title?.takeIf { it.isNotBlank() }?.let { title ->
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            preview.description?.takeIf { it.isNotBlank() }?.let { desc ->
                Text(
                    text = desc,
                    style = MaterialTheme.typography.labelSmall,
                    color = metaColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (thumbReq != null) {
            AsyncImage(
                model = thumbReq,
                contentDescription = preview.title ?: hostLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
        }
    }
}

@Composable
internal fun FileAttachmentBubble(
    content: MessageContentUi.FileAttachment,
    isOwn: Boolean,
    textColor: Color,
    metaColor: Color,
    onClick: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val tileBg = if (isOwn) Color.White.copy(alpha = 0.12f) else palette.subtleSurface
    val extLabel = remember(content.filename, content.mimeType) {
        content.filename.substringAfterLast('.', "")
            .takeIf { it.length in 1..6 && it != content.filename }
            ?.uppercase()
            ?: content.mimeType.substringAfter('/').uppercase().take(6).ifBlank { "FILE" }
    }
    val sizeLabel = remember(content.sizeBytes) {
        val bytes = content.sizeBytes ?: return@remember null
        when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
            else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        }
    }
    val subtitle = if (sizeLabel != null) "$extLabel · $sizeLabel" else extLabel

    Row(
        modifier = Modifier
            .widthIn(max = 236.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tileBg)
            .tactileClickable(onClick = onClick, feedback = TactileFeedback.Tap, pressedScale = 0.97f)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.accent.copy(alpha = if (isOwn) 0.85f else 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = PhosphorIcons.Regular.FileText,
                contentDescription = "Open file",
                tint = if (isOwn) Color.White else palette.accentContent,
                modifier = Modifier.size(21.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = content.filename,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = metaColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun VoiceNoteBubble(
    stableId: String,
    content: MessageContentUi.VoiceNote,
    isOwn: Boolean,
    playbackStateFlow: StateFlow<VoicePlaybackState>,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onCycleSpeed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val playbackState by playbackStateFlow.collectAsStateWithLifecycle()
    val palette = LocalChatPalette.current
    val isActive = playbackState.activeId == stableId
    val isPlaying = isActive && playbackState.isPlaying
    val progress = if (isActive) playbackState.progress else 0f
    val inactiveWave = if (isOwn) {
        palette.outgoingSecondaryText.copy(alpha = 0.42f)
    } else {
        palette.secondaryText.copy(alpha = 0.35f)
    }
    val activeWave = if (isOwn) Color(0xFFF2734B) else palette.accent
    val durationTint = if (isOwn) palette.outgoingSecondaryText else palette.secondaryText
    val speedLabel = when {
        playbackState.speed < 1.25f -> "1x"
        playbackState.speed < 1.75f -> "1.5x"
        else -> "2x"
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .widthIn(max = 248.dp)
            .fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .tactileClickable(onClick = onTogglePlay, pressedScale = 0.90f),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .coralGlow(CircleShape, strength = 0.55f, radius = 10.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) PhosphorIcons.Fill.Pause else PhosphorIcons.Fill.Play,
                    contentDescription = if (isPlaying) "Pause voice note" else "Play voice note",
                    tint = Color.White,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            VoiceWaveformCanvas(
                samples = content.waveform,
                progress = progress,
                activeColor = activeWave,
                inactiveColor = inactiveWave,
                onSeek = onSeek,
            )
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = content.durationLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = durationTint,
                )
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .widthIn(min = 48.dp)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .tactileClickable(onClick = onCycleSpeed, pressedScale = 0.90f),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (isOwn) Color.White.copy(alpha = 0.14f) else palette.subtleSurface,
                        ) {
                            Text(
                                text = speedLabel,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = if (isOwn) Color.White else palette.accentContent,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeliveryStatusRow(
    timeLabel: String,
    isOwn: Boolean,
    sendState: SendStateUi,
    metaColor: Color,
    groupReadCount: Int = 0,
    onDarkSurface: Boolean = isOwn,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val readTint = if (onDarkSurface) Color(0xFFFA8864) else palette.accentContent
    val failedTint = if (onDarkSurface) Color(0xFFF07260) else palette.destructive
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = timeLabel,
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = metaColor,
        )
        if (isOwn) {
            AnimatedContent(
                targetState = sendState,
                transitionSpec = {
                    if (reduced) {
                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                    } else {
                        (scaleIn(initialScale = 0.78f, animationSpec = tween(160, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(140)))
                            .togetherWith(scaleOut(targetScale = 0.82f, animationSpec = tween(110)) + fadeOut(tween(110)))
                    }
                },
                label = "delivery_status_morph",
            ) { state ->
                val (icon, tint) = when (state) {
                    SendStateUi.Sending -> PhosphorIcons.Regular.Clock to metaColor
                    SendStateUi.Sent -> PhosphorIcons.Bold.Check to metaColor
                    SendStateUi.Read -> PhosphorIcons.Bold.Checks to readTint
                    SendStateUi.Failed -> PhosphorIcons.Regular.WarningCircle to failedTint
                }
                Icon(
                    imageVector = icon,
                    contentDescription = state.name,
                    tint = tint,
                    modifier = Modifier.size(14.dp),
                )
            }
            if (sendState == SendStateUi.Read && groupReadCount > 0) {
                Text(
                    text = groupReadCount.toString(),
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = readTint,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReactionPillsRow(
    reactions: ImmutableList<ReactionUi>,
    onReactionClick: (String) -> Unit,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        reactions.forEach { reaction ->
            key(reaction.emoji) {
                val a11yLabel = "Reaction ${reaction.emoji}, ${reaction.count}"
                val pillBg by animateColorAsState(
                    targetValue = if (reaction.includesMe) palette.accentSoft else palette.cardSurface,
                    animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                    label = "reaction_pill_bg",
                )
                val pillBorder by animateColorAsState(
                    targetValue = if (reaction.includesMe) {
                        palette.accent.copy(alpha = 0.58f)
                    } else {
                        palette.cardBorder.copy(alpha = 0.85f)
                    },
                    animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                    label = "reaction_pill_border",
                )
                val countTint by animateColorAsState(
                    targetValue = if (reaction.includesMe) {
                        palette.accentContent
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                    label = "reaction_pill_count_tint",
                )
                var wasMine by remember(reaction.emoji) { mutableStateOf(reaction.includesMe) }
                val popScale = remember(reaction.emoji) { Animatable(1f) }
                LaunchedEffect(reaction.emoji, reaction.includesMe, reduced) {
                    if (reaction.includesMe && !wasMine && !reduced) {
                        popScale.snapTo(0.88f)
                        popScale.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.70f, stiffness = 560f),
                        )
                    } else {
                        popScale.snapTo(1f)
                    }
                    wasMine = reaction.includesMe
                }
                Box(
                    modifier = Modifier
                        .widthIn(min = 48.dp)
                        .heightIn(min = 48.dp)
                        .tactileClickable(
                            onClick = { onReactionClick(reaction.emoji) },
                            role = Role.Button,
                            feedback = TactileFeedback.Tap,
                            pressedScale = 0.88f,
                        )
                        .semantics(mergeDescendants = true) {
                            selected = reaction.includesMe
                            contentDescription = a11yLabel
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = pillBg,
                        border = BorderStroke(width = 0.75.dp, color = pillBorder),
                        modifier = Modifier
                            .graphicsLayer {
                                val s = popScale.value
                                scaleX = s
                                scaleY = s
                            }
                            .clearAndSetSemantics {},
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 30.dp)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(text = reaction.emoji, fontSize = 13.sp)
                            AnimatedContent(
                                targetState = reaction.count.coerceAtMost(999),
                                transitionSpec = {
                                    if (reduced) {
                                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                    } else {
                                        val dir = if (targetState > initialState) 1 else -1
                                        (slideInVertically(tween(150, easing = ChatMotion.EaseOutQuint)) { dir * it / 2 } + fadeIn(tween(130)))
                                            .togetherWith(slideOutVertically(tween(110)) { -dir * it / 2 } + fadeOut(tween(100)))
                                    }
                                },
                                label = "reaction_count_roll",
                            ) { count ->
                                Text(
                                    text = count.toString(),
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = countTint,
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
internal fun ThreadSummaryPill(
    summary: ThreadSummaryUi,
    isOwn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val countLabel = if (summary.replyCount == 1) "1 reply" else "${summary.replyCount} replies"
    val preview = summary.latestSnippet.trim().take(48)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .tactileClickable(
                onClick = onClick,
                role = Role.Button,
                feedback = TactileFeedback.Tap,
                pressedScale = 0.96f,
            ),
        contentAlignment = if (isOwn) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            shape = CircleShape,
            color = palette.cardSurface,
            border = BorderStroke(0.75.dp, palette.cardBorder),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = PhosphorIcons.Regular.ChatCircleText,
                    contentDescription = null,
                    tint = palette.accentContent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accentContent,
                    maxLines = 1,
                )
                if (preview.isNotEmpty()) {
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 148.dp),
                    )
                }
            }
        }
    }
}

fun TimelineRowUi.previewSnippet(): String = when (val c = content) {
    is MessageContentUi.Text -> c.plainBody
    is MessageContentUi.MediaAlbum -> "Photo album (${c.items.size} items)"
    is MessageContentUi.VoiceNote -> "Voice message (${c.durationLabel})"
    is MessageContentUi.VideoNote -> "Video note (${c.durationLabel})"
    is MessageContentUi.Sticker -> "${c.emoji} Sticker"
    is MessageContentUi.FileAttachment -> "File · ${c.filename}"
    is MessageContentUi.Poll -> "Poll · ${c.question}"
}

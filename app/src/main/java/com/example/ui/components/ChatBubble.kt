package com.example.ui.components

import android.util.Patterns
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.db.MessageEntity
import com.example.data.db.MessageSender
import com.example.data.db.MessageStatus
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.LocalChatPalette
import com.example.ui.theme.TickReadBlue
import com.example.util.ImageUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DateSeparatorPill(label: String, modifier: Modifier = Modifier) {
    val palette = LocalChatPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = palette.datePillBg,
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 1.dp
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.datePillText,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun ChatBubbleItem(
    message: MessageEntity,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    onImageClick: (MessageEntity) -> Unit,
    onRetryClick: (MessageEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalChatPalette.current
    val isMine = message.fromRole == MessageSender.USER
    val isFailed = isMine && message.status == MessageStatus.FAILED

    val bubbleShape = if (isMine) {
        RoundedCornerShape(
            topStart = 16.dp,
            topEnd = if (isFirstInGroup) 4.dp else 16.dp,
            bottomStart = 16.dp,
            bottomEnd = 16.dp
        )
    } else {
        RoundedCornerShape(
            topStart = if (isFirstInGroup) 4.dp else 16.dp,
            topEnd = 16.dp,
            bottomStart = 16.dp,
            bottomEnd = 16.dp
        )
    }

    val topPadding = if (isFirstInGroup) 6.dp else 2.dp
    val bottomPadding = if (isLastInGroup) 2.dp else 1.dp

    val timeLabel = remember(message.timeSeconds) {
        val formatter = SimpleDateFormat("h:mm a", Locale.getDefault())
        formatter.format(Date(message.timeSeconds * 1000L))
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (isMine) 56.dp else 10.dp,
                end = if (isMine) 10.dp else 56.dp,
                top = topPadding,
                bottom = bottomPadding
            ),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (isFailed) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = stringResource(R.string.cd_retry_message),
                tint = ErrorRed,
                modifier = Modifier
                    .padding(end = 6.dp, bottom = 6.dp)
                    .size(20.dp)
                    .clickable { onRetryClick(message) }
            )
        }

        val bubbleBackgroundModifier = if (isMine) {
            Modifier.background(
                brush = Brush.linearGradient(
                    colors = listOf(palette.myBubbleStart, palette.myBubbleEnd)
                ),
                shape = bubbleShape
            )
        } else {
            Modifier.background(
                color = palette.agentBubble,
                shape = bubbleShape
            )
        }

        Surface(
            color = Color.Transparent,
            shape = bubbleShape,
            shadowElevation = if (isMine) 1.dp else 1.dp,
            modifier = Modifier
                .widthIn(min = 84.dp, max = 300.dp)
                .clip(bubbleShape)
                .then(bubbleBackgroundModifier)
                .then(
                    if (isFailed) {
                        Modifier.clickable { onRetryClick(message) }
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(
                modifier = Modifier.padding(
                    start = 6.dp,
                    end = 6.dp,
                    top = 6.dp,
                    bottom = 6.dp
                )
            ) {
                val hasImage = !message.localImagePath.isNullOrBlank() || !message.imageUrl.isNullOrBlank()
                if (hasImage) {
                    MessageImageThumbnail(
                        message = message,
                        onClick = { onImageClick(message) }
                    )
                    if (!message.text.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }

                val textColor = if (isMine) palette.myBubbleText else palette.agentBubbleText
                val linkColor = if (isMine) Color(0xFFE0F2FE) else MaterialTheme.colorScheme.primary

                if (!message.text.isNullOrBlank()) {
                    val annotated = remember(message.text, linkColor) {
                        linkifyMessage(message.text, linkColor)
                    }
                    SelectionContainer {
                        Text(
                            text = annotated,
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                textDirection = TextDirection.Content
                            ),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    if (isFailed) {
                        Text(
                            text = "Tap to retry",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = Color(0xFFFFD6D6),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = if (isMine) palette.myBubbleMeta else palette.agentBubbleMeta
                    )
                    if (isMine) {
                        Spacer(modifier = Modifier.width(4.dp))
                        MessageStatusTick(status = message.status)
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageImageThumbnail(
    message: MessageEntity,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val modelData: Any? = remember(message.localImagePath, message.imageUrl) {
        val local = message.localImagePath
        if (!local.isNullOrBlank() && File(local).exists()) {
            File(local)
        } else {
            message.imageUrl?.let { ImageUtils.resolveImageUrl(it) }
        }
    }

    val ratio = remember(message.imageWidth, message.imageHeight) {
        val w = message.imageWidth ?: 4
        val h = message.imageHeight ?: 3
        if (w > 0 && h > 0) (w.toFloat() / h.toFloat()).coerceIn(0.65f, 1.6f) else 1.25f
    }

    AsyncImage(
        model = ImageRequest.Builder(context)
            .data(modelData)
            .crossfade(true)
            .build(),
        contentDescription = message.text ?: "Attached photo",
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .widthIn(min = 180.dp, max = 260.dp)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(11.dp))
            .background(Color.Black.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
    )
}

@Composable
private fun MessageStatusTick(status: String) {
    val palette = LocalChatPalette.current
    when (status) {
        MessageStatus.SENDING -> Icon(
            imageVector = Icons.Outlined.Schedule,
            contentDescription = "Sending",
            tint = palette.myBubbleMeta,
            modifier = Modifier.size(14.dp)
        )
        MessageStatus.SENT -> Icon(
            imageVector = Icons.Default.Check,
            contentDescription = "Sent",
            tint = palette.myBubbleMeta,
            modifier = Modifier.size(15.dp)
        )
        MessageStatus.DELIVERED -> Icon(
            imageVector = Icons.Default.DoneAll,
            contentDescription = "Delivered",
            tint = palette.myBubbleMeta,
            modifier = Modifier.size(16.dp)
        )
        MessageStatus.READ -> Icon(
            imageVector = Icons.Default.DoneAll,
            contentDescription = "Read",
            tint = TickReadBlue,
            modifier = Modifier.size(16.dp)
        )
        MessageStatus.FAILED -> Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = "Failed",
            tint = ErrorRed,
            modifier = Modifier.size(15.dp)
        )
    }
}

private fun linkifyMessage(text: String, linkColor: Color): AnnotatedString {
    return buildAnnotatedString {
        append(text)
        val matcher = Patterns.WEB_URL.matcher(text)
        while (matcher.find()) {
            val start = matcher.start()
            val end = matcher.end()
            val rawUrl = matcher.group()
            val normalizedUrl = if (
                rawUrl.startsWith("http://", ignoreCase = true) ||
                rawUrl.startsWith("https://", ignoreCase = true)
            ) {
                rawUrl
            } else {
                "https://$rawUrl"
            }
            addLink(
                url = LinkAnnotation.Url(
                    url = normalizedUrl,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline
                        )
                    )
                ),
                start = start,
                end = end
            )
        }
    }
}

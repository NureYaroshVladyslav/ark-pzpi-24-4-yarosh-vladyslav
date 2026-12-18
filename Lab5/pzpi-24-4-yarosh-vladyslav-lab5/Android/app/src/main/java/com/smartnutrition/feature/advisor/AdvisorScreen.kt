package com.smartnutrition.feature.advisor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalFocusManager
import com.smartnutrition.data.remote.AdvisorChatMessage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal const val MAX_CHAT_MESSAGE = 3000

@Composable
fun AdvisorScreen(onOpenRecipes: () -> Unit, onOpenScale: () -> Unit, chat: AdvisorChatViewModel, ownerId: String) {
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    val showOverview = chat.showOverview
    val messages = chat.messages
    val input = chat.input
    val sending = chat.sending
    val error = chat.error
    val model = chat.model

    LaunchedEffect(messages.size, sending, showOverview) {
        if (!showOverview) {
            // Index 0 is the welcome message; the last item may be the loading indicator.
            listState.scrollToItem(messages.size + if (sending) 1 else 0)
        }
    }

    if (chat.showChatConsent) {
        AlertDialog(
            onDismissRequest = chat::cancelConsent,
            title = { Text("Використання Google Gemini") },
            text = { Text("Для відповідей ШІ-порадник надсилає ваше повідомлення та до 12 попередніх повідомлень чату до Google Gemini. Не додавайте особисті дані. Згода діє до виходу з облікового запису.") },
            confirmButton = { TextButton(onClick = { chat.confirmConsent(ownerId) }) { Text("Погоджуюся") } },
            dismissButton = { TextButton(onClick = chat::cancelConsent) { Text("Скасувати") } }
        )
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("ШІ-Порадник", style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold)
                    Text(model?.takeUnless { it == "smartnutrition-topic-policy" }?.let { "Gemini · $it" } ?: "Кулінарний помічник",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!showOverview) {
                    TextButton(onClick = {
                        chat.newChat()
                        focusManager.clearFocus()
                    }, enabled = !sending && (messages.isNotEmpty() || input.isNotBlank())) {
                        Text("Новий чат")
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AdvisorTab(
                    label = "Чат", selected = !showOverview, enabled = !sending,
                    onClick = { chat.showOverview = false }, modifier = Modifier.weight(1f)
                )
                AdvisorTab(
                    label = "Огляд та ідеї", selected = showOverview, enabled = !sending,
                    onClick = { focusManager.clearFocus(); chat.showOverview = true },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (showOverview) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AdvisorContextScreen(ownerId, onOpenRecipes, onOpenScale, chat.contextState)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "welcome") {
                    ChatBubble(AdvisorChatMessage("assistant",
                        "Привіт! Я кулінарний помічник SmartNutrition. Запитуйте про рецепти, інгредієнти та приготування страв."))
                }
                items(messages) { message -> ChatBubble(message) }
                if (sending) {
                    item(key = "loading") {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("ШІ готує відповідь…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            error?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { chat.updateInput(it) },
                    placeholder = { Text("Напишіть повідомлення…") },
                    modifier = Modifier.weight(1f),
                    enabled = !sending,
                    minLines = 1,
                    maxLines = 4,
                    shape = RoundedCornerShape(16.dp),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        cursorColor = MaterialTheme.colorScheme.primary
                    )
                )
                Surface(shape = RoundedCornerShape(14.dp),
                    color = if (!sending && input.isNotBlank()) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant) {
                    IconButton(onClick = { chat.send(ownerId); focusManager.clearFocus() }, enabled = !sending && input.isNotBlank(),
                        modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Надіслати повідомлення",
                            tint = if (!sending && input.isNotBlank()) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text("ШІ може помилятися. Перевіряйте поради та враховуйте алергії.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun AdvisorTab(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surfaceVariant,
            labelColor = colors.onSurfaceVariant,
            selectedContainerColor = colors.primary.copy(alpha = 0.18f),
            selectedLabelColor = colors.onSurface
        ),
        label = {
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    )
}

@Composable
private fun ChatBubble(message: AdvisorChatMessage) {
    val isUser = message.role == "user"
    Row(Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top) {
        if (!isUser) {
            Surface(
                modifier = Modifier.padding(end = 8.dp, top = 2.dp).size(34.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(AdvisorStar, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp))
                }
            }
        }
        Surface(
            modifier = Modifier.widthIn(max = 290.dp),
            shape = RoundedCornerShape(
                topStart = if (isUser) 18.dp else 6.dp,
                topEnd = if (isUser) 6.dp else 18.dp,
                bottomStart = 18.dp,
                bottomEnd = 18.dp
            ),
            color = if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
            else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            val formattedContent = remember(message.content, isUser) {
                if (isUser) AnnotatedString(message.content)
                else formatAdvisorMarkdown(message.content)
            }
            Text(formattedContent, modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// Lightweight display-only Markdown for culinary chat replies.
// The original message is preserved for subsequent API requests.
private val advisorInlineMarkdown = Regex(
    """(\*\*\*|___)([^*_\r\n]+)\1|(\*\*|__)([^\r\n]+?)\3|(?<!\*)(\*)([^*\r\n]+)\5(?!\*)|(?<![\w_])(_)([^_\r\n]+)\7(?![\w_])"""
)
private val advisorHeading = Regex("""^\s{0,3}#{1,6}\s+(.+)$""")
private val advisorBullet = Regex("""^(\s*)[-*+]\s+""")

private fun formatAdvisorMarkdown(content: String): AnnotatedString = buildAnnotatedString {
    content.lines().forEachIndexed { index, rawLine ->
        if (index > 0) append("\n")
        val heading = advisorHeading.matchEntire(rawLine)
        val line = heading?.groupValues?.get(1)
            ?: advisorBullet.replaceFirst(rawLine, "\$1• ")

        if (heading != null) pushStyle(SpanStyle(fontWeight = FontWeight.Bold))

        var offset = 0
        advisorInlineMarkdown.findAll(line).forEach { match ->
            append(line.substring(offset, match.range.first))
            val groups = match.groupValues
            when {
                groups[1].isNotEmpty() -> {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
                    append(groups[2])
                }
                groups[3].isNotEmpty() -> {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(groups[4])
                }
                else -> {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(if (groups[5].isNotEmpty()) groups[6] else groups[8])
                }
            }
            pop()
            offset = match.range.last + 1
        }
        append(line.substring(offset))
        if (heading != null) pop()
    }
}

// A single four-point star, matching the agreed Web icon.
val AdvisorStar: ImageVector = ImageVector.Builder(
    name = "AdvisorStar", defaultWidth = 24.dp, defaultHeight = 24.dp,
    viewportWidth = 24f, viewportHeight = 24f
).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(12f, 3.5f); lineTo(14.2f, 9.8f); lineTo(20.5f, 12f)
        lineTo(14.2f, 14.2f); lineTo(12f, 20.5f); lineTo(9.8f, 14.2f)
        lineTo(3.5f, 12f); lineTo(9.8f, 9.8f); close()
    }
}.build()

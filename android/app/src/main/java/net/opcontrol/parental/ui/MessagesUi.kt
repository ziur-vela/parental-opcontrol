// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaPalette
import net.opcontrol.parental.core.MessageOutboxItem
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.core.MessageSendError
import net.opcontrol.parental.core.MessageSendResult
import net.opcontrol.parental.core.MessageTimeline
import net.opcontrol.parental.core.MessageTimelineRow
import net.opcontrol.parental.core.MessageUiStatus
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.ui.theme.LunaBodyFont
import net.opcontrol.parental.ui.theme.LunaDisplayFont
import net.opcontrol.parental.ui.theme.lunaColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

private sealed interface SendFeedback {
    data object Sent : SendFeedback
    data object Queued : SendFeedback
    data object EmptyInput : SendFeedback
    data object TooLong : SendFeedback
    data object Rejected : SendFeedback
    data object Failed : SendFeedback
    data class RateLimited(val minutes: Int) : SendFeedback
}

@Composable
fun UnreadBadge(count: Int, palette: LunaPalette, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val text = if (count > 99) "99+" else count.toString()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(palette.danger.lunaColor())
            .padding(horizontal = 6.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (palette.key == net.opcontrol.parental.core.LunaThemes.GRAY) Color.White else palette.accentInk.lunaColor(),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}

@Composable
fun MessageThreadList(
    palette: LunaPalette,
    thread: List<ChildMessageDto>,
    outbox: List<MessageOutboxItem>,
    onRetry: (String) -> Unit,
    onAck: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        configuration.locales.takeIf { it.size() > 0 }?.get(0) ?: Locale.getDefault()
    }
    val rows = remember(thread, outbox) { MessageTimeline.build(thread, outbox) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (rows.isEmpty()) {
            Text(
                text = stringResourceCompat(R.string.kid_no_messages),
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            return@Column
        }
        var lastDay: LocalDate? = null
        val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }
        for (row in rows) {
            val day = localDay(row.createdUtc)
            if (day != null && day != lastDay) {
                Text(
                    text = dayLabel(context, locale, day),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            if (day != null) lastDay = day
            MessageBubbleRow(
                palette = palette,
                row = row,
                timeFormat = timeFormat,
                onRetry = onRetry,
                onAck = onAck
            )
        }
    }
}

@Composable
private fun MessageBubbleRow(
    palette: LunaPalette,
    row: MessageTimelineRow,
    timeFormat: java.text.DateFormat,
    onRetry: (String) -> Unit,
    onAck: (String) -> Unit
) {
    val context = LocalContext.current
    val own = row.own
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .align(if (own) Alignment.CenterEnd else Alignment.CenterStart)
                .fillMaxWidth(0.88f),
            horizontalAlignment = if (own) Alignment.End else Alignment.Start
        ) {
            Text(
                text = if (own) stringResourceCompat(R.string.msg_sent_by_you)
                else row.senderName?.takeIf { it.isNotBlank() }
                    ?: stringResourceCompat(R.string.msg_your_parents),
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 9.5.sp
            )
            Spacer(Modifier.height(2.dp))
            val bubbleBg = if (own) palette.childBubble else palette.surface2
            val bubbleBorder = if (own) palette.childBubbleBorder else palette.surface2
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp, 14.dp, if (own) 4.dp else 14.dp, 14.dp))
                    .background(bubbleBg.lunaColor())
                    .border(1.dp, bubbleBorder.lunaColor(), RoundedCornerShape(14.dp, 14.dp, if (own) 4.dp else 14.dp, 14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                val text = if (row.message != null) MessageTexts.body(context, row.message)
                else MessageTexts.bodyText(context, row.text, row.preset)
                Text(
                    text = text,
                    color = palette.text.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val instant = TimeUtils.parseServerInstant(row.createdUtc)
                if (instant != null) {
                    Text(
                        text = timeFormat.format(Date.from(instant)),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 9.5.sp
                    )
                }
                if (own) {
                    val statusColor = when (row.status) {
                        MessageUiStatus.FAILED -> palette.danger
                        MessageUiStatus.PENDING -> palette.muted
                        else -> palette.success
                    }
                    Text(
                        text = "${MessageRules.icon(row.status)} ${stringResourceCompat(MessageTexts.statusLabelRes(row.status))}",
                        color = statusColor.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp
                    )
                    if (row.status == MessageUiStatus.FAILED && row.outbox != null) {
                        TextButton(onClick = { onRetry(row.outbox.clientMessageId) }) {
                            Text(
                                text = stringResourceCompat(R.string.msg_retry),
                                color = palette.accent.lunaColor(),
                                fontFamily = LunaBodyFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                    }
                } else if (row.requireAck && !row.acknowledged && row.message?.id != null) {
                    Button(
                        onClick = { onAck(row.message.id) },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent.lunaColor(),
                            contentColor = palette.accentInk.lunaColor()
                        ),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text(
                            text = stringResourceCompat(R.string.msg_got_it),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageComposer(
    palette: LunaPalette,
    modifier: Modifier = Modifier,
    onFeedbackChanged: ((String?) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val outbox by MessageRepository.outbox.collectAsState()
    val thread by MessageRepository.thread.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<SendFeedback?>(null) }
    var queuedClientMessageId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(outbox, thread, feedback, queuedClientMessageId) {
        if (feedback != SendFeedback.Queued) return@LaunchedEffect
        val queuedId = queuedClientMessageId ?: return@LaunchedEffect
        val item = outbox.firstOrNull { it.clientMessageId == queuedId }
        if (item?.failed == true) {
            feedback = SendFeedback.Failed
            return@LaunchedEffect
        }
        val stillPending = MessageRules.reconcileOutbox(thread, outbox, includeHeuristic = true)
            .any { it.clientMessageId == queuedId }
        if (!stillPending) {
            feedback = null
            queuedClientMessageId = null
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val quickReplies = listOf(
                R.string.msg_quick_more_time,
                R.string.msg_quick_homework,
                R.string.msg_quick_come_here
            )
            quickReplies.forEach { res ->
                val text = stringResourceCompat(res)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.surface.lunaColor())
                        .border(1.dp, palette.surface2.lunaColor(), RoundedCornerShape(50))
                        .clickable(enabled = !sending) { input = text }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = text,
                        color = palette.text.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                        maxLines = 1
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(MessageRules.MAX_TEXT_LENGTH) },
                placeholder = {
                    Text(
                        text = stringResourceCompat(R.string.msg_placeholder),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                },
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = palette.text.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                ),
                maxLines = 4,
                enabled = !sending,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent.lunaColor(),
                    unfocusedBorderColor = palette.surface2.lunaColor(),
                    cursorColor = palette.accent.lunaColor()
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (sending) return@Button
                    val text = input.trim()
                    val validation = MessageRules.validateText(text)
                    if (validation == MessageSendError.EMPTY_INPUT) {
                        feedback = SendFeedback.EmptyInput
                        return@Button
                    }
                    if (validation == MessageSendError.TOO_LONG) {
                        feedback = SendFeedback.TooLong
                        return@Button
                    }
                    sending = true
                    feedback = null
                    queuedClientMessageId = null
                    scope.launch {
                        val result: MessageSendResult = try {
                            MessageRepository.send(text)
                        } catch (_: Exception) {
                            MessageSendResult(ok = false, queued = true, error = MessageSendError.SEND_FAILED)
                        }
                        val next = feedbackFor(result)
                        feedback = next
                        queuedClientMessageId = if (next == SendFeedback.Queued) result.clientMessageId else null
                        if (result.ok || result.queued) input = ""
                        sending = false
                    }
                },
                enabled = !sending,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.success.lunaColor(),
                    contentColor = Color.White,
                    disabledContainerColor = palette.surface2.lunaColor(),
                    disabledContentColor = palette.muted.lunaColor()
                ),
                modifier = Modifier.height(54.dp)
            ) {
                Text(
                    text = stringResourceCompat(if (sending) R.string.msg_sending else R.string.msg_send),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val feedbackText = when (val current = feedback) {
                SendFeedback.Sent -> stringResourceCompat(R.string.msg_sent)
                SendFeedback.Queued -> stringResourceCompat(R.string.msg_queued)
                SendFeedback.EmptyInput -> stringResourceCompat(R.string.msg_empty_input)
                SendFeedback.TooLong -> stringResourceCompat(R.string.msg_too_long)
                SendFeedback.Rejected -> stringResourceCompat(R.string.msg_send_failed_hint)
                SendFeedback.Failed -> stringResourceCompat(R.string.msg_send_failed)
                is SendFeedback.RateLimited -> stringResourceCompat(R.string.msg_rate_limited, current.minutes)
                null -> ""
            }
            Text(
                text = feedbackText,
                color = if (feedback is SendFeedback.RateLimited || feedback is SendFeedback.Rejected || feedback is SendFeedback.Failed) {
                    palette.danger.lunaColor()
                } else palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.5.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${input.length}/${MessageRules.MAX_TEXT_LENGTH}",
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontSize = 10.sp
            )
        }
    }
}

private fun feedbackFor(result: MessageSendResult): SendFeedback = when {
    result.ok -> SendFeedback.Sent
    result.queued -> SendFeedback.Queued
    result.error == MessageSendError.EMPTY_INPUT -> SendFeedback.EmptyInput
    result.error == MessageSendError.TOO_LONG -> SendFeedback.TooLong
    result.error == MessageSendError.RATE_LIMITED -> SendFeedback.RateLimited(result.retryAfterMinutes ?: 1)
    result.error == MessageSendError.REJECTED -> SendFeedback.Rejected
    else -> SendFeedback.Queued
}

private fun localDay(value: String?): LocalDate? {
    val instant = TimeUtils.parseServerInstant(value) ?: return null
    return instant.atZone(ZoneId.systemDefault()).toLocalDate()
}

@Composable
private fun dayLabel(context: Context, locale: Locale, day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> context.getString(R.string.msg_today)
        today.minusDays(1) -> context.getString(R.string.msg_yesterday)
        else -> DateTimeFormatter.ofPattern("EEE d MMM", locale).format(day)
    }
}

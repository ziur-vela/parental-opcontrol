// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaPalette
import net.opcontrol.parental.core.LunaSubjects
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.net.LunaApiClient
import net.opcontrol.parental.net.LunaApiException
import net.opcontrol.parental.net.LunaChatDto
import net.opcontrol.parental.net.LunaChildMessageDto
import net.opcontrol.parental.net.LunaMessageResponse
import net.opcontrol.parental.net.LunaStatusDto
import net.opcontrol.parental.net.LUNA_ROLE_CHILD
import net.opcontrol.parental.ui.theme.LunaBodyFont
import net.opcontrol.parental.ui.theme.LunaDisplayFont
import net.opcontrol.parental.ui.theme.lunaColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.UUID

private enum class LunaScreen { LOADING, HOME, CHAT, CHATS, PAUSED, OFFLINE }

private enum class LunaWaitingState { NONE, THINKING, SEARCHING }

private data class LunaDisplayMessage(
    val dto: LunaChildMessageDto,
    val pending: Boolean = false,
    val status: String = ""
)

@Composable
fun LunaChatScreen(
    api: LunaApiClient,
    palette: LunaPalette,
    animate: Boolean,
    onToggleTheme: () -> Unit,
    onClose: () -> Unit,
    onStatus: (LunaStatusDto?) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(LunaScreen.LOADING) }
    var status by remember { mutableStateOf<LunaStatusDto?>(null) }
    var chats by remember { mutableStateOf<List<LunaChatDto>>(emptyList()) }
    var chat by remember { mutableStateOf<LunaChatDto?>(null) }
    var messages by remember { mutableStateOf<List<LunaDisplayMessage>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var homeNotice by remember { mutableStateOf<String?>(null) }
    var limitReached by remember { mutableStateOf(false) }
    var cooldown by remember { mutableStateOf(false) }
    var requestSent by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(LunaWaitingState.NONE) }
    var pausedDetail by remember { mutableStateOf<String?>(null) }
    var sendError by remember { mutableStateOf(false) }
    var chatFilter by remember { mutableStateOf("all") }

    LaunchedEffect(status) { onStatus(status) }

    suspend fun loadChats(): Boolean = try {
        val all = withContext(Dispatchers.IO) { api.getChats(includeHidden = true) }
        chats = all.filter { !it.hiddenByChild }
        true
    } catch (_: Exception) {
        false
    }

    suspend fun openChat(target: LunaChatDto) {
        chat = target
        notice = status?.notice
        limitReached = status?.dailyLimitReached == true
        val until = TimeUtils.parseServerInstant(status?.cooldownUntilUtc)
        cooldown = until != null && until.isAfter(Instant.now())
        requestSent = false
        sendError = false
        waiting = LunaWaitingState.NONE
        val loaded = try {
            withContext(Dispatchers.IO) { api.getMessages(target.id) }
        } catch (ex: LunaApiException) {
            if (ex.status == 400 || ex.status == 404) {
                chats = chats.filter { it.id != target.id }
                chat = null
                homeNotice = context.getString(R.string.luna_chat_removed)
                screen = LunaScreen.HOME
                return
            }
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        messages = loaded.map { LunaDisplayMessage(it) }
        screen = LunaScreen.CHAT
    }

    suspend fun init() {
        screen = LunaScreen.LOADING
        try {
            val st = withContext(Dispatchers.IO) { api.getStatus() }
            status = st
            if (!st.enabled) {
                pausedDetail = null
                screen = LunaScreen.PAUSED
                return
            }
            loadChats()
            screen = LunaScreen.HOME
        } catch (ex: LunaApiException) {
            if (ex.status == 401 || ex.status == 403) {
                pausedDetail = ex.message
                screen = LunaScreen.PAUSED
            } else {
                screen = LunaScreen.OFFLINE
            }
        } catch (_: Exception) {
            screen = LunaScreen.OFFLINE
        }
    }

    fun startChat(subject: String) {
        scope.launch {
            try {
                val created = withContext(Dispatchers.IO) { api.createChat(subject) }
                loadChats()
                homeNotice = null
                openChat(created)
            } catch (ex: LunaApiException) {
                if (ex.status == 401 || ex.status == 403) {
                    pausedDetail = ex.message
                    screen = LunaScreen.PAUSED
                } else {
                    screen = LunaScreen.OFFLINE
                }
            } catch (_: Exception) {
                screen = LunaScreen.OFFLINE
            }
        }
    }

    fun sendMessage(raw: String) {
        val text = raw.trim().take(1000)
        val currentChat = chat
        if (sending || currentChat == null || text.isEmpty()) return
        input = ""
        sending = true
        notice = null
        sendError = false
        val localId = UUID.randomUUID().toString()
        val local = LunaChildMessageDto(
            id = localId,
            chatId = currentChat.id,
            role = LUNA_ROLE_CHILD,
            text = text,
            createdUtc = Instant.now().toString(),
            flag = "none"
        )
        messages = messages + LunaDisplayMessage(
            local,
            pending = true,
            status = context.getString(R.string.luna_status_sending)
        )
        waiting = LunaWaitingState.THINKING
        scope.launch {
            val poll = launch {
                while (isActive) {
                    delay(650)
                    try {
                        val activity = withContext(Dispatchers.IO) { api.getActivity(currentChat.id) }
                        waiting = if (activity.state.equals("searching", ignoreCase = true)) {
                            LunaWaitingState.SEARCHING
                        } else {
                            LunaWaitingState.THINKING
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        break
                    }
                }
            }
            try {
                val response = withContext(Dispatchers.IO) { api.sendMessage(currentChat.id, text) }
                poll.cancel()
                if (waiting == LunaWaitingState.SEARCHING) {
                    waiting = LunaWaitingState.THINKING
                    delay(350)
                }
                waiting = LunaWaitingState.NONE
                val child = response.childMessage ?: local
                messages = messages.map {
                    if (it.dto.id == localId) {
                        LunaDisplayMessage(child, pending = false, status = context.getString(R.string.luna_status_sent))
                    } else {
                        it
                    }
                }
                limitReached = response.limitReached
                cooldown = response.cooldown
                notice = if (response.lunaMessage == null) response.notice else null
                if (response.lunaMessage == null && !response.limitReached && !response.cooldown &&
                    !response.notice.isNullOrBlank()
                ) {
                    pausedDetail = response.notice
                    screen = LunaScreen.PAUSED
                    return@launch
                }
                status = status?.copy(
                    messagesLeftToday = response.messagesLeftToday,
                    dailyLimitReached = response.limitReached,
                    cooldownUntilUtc = if (response.cooldown) {
                        Instant.now().plusSeconds(15 * 60).toString()
                    } else {
                        status?.cooldownUntilUtc
                    }
                )
                response.lunaMessage?.let { messages = messages + LunaDisplayMessage(it) }
                loadChats()
            } catch (ce: CancellationException) {
                poll.cancel()
                throw ce
            } catch (_: Exception) {
                poll.cancel()
                waiting = LunaWaitingState.NONE
                messages = messages.map {
                    if (it.dto.id == localId) {
                        it.copy(pending = false, status = context.getString(R.string.luna_status_failed))
                    } else {
                        it
                    }
                }
                sendError = true
            } finally {
                sending = false
            }
        }
    }

    fun requestMore() {
        if (requestSent) return
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api.requestMore() }
                requestSent = true
            } catch (_: Exception) {
                notice = context.getString(R.string.luna_chat_send_error)
            }
        }
    }

    LaunchedEffect(Unit) { init() }

    Box(modifier = Modifier.fillMaxSize().background(palette.bg.lunaColor())) {
        LunaBackdrop(palette)
        when (screen) {
            LunaScreen.LOADING -> LunaStateView(
                palette = palette,
                title = stringResourceCompat(R.string.luna_common_loading),
                detail = "",
                sleepy = false,
                showRetry = false,
                onRetry = {},
                onClose = onClose
            )
            LunaScreen.PAUSED -> LunaStateView(
                palette = palette,
                title = stringResourceCompat(R.string.luna_chat_paused),
                detail = pausedDetail ?: stringResourceCompat(R.string.luna_chat_paused_detail),
                sleepy = true,
                showRetry = false,
                onRetry = {},
                onClose = onClose
            )
            LunaScreen.OFFLINE -> LunaStateView(
                palette = palette,
                title = stringResourceCompat(R.string.luna_chat_offline),
                detail = "",
                sleepy = true,
                showRetry = true,
                onRetry = { scope.launch { init() } },
                onClose = onClose
            )
            LunaScreen.HOME -> LunaHomeView(
                palette = palette,
                status = status,
                chats = chats,
                notice = homeNotice,
                onSubject = { startChat(it) },
                onOpenChat = { scope.launch { openChat(it) } },
                onSeeAll = { screen = LunaScreen.CHATS },
                onToggleTheme = onToggleTheme
            )
            LunaScreen.CHATS -> LunaChatsView(
                palette = palette,
                chats = chats,
                filter = chatFilter,
                onFilter = { chatFilter = it },
                onBack = { screen = LunaScreen.HOME },
                onOpenChat = { scope.launch { openChat(it) } },
                onToggleTheme = onToggleTheme
            )
            LunaScreen.CHAT -> LunaChatView(
                palette = palette,
                animate = animate,
                chat = chat,
                status = status,
                messages = messages,
                input = input,
                onInput = { input = it },
                sending = sending,
                waiting = waiting,
                notice = notice,
                limitReached = limitReached,
                cooldown = cooldown,
                requestSent = requestSent,
                sendError = sendError,
                onSend = { sendMessage(input) },
                onAskParents = { requestMore() },
                onOkLimit = {
                    limitReached = false
                    screen = LunaScreen.HOME
                },
                onBack = {
                    screen = LunaScreen.HOME
                    scope.launch { loadChats() }
                },
                onToggleTheme = onToggleTheme
            )
        }
    }
}

@Composable
private fun LunaStateView(
    palette: LunaPalette,
    title: String,
    detail: String,
    sleepy: Boolean,
    showRetry: Boolean,
    onRetry: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        LunaMoonFace(84.dp, palette, sleepy = sleepy)
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            color = palette.text.lunaColor(),
            fontFamily = LunaDisplayFont,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            textAlign = TextAlign.Center
        )
        if (detail.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = detail,
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(16.dp))
        if (showRetry) {
            LunaPillButton(
                text = stringResourceCompat(R.string.luna_chat_retry),
                palette = palette,
                primary = true,
                onClick = onRetry
            )
            Spacer(Modifier.height(8.dp))
        }
        LunaPillButton(
            text = stringResourceCompat(R.string.luna_common_close_short),
            palette = palette,
            primary = false,
            onClick = onClose
        )
    }
}

@Composable
private fun LunaHomeView(
    palette: LunaPalette,
    status: LunaStatusDto?,
    chats: List<LunaChatDto>,
    notice: String?,
    onSubject: (String) -> Unit,
    onOpenChat: (LunaChatDto) -> Unit,
    onSeeAll: () -> Unit,
    onToggleTheme: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            LunaMoonFace(44.dp, palette)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                val name = status?.childFirstName?.trim().orEmpty()
                Text(
                    text = if (name.isNotEmpty()) {
                        stringResourceCompat(R.string.luna_home_hi, name)
                    } else {
                        stringResourceCompat(R.string.luna_home_hi_plain)
                    },
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 21.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResourceCompat(R.string.luna_home_question),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                    maxLines = 2
                )
            }
            LunaThemeToggle(palette, onToggleTheme)
        }
        if (!notice.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            LunaNoticeBanner(notice, palette)
        }
        Spacer(Modifier.height(12.dp))
        val subjects = LunaSubjects.All
        for (row in 0 until 2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                for (col in 0 until 3) {
                    val subject = subjects[row * 3 + col]
                    val style = palette.subject(subject)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(78.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(style.tile))
                            .border(1.dp, Color(style.shadow), RoundedCornerShape(18.dp))
                            .clickable { onSubject(subject) }
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            LunaSubjectIcon(subject, Color(style.ink), 26.dp)
                            Text(
                                text = stringResourceCompat(lunaSubjectLabel(subject)),
                                color = Color(style.ink),
                                fontFamily = LunaDisplayFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            if (row == 0) Spacer(Modifier.height(7.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResourceCompat(R.string.luna_home_my_chats),
                color = palette.text.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResourceCompat(R.string.luna_home_see_all),
                color = if (palette.key == "gray") Color(0xFF7A5F00) else palette.accent.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                modifier = Modifier.clickable(onClick = onSeeAll).padding(6.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        if (chats.isEmpty()) {
            Text(
                text = stringResourceCompat(R.string.luna_home_no_chats),
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp
            )
        } else {
            chats.take(3).forEach { chat ->
                LunaChatRow(chat, palette, onClick = { onOpenChat(chat) })
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResourceCompat(R.string.luna_disclaimer),
            color = palette.soft.lunaColor(),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)
        )
    }
}

@Composable
private fun LunaChatRow(chat: LunaChatDto, palette: LunaPalette, onClick: () -> Unit) {
    val context = LocalContext.current
    val style = palette.subject(chat.subject)
    val title = chat.title.ifBlank { stringResourceCompat(R.string.luna_chat_new_chat) }
    val subtitle = "${stringResourceCompat(lunaSubjectLabel(chat.subject))} · ${lunaWhenLabel(chat.lastMessageUtc)}"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surface.lunaColor())
            .border(1.dp, palette.surface2.lunaColor(), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(style.tile)),
            contentAlignment = Alignment.Center
        ) {
            LunaSubjectIcon(chat.subject, Color(style.ink), 20.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.text.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun lunaWhenLabel(instantText: String?): String {
    val date = TimeUtils.parseServerInstant(instantText)?.atZone(ZoneId.systemDefault())?.toLocalDate()
    val today = LocalDate.now()
    return when {
        date == null -> ""
        date == today -> stringResourceCompat(R.string.luna_chats_today)
        date.isAfter(today.minusDays(6)) -> stringResourceCompat(R.string.luna_chats_this_week)
        else -> stringResourceCompat(R.string.luna_chats_earlier)
    }
}

@Composable
private fun LunaChatsView(
    palette: LunaPalette,
    chats: List<LunaChatDto>,
    filter: String,
    onFilter: (String) -> Unit,
    onBack: () -> Unit,
    onOpenChat: (LunaChatDto) -> Unit,
    onToggleTheme: () -> Unit
) {
    val filtered = if (filter == "all") chats else chats.filter { it.subject == filter }
    val today = LocalDate.now()
    fun localDate(chat: LunaChatDto): LocalDate? =
        TimeUtils.parseServerInstant(chat.lastMessageUtc)?.atZone(ZoneId.systemDefault())?.toLocalDate()

    val todayChats = filtered.filter { localDate(it) == today }
    val weekChats = filtered.filter {
        val date = localDate(it)
        date != null && date != today && date.isAfter(today.minusDays(6))
    }
    val earlierChats = filtered.filter {
        val date = localDate(it)
        date == null || !date.isAfter(today.minusDays(6))
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            LunaIconBox(palette, onClick = onBack) {
                LunaBackGlyph(palette.text.lunaColor())
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResourceCompat(R.string.luna_home_my_chats),
                color = palette.text.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp,
                modifier = Modifier.weight(1f)
            )
            LunaThemeToggle(palette, onToggleTheme)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val filters = listOf("all") + LunaSubjects.All
            filters.forEach { key ->
                val active = key == filter
                val label = if (key == "all") {
                    stringResourceCompat(R.string.luna_common_all)
                } else {
                    stringResourceCompat(lunaSubjectLabel(key))
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (active) palette.surface2.lunaColor() else Color.Transparent)
                        .border(
                            if (active) 1.5.dp else 0.dp,
                            if (active) palette.accent.lunaColor() else Color.Transparent,
                            RoundedCornerShape(50)
                        )
                        .clickable { onFilter(key) }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        color = if (active) palette.text.lunaColor() else palette.muted.lunaColor(),
                        fontFamily = LunaDisplayFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        ) {
            if (filtered.isEmpty()) {
                Text(
                    text = stringResourceCompat(R.string.luna_home_no_chats),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp
                )
            }
            LunaChatGroup(stringResourceCompat(R.string.luna_chats_today), todayChats, palette, onOpenChat)
            LunaChatGroup(stringResourceCompat(R.string.luna_chats_this_week), weekChats, palette, onOpenChat)
            LunaChatGroup(stringResourceCompat(R.string.luna_chats_earlier), earlierChats, palette, onOpenChat)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LunaChatGroup(
    title: String,
    chats: List<LunaChatDto>,
    palette: LunaPalette,
    onOpenChat: (LunaChatDto) -> Unit
) {
    if (chats.isEmpty()) return
    Text(
        text = title,
        color = palette.text.lunaColor(),
        fontFamily = LunaDisplayFont,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
    )
    chats.forEach { chat -> LunaChatRow(chat, palette, onClick = { onOpenChat(chat) }) }
}

@Composable
private fun LunaChatView(
    palette: LunaPalette,
    animate: Boolean,
    chat: LunaChatDto?,
    status: LunaStatusDto?,
    messages: List<LunaDisplayMessage>,
    input: String,
    onInput: (String) -> Unit,
    sending: Boolean,
    waiting: LunaWaitingState,
    notice: String?,
    limitReached: Boolean,
    cooldown: Boolean,
    requestSent: Boolean,
    sendError: Boolean,
    onSend: () -> Unit,
    onAskParents: () -> Unit,
    onOkLimit: () -> Unit,
    onBack: () -> Unit,
    onToggleTheme: () -> Unit
) {
    val current = chat ?: return
    val style = palette.subject(current.subject)
    val listState = rememberLazyListState()
    val totalItems = messages.size + (if (waiting != LunaWaitingState.NONE) 1 else 0) + (if (sendError) 1 else 0)

    LaunchedEffect(totalItems, waiting, sending) {
        if (totalItems > 0) {
            try {
                if (animate) listState.animateScrollToItem(totalItems - 1)
                else listState.scrollToItem(totalItems - 1)
            } catch (_: Exception) {
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            LunaIconBox(palette, onClick = onBack) {
                LunaBackGlyph(palette.text.lunaColor())
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(style.tile)),
                contentAlignment = Alignment.Center
            ) {
                LunaSubjectIcon(current.subject, Color(style.dot), 18.dp)
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResourceCompat(
                        R.string.luna_subject_with_luna,
                        stringResourceCompat(lunaSubjectLabel(current.subject))
                    ),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = current.title.ifBlank { stringResourceCompat(R.string.luna_chat_new_chat) },
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LunaThemeToggle(palette, onToggleTheme)
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty() && waiting == LunaWaitingState.NONE && !limitReached) {
                Text(
                    text = stringResourceCompat(R.string.luna_chat_no_messages),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp)
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages.size) { index ->
                    val message = messages[index]
                    if (message.dto.role == LUNA_ROLE_CHILD) {
                        LunaChildBubble(message, palette)
                    } else {
                        LunaLunaBubble(message, palette, current.subject)
                    }
                }
                if (waiting != LunaWaitingState.NONE) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            LunaWaitingBubble(
                                palette = palette,
                                searching = waiting == LunaWaitingState.SEARCHING,
                                animate = animate
                            )
                        }
                    }
                }
                if (sendError) {
                    item {
                        LunaNoticeBanner(stringResourceCompat(R.string.luna_chat_send_error), palette)
                    }
                }
            }
        }

        val left = status?.messagesLeftToday ?: 0
        if (left in 1..5 && !limitReached) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = if (left == 1) {
                        stringResourceCompat(R.string.luna_chat_messages_left_one)
                    } else {
                        stringResourceCompat(R.string.luna_chat_messages_left, left)
                    },
                    color = palette.accentInk.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.lunaColor())
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        if (!limitReached && !notice.isNullOrBlank()) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)) {
                LunaNoticeBanner(notice, palette)
            }
        } else if (cooldown && !limitReached) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)) {
                LunaNoticeBanner(stringResourceCompat(R.string.luna_chat_cooldown), palette)
            }
        }

        if (limitReached) {
            LunaLimitPanel(
                palette = palette,
                notice = notice,
                requestSent = requestSent,
                onAskParents = onAskParents,
                onOk = onOkLimit
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { if (it.length <= 1000) onInput(it) },
                        enabled = !cooldown && !sending,
                        placeholder = {
                            Text(
                                text = stringResourceCompat(R.string.luna_chat_placeholder),
                                color = palette.muted.lunaColor(),
                                fontFamily = LunaBodyFont,
                                fontSize = 12.5.sp
                            )
                        },
                        textStyle = TextStyle(
                            color = palette.text.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        ),
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.surface2.lunaColor(),
                            unfocusedBorderColor = palette.surface2.lunaColor(),
                            disabledBorderColor = palette.surface2.lunaColor(),
                            focusedContainerColor = palette.inputBg.lunaColor(),
                            unfocusedContainerColor = palette.inputBg.lunaColor(),
                            disabledContainerColor = palette.inputBg.lunaColor(),
                            cursorColor = palette.accent.lunaColor(),
                            focusedTextColor = palette.text.lunaColor(),
                            unfocusedTextColor = palette.text.lunaColor(),
                            disabledTextColor = palette.muted.lunaColor()
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { if (!cooldown && !sending) onSend() }),
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp, max = 130.dp)
                    )
                    val askEnabled = !cooldown && !sending && input.isNotBlank()
                    Box(
                        modifier = Modifier
                            .height(46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(
                                if (askEnabled) palette.accent.lunaColor()
                                else palette.surface2.lunaColor().copy(alpha = 0.6f)
                            )
                            .clickable(enabled = askEnabled) { onSend() }
                            .padding(horizontal = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResourceCompat(R.string.luna_chat_ask),
                            color = if (askEnabled) palette.accentInk.lunaColor() else palette.muted.lunaColor(),
                            fontFamily = LunaDisplayFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }
                    val voiceLabel = stringResourceCompat(R.string.luna_voice_soon)
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surface.lunaColor())
                            .border(1.dp, palette.surface2.lunaColor(), RoundedCornerShape(14.dp))
                            .semantics { contentDescription = voiceLabel },
                        contentAlignment = Alignment.Center
                    ) {
                        LunaMicIcon(palette.muted.lunaColor(), 21.dp)
                    }
                }
                Text(
                    text = stringResourceCompat(R.string.luna_voice_soon),
                    color = palette.soft.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResourceCompat(R.string.luna_disclaimer),
                    color = palette.soft.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.5.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun LunaChildBubble(message: LunaDisplayMessage, palette: LunaPalette) {
    val context = LocalContext.current
    val flagged = message.dto.flag.equals("blocked", ignoreCase = true) ||
        message.dto.flag.equals("urgent", ignoreCase = true)
    val gray = palette.key == "gray"
    val bg = if (flagged) {
        if (gray) Color(0xFFF4ECE1) else Color(0xFF3D3478)
    } else {
        palette.childChatBg.lunaColor()
    }
    val ink = if (flagged) {
        if (gray) Color(0xFF5A4A33) else Color(0xFFD9D3FF)
    } else {
        palette.childChatInk.lunaColor()
    }
    val border = if (flagged) {
        if (gray) Color(0xFFC9A26B) else Color(0xFF6B5FC4)
    } else {
        palette.childChatBorder.lunaColor()
    }
    val timeText = remember(message.dto.createdUtc) {
        TimeUtils.parseServerInstant(message.dto.createdUtc)?.let {
            DateFormat.getTimeFormat(context).format(Date.from(it))
        }.orEmpty()
    }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Spacer(Modifier.weight(0.1f))
        Column(
            modifier = Modifier.weight(0.8f),
            horizontalAlignment = Alignment.End
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp))
                    .background(bg)
                    .border(if (flagged) 0.dp else 1.dp, border, RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Text(
                    text = message.dto.text,
                    color = ink,
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${stringResourceCompat(R.string.luna_chat_sent_by_you)} · $timeText · ${message.status}",
                    color = ink.copy(alpha = 0.85f),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.5.sp
                )
            }
            if (flagged) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResourceCompat(R.string.luna_chat_blocked_note),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
        }
        Box(modifier = Modifier.padding(start = 8.dp, top = 2.dp)) {
            LunaMoonFace(30.dp, palette)
        }
    }
}

@Composable
private fun LunaLunaBubble(message: LunaDisplayMessage, palette: LunaPalette, subject: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(modifier = Modifier.padding(end = 8.dp, top = 2.dp)) {
            LunaMoonFace(30.dp, palette)
        }
        Column(modifier = Modifier.weight(0.86f)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.lunaBubble.lunaColor())
                    .border(1.dp, palette.lunaBubbleBorder.lunaColor(), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                LunaRichContent(message.dto.text, palette, subject)
            }
            message.dto.sources?.let { sources ->
                if (sources.isNotEmpty()) LunaSourcesRow(sources, palette)
            }
        }
    }
}

@Composable
private fun LunaLimitPanel(
    palette: LunaPalette,
    notice: String?,
    requestSent: Boolean,
    onAskParents: () -> Unit,
    onOk: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LunaMoonFace(58.dp, palette, sleepy = true)
        Text(
            text = stringResourceCompat(R.string.luna_chat_limit_title),
            color = palette.text.lunaColor(),
            fontFamily = LunaDisplayFont,
            fontWeight = FontWeight.Bold,
            fontSize = 19.sp,
            textAlign = TextAlign.Center
        )
        Text(
            text = notice?.takeIf { it.isNotBlank() } ?: stringResourceCompat(R.string.luna_chat_rest_until_tomorrow),
            color = palette.muted.lunaColor(),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LunaPillButton(
                text = stringResourceCompat(
                    if (requestSent) R.string.luna_chat_request_sent else R.string.luna_chat_ask_parents
                ),
                palette = palette,
                primary = true,
                enabled = !requestSent,
                onClick = onAskParents
            )
            LunaPillButton(
                text = stringResourceCompat(R.string.luna_chat_ok),
                palette = palette,
                primary = false,
                onClick = onOk
            )
        }
    }
}

@Composable
private fun LunaNoticeBanner(text: String, palette: LunaPalette) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surface.lunaColor())
            .border(1.dp, palette.danger.lunaColor(), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            color = palette.text.lunaColor(),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun LunaPillButton(
    text: String,
    palette: LunaPalette,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val bg = if (primary) palette.accent else palette.surface
    val fg = if (primary) palette.accentInk else palette.text
    Box(
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (enabled) bg.lunaColor() else palette.surface2.lunaColor().copy(alpha = 0.6f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) fg.lunaColor() else palette.muted.lunaColor(),
            fontFamily = LunaDisplayFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1
        )
    }
}

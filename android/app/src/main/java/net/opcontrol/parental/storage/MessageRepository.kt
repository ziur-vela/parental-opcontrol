// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.opcontrol.parental.core.MessageJson
import net.opcontrol.parental.core.MessageOutboxItem
import net.opcontrol.parental.core.MessageOutboxQueue
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.core.MessageSendError
import net.opcontrol.parental.core.MessageSendResult
import net.opcontrol.parental.core.MessageStatusAction
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.net.DeviceApi
import java.time.Instant
import java.util.UUID

object MessageRepository {
    private const val TAG = "OpControlMessages"
    private const val PREFS = "opcontrol_messages"
    private const val KEY_THREAD = "thread"
    private const val KEY_OUTBOX = "outbox"
    private const val KEY_STATUS = "status_queue"
    private const val KEY_SEND_TIMES = "send_times"
    private const val KEY_NOTIFIED = "notified_ids"
    private const val MAX_THREAD = 300
    private const val MAX_NOTIFIED = 500

    private val gson = Gson()
    private val mutex = Mutex()
    private lateinit var appContext: Context
    private var initialized = false
    private var prefs: android.content.SharedPreferences? = null

    private val _thread = MutableStateFlow<List<ChildMessageDto>>(emptyList())
    val thread: StateFlow<List<ChildMessageDto>> = _thread

    private val _outbox = MutableStateFlow<List<MessageOutboxItem>>(emptyList())
    val outbox: StateFlow<List<MessageOutboxItem>> = _outbox

    private val _incomingEvents = MutableSharedFlow<ChildMessageDto>(extraBufferCapacity = 32)
    val incomingEvents: SharedFlow<ChildMessageDto> = _incomingEvents.asSharedFlow()

    private var statusQueue: MutableList<MessageStatusAction> = mutableListOf()
    private var sendTimes: MutableList<Instant> = mutableListOf()
    private var notifiedIds: MutableSet<String> = linkedSetOf()

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            val p = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            _thread.value = MessageRules.normalizeThread(
                readList<ChildMessageDto>(p.getString(KEY_THREAD, null), object : TypeToken<List<ChildMessageDto>>() {}.type)
            )
            val persistedOutbox = readList<MessageOutboxItem>(p.getString(KEY_OUTBOX, null), object : TypeToken<List<MessageOutboxItem>>() {}.type)
            _outbox.value = MessageRules.reconcileOutbox(_thread.value, persistedOutbox)
            if (_outbox.value.size != persistedOutbox.size) persistOutbox()
            statusQueue = readList<MessageStatusAction>(p.getString(KEY_STATUS, null), object : TypeToken<List<MessageStatusAction>>() {}.type).toMutableList()
            sendTimes = readList<String>(p.getString(KEY_SEND_TIMES, null), object : TypeToken<List<String>>() {}.type)
                .mapNotNull { TimeUtils.parseServerInstant(it) }.toMutableList()
            notifiedIds = readList<String>(p.getString(KEY_NOTIFIED, null), object : TypeToken<List<String>>() {}.type)
                .toCollection(linkedSetOf())
            initialized = true
        }
    }

    fun clear() {
        prefs?.edit()?.clear()?.apply()
        _thread.value = emptyList()
        _outbox.value = emptyList()
        statusQueue = mutableListOf()
        sendTimes = mutableListOf()
        notifiedIds = linkedSetOf()
    }

    fun unreadCount(): Int = MessageRules.unreadCount(_thread.value)

    private fun <T> readList(json: String?, type: java.lang.reflect.Type): List<T> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            gson.fromJson<List<T>>(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistThread() {
        val list = _thread.value.takeLast(MAX_THREAD)
        prefs?.edit()?.putString(KEY_THREAD, gson.toJson(list))?.apply()
    }

    private fun persistOutbox() {
        prefs?.edit()?.putString(KEY_OUTBOX, gson.toJson(_outbox.value))?.apply()
    }

    private fun persistStatus() {
        prefs?.edit()?.putString(KEY_STATUS, gson.toJson(statusQueue))?.apply()
    }

    private fun persistSendTimes() {
        prefs?.edit()?.putString(KEY_SEND_TIMES, gson.toJson(sendTimes.map { it.toString() }))?.apply()
    }

    private fun persistNotified() {
        while (notifiedIds.size > MAX_NOTIFIED) {
            val first = notifiedIds.firstOrNull() ?: break
            notifiedIds.remove(first)
        }
        prefs?.edit()?.putString(KEY_NOTIFIED, gson.toJson(notifiedIds.toList()))?.apply()
    }

    private fun setThread(list: List<ChildMessageDto>) {
        _thread.value = MessageRules.normalizeThread(list).takeLast(MAX_THREAD)
        persistThread()
    }

    private fun upsertLocal(message: ChildMessageDto) {
        setThread(MessageRules.upsert(_thread.value, message))
    }

    private fun setOutbox(items: List<MessageOutboxItem>) {
        _outbox.value = items
        persistOutbox()
    }

    private fun reconcileOutboxLocked() {
        val current = _outbox.value
        if (current.isEmpty()) return
        val remaining = MessageRules.reconcileOutbox(_thread.value, current)
        if (remaining.size != current.size) setOutbox(remaining)
    }

    suspend fun sync() {
        initIfNeeded()
        mutex.withLock {
            try {
                flushOutboxLocked()
            } catch (ex: Exception) {
                Log.w(TAG, "Outbox flush failed", ex)
            }
            try {
                flushStatusLocked()
            } catch (ex: Exception) {
                Log.w(TAG, "Status flush failed", ex)
            }
            try {
                fetchThreadLocked()
            } catch (ex: Exception) {
                Log.w(TAG, "Thread fetch failed", ex)
            }
        }
    }

    suspend fun handleIncoming(message: ChildMessageDto) {
        initIfNeeded()
        mutex.withLock {
            if (message.deleted == true) {
                upsertLocal(message)
                return
            }
            if (message.id.isNullOrBlank()) return
            upsertLocal(message)
            if (MessageRules.isOwnMessage(message)) reconcileOutboxLocked()
            if (MessageRules.isParentMessage(message)) {
                if (message.deliveredUtc == null) {
                    reportStatusLocked(message.id, MessageRules.statusActionKindDelivered())
                }
                maybeNotifyLocked(message)
            }
        }
    }

    suspend fun applyStatus(message: ChildMessageDto) {
        initIfNeeded()
        mutex.withLock {
            if (message.id.isNullOrBlank()) return
            if (message.deleted == true) {
                upsertLocal(message)
                return
            }
            upsertLocal(message)
            if (MessageRules.isOwnMessage(message)) reconcileOutboxLocked()
        }
    }

    suspend fun markDelivered(messageId: String) {
        initIfNeeded()
        mutex.withLock { reportStatusLocked(messageId, MessageRules.statusActionKindDelivered()) }
    }

    suspend fun markSeen(messageId: String) {
        initIfNeeded()
        mutex.withLock { reportStatusLocked(messageId, MessageRules.statusActionKindSeen()) }
    }

    suspend fun markAcknowledged(messageId: String) {
        initIfNeeded()
        mutex.withLock { reportStatusLocked(messageId, MessageRules.statusActionKindAck()) }
    }

    suspend fun send(textInput: String): MessageSendResult {
        initIfNeeded()
        val text = textInput.trim()
        val validation = MessageRules.validateText(text)
        if (validation != null) return MessageSendResult(ok = false, error = validation)
        return mutex.withLock {
            val now = Instant.now()
            sendTimes = MessageRules.pruneSendTimes(sendTimes, now).toMutableList()
            val limitedMinutes = MessageRules.rateLimitMinutes(sendTimes, now)
            if (limitedMinutes != null) {
                return@withLock MessageSendResult(
                    ok = false,
                    error = MessageSendError.RATE_LIMITED,
                    retryAfterMinutes = limitedMinutes
                )
            }
            sendTimes.add(now)
            persistSendTimes()

            val clientMessageId = UUID.randomUUID().toString()
            val queue = MessageOutboxQueue(_outbox.value)
            queue.enqueue(clientMessageId, text, now.toString())
            setOutbox(queue.all())

            when (val result = postChildMessageLocked(text, clientMessageId)) {
                is PostOutcome.Sent -> {
                    queue.remove(clientMessageId)
                    setOutbox(queue.all())
                    upsertLocal(result.message)
                    MessageSendResult(ok = true, message = result.message, clientMessageId = clientMessageId)
                }
                is PostOutcome.RateLimited -> {
                    MessageSendResult(
                        ok = false,
                        error = MessageSendError.RATE_LIMITED,
                        retryAfterMinutes = result.minutes,
                        clientMessageId = clientMessageId
                    )
                }
                is PostOutcome.Rejected -> {
                    queue.markFailed(clientMessageId)
                    setOutbox(queue.all())
                    MessageSendResult(ok = false, error = MessageSendError.REJECTED, clientMessageId = clientMessageId)
                }
                PostOutcome.Offline -> {
                    MessageSendResult(
                        ok = false,
                        queued = true,
                        error = MessageSendError.SEND_FAILED,
                        clientMessageId = clientMessageId
                    )
                }
            }
        }
    }

    suspend fun retry(clientMessageId: String) {
        initIfNeeded()
        mutex.withLock {
            val queue = MessageOutboxQueue(_outbox.value)
            queue.retry(clientMessageId)
            setOutbox(queue.all())
            flushOutboxLocked()
        }
    }

    private fun initIfNeeded() {
        if (!initialized) {
            Log.w(TAG, "MessageRepository used before init")
        }
    }

    private suspend fun fetchThreadLocked() {
        val response = getWithAuth("api/device/messages") ?: return
        if (response.status !in 200..299 || response.body.isNullOrBlank()) return
        val list = MessageJson.decodeList(response.body) ?: return
        val localById = _thread.value.associateBy { it.id }
        val merged = list.map { incoming ->
            val local = localById[incoming.id]
            if (local == null || incoming.deleted == true) incoming
            else incoming.copy(
                deliveredUtc = incoming.deliveredUtc ?: local.deliveredUtc,
                seenUtc = incoming.seenUtc ?: local.seenUtc,
                acknowledgedUtc = incoming.acknowledgedUtc ?: local.acknowledgedUtc,
                parentReadUtc = incoming.parentReadUtc ?: local.parentReadUtc
            )
        }
        val normalized = MessageRules.normalizeThread(merged)
        _thread.value = normalized.takeLast(MAX_THREAD)
        persistThread()
        reconcileOutboxLocked()
        for (message in normalized) {
            if (!MessageRules.isParentMessage(message) || message.deleted == true) continue
            if (message.deliveredUtc == null && !message.id.isNullOrBlank()) {
                reportStatusLocked(message.id, MessageRules.statusActionKindDelivered())
            }
            maybeNotifyLocked(message)
        }
    }

    private fun maybeNotifyLocked(message: ChildMessageDto) {
        val id = message.id ?: return
        if (message.seenUtc != null || message.deleted == true) return
        if (id in notifiedIds) return
        notifiedIds.add(id)
        persistNotified()
        val created = TimeUtils.parseServerInstant(message.createdUtc)
        val recent = created == null || !created.isBefore(Instant.now().minusSeconds(24 * 3600))
        if (recent) {
            _incomingEvents.tryEmit(message)
        }
    }

    private suspend fun flushOutboxLocked() {
        val queue = MessageOutboxQueue(_outbox.value)
        val pending = queue.pendingItems()
        if (pending.isEmpty()) return
        for (item in pending) {
            when (val result = postChildMessageLocked(item.text, item.clientMessageId)) {
                is PostOutcome.Sent -> {
                    queue.remove(item.clientMessageId)
                    setOutbox(queue.all())
                    upsertLocal(result.message)
                }
                is PostOutcome.RateLimited -> break
                is PostOutcome.Rejected -> {
                    queue.markFailed(item.clientMessageId)
                    setOutbox(queue.all())
                }
                PostOutcome.Offline -> break
            }
        }
    }

    private suspend fun reportStatusLocked(messageId: String, kind: String) {
        val current = _thread.value.firstOrNull { it.id == messageId }
        if (current != null) {
            val now = Instant.now().toString()
            val updated = when (kind) {
                MessageRules.statusActionKindDelivered() -> current.copy(
                    deliveredUtc = current.deliveredUtc ?: now
                )
                MessageRules.statusActionKindSeen() -> current.copy(
                    deliveredUtc = current.deliveredUtc ?: now,
                    seenUtc = current.seenUtc ?: now
                )
                MessageRules.statusActionKindAck() -> current.copy(
                    deliveredUtc = current.deliveredUtc ?: now,
                    seenUtc = current.seenUtc ?: now,
                    acknowledgedUtc = current.acknowledgedUtc ?: now
                )
                else -> current
            }
            upsertLocal(updated)
            if (kind == MessageRules.statusActionKindDelivered() && current.deliveredUtc != null) return
            if (kind == MessageRules.statusActionKindSeen() && current.seenUtc != null) return
            if (kind == MessageRules.statusActionKindAck() && current.acknowledgedUtc != null) return
        }
        if (statusQueue.any { it.messageId == messageId && it.kind == kind }) return
        val response = postWithAuth("api/device/messages/$messageId/$kind", null)
        if (response != null && response.status in 200..299) {
            val dto = MessageJson.decodeDto(response.body)
            if (dto != null && !dto.id.isNullOrBlank()) upsertLocal(dto)
            return
        }
        if (response != null && response.status in 400..499) return
        statusQueue.add(MessageStatusAction(messageId, kind))
        persistStatus()
    }

    private suspend fun flushStatusLocked() {
        if (statusQueue.isEmpty()) return
        val remaining = mutableListOf<MessageStatusAction>()
        var index = 0
        while (index < statusQueue.size) {
            val action = statusQueue[index]
            val response = postWithAuth("api/device/messages/${action.messageId}/${action.kind}", null)
            if (response != null && response.status in 200..499) {
                index++
                continue
            }
            remaining.addAll(statusQueue.subList(index, statusQueue.size))
            break
        }
        statusQueue = remaining
        persistStatus()
    }

    private sealed interface PostOutcome {
        data class Sent(val message: ChildMessageDto) : PostOutcome
        data class RateLimited(val minutes: Int) : PostOutcome
        data object Rejected : PostOutcome
        data object Offline : PostOutcome
    }

    private suspend fun postChildMessageLocked(text: String, clientMessageId: String): PostOutcome {
        val body = DeviceMessageRequest(text = text, clientMessageId = clientMessageId)
        val response = postWithAuth("api/device/messages", body)
        if (response == null) return PostOutcome.Offline
        if (response.status in 200..299) {
            val message = MessageJson.decodeDto(response.body)
            if (message != null && !message.id.isNullOrBlank()) return PostOutcome.Sent(message)
            return PostOutcome.Offline
        }
        if (response.status == 429) {
            val seconds = try {
                val obj = gson.fromJson(response.body, com.google.gson.JsonObject::class.java)
                obj?.get("retryAfterSeconds")?.asInt ?: 600
            } catch (_: Exception) {
                600
            }
            val minutes = maxOf(1, ((seconds.coerceAtLeast(1) + 59) / 60))
            return PostOutcome.RateLimited(minutes)
        }
        if (response.status in 400..499) return PostOutcome.Rejected
        return PostOutcome.Offline
    }

    private suspend fun getWithAuth(path: String): net.opcontrol.parental.net.ApiResponse? =
        withContext(Dispatchers.IO) {
            val enrollment = AppRepository.enrollment.value ?: return@withContext null
            var credential = AppRepository.currentCredential() ?: return@withContext null
            var response = DeviceApi.get(enrollment.serverUrl, credential, path)
            if (response?.status == 401 && AppRepository.forceRefreshCredential()) {
                credential = AppRepository.currentCredential() ?: return@withContext null
                response = DeviceApi.get(enrollment.serverUrl, credential, path)
            }
            response
        }

    private suspend fun postWithAuth(path: String, body: Any?): net.opcontrol.parental.net.ApiResponse? =
        withContext(Dispatchers.IO) {
            val enrollment = AppRepository.enrollment.value ?: return@withContext null
            var credential = AppRepository.currentCredential() ?: return@withContext null
            var response = DeviceApi.postResponse(enrollment.serverUrl, credential, path, body)
            if (response?.status == 401 && AppRepository.forceRefreshCredential()) {
                credential = AppRepository.currentCredential() ?: return@withContext null
                response = DeviceApi.postResponse(enrollment.serverUrl, credential, path, body)
            }
            response
        }
}

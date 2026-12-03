package com.lovenote.app.chat

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

class ChatViewModel(
    application: Application,
    val repository: ChatRepository,
) : AndroidViewModel(application) {

    private val _input = MutableStateFlow("")
    val input: StateFlow<String> = _input.asStateFlow()

    private val _replying = MutableStateFlow<Message?>(null)
    val replying: StateFlow<Message?> = _replying.asStateFlow()

    private val _editing = MutableStateFlow<Message?>(null)
    val editing: StateFlow<Message?> = _editing.asStateFlow()

    private val _reactingTo = MutableStateFlow<String?>(null)
    val reactingTo: StateFlow<String?> = _reactingTo.asStateFlow()

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    private val _recordSeconds = MutableStateFlow(0)
    val recordSeconds: StateFlow<Int> = _recordSeconds.asStateFlow()

    private val _playingVoiceId = MutableStateFlow<String?>(null)
    val playingVoiceId: StateFlow<String?> = _playingVoiceId.asStateFlow()

    private val _pendingPhoto = MutableStateFlow<String?>(null)
    val pendingPhoto: StateFlow<String?> = _pendingPhoto.asStateFlow()

    private val _pendingOnce = MutableStateFlow(false)
    val pendingOnce: StateFlow<Boolean> = _pendingOnce.asStateFlow()

    private val _viewingPhoto = MutableStateFlow<Message?>(null)
    val viewingPhoto: StateFlow<Message?> = _viewingPhoto.asStateFlow()

    private val _cameraTarget = MutableStateFlow<android.net.Uri?>(null)
    val cameraTarget: StateFlow<android.net.Uri?> = _cameraTarget.asStateFlow()

    private val _olderMessages = MutableStateFlow<List<Message>>(emptyList())
    val olderMessages: StateFlow<List<Message>> = _olderMessages.asStateFlow()

    private val _loadingMore = MutableStateFlow(false)
    val loadingMore: StateFlow<Boolean> = _loadingMore.asStateFlow()

    private val _hasMore = MutableStateFlow(true)
    val hasMore: StateFlow<Boolean> = _hasMore.asStateFlow()

    private val _hiddenIds = MutableStateFlow(HiddenMessages.load(application))
    val hiddenIds: StateFlow<Set<String>> = _hiddenIds.asStateFlow()

    val myUid: String get() = repository.myUid
    private val _sending = MutableStateFlow(false)
    val sending = _sending.asStateFlow()
    private val _sendFailed = MutableStateFlow(false)
    val sendFailed = _sendFailed.asStateFlow()
    private val _sendingPhoto = MutableStateFlow(false)
    val sendingPhoto = _sendingPhoto.asStateFlow()
    private val _pendingVoice = MutableStateFlow<Pair<String, Long>?>(null)
    val pendingVoice = _pendingVoice.asStateFlow()
    private val _sendingVoice = MutableStateFlow(false)
    val sendingVoice = _sendingVoice.asStateFlow()

    fun clearSendError() { _sendFailed.value = false }

    fun sendPendingPhoto() {
        val photo = _pendingPhoto.value ?: return
        if (_sendingPhoto.value) return
        val once = _pendingOnce.value
        _sendingPhoto.value = true
        viewModelScope.launch {
            try {
                repository.sendPhoto(photo, once)
                if (_pendingPhoto.value == photo) {
                    _pendingPhoto.value = null
                    _pendingOnce.value = false
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _sendFailed.value = true
            } finally {
                _sendingPhoto.value = false
            }
        }
    }

    fun discardVoiceDraft() {
        if (!_sendingVoice.value) _pendingVoice.value = null
    }

    fun retryVoice() {
        val voice = _pendingVoice.value ?: return
        if (_sendingVoice.value) return
        _sendingVoice.value = true
        viewModelScope.launch {
            try {
                repository.sendVoice(voice.first, voice.second)
                if (_pendingVoice.value == voice) _pendingVoice.value = null
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _sendFailed.value = true
            } finally {
                _sendingVoice.value = false
            }
        }
    }

    fun sendVoiceDraft(audio: String, duration: Long) {
        if (_pendingVoice.value != null) return
        _pendingVoice.value = audio to duration
        retryVoice()
    }

    /** Keep the draft until the write succeeds, including when the screen closes. */
    fun sendDraft() {
        val text = _input.value
        if (text.isBlank() || _sending.value) return
        val edit = _editing.value
        val reply = _replying.value
        _sending.value = true
        viewModelScope.launch {
            try {
                if (edit != null) repository.edit(edit.id, text)
                else repository.send(text, reply)
                // The user may have continued composing during the request.
                if (_input.value == text && _editing.value == edit && _replying.value == reply) {
                    _input.value = ""
                    _editing.value = null
                    _replying.value = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _sendFailed.value = true
            } finally {
                _sending.value = false
            }
        }
    }

    fun setInput(v: String) { _input.value = v }
    fun setReplying(v: Message?) { _replying.value = v }
    fun setEditing(v: Message?) { _editing.value = v }
    fun setReactingTo(v: String?) { _reactingTo.value = v }
    fun setRecording(v: Boolean) { _recording.value = v }
    fun setRecordSeconds(v: Int) { _recordSeconds.value = v }
    fun setPlayingVoiceId(v: String?) { _playingVoiceId.value = v }
    fun setPendingPhoto(v: String?) { _pendingPhoto.value = v }
    fun setPendingOnce(v: Boolean) { _pendingOnce.value = v }
    fun setViewingPhoto(v: Message?) { _viewingPhoto.value = v }
    fun setCameraTarget(v: android.net.Uri?) { _cameraTarget.value = v }
    fun setOlderMessages(v: List<Message>) { _olderMessages.value = v }
    fun setLoadingMore(v: Boolean) { _loadingMore.value = v }
    fun setHasMore(v: Boolean) { _hasMore.value = v }

    fun send(text: String, replyTo: Message? = null) = viewModelScope.launch {
        repository.send(text, replyTo)
    }

    fun sendPhoto(base64Jpeg: String, once: Boolean = false) = viewModelScope.launch {
        repository.sendPhoto(base64Jpeg, once)
    }

    fun sendVoice(audioBase64: String, durationSec: Long) = viewModelScope.launch {
        repository.sendVoice(audioBase64, durationSec)
    }

    fun deleteMessage(messageId: String) = viewModelScope.launch {
        repository.delete(messageId)
    }

    fun editMessage(messageId: String, newText: String) = viewModelScope.launch {
        repository.edit(messageId, newText)
    }

    fun react(messageId: String, emoji: String?) = viewModelScope.launch {
        repository.react(messageId, emoji)
    }

    fun markSeen(messages: List<Message>) = viewModelScope.launch {
        repository.markPartnerMessagesSeen(messages)
    }

    fun consumeOncePhoto(messageId: String) = viewModelScope.launch {
        repository.consumeOncePhoto(messageId)
    }

    fun hideMessage(id: String) {
        _hiddenIds.value = _hiddenIds.value + id
        HiddenMessages.hide(getApplication(), id)
    }

    fun heartbeatPresence() = viewModelScope.launch {
        repository.heartbeatPresence()
    }

    fun setTyping() = viewModelScope.launch {
        repository.setTyping()
    }

    fun loadOlderMessages() = viewModelScope.launch {
        if (_loadingMore.value || !_hasMore.value) return@launch
        _loadingMore.value = true
        try {
            val loaded = repository.loadOlderMessages()
            _olderMessages.value = (_olderMessages.value + loaded).distinctBy { it.id }
            _hasMore.value = repository.canLoadMore()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            _sendFailed.value = true
        } finally {
            _loadingMore.value = false
        }
    }
}

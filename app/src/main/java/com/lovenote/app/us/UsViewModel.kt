package com.lovenote.app.us

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

class UsViewModel(
    val repository: UsRepository,
) : ViewModel() {

    val myUid: String get() = repository.myUid
    private val _writeFailed = MutableStateFlow(false)
    val writeFailed = _writeFailed.asStateFlow()
    private val _submittingAnswer = MutableStateFlow(false)
    val submittingAnswer = _submittingAnswer.asStateFlow()

    fun clearWriteError() { _writeFailed.value = false }

    fun setCoupleColor(name: String) = mutate { repository.setCoupleColor(name) }

    fun sendPing(type: PingType) = mutate { repository.sendPing(type) }

    private fun mutate(action: suspend () -> Unit) = viewModelScope.launch {
        try {
            action()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            _writeFailed.value = true
        }
    }

    fun setMood(emoji: String, statusWord: String? = null) = mutate {
        repository.setMood(emoji, statusWord)
    }

    fun submitAnswer(dateKey: String, answer: String) {
        if (_submittingAnswer.value || answer.isBlank()) return
        _submittingAnswer.value = true
        mutate {
            try {
                repository.submitAnswer(dateKey, answer.trim())
            } finally {
                _submittingAnswer.value = false
            }
        }
    }

    fun addEvent(title: String, dateMillis: Long) = mutate {
        repository.addEvent(title, dateMillis)
    }

    fun deleteEvent(id: String) = mutate {
        repository.deleteEvent(id)
    }

    fun sendVoiceLetter(audioBase64: String, durationSec: Long, caption: String) = mutate {
        repository.sendVoiceLetter(audioBase64, durationSec, caption)
    }

    fun deleteVoiceLetter(id: String) = mutate {
        repository.deleteVoiceLetter(id)
    }

    fun setCountdown(title: String, targetMillis: Long) = mutate {
        repository.setCountdown(title, targetMillis)
    }

    fun clearCountdown() = mutate {
        repository.clearCountdown()
    }
}

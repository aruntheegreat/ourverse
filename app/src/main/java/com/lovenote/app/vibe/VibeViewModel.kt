package com.lovenote.app.vibe

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lovenote.app.rituals.RitualTemplate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class VibeViewModel(
    val repository: VibeRepository,
) : ViewModel() {

    private val _showShareSheet = MutableStateFlow(false)
    val showShareSheet: StateFlow<Boolean> = _showShareSheet.asStateFlow()

    private val _showCreateRitual = MutableStateFlow(false)
    val showCreateRitual: StateFlow<Boolean> = _showCreateRitual.asStateFlow()

    private val _showTemplates = MutableStateFlow(false)
    val showTemplates: StateFlow<Boolean> = _showTemplates.asStateFlow()

    private val _playingSong = MutableStateFlow<SharedSong?>(null)
    val playingSong: StateFlow<SharedSong?> = _playingSong.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _writeFailed = MutableStateFlow(false)
    val writeFailed = _writeFailed.asStateFlow()
    fun clearWriteError() { _writeFailed.value = false }

    private fun mutate(action: suspend () -> Unit) = viewModelScope.launch {
        try { action() }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { _writeFailed.value = true }
    }

    fun createFromTemplate(template: RitualTemplate) = mutate {
        val days = when (template.frequency) {
            "weekly" -> listOf(1, 3, 5)
            "monthly" -> listOf(1)
            else -> emptyList()
        }
        repository.createRitual(template.name, template.description, template.frequency,
            template.actionType, "09:00", days, template.prompt)
    }

    val myUid: String get() = repository.myUid

    fun setShowShareSheet(v: Boolean) { _showShareSheet.value = v }
    fun setShowCreateRitual(v: Boolean) { _showCreateRitual.value = v }
    fun setShowTemplates(v: Boolean) { _showTemplates.value = v }
    fun setPlayingSong(v: SharedSong?) { _playingSong.value = v }
    fun setIsPlaying(v: Boolean) { _isPlaying.value = v }

    fun shareSong(
        uri: String, source: String, title: String, artist: String,
        albumArtUrl: String?, audioUrl: String? = null,
    ) = mutate {
        repository.shareSong(uri, source, title, artist, albumArtUrl, audioUrl)
    }

    fun deleteSong(songId: String) = mutate {
        repository.deleteSong(songId)
    }

    fun reactToSong(songId: String, emoji: String?) = mutate {
        repository.reactToSong(songId, emoji)
    }

    fun completeRitual(ritualId: String, note: String?) = mutate {
        repository.completeRitual(ritualId, note)
    }

    fun toggleRitualActive(id: String, active: Boolean) = mutate {
        repository.toggleRitualActive(id, active)
    }

    fun deleteRitual(id: String) = mutate {
        repository.deleteRitual(id)
    }
}

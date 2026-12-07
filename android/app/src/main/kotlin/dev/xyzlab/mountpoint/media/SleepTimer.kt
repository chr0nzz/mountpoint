package dev.xyzlab.mountpoint.media

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Sleep(val deadline: Long? = null, val endOfSong: Boolean = false)

class SleepTimer {
    private val _state = MutableStateFlow<Sleep?>(null)
    val state: StateFlow<Sleep?> = _state.asStateFlow()

    fun minutes(m: Int) { _state.value = Sleep(deadline = System.currentTimeMillis() + m * 60_000L) }
    fun endOfSong() { _state.value = Sleep(endOfSong = true) }
    fun cancel() { _state.value = null }

    companion object {
        val choices = listOf(15, 30, 45, 60)
        val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f)

        fun speedLabel(s: Float): String = (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString().trimEnd('0')) + "×"
    }
}

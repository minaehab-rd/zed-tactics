package com.zed.tactics
import android.media.AudioManager
import android.media.ToneGenerator
object Sfx {
    private val tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 40) } catch (e: RuntimeException) { null }
    private var last = 0L
    fun play(type: Int, ms: Int) {
        val now = System.currentTimeMillis()
        if (now - last < 90) return
        last = now
        tone?.startTone(type, ms)
    }
    fun shot() = play(ToneGenerator.TONE_PROP_BEEP, 25)
    fun boom() = play(ToneGenerator.TONE_CDMA_LOW_L, 300)
    fun missile() = play(ToneGenerator.TONE_CDMA_HIGH_L, 500)
}

package io.pocketdj.app.tts

interface TtsService {
    fun initialize()
    /** @return true = 最後まで再生完了, false = stopSpeaking() で途中スキップされた */
    suspend fun speak(text: String, timeoutMs: Long = 60_000L): Boolean
    fun stopSpeaking()
    fun shutdown()
    fun setSpeechRate(rate: Float)
    fun setPitch(pitch: Float)
    fun setVolume(volume: Float)
}

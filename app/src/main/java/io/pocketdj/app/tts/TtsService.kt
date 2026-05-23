package io.pocketdj.app.tts

interface TtsService {
    fun initialize()
    suspend fun speak(text: String)
    fun stopSpeaking()
    fun shutdown()
    fun setSpeechRate(rate: Float)
    fun setPitch(pitch: Float)
    fun setVolume(volume: Float)
}

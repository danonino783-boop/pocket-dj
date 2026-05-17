package io.pocketdj.app.tts

import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidTtsServiceTest {

    @Test
    fun `初期状態では isReady が false`() {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = AndroidTtsService(context)
        assertFalse(service.isReady)
    }

    @Test
    fun `isReady が false のとき speak は即座に返る`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = AndroidTtsService(context)
        service.speak("次はQueenのBohemian Rhapsodyです。")
    }

    @Test
    fun `空文字のとき speak は即座に返る`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = AndroidTtsService(context)
        service.speak("")
    }

    @Test
    fun `空白文字のみのとき speak は即座に返る`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = AndroidTtsService(context)
        service.speak("   ")
    }

    @Test
    fun `shutdown を呼んでも isReady は false のまま`() {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = AndroidTtsService(context)
        service.shutdown()
        assertFalse(service.isReady)
    }
}

package io.pocketdj.app.radio

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FreeTalkThemeHistoryTest {

    private lateinit var history: FreeTalkThemeHistory

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication() as Context
        // テスト間の SharedPreferences 汚染を防ぐためにクリア
        context.getSharedPreferences("free_talk_theme_history", Context.MODE_PRIVATE)
            .edit().clear().apply()
        history = FreeTalkThemeHistory(context)
        // 実際の使用順に合わせて KEY_DATE を今日で初期化する。
        // これをしないと recordTheme() 後の getAvailableThemes() が「新しい日」と判定して
        // KEY_USED_THEMES をリセットし、記録したテーマが消える。
        history.getAvailableThemes()
    }

    // ── テーマローテーション ────────────────────────────────────────────────

    @Test
    fun `初期状態では全テーマが利用可能`() {
        val available = history.getAvailableThemes()
        assertEquals(FreeTalkTheme.values().size, available.size)
    }

    @Test
    fun `recordThemeで消化したテーマはgetAvailableThemesから除外される`() {
        history.recordTheme(FreeTalkTheme.GENRE.name, null)
        val available = history.getAvailableThemes()
        assertFalse(available.contains(FreeTalkTheme.GENRE))
        assertEquals(FreeTalkTheme.values().size - 1, available.size)
    }

    @Test
    fun `複数テーマを消化すると残りのテーマのみ返る`() {
        history.recordTheme(FreeTalkTheme.GENRE.name, null)
        history.recordTheme(FreeTalkTheme.ARTIST.name, null)
        history.recordTheme(FreeTalkTheme.SEASON.name, null)
        val available = history.getAvailableThemes()
        assertFalse(available.contains(FreeTalkTheme.GENRE))
        assertFalse(available.contains(FreeTalkTheme.ARTIST))
        assertFalse(available.contains(FreeTalkTheme.SEASON))
        assertEquals(FreeTalkTheme.values().size - 3, available.size)
    }

    @Test
    fun `全テーマ消化後にgetAvailableThemesは全件リセットして返す`() {
        FreeTalkTheme.values().forEach { history.recordTheme(it.name, null) }
        val available = history.getAvailableThemes()
        assertEquals(FreeTalkTheme.values().size, available.size)
    }

    @Test
    fun `labelで記録してもenum名と同じテーマが除外される`() {
        history.recordTheme(FreeTalkTheme.DAILY_LIFE.label, null)
        val available = history.getAvailableThemes()
        assertFalse(available.contains(FreeTalkTheme.DAILY_LIFE))
    }

    // ── DAILY_LIFE アングルローテーション ────────────────────────────────

    @Test
    fun `初期状態ではDAILY_LIFEの全アングルが利用可能`() {
        val available = history.getAvailableAngles(FreeTalkTheme.DAILY_LIFE)
        assertEquals(DAILY_LIFE_ANGLES.size, available.size)
        assertTrue(available.containsAll(DAILY_LIFE_ANGLES))
    }

    @Test
    fun `recordThemeで消化したDAILY_LIFEアングルはgetAvailableAnglesから除外される`() {
        val angle = DAILY_LIFE_ANGLES.first()
        history.recordTheme(FreeTalkTheme.DAILY_LIFE.name, angle)
        val available = history.getAvailableAngles(FreeTalkTheme.DAILY_LIFE)
        assertFalse(available.contains(angle))
        assertEquals(DAILY_LIFE_ANGLES.size - 1, available.size)
    }

    @Test
    fun `全DAILY_LIFEアングル消化後にgetAvailableAnglesは全件リセットして返す`() {
        DAILY_LIFE_ANGLES.forEach { history.recordTheme(FreeTalkTheme.DAILY_LIFE.name, it) }
        val available = history.getAvailableAngles(FreeTalkTheme.DAILY_LIFE)
        assertEquals(DAILY_LIFE_ANGLES.size, available.size)
    }

    // ── MUSIC_RADIO アングルローテーション ──────────────────────────────

    @Test
    fun `初期状態ではMUSIC_RADIOの全アングルが利用可能`() {
        val available = history.getAvailableAngles(FreeTalkTheme.MUSIC_RADIO)
        assertEquals(MUSIC_RADIO_ANGLES.size, available.size)
    }

    @Test
    fun `全MUSIC_RADIOアングル消化後にgetAvailableAnglesは全件リセットして返す`() {
        MUSIC_RADIO_ANGLES.forEach { history.recordTheme(FreeTalkTheme.MUSIC_RADIO.name, it) }
        val available = history.getAvailableAngles(FreeTalkTheme.MUSIC_RADIO)
        assertEquals(MUSIC_RADIO_ANGLES.size, available.size)
    }

    // ── SEASON アングルローテーション ───────────────────────────────────

    @Test
    fun `初期状態ではSEASONの季節別アングルが利用可能`() {
        val available = history.getAvailableAngles(FreeTalkTheme.SEASON)
        assertTrue(available.isNotEmpty())
    }

    @Test
    fun `recordThemeで消化したSEASONアングルはgetAvailableAnglesから除外される`() {
        val allAngles = history.getAvailableAngles(FreeTalkTheme.SEASON)
        val angle = allAngles.first()
        history.recordTheme(FreeTalkTheme.SEASON.name, angle)
        val available = history.getAvailableAngles(FreeTalkTheme.SEASON)
        assertFalse(available.contains(angle))
        assertEquals(allAngles.size - 1, available.size)
    }

    @Test
    fun `全SEASONアングル消化後にgetAvailableAnglesは全件リセットして返す`() {
        val allAngles = history.getAvailableAngles(FreeTalkTheme.SEASON)
        allAngles.forEach { history.recordTheme(FreeTalkTheme.SEASON.name, it) }
        val available = history.getAvailableAngles(FreeTalkTheme.SEASON)
        assertEquals(allAngles.size, available.size)
    }

    // ── FOOD アングルローテーション ─────────────────────────────────────

    @Test
    fun `初期状態ではFOODの季節別アングルが利用可能`() {
        val available = history.getAvailableAngles(FreeTalkTheme.FOOD)
        assertTrue(available.isNotEmpty())
    }

    @Test
    fun `recordThemeで消化したFOODアングルはgetAvailableAnglesから除外される`() {
        val allAngles = history.getAvailableAngles(FreeTalkTheme.FOOD)
        val angle = allAngles.first()
        history.recordTheme(FreeTalkTheme.FOOD.name, angle)
        val available = history.getAvailableAngles(FreeTalkTheme.FOOD)
        assertFalse(available.contains(angle))
        assertEquals(allAngles.size - 1, available.size)
    }

    @Test
    fun `全FOODアングル消化後にgetAvailableAnglesは全件リセットして返す`() {
        val allAngles = history.getAvailableAngles(FreeTalkTheme.FOOD)
        allAngles.forEach { history.recordTheme(FreeTalkTheme.FOOD.name, it) }
        val available = history.getAvailableAngles(FreeTalkTheme.FOOD)
        assertEquals(allAngles.size, available.size)
    }

    // ── アングルなしテーマ ─────────────────────────────────────────────

    @Test
    fun `アングルが定義されていないテーマのgetAvailableAnglesはemptyListを返す`() {
        assertTrue(history.getAvailableAngles(FreeTalkTheme.ARTIST).isEmpty())
        assertTrue(history.getAvailableAngles(FreeTalkTheme.ANNIVERSARY).isEmpty())
    }

    // ── GENRE アングル ────────────────────────────────────────────────

    @Test
    fun `GENREのgetAvailableAnglesは全アングルを返す`() {
        val angles = history.getAvailableAngles(FreeTalkTheme.GENRE)
        assertTrue(angles.isNotEmpty())
        assertEquals(GENRE_ANGLES.size, angles.size)
    }

    @Test
    fun `GENREアングルを使用済み記録するとgetAvailableAnglesから除外される`() {
        val first = history.getAvailableAngles(FreeTalkTheme.GENRE).first()
        history.recordTheme(FreeTalkTheme.GENRE.name, first)
        val remaining = history.getAvailableAngles(FreeTalkTheme.GENRE)
        assertFalse(remaining.contains(first))
        assertEquals(GENRE_ANGLES.size - 1, remaining.size)
    }

    @Test
    fun `GENREアングルを全件使用済みにするとリセットされ全件返る`() {
        GENRE_ANGLES.forEach { history.recordTheme(FreeTalkTheme.GENRE.name, it) }
        val angles = history.getAvailableAngles(FreeTalkTheme.GENRE)
        assertEquals(GENRE_ANGLES.size, angles.size)
    }
}

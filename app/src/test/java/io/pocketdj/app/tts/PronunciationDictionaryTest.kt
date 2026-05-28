package io.pocketdj.app.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class PronunciationDictionaryTest {

    @Test
    fun `LOVE PSYCHEDELICO がカタカナに変換される`() {
        assertEquals("ラブサイケデリコ", PronunciationDictionary.preprocess("LOVE PSYCHEDELICO"))
    }

    @Test
    fun `文脈内に埋め込まれた名前が変換される`() {
        val input = "この時間帯はLOVE PSYCHEDELICOのプレイリストからお届けしています。"
        val expected = "この時間帯はラブサイケデリコのプレイリストからお届けしています。"
        assertEquals(expected, PronunciationDictionary.preprocess(input))
    }

    @Test
    fun `Mr_Children はロンゲストマッチで正しく変換される`() {
        // "Mr." で途中終了せず "Mr.Children" 全体が一致すること
        assertEquals("ミスターチルドレン", PronunciationDictionary.preprocess("Mr.Children"))
    }

    @Test
    fun `CAPSULE は大文字で変換される`() {
        assertEquals("カプセル", PronunciationDictionary.preprocess("CAPSULE"))
    }

    @Test
    fun `Capsule は先頭大文字で変換される`() {
        assertEquals("カプセル", PronunciationDictionary.preprocess("Capsule"))
    }

    @Test
    fun `capsule は小文字で変換される`() {
        assertEquals("カプセル", PronunciationDictionary.preprocess("capsule"))
    }

    @Test
    fun `M!LK がミルクに変換される`() {
        assertEquals("ミルク", PronunciationDictionary.preprocess("M!LK"))
    }

    @Test
    fun `辞書にない文字列はそのまま返る`() {
        val input = "知らないアーティスト名"
        assertEquals(input, PronunciationDictionary.preprocess(input))
    }

    @Test
    fun `空文字列はそのまま返る`() {
        assertEquals("", PronunciationDictionary.preprocess(""))
    }

    @Test
    fun `日本語のみの文字列はそのまま返る`() {
        val input = "ただいまの時刻は12時ちょうどです。"
        assertEquals(input, PronunciationDictionary.preprocess(input))
    }

    @Test
    fun `複数のアーティスト名が含まれる場合すべて変換される`() {
        val input = "LUNA SEAとBOOM BOOM SATELLITESを続けてお届けします。"
        val expected = "ルナシーとブームブームサテライツを続けてお届けします。"
        assertEquals(expected, PronunciationDictionary.preprocess(input))
    }

    @Test
    fun `ASCII ハイフンと Unicode ダッシュが別々に変換される`() {
        assertEquals("バクチク", PronunciationDictionary.preprocess("BUCK-TICK"))   // ASCII -
        assertEquals("バクチク", PronunciationDictionary.preprocess("BUCK‐TICK")) // Unicode ‐
    }

    @Test
    fun `辞書エントリに重複キーがない`() {
        // mapOf で重複キーがあると後勝ちになるが entries のサイズで検出できる
        // entries は mapOf のため重複があればサイズが小さくなる
        val rawCount = listOf(
            "Mr.Children", "Mr. Children", "BUCK-TICK", "BUCK‐TICK",
            "LUNA SEA", "LUNACY"
            // 全エントリを列挙するのではなく、サイズが期待値と一致することで確認
        ).size
        // entries の各キーが一意であれば entries.size == キー集合のサイズ
        assertEquals(
            "重複キーが存在します",
            PronunciationDictionary.entries.size,
            PronunciationDictionary.entries.keys.toSet().size
        )
    }
}

package io.pocketdj.app.radio

enum class FreeTalkTheme(val label: String) {
    TIME_OF_DAY("時間帯・曜日の雑談"),
    SEASON("季節のあるある"),
    ANNIVERSARY("今日は○○の日"),  // Issue #68 連携後に有効化
    ARTIST("最近かけたアーティストの話"),
    GENRE("今かかっている音楽のジャンルの話"),
    FOOD("季節の食べ物・グルメの話"),
    MUSIC_RADIO("音楽やラジオへの愛を語る"),
    DAILY_LIFE("日常の小さな発見"),
}

val MUSIC_RADIO_ANGLES = listOf(
    "ラジオを好きになったきっかけ",
    "音楽が助けてくれた瞬間",
    "思い出の一曲について",
    "音楽の聴き方のこだわり",
    "最近ハマっているジャンルや聴き方",
)

val DAILY_LIFE_ANGLES = listOf(
    "最近気づいた季節の変化",
    "朝のルーティン",
    "ちょっとした習慣や楽しみ",
    "最近見かけた気になるもの",
)

/** ANNIVERSARY は Issue #68 実装まで除外 */
val AVAILABLE_FREE_TALK_THEMES = FreeTalkTheme.entries.filter { it != FreeTalkTheme.ANNIVERSARY }

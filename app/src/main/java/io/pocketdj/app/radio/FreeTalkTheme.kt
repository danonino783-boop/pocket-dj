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

/** hour（0〜23）に応じた TIME_OF_DAY テーマのアングル候補を返す */
fun timeOfDayAngles(hour: Int): List<String> = when (hour) {
    in 5..8  -> listOf("早朝の静けさと一日の始まり", "朝の準備タイムのルーティン", "朝だけ感じられる空気感")
    in 9..11 -> listOf("午前中の集中タイム", "朝がひとだんらくした時間帯", "週の折り返しに向けての気分")
    in 12..13 -> listOf("ランチタイムのひとやすみ", "正午を過ぎた昼の感覚")
    in 14..16 -> listOf("午後のけだるさと気分転換", "3時のおやつタイム", "午後の後半戦")
    in 17..19 -> listOf("夕方のひととき", "一日の終わりが見えてくる時間", "帰り道の夕暮れ")
    in 20..22 -> listOf("夜のくつろぎタイム", "一日を振り返る時間", "夜ならではの落ち着き")
    else     -> listOf("深夜の静けさ", "夜更けのひとこと")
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


package io.pocketdj.app.radio

data class SolarTerm(val month: Int, val day: Int, val name: String, val description: String)

/**
 * 二十四節気データ（2025〜2026年の実際の日付）。
 * 節気の日付は年によって1〜2日前後するが、誤差は許容する。
 */
val SOLAR_TERMS: List<SolarTerm> = listOf(
    SolarTerm(1,  5,  "小寒",   "寒さが本格的になる頃"),
    SolarTerm(1,  20, "大寒",   "一年で最も寒さが厳しい時期"),
    SolarTerm(2,  3,  "立春",   "春の始まりを告げる節気"),
    SolarTerm(2,  18, "雨水",   "雪が雨に変わり始め、草木が芽吹く頃"),
    SolarTerm(3,  5,  "啓蟄",   "冬眠していた虫が目覚め、土から出てくる頃"),
    SolarTerm(3,  20, "春分",   "昼と夜の長さがほぼ等しくなる日"),
    SolarTerm(4,  4,  "清明",   "万物が清らかに輝き、花が咲き誇る頃"),
    SolarTerm(4,  20, "穀雨",   "農作物に恵みの雨が降る頃"),
    SolarTerm(5,  5,  "立夏",   "夏の始まり。新緑が美しい季節"),
    SolarTerm(5,  21, "小満",   "草木が成長し生命力があふれる頃"),
    SolarTerm(6,  5,  "芒種",   "稲など穂のある穀物を植える頃"),
    SolarTerm(6,  21, "夏至",   "一年で最も昼が長い日"),
    SolarTerm(7,  7,  "小暑",   "本格的な暑さが始まる頃"),
    SolarTerm(7,  22, "大暑",   "一年で最も暑さが厳しい時期"),
    SolarTerm(8,  7,  "立秋",   "秋の始まり。残暑の中に秋の気配が漂う頃"),
    SolarTerm(8,  23, "処暑",   "暑さが和らぎ始める頃"),
    SolarTerm(9,  7,  "白露",   "草の葉に白い露が宿る頃"),
    SolarTerm(9,  23, "秋分",   "昼と夜の長さがほぼ等しくなる日"),
    SolarTerm(10, 8,  "寒露",   "草に冷たい露が降りる頃"),
    SolarTerm(10, 23, "霜降",   "霜が降りるほど冷え込む頃"),
    SolarTerm(11, 7,  "立冬",   "冬の始まりを告げる節気"),
    SolarTerm(11, 22, "小雪",   "雪が降り始め、紅葉が散る頃"),
    SolarTerm(12, 7,  "大雪",   "雪が本格的に降り積もる頃"),
    SolarTerm(12, 21, "冬至",   "一年で最も夜が長い日"),
)

/**
 * 指定した月日に最も近い節気を返す。
 * 当日または前後3日以内に節気がある場合のみ返し、それ以外は null。
 */
fun getTodaySolarTerm(month: Int, day: Int): SolarTerm? {
    val today = month * 100 + day
    return SOLAR_TERMS.firstOrNull { term ->
        val termDate = term.month * 100 + term.day
        val diff = Math.abs(today - termDate)
        diff <= 3
    }
}

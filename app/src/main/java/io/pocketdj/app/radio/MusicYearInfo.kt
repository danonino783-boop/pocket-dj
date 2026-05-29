package io.pocketdj.app.radio

data class RankedTrack(val rank: Int, val artist: String, val title: String)

data class MusicYearInfo(
    val events: List<String>,
    val singleRanking: List<RankedTrack>,
)

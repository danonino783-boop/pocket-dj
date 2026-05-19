package io.pocketdj.app.music

data class MusicMeta(
    val releaseYear: Int?,
    val artistCountry: String?,  // ISO 3166-1 alpha-2: "US", "JP", "GB" など
    val tags: List<String>,      // 例: ["rock", "alternative", "90s"]
    val artistJaName: String? = null, // MusicBrainz aliases から取得した日本語アーティスト名
)

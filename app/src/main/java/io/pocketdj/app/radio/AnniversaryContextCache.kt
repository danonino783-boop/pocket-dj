package io.pocketdj.app.radio

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AnniversaryContextCache @Inject constructor() {
    private val cache = mutableMapOf<Int, List<String>>()

    fun put(year: Int, phrases: List<String>) {
        cache[year] = phrases
    }

    fun get(year: Int): List<String>? = cache[year]
}

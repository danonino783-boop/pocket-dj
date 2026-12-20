package io.pocketdj.app.radio

data class PrefectureLocation(val key: String, val name: String, val lat: Double, val lon: Double)

val PREFECTURE_LOCATIONS: List<PrefectureLocation> = listOf(
    PrefectureLocation("agua_prieta", "Agua Prieta",      31.328, -109.549),
    PrefectureLocation("hermosillo",  "Hermosillo",       29.073, -110.956),
    PrefectureLocation("nogales",     "Nogales",          31.309, -110.942),
    PrefectureLocation("cananea",     "Cananea",          30.985, -110.294),
    PrefectureLocation("obregon",     "Ciudad Obregón",   27.483, -109.930),
    PrefectureLocation("guaymas",     "Guaymas",          27.919, -110.898),
    PrefectureLocation("chihuahua",   "Chihuahua",        28.635, -106.089),
    PrefectureLocation("juarez",      "Ciudad Juárez",    31.690, -106.425),
    PrefectureLocation("tijuana",     "Tijuana",          32.515, -117.038),
    PrefectureLocation("mexicali",    "Mexicali",         32.625, -115.452),
    PrefectureLocation("monterrey",   "Monterrey",        25.687, -100.316),
    PrefectureLocation("guadalajara", "Guadalajara",      20.660, -103.349),
    PrefectureLocation("cdmx",        "Ciudad de México", 19.433,  -99.133),
    PrefectureLocation("puebla",      "Puebla",           19.041,  -98.206),
    PrefectureLocation("merida",      "Mérida",           20.967,  -89.593),
    PrefectureLocation("cancun",      "Cancún",           21.162,  -86.852),
)

fun prefectureByKey(key: String): PrefectureLocation =
    PREFECTURE_LOCATIONS.find { it.key == key }
        ?: PREFECTURE_LOCATIONS.first { it.key == "agua_prieta" }

val PREFECTURE_REGION: Map<String, String> = mapOf(
    "agua_prieta" to "el norte de Sonora",
    "nogales"     to "el norte de Sonora",
    "cananea"     to "el norte de Sonora",
    "hermosillo"  to "Sonora",
    "obregon"     to "Sonora",
    "guaymas"     to "Sonora",
    "chihuahua"   to "Chihuahua",
    "juarez"      to "Chihuahua",
    "tijuana"     to "Baja California",
    "mexicali"    to "Baja California",
    "monterrey"   to "Nuevo León",
    "guadalajara" to "Jalisco",
    "cdmx"        to "el Valle de México",
    "puebla"      to "Puebla",
    "merida"      to "Yucatán",
    "cancun"      to "Quintana Roo",
)

val REGION_CITIES: Map<String, List<String>> = mapOf(
    "el norte de Sonora" to listOf("agua_prieta", "cananea", "nogales"),
    "Sonora"             to listOf("hermosillo", "obregon", "guaymas"),
    "Chihuahua"          to listOf("chihuahua", "juarez"),
    "Baja California"    to listOf("tijuana", "mexicali"),
    "Nuevo León"         to listOf("monterrey"),
    "Jalisco"            to listOf("guadalajara"),
    "el Valle de México" to listOf("cdmx"),
    "Puebla"             to listOf("puebla"),
    "Yucatán"            to listOf("merida"),
    "Quintana Roo"       to listOf("cancun"),
)
package com.therealityteam.videoplayer.player

/** Dimensions in metres, in the same glTF coordinate system as the Blender export. */
data class CinemaRow(val depth: Float, val floor: Float, val spread: Float)

data class PlaceSeat(val x: Float, val depth: Float, val floor: Float)
data class CinemaLayout(val screen: Screen, val rows: List<CinemaRow>, val seatPitch: Float,
    val places: Map<Pair<ViewingSeat, SeatDistance>, PlaceSeat> = emptyMap()) {
    val hasFixedSeating get() = seatPitch > 0f || places.isNotEmpty()

    companion object {
        // Also read by the Blender authoring and floor baking tools. There is one set of seat and screen measurements.
        val rooms: Map<String, CinemaLayout> by lazy {
            val placesFile = requireNotNull(CinemaLayout::class.java.getResourceAsStream("/cinema-places.csv"))
            val places = placesFile.bufferedReader().use { reader ->
                reader.readLines().drop(1).filter(String::isNotBlank).map { it.split(',') }.groupBy { it[0] }
            }
            val stream = requireNotNull(CinemaLayout::class.java.getResourceAsStream("/cinema-layouts.csv"))
            stream.bufferedReader().useLines { lines ->
                lines.drop(1).filter { it.isNotBlank() }.associate { line ->
                    val fields = line.split(',')
                    val n = fields.drop(1).map(String::toFloat)
                    val screen = Screen(0f, n[3] + n[0] / n[1] / 2, n[2], n[0], 0f, n[1], backing = true)
                    val rows = (0..2).map { i -> CinemaRow(n[4 + i], n[7 + i], n[10 + i]) }
                    val locations = places[fields.first()].orEmpty().associate { f ->
                        (ViewingSeat.valueOf(f[1]) to SeatDistance.valueOf(f[2])) to
                            PlaceSeat(f[3].toFloat(), f[4].toFloat(), f[5].toFloat())
                    }
                    fields.first() to CinemaLayout(screen, rows, n[13], locations)
                }
            }
        }
    }
}

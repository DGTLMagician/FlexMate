package app.flexmate.data

import java.time.Instant
import java.util.Locale

object Export {
    /** One track per ride. */
    fun gpx(rides: List<Pair<Ride, List<Sample>>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"FlexMate\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for ((ride, samples) in rides) {
        append("<trk><name>Scooter ride ${Instant.ofEpochMilli(ride.start)}</name><trkseg>\n")
        for (s in samples) if (s.lat != null && s.lon != null) {
            append("<trkpt lat=\"${s.lat}\" lon=\"${s.lon}\">")
            s.alt?.let { append("<ele>${n(it)}</ele>") }
            append("<time>${Instant.ofEpochMilli(s.time)}</time></trkpt>\n")
        }
        append("</trkseg></trk>\n")
        }
        append("</gpx>\n")
    }

    fun csv(rides: List<Ride>): String = buildString {
        append("start,end,distance_km,moving_min,avg_kmh,max_kmh,energy_wh,regen_wh,wh_per_km,battery_start,battery_end\n")
        for (r in rides) append(listOf(Instant.ofEpochMilli(r.start), Instant.ofEpochMilli(r.end), n(r.distanceKm), n(r.movingMs / 60_000.0),
            n(r.avgSpeedKmh), n(r.maxSpeedKmh), n(r.energyWh), n(r.regenWh), r.whPerKm?.let(::n) ?: "", r.batteryStart, r.batteryEnd)
            .joinToString(",")).append('\n')
    }

    /** Always a decimal point, also on a phone set to Dutch. */
    private fun n(v: Double) = String.format(Locale.ROOT, "%.2f", v)
}

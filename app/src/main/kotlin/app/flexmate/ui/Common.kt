package app.flexmate.ui

import app.flexmate.Look
import app.flexmate.R.string as S
import app.flexmate.protocol.Units
import app.flexmate.t
import java.time.*
import java.time.format.DateTimeFormatter

// Figures, dates and durations, written the way the app's language does. Always a space before the unit.

fun n1(v: Double) = "%.1f".format(Look.locale, v)
fun n0(v: Double) = "%.0f".format(Look.locale, v)

fun km1(km: Double) = "${n1(Look.distance(km))} ${Look.distanceUnit}"
fun km0(km: Double) = "${n0(Look.distance(km))} ${Look.distanceUnit}"
fun speed1(kmh: Double) = "${n1(Look.distance(kmh))} ${Look.speedUnit}"
fun speed0(kmh: Double) = "${n0(Look.distance(kmh))} ${Look.speedUnit}"
val usageUnit get() = "Wh/${Look.distanceUnit}"
fun usage(whPerKm: Double) = if (Look.miles) whPerKm * Units.KM_PER_MILE else whPerKm

/** Hours and minutes as 00:42. */
fun hm(ms: Long) = (ms / 60_000).let { "%02d:%02d".format(it / 60, it % 60) }

/** An estimate in words: 35 min, or 1:20 h. */
fun minutes(m: Int) = if (m < 60) "$m min" else "%d:%02d h".format(m / 60, m % 60)

fun metres(m: Float) = if (m < 1_000) "${((m / 10).toInt() * 10).coerceAtLeast(10)} m" else km1(m / 1_000.0)

private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
fun clock(ms: Long): String = DateTimeFormatter.ofPattern("HH:mm").format(at(ms))

/** "Vandaag", "Gisteren" or "Zo 20 dec". */
fun day(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) {
    today -> t(S.data_today)
    today.minusDays(1) -> t(S.data_yesterday)
    else -> DateTimeFormatter.ofPattern((if (Look.language == "de") "EEE, d. MMM" else "EEE d MMM") + if (d.year != today.year) " yyyy" else "", Look.locale).format(d)
        .let { if (Look.language == "nl") it.replace(".", "") else it }.replaceFirstChar { it.uppercase(Look.locale) }
}

fun moment(ms: Long) = "${day(at(ms).toLocalDate())}, ${clock(ms)}"

package app.flexmate

import app.flexmate.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class ExportTest {
    private val ride = Ride(1, 0, 60_000, 1.5, 22.0, 20.0, 1.0, 60_000, 80, 75, 30, 40, false, false)

    @Test fun exportsAreLocaleIndependent() {
        val old = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("nl-NL"))
        try {
            assertTrue(Export.csv(listOf(ride)).lines()[1].contains(",1.50,1.00,90.00,22.00,"))
            val s = Sample(1, 1000, 10.0, 100.0, 80, 40.0, 30, 40, 52.1, 4.9, 1.25)
            val gpx = Export.gpx(listOf(ride to listOf(s, s.copy(time = 2000, lat = null, lon = null)), ride.copy(id = 2) to listOf(s)))
            assertTrue(gpx.contains("lat=\"52.1\" lon=\"4.9\"><ele>1.25</ele><time>1970-01-01T00:00:01Z"))
            assertEquals(2, Regex("<trkpt").findAll(gpx).count()); assertEquals(2, Regex("</trk>").findAll(gpx).count()); assertEquals(1, Regex("</gpx>").findAll(gpx).count())
        } finally { Locale.setDefault(old) }
    }
}

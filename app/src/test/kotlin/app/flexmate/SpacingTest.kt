package app.flexmate

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class SpacingTest {
    /** Distances come from Space. A loose number is how margins start to differ from screen to screen. */
    @Test fun `margins and gaps only use the spacing scale`() {
        val loose = Regex("""(?:\bpadding|spacedBy|Spacer)\((?:[^()]|\([^()]*\))*?(?<![\w.])(?:[1-9]|1\d|2\d)\.dp""")
        val files = File("src/main/kotlin/app/flexmate/ui").listFiles()!!.toList() + File("src/main/kotlin/app/flexmate/MainActivity.kt")
        val found = files.flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (loose.containsMatchIn(l)) "${f.name}:${i + 1}" else null } }
        assertEquals(emptyList<String>(), found)
    }
}

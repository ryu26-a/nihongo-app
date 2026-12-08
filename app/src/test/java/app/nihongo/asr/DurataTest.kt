package app.nihongo.asr

import org.junit.Assert.assertEquals
import org.junit.Test

class DurataTest {
    @Test
    fun durate() {
        assertEquals("40 s", durataBreve(40_000))
        assertEquals("1 min", durataBreve(61_000))
        assertEquals("12 min", durataBreve(12 * 60_000L + 10_000))
        assertEquals("1 h 05 min", durataBreve(65 * 60_000L))
    }
}

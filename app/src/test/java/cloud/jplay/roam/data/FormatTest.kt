package cloud.jplay.roam.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun formatsMinutesAndSeconds() {
        assertEquals("3:05", formatSeconds(185.0))
    }

    @Test fun formatsZero() {
        assertEquals("0:00", formatSeconds(0.0))
    }
}

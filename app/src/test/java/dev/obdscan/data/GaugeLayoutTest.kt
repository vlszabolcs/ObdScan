package dev.obdscan.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GaugeLayoutTest {
    @Test fun saved_order_first_new_ones_after() {
        assertEquals(listOf(13, 12, 256, 5), GaugeLayout.arrange(selected = listOf(256, 12, 13, 5), saved = listOf(13, 99, 12, 256)))
        assertEquals(listOf(1, 2), GaugeLayout.arrange(listOf(1, 2), emptyList()))
    }

    @Test fun move_items() {
        assertEquals(listOf(2, 3, 1, 4), GaugeLayout.move(listOf(1, 2, 3, 4), 0, 2))
        assertEquals(listOf(4, 1, 2, 3), GaugeLayout.move(listOf(1, 2, 3, 4), 3, 0))
        assertEquals(listOf(1, 2), GaugeLayout.move(listOf(1, 2), 0, 5))
    }
}

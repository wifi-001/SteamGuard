package com.dsh.steamguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChartGestureTest {
    @Test fun leaveTapsAndJitterAlone() {
        assertNull(chartDragHorizontal(0f, 0f, 8f))
        assertNull(chartDragHorizontal(-8f, 2f, 8f))
    }

    @Test fun onlyHorizontalDragsInspectPrices() {
        for (direction in listOf(-1f, 1f)) {
            assertEquals(true, chartDragHorizontal(direction * 18f, 5f, 8f))
            assertEquals(false, chartDragHorizontal(4f, direction * 19f, 8f))
            assertEquals(false, chartDragHorizontal(16f, direction * 18f, 8f))
            assertEquals(false, chartDragHorizontal(15f, direction * 15f, 8f))
        }
    }

    @Test fun priceCursorStaysWithinVisiblePoints() {
        assertNull(nearestPointIndex(1f, 0, 4))
        assertNull(nearestPointIndex(1f, 100, 0))
        assertEquals(0, nearestPointIndex(120f, 100, 1))
        assertEquals(0, nearestPointIndex(-20f, 100, 5))
        assertEquals(2, nearestPointIndex(51f, 100, 5))
        assertEquals(4, nearestPointIndex(120f, 100, 5))
    }
}

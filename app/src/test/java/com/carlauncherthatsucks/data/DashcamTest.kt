package com.carlauncherthatsucks.data

import com.carlauncherthatsucks.dashcam.Dashcam
import com.carlauncherthatsucks.dashcam.segmentsToDelete
import com.carlauncherthatsucks.dashcam.segmentsToSave
import com.carlauncherthatsucks.ui.formatElapsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashcamTest {
    @Test
    fun `registrazione in loop tiene solo gli ultimi spezzoni`() {
        val newestFirst = (10 downTo 1).toList()
        assertEquals(listOf(3, 2, 1), segmentsToDelete(newestFirst, 7))
        assertEquals(emptyList<Int>(), segmentsToDelete(listOf(2, 1), 7))
    }

    @Test
    fun `nome dello spezzone ordinabile`() {
        val a = Dashcam.segmentName(1_762_000_000_000L)
        val b = Dashcam.segmentName(1_762_000_000_000L + 180_000L)
        assertTrue(a.startsWith("dashcam_"))
        assertTrue(a < b)
    }

    @Test
    fun `durata della registrazione`() {
        assertEquals("0:00", formatElapsed(0))
        assertEquals("12:34", formatElapsed(754_000))
        assertEquals("1:02:03", formatElapsed(3_723_000))
    }

    @Test
    fun `salva gli spezzoni degli ultimi 10 minuti`() {
        val min = 60_000L
        val now = 60 * min
        // Spezzoni da 3 minuti iniziati ai minuti 30, 33, …, 57 (l'ultimo appena chiuso).
        val starts = (30..57 step 3).map { it * min }
        val saved = segmentsToSave(starts, now, 10 * min, 3 * min) { it }
        // La finestra parte dal minuto 50: serve anche lo spezzone iniziato al 48.
        assertEquals(listOf(48, 51, 54, 57).map { it * min }, saved)
    }
}

package com.lovenote.app.us

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionsTest {

    @Test
    fun `question list is reasonably large and has no duplicates`() {
        assertTrue("need at least 40 questions", Questions.ALL.size >= 40)
        assertEquals(Questions.ALL.size, Questions.ALL.toSet().size)
    }

    @Test
    fun `same date key always gives the same question`() {
        assertEquals(
            Questions.forDate("2026-07-03"),
            Questions.forDate("2026-07-03"),
        )
    }

    @Test
    fun `consecutive days give consecutive questions and wrap around`() {
        val a = Questions.indexForDate("2026-07-03")
        val b = Questions.indexForDate("2026-07-04")
        assertEquals((a + 1) % Questions.ALL.size, b)
    }

    @Test
    fun `index is always in bounds across many days`() {
        for (day in 1..28) {
            val key = "2026-02-%02d".format(day)
            val index = Questions.indexForDate(key)
            assertTrue(index in Questions.ALL.indices)
        }
    }

    @Test
    fun `date key formats as UTC yyyy-MM-dd`() {
        // 2026-07-03 00:30 UTC
        assertEquals("2026-07-03", Questions.dateKey(1_783_038_600_000L))
    }
    @Test
    fun `dates before the epoch still select a valid question`() {
        assertTrue(Questions.indexForDate("1969-12-31") in Questions.ALL.indices)
    }

    @Test
    fun `invalid dates fall back instead of crashing`() {
        assertEquals(0, Questions.indexForDate("2026-02-30"))
        assertEquals(0, Questions.indexForDate("not a date"))
    }

    @Test
    fun `concurrent format and lookup stay consistent`() {
        val tasks = (0..100).map { day ->
            java.util.concurrent.Callable {
                val millis = 1_783_038_600_000L + day * 86_400_000L
                repeat(20) {
                    val date = Questions.dateKey(millis)
                    assertEquals(java.time.LocalDate.of(2026, 7, 3).plusDays(day.toLong()).toString(), date)
                    val expectedIndex = (Questions.indexForDate("2026-07-03") + day) % Questions.ALL.size
                    assertEquals(expectedIndex, Questions.indexForDate(date))
                }
            }
        }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try { pool.invokeAll(tasks).forEach { it.get() } }
        finally { pool.shutdownNow() }
    }
}

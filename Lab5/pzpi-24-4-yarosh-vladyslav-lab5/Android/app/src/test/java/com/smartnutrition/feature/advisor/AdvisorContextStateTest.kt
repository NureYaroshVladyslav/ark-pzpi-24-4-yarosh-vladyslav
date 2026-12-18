package com.smartnutrition.feature.advisor

import com.smartnutrition.data.remote.AdvisorContextIdea
import com.smartnutrition.data.remote.ServerAdvisorContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test

class AdvisorContextStateTest {
    @Test fun stateLivesOnlyInItsInstance() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val first = AdvisorContextState(scope)
            first.date.value = "2026-12-13"
            first.cuisine.value = "italian"
            first.query.value = "рис"
            first.selected.value = setOf("f3e0231f-1e94-4053-b053-60826437c9ee")
            val answer = ServerAdvisorContext("2026-12-13", 1, 1, "italian", "Огляд", "gemini", listOf(AdvisorContextIdea("Рис", "Опис", listOf("Рис"))))
            first.result.value = answer
            val fresh = AdvisorContextState(scope)
            assertSame(answer, first.result.value)
            assertEquals("italian", first.cuisine.value)
            assertEquals(1, first.selected.value.size)
            assertEquals("any", fresh.cuisine.value)
            assertTrue(fresh.selected.value.isEmpty())
            assertNull(fresh.result.value)
            first.invalidateResult()
            assertNull(first.result.value)
            first.result.value = answer
            first.reset()
            assertEquals("any", first.cuisine.value)
            assertEquals("", first.query.value)
            assertTrue(first.selected.value.isEmpty())
            assertNull(first.result.value)
            assertNull(first.lease.value)
            assertFalse(first.busy.value)
        } finally { scope.cancel() }
    }
    @Test fun missingLeaseCannotGenerate() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val state = AdvisorContextState(scope)
            assertFalse(state.generate("owner", AdvisorContextSelection("2026-12-13", listOf("f3e0231f-1e94-4053-b053-60826437c9ee"), "any", true)))
        } finally { scope.cancel() }
    }
}

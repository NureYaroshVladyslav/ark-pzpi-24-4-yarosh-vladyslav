package com.smartnutrition.feature.advisor

import org.junit.Assert.*
import org.junit.Test

class AdvisorContextTest {
    private fun id(i: Int) = "00000000-0000-4000-8000-${i.toString().padStart(12, '0')}"
    private val valid = AdvisorContextSelection("2026-12-13", listOf(id(1), id(2)), "italian", true)
    @Test fun validSelection() { assertTrue(valid.isValid()) }
    @Test fun consentRequired() { assertFalse(valid.copy(consent = false).isValid()) }
    @Test fun emptyAndOversizedSelectionRejected() {
        assertFalse(valid.copy(productIds = emptyList()).isValid())
        assertFalse(valid.copy(productIds = (1..13).map(::id)).isValid())
    }
    @Test fun duplicateAndInvalidIdsRejected() {
        assertFalse(valid.copy(productIds = listOf(id(1), id(1))).isValid())
        assertFalse(valid.copy(productIds = listOf("invalid")).isValid())
    }
    @Test fun invalidDatesRejected() {
        assertFalse(valid.copy(date = "2026-02-30").isValid())
        assertFalse(valid.copy(date = "13.12.2026").isValid())
    }
    @Test fun onlySupportedCuisinesAllowed() {
        advisorCuisines.keys.forEach { assertTrue(valid.copy(cuisine = it).isValid()) }
        assertFalse(valid.copy(cuisine = "invalid").isValid())
    }
    @Test fun selectionLimitAndDeselection() {
        val full = (1..12).map(::id).toSet()
        assertEquals(full, toggleAdvisorProduct(full, id(13)))
        assertEquals(full - id(1), toggleAdvisorProduct(full, id(1)))
        assertEquals(emptySet<String>(), toggleAdvisorProduct(emptySet(), "invalid"))
    }
    @Test fun dateShownInUkrainianButRequestStaysIso() {
        assertEquals("13 грудня 2026", formatAdvisorDate(valid.date))
        assertEquals("2026-12-13", valid.date)
        assertEquals("invalid", formatAdvisorDate("invalid"))
    }
}

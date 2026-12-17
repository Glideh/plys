package fr.plys.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SortLabelTest {
    @Test fun `the sort button names the reversed order`() {
        assertEquals("Tri : Durée", sortButtonLabel("Tri", "Durée", null))
        assertEquals("Tri : Durée (inversé)", sortButtonLabel("Tri", "Durée", "inversé"))
    }

    @Test fun `duration is offered`() {
        assertTrue("duration" in CATALOG_SORTS)
    }
}

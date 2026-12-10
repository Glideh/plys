package fr.plys.tv.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkTest {
    private val item = "0b7c9a4e-5d1f-4a52-9f3e-2c8d6b1a7e90"
    private val server = "5a1e2f3c-4b6d-4e8f-9a0b-1c2d3e4f5a6b"

    @Test fun `a link built for a card reads back the same`() {
        val link = DeepLink(DeepLink.Action.PLAY, item, server)
        assertEquals("plys://play/$item?server=$server", link.uri("plys"))
        assertEquals(link, DeepLink.parse(link.uri("plys"), "plys"))
        assertEquals(DeepLink(DeepLink.Action.OPEN, item), DeepLink.parse("plys://item/$item", "plys"))
    }

    @Test fun `only identifiers of the app's scheme are followed`() {
        assertNull(DeepLink.parse("plys-debug://play/$item", "plys"))
        assertNull(DeepLink.parse("plys://delete/$item", "plys"))
        assertNull(DeepLink.parse("plys://play/../admin/users", "plys"))
        assertNull(DeepLink.parse("plys://play/$item?server=https://evil.example", "plys"))
        assertNull(DeepLink.parse("not a uri", "plys"))
    }
}

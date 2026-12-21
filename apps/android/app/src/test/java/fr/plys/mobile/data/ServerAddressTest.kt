package fr.plys.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerAddressTest {
    @Test
    fun httpsIsTheDefault() {
        assertEquals(ServerAddress(Scheme.HTTPS, ""), ServerAddress.from(""))
        assertEquals("https://plys.example.org", ServerAddress().edit(" plys.example.org ").url)
        assertEquals("", ServerAddress(Scheme.HTTP, "  ").url)
    }

    @Test
    fun pickedSchemeIsPrefixed() {
        assertEquals("http://192.168.1.10:8080", ServerAddress(Scheme.HTTP).edit("192.168.1.10:8080").url)
    }

    @Test
    fun typedSchemeMovesToThePicker() {
        assertEquals(ServerAddress(Scheme.HTTP, "nas.local:8080"), ServerAddress().edit("http://nas.local:8080"))
        assertEquals(ServerAddress(Scheme.HTTPS, "plys.example.org"), ServerAddress(Scheme.HTTP).edit("HTTPS://plys.example.org"))
        // A partial scheme stays in the field until it is complete.
        assertEquals(ServerAddress(Scheme.HTTPS, "http:/"), ServerAddress().edit("http:/"))
    }

    @Test
    fun savedServerIsSplit() {
        assertEquals(ServerAddress(Scheme.HTTP, "nas.local:8080"), ServerAddress.from("http://nas.local:8080/"))
        assertEquals(ServerAddress(Scheme.HTTPS, "plys.example.org"), ServerAddress.from("https://plys.example.org/"))
        assertEquals("https://plys.example.org", ServerAddress.from("https://plys.example.org/").url)
    }
}

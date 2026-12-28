package dev.bookkeeper.android.core.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerConfigStoreTest {
    @Test
    fun normalizeServerUrl_addsHttpsAndStripsTrailingSlash() {
        assertEquals(
            "https://books.example.com",
            ServerConfigStore.normalizeServerUrl("  books.example.com/  "),
        )
    }

    @Test
    fun normalizeServerUrl_preservesHttpAndPort() {
        assertEquals(
            "http://192.168.1.50:8080",
            ServerConfigStore.normalizeServerUrl("http://192.168.1.50:8080///"),
        )
    }

    @Test
    fun normalizeServerUrl_handlesBlank() {
        assertEquals("", ServerConfigStore.normalizeServerUrl("   "))
    }
}

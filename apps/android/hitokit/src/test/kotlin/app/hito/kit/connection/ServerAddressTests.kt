package app.hito.kit.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ServerAddressTests {
    @Test
    fun aTypedHttpsAddressIsTriedExactlyAsTyped() {
        val typed = ServerAddressInput.parse("  https://music.example.com/library?x=1 ")
        assertEquals(listOf("https://music.example.com"), typed.candidates.map { it.origin })
        assertEquals("music.example.com", typed.display)
    }

    @Test
    fun aTypedHttpAddressKeepsItsPortAndIsNotEncrypted() {
        val typed = ServerAddressInput.parse("http://192.168.1.20:8080")
        assertEquals(listOf("http://192.168.1.20:8080"), typed.candidates.map { it.origin })
        assertFalse(typed.candidates.first().isEncrypted)
        assertEquals("192.168.1.20:8080", typed.display)
    }

    @Test
    fun anAddressWithoutASchemeTriesHttpsThenHttp() {
        val inputs = listOf("hito.home:8080", "192.168.1.20:8080", "music.example.com", "[fd12::1]:8080")
        for (input in inputs) {
            val typed = ServerAddressInput.parse(input)
            assertEquals(listOf("https", "http"), typed.candidates.map { it.scheme })
            assertTrue(typed.candidates.all { it.host == typed.candidates[0].host })
        }
    }

    @Test
    fun refusesWhatIsNotAnAddress() {
        val invalid = listOf(
            "",
            "   ",
            "my server",
            "ftp://music.example.com",
            "https://",
            "http://user:secret@music.example.com",
            "https://exa mple.com",
            "hito..home"
        )
        for (input in invalid) {
            try {
                ServerAddressInput.parse(input)
                fail("Expected NotAnAddress for $input")
            } catch (e: ServerAddressInput.Problem.NotAnAddress) {
                assertEquals(ServerAddressInput.Problem.NotAnAddress, e)
            }
        }
    }

    @Test
    fun aSavedAddressDisplaysWithItsScheme() {
        val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates.first()
        assertEquals("http://192.168.1.20:8080", address.origin)
        assertEquals("192.168.1.20", address.host)
    }
}

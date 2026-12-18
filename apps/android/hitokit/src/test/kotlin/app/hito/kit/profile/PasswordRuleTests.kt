package app.hito.kit.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordRuleTests {
    @Test
    fun beforeTypingItSaysWhatIsNeeded() {
        assertEquals(
            "At least 12 characters. A long phrase is easier to remember.",
            PasswordRule.progress("")
        )
    }

    @Test
    fun countsTowardTwelveThenSaysLongEnough() {
        assertEquals("9 of 12 characters", PasswordRule.progress("correct h"))
        assertEquals("Long enough", PasswordRule.progress("correct horse"))
        assertFalse(PasswordRule.isLongEnough("correct h"))
        assertTrue(PasswordRule.isLongEnough("correct hors"))
    }

    @Test
    fun aPasswordOverTheLimitSaysSo() {
        val long = "a".repeat(1025)
        assertEquals("Too long. Use at most 1024 characters.", PasswordRule.progress(long))
        assertEquals("Too long. Use at most 1024 characters.", PasswordRule.problem(long))
        assertEquals("Use a password of at least 12 characters.", PasswordRule.problem("short"))
        assertNull(PasswordRule.problem("correct horse"))
    }

    @Test
    fun countsBytesLikeTheServer() {
        assertTrue(PasswordRule.isLongEnough("ééééééé"))
        assertFalse(PasswordRule.isLongEnough("a".repeat(1025)))
    }
}

package app.hito.kit.profile

object PasswordRule {
    const val MINIMUM: Int = 12
    const val MAXIMUM: Int = 1024

    fun isLongEnough(password: String): Boolean = problem(password) == null

    fun problem(password: String): String? {
        val count = password.toByteArray(Charsets.UTF_8).size
        if (count > MAXIMUM) return "Too long. Use at most $MAXIMUM characters."
        if (count < MINIMUM) return "Use a password of at least $MINIMUM characters."
        return null
    }

    fun progress(password: String): String {
        val count = password.toByteArray(Charsets.UTF_8).size
        if (count == 0) return "At least $MINIMUM characters. A long phrase is easier to remember."
        if (count > MAXIMUM) return "Too long. Use at most $MAXIMUM characters."
        return if (count >= MINIMUM) "Long enough" else "$count of $MINIMUM characters"
    }
}

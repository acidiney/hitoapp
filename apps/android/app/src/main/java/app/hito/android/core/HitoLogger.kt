package app.hito.android.core

import android.util.Log

object HitoLogger {
    private const val TAG_PREFIX: String = "Hito."

    fun debug(category: String, event: String, vararg fields: Pair<String, Any?>) {
        log(Log.DEBUG, category, event, fields)
    }

    fun info(category: String, event: String, vararg fields: Pair<String, Any?>) {
        log(Log.INFO, category, event, fields)
    }

    fun error(category: String, event: String, vararg fields: Pair<String, Any?>) {
        log(Log.ERROR, category, event, fields)
    }

    private fun log(priority: Int, category: String, event: String, fields: Array<out Pair<String, Any?>>) {
        val message = if (fields.isEmpty()) {
            event
        } else {
            buildString {
                append(event)
                for ((key, value) in fields) {
                    append(' ')
                    append(key)
                    append('=')
                    append(value?.toString() ?: "null")
                }
            }
        }
        try {
            Log.println(priority, TAG_PREFIX + category, message)
        } catch (_: RuntimeException) {
        }
    }
}

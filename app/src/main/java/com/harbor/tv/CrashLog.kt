package com.harbor.tv

import android.content.Context
import android.os.Build
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The last crash, kept on the TV until another one replaces it or it's cleared in Settings. Never sent anywhere. */
object CrashLog {
    // The app's shared folder, so a computer can read it over ADB
    private fun file(context: Context) = File(context.getExternalFilesDir(null) ?: context.filesDir, "last-crash.txt")

    fun install(context: Context) {
        val android = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Whatever goes wrong here, Android still has to close the app
            runCatching {
                val device = "Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}"
                file(context).writeText(crashReport("Harbor ${BuildConfig.VERSION_NAME}, $device", LocalDateTime.now(), thread.name, error))
            }
            android?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? = runCatching { file(context).readText() }.getOrNull()?.takeIf { it.isNotBlank() }

    fun clear(context: Context) {
        file(context).delete()
    }
}

/** The underlying cause comes first, because a TV screen only fits the top of a long trace. */
internal fun crashReport(app: String, time: LocalDateTime, thread: String, error: Throwable): String {
    val cause = generateSequence(error) { it.cause }.take(20).last()
    return "${time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}, $app\n$cause\n\nThread $thread\n${error.stackTraceToString()}"
}

package com.vkoukoutsas.taskmonium.core.common.log

import android.util.Log

/** INFRA-11: where log lines go. Nothing leaves the phone: there is no crash or analytics SDK (ADR-0004). */
fun interface LogSink {
    fun log(level: LogLevel, tag: String, message: String, error: Throwable?)
}

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

/**
 * INFRA-11: the app's one logging entry point. Until [install] is called (and in JVM tests) lines are dropped. Keep
 * messages free of personal data (package names, goal names, amounts): release builds write warnings and errors to
 * logcat, which other apps cannot read but `adb` can.
 */
object AppLog {
    @Volatile private var sink: LogSink = LogSink { _, _, _, _ -> }

    fun install(sink: LogSink) {
        this.sink = sink
    }

    fun d(tag: String, message: String) = sink.log(LogLevel.DEBUG, tag, message, null)

    fun i(tag: String, message: String) = sink.log(LogLevel.INFO, tag, message, null)

    fun w(tag: String, message: String, error: Throwable? = null) = sink.log(LogLevel.WARN, tag, message, error)

    fun e(tag: String, message: String, error: Throwable? = null) = sink.log(LogLevel.ERROR, tag, message, error)
}

/** Logcat, from [minLevel] up: everything in debug builds, warnings and errors in release (A-LOG-1). */
class LogcatSink(private val minLevel: LogLevel) : LogSink {
    override fun log(level: LogLevel, tag: String, message: String, error: Throwable?) {
        if (level < minLevel) return
        val name = "Taskmonium/$tag".take(MAX_TAG)
        when (level) {
            LogLevel.DEBUG -> Log.d(name, message, error)
            LogLevel.INFO -> Log.i(name, message, error)
            LogLevel.WARN -> Log.w(name, message, error)
            LogLevel.ERROR -> Log.e(name, message, error)
        }
    }

    private companion object {
        /** Logcat's tag limit before API 26; kept so tags look the same everywhere. */
        const val MAX_TAG = 23
    }
}

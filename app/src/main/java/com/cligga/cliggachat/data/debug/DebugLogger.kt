package com.cligga.cliggachat.data.debug

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogEntry(
    val timestamp: Long,
    val level: LogLevel,
    val tag: String,
    val message: String
) {
    val formattedTime: String
        get() = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date(timestamp))
}

enum class LogLevel {
    VERBOSE, DEBUG, INFO, WARNING, ERROR
}

object DebugLogger {
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private const val MAX_LOGS = 1000 // Keep last 1000 entries

    internal fun addLog(level: LogLevel, tag: String?, message: String) {
        val entry = LogEntry(
            timestamp = System.currentTimeMillis(),
            level = level,
            tag = tag ?: "App",
            message = message
        )
        _logs.value = (_logs.value + entry).takeLast(MAX_LOGS)
    }

    fun clear() {
        _logs.value = emptyList()
    }
}

/**
 * Timber Tree that captures all logs and displays them in-app
 */
class InAppLoggingTree : Timber.Tree() {
    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        val level = when (priority) {
            android.util.Log.VERBOSE -> LogLevel.VERBOSE
            android.util.Log.DEBUG -> LogLevel.DEBUG
            android.util.Log.INFO -> LogLevel.INFO
            android.util.Log.WARN -> LogLevel.WARNING
            android.util.Log.ERROR -> LogLevel.ERROR
            else -> LogLevel.DEBUG
        }
        
        val fullMessage = if (t != null) {
            "$message\n${t.stackTraceToString()}"
        } else {
            message
        }
        
        DebugLogger.addLog(level, tag, fullMessage)
    }
}

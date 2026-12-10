package com.example.diagnostics

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class LogLevel {
    INFO,
    WARN,
    ERROR,
}

data class PipelineLogEntry(
    val id: Long,
    val timestamp: String,
    val tag: String,
    val message: String,
    val level: LogLevel,
)

object PipelineLogger {
    private const val MAX_ENTRIES = 160
    private val timeFormatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var nextId = 1L

    private val _entries = MutableStateFlow<List<PipelineLogEntry>>(emptyList())
    val entries: StateFlow<List<PipelineLogEntry>> = _entries.asStateFlow()

    fun info(tag: String, message: String) {
        Log.d("Arushi/$tag", message)
        append(tag, message, LogLevel.INFO)
    }

    fun warn(tag: String, message: String) {
        Log.w("Arushi/$tag", message)
        append(tag, message, LogLevel.WARN)
    }

    fun error(tag: String, message: String, throwable: Throwable? = null) {
        Log.e("Arushi/$tag", message, throwable)
        val fullMsg = if (throwable?.message != null) "$message: ${throwable.message}" else message
        append(tag, fullMsg, LogLevel.ERROR)
    }

    fun clear() {
        _entries.value = emptyList()
    }

    private fun append(tag: String, message: String, level: LogLevel) {
        val now = synchronized(timeFormatter) { timeFormatter.format(Date()) }
        val entry = PipelineLogEntry(
            id = nextId++,
            timestamp = now,
            tag = tag,
            message = message,
            level = level,
        )
        _entries.update { current ->
            (current + entry).takeLast(MAX_ENTRIES)
        }
    }
}

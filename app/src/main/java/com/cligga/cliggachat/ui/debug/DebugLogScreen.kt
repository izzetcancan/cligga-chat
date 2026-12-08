package com.cligga.cliggachat.ui.debug

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cligga.cliggachat.data.debug.DebugLogger
import com.cligga.cliggachat.data.debug.LogEntry
import com.cligga.cliggachat.data.debug.LogLevel
import kotlinx.coroutines.launch

@Composable
fun DebugLogScreen() {
    val logs by DebugLogger.logs.collectAsState()
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboard.current

    // Auto-scroll to bottom when new logs arrive
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            coroutineScope.launch {
                listState.animateScrollToItem(logs.size - 1)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1E1E1E))
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF2D2D2D))
                .padding(8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Debug Logs (${logs.size})",
                color = Color.White,
                fontSize = 16.sp,
                fontFamily = FontFamily.Monospace
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { 
                        val allLogs = logs.joinToString("\n") { log ->
                            "${log.formattedTime} ${log.level.name.first()} ${log.tag}: ${log.message}"
                        }
                        coroutineScope.launch {
                            clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText("debug_logs", allLogs)))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF444444)
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text("Copy All", fontSize = 12.sp)
                }
                Button(
                    onClick = { DebugLogger.clear() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF444444)
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text("Clear", fontSize = 12.sp)
                }
            }
        }

        HorizontalDivider(color = Color(0xFF444444), thickness = 1.dp)

        // Log list with SelectionContainer for copy/paste
        SelectionContainer {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            ) {
                items(logs) { log ->
                    LogEntryItem(log)
                }
            }
        }
    }
}

@Composable
fun LogEntryItem(entry: LogEntry) {
    val levelColor = when (entry.level) {
        LogLevel.VERBOSE -> Color(0xFF606060)
        LogLevel.DEBUG -> Color(0xFF808080)
        LogLevel.INFO -> Color(0xFF4EC9B0)
        LogLevel.WARNING -> Color(0xFFDCDCAA)
        LogLevel.ERROR -> Color(0xFFF48771)
    }

    val levelText = when (entry.level) {
        LogLevel.VERBOSE -> "V"
        LogLevel.DEBUG -> "D"
        LogLevel.INFO -> "I"
        LogLevel.WARNING -> "W"
        LogLevel.ERROR -> "E"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        // Timestamp
        Text(
            text = entry.formattedTime,
            color = Color(0xFF858585),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(90.dp)
        )

        // Level
        Text(
            text = levelText,
            color = levelColor,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(20.dp)
        )

        // Tag
        Text(
            text = entry.tag,
            color = Color(0xFF569CD6),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(120.dp)
        )

        // Message
        Text(
            text = entry.message,
            color = Color.White,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )
    }
}

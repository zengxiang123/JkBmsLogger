package com.jkbms.logger.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jkbms.logger.logging.LogFileInfo
import com.jkbms.logger.service.BmsUiState
import com.jkbms.logger.ui.components.formatBytes
import com.jkbms.logger.ui.theme.AlarmRed
import com.jkbms.logger.ui.theme.AlarmRedBg
import com.jkbms.logger.ui.theme.OnTealContainer
import com.jkbms.logger.ui.theme.TealContainer
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun LogsScreen(
    uiState: BmsUiState,
    onRefresh: () -> Unit,
    onSelectAsTarget: (File) -> Unit,
    onShareFile: (File) -> Unit,
    onDeleteFile: (File) -> Unit,
    onClearAllLogs: () -> Unit
) {
    var pendingDeleteFile by remember { mutableStateOf<LogFileInfo?>(null) }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    val totalBytes = remember(uiState.logFiles) { uiState.logFiles.sumOf { it.sizeBytes } }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US) }
    val zoneId = remember { ZoneId.systemDefault() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Summary + cleanup controls
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "本地 CSV 日志管理",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "共 ${uiState.logFiles.size} 个文件 · 总计 ${formatBytes(totalBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onRefresh) {
                            Text("刷新")
                        }
                        OutlinedButton(
                            onClick = { showClearAllConfirm = true },
                            enabled = uiState.logFiles.isNotEmpty() && !uiState.isRecording,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmRed)
                        ) {
                            Text("一键清空")
                        }
                    }
                }
                if (uiState.isRecording) {
                    Text(
                        text = "提示：正在记录中，停止记录后才能删除当前文件或执行一键清空。",
                        style = MaterialTheme.typography.bodySmall,
                        color = AlarmRed
                    )
                }
            }
        }

        if (uiState.logFiles.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "暂无本地日志文件",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "在「监控记录」页连接保护板后点击开始记录即可生成 CSV",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.logFiles, key = { it.file.absolutePath }) { item ->
                    val isSelected = uiState.selectedLogFile?.absolutePath == item.file.absolutePath
                    val isActivelyRecording = uiState.isRecording && isSelected
                    val modText = Instant.ofEpochMilli(item.lastModifiedMs)
                        .atZone(zoneId)
                        .format(dateFormatter)

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isActivelyRecording) {
                                    Surface(color = AlarmRedBg, shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            text = "记录中",
                                            color = AlarmRed,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (isSelected) {
                                    Surface(color = TealContainer, shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            text = "当前追加目标",
                                            color = OnTealContainer,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "${item.dataRowCount} 条数据 · ${formatBytes(item.sizeBytes)} · 更新于 $modText",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = { onSelectAsTarget(item.file) },
                                    enabled = !uiState.isRecording
                                ) {
                                    Text("设为追加目标")
                                }
                                TextButton(onClick = { onShareFile(item.file) }) {
                                    Text("分享/导出")
                                }
                                TextButton(
                                    onClick = { pendingDeleteFile = item },
                                    enabled = !isActivelyRecording,
                                    colors = ButtonDefaults.textButtonColors(contentColor = AlarmRed)
                                ) {
                                    Text("删除")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteFile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteFile = null },
            title = { Text("确认删除日志") },
            text = { Text("确定删除 ${target.name}（${target.dataRowCount} 条记录）吗？此操作不可撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteFile(target.file)
                        pendingDeleteFile = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = AlarmRed)
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteFile = null }) {
                    Text("取消")
                }
            }
        )
    }

    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text("一键清空本地日志") },
            text = {
                Text("确定要删除全部 ${uiState.logFiles.size} 个本地 CSV 日志文件（共 ${formatBytes(totalBytes)}）吗？请先确认重要数据已导出。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllLogs()
                        showClearAllConfirm = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = AlarmRed)
                ) {
                    Text("全部清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

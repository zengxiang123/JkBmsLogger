package com.jkbms.logger.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jkbms.logger.ble.BleConnectionState
import com.jkbms.logger.logging.SamplingConfig
import com.jkbms.logger.logging.SamplingMode
import com.jkbms.logger.protocol.JkCellInfo
import com.jkbms.logger.protocol.ProtocolSelection
import com.jkbms.logger.service.BmsUiState
import com.jkbms.logger.ui.theme.AlarmRed
import com.jkbms.logger.ui.theme.AlarmRedBg
import com.jkbms.logger.ui.theme.ChargeGreen
import com.jkbms.logger.ui.theme.ChargeGreenBg
import com.jkbms.logger.ui.theme.DischargeOrange
import com.jkbms.logger.ui.theme.DischargeOrangeBg
import com.jkbms.logger.ui.theme.IdleGray
import com.jkbms.logger.ui.theme.IdleGrayBg
import com.jkbms.logger.ui.theme.MaxCellAmber
import com.jkbms.logger.ui.theme.MaxCellAmberBg
import com.jkbms.logger.ui.theme.MinCellBlue
import com.jkbms.logger.ui.theme.MinCellBlueBg
import com.jkbms.logger.ui.theme.OnTealContainer
import com.jkbms.logger.ui.theme.TealContainer
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonitorScreen(
    uiState: BmsUiState,
    onOpenScanDialog: () -> Unit,
    onDisconnect: () -> Unit,
    onProtocolSelected: (ProtocolSelection) -> Unit,
    onSamplingChanged: (SamplingConfig) -> Unit,
    onOpenLogSelectDialog: () -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ConnectionCard(
            uiState = uiState,
            onOpenScanDialog = onOpenScanDialog,
            onDisconnect = onDisconnect,
            onProtocolSelected = onProtocolSelected
        )

        RecordingControlCard(
            uiState = uiState,
            onSamplingChanged = onSamplingChanged,
            onOpenLogSelectDialog = onOpenLogSelectDialog,
            onStartRecording = onStartRecording,
            onStopRecording = onStopRecording
        )

        val cell = uiState.cellInfo
        if (cell != null) {
            PackSummaryCard(cell = cell)
            CellGridCard(cell = cell)
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (uiState.connectionState == BleConnectionState.CONNECTED) {
                            "已连接，正在等待保护板推送实时数据..."
                        } else {
                            "点击上方「扫描并连接蓝牙」连接你的 JK-BD6A20S4PD"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ConnectionCard(
    uiState: BmsUiState,
    onOpenScanDialog: () -> Unit,
    onDisconnect: () -> Unit,
    onProtocolSelected: (ProtocolSelection) -> Unit
) {
    var protocolMenuExpanded by remember { mutableStateOf(false) }
    val isConnected = uiState.connectionState != BleConnectionState.DISCONNECTED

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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusBadge(
                            text = uiState.connectionState.label,
                            bg = if (uiState.connectionState == BleConnectionState.CONNECTED) ChargeGreenBg else IdleGrayBg,
                            fg = if (uiState.connectionState == BleConnectionState.CONNECTED) ChargeGreen else IdleGray
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = uiState.connectedDeviceName ?: "未选择设备",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (!uiState.connectedDeviceAddress.isNullOrBlank()) {
                        Text(
                            text = uiState.connectedDeviceAddress,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isConnected) {
                    OutlinedButton(onClick = onDisconnect) {
                        Text("断开")
                    }
                } else {
                    Button(onClick = onOpenScanDialog) {
                        Text("扫描连接")
                    }
                }
            }

            val dev = uiState.deviceInfo
            if (dev != null) {
                Text(
                    text = "型号: ${dev.model.ifBlank { "-" }}  |  硬件: ${dev.hardwareVersion.ifBlank { "-" }}  |  固件: ${dev.softwareVersion.ifBlank { "-" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "帧数: ${uiState.receivedFrameCount}  (${String.format(Locale.US, "%.1f", uiState.estimatedFps)} Hz)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Box {
                    TextButton(onClick = { protocolMenuExpanded = true }) {
                        Text("协议: ${uiState.resolvedProtocol.code} (${uiState.protocolSelection.label})")
                    }
                    DropdownMenu(
                        expanded = protocolMenuExpanded,
                        onDismissRequest = { protocolMenuExpanded = false }
                    ) {
                        ProtocolSelection.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = {
                                    protocolMenuExpanded = false
                                    onProtocolSelected(option)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordingControlCard(
    uiState: BmsUiState,
    onSamplingChanged: (SamplingConfig) -> Unit,
    onOpenLogSelectDialog: () -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit
) {
    var showCustomInput by remember { mutableStateOf(false) }
    var customSecondsText by remember {
        mutableStateOf(
            (uiState.samplingConfig.intervalMs / 1000.0).let {
                if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
            }
        )
    }

    val presets = listOf(1000L to "1s", 2000L to "2s", 5000L to "5s", 10000L to "10s")
    val isEveryFrame = uiState.samplingConfig.mode == SamplingMode.EVERY_FRAME
    val isCustomNonPreset = !isEveryFrame && presets.none { it.first == uiState.samplingConfig.intervalMs }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "手动日志采集 (只读 CSV)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                StatusBadge(
                    text = if (uiState.isRecording) "记录中" else "未记录",
                    bg = if (uiState.isRecording) AlarmRedBg else IdleGrayBg,
                    fg = if (uiState.isRecording) AlarmRed else IdleGray
                )
            }

            // Target log file selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "目标文件",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = uiState.selectedLogFile?.name ?: "点击开始记录时自动新建文件",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (uiState.selectedLogFile != null) {
                        Text(
                            text = if (uiState.isRecording) {
                                "本次已写 ${uiState.sessionWrittenRows} 条 · 文件总计 ${uiState.fileTotalRows} 条"
                            } else {
                                "文件已有 ${uiState.fileTotalRows} 条（开始后将手动追加写入）"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onOpenLogSelectDialog,
                    enabled = !uiState.isRecording
                ) {
                    Text("新建/选择")
                }
            }

            HorizontalDivider()

            // Sampling interval options
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "采样间隔：${uiState.samplingConfig.displayLabel()}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = isEveryFrame,
                        onClick = {
                            showCustomInput = false
                            onSamplingChanged(uiState.samplingConfig.copy(mode = SamplingMode.EVERY_FRAME))
                        },
                        label = { Text("来一帧写一帧") }
                    )
                    presets.forEach { (ms, label) ->
                        FilterChip(
                            selected = !isEveryFrame && uiState.samplingConfig.intervalMs == ms,
                            onClick = {
                                showCustomInput = false
                                onSamplingChanged(SamplingConfig(SamplingMode.CUSTOM_INTERVAL, ms))
                            },
                            label = { Text(label) }
                        )
                    }
                    FilterChip(
                        selected = showCustomInput || isCustomNonPreset,
                        onClick = { showCustomInput = !showCustomInput },
                        label = { Text("自定义") }
                    )
                }

                if (showCustomInput) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customSecondsText,
                            onValueChange = { customSecondsText = it },
                            singleLine = true,
                            label = { Text("自定义周期 (秒，如 0.5 / 3 / 15)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val sec = customSecondsText.trim().toDoubleOrNull()
                                if (sec != null && sec >= 0.1) {
                                    val ms = (sec * 1000.0).toLong()
                                    onSamplingChanged(SamplingConfig(SamplingMode.CUSTOM_INTERVAL, ms))
                                    showCustomInput = false
                                }
                            }
                        ) {
                            Text("应用")
                        }
                    }
                }
            }

            // Start / Stop button
            if (uiState.isRecording) {
                Button(
                    onClick = onStopRecording,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AlarmRed)
                ) {
                    Text("停止记录并保存 CSV", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onStartRecording,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = uiState.connectionState == BleConnectionState.CONNECTED
                ) {
                    Text(
                        text = if (uiState.selectedLogFile != null) {
                            "开始记录（追加到当前文件）"
                        } else {
                            "开始记录（新建 CSV 文件）"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun PackSummaryCard(cell: JkCellInfo) {
    val currentColor = when {
        cell.current > 0.05 -> ChargeGreen
        cell.current < -0.05 -> DischargeOrange
        else -> IdleGray
    }
    val stateBg = when {
        cell.current > 0.05 -> ChargeGreenBg
        cell.current < -0.05 -> DischargeOrangeBg
        else -> IdleGrayBg
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("实时总览", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                StatusBadge(text = cell.workStateLabel(), bg = stateBg, fg = currentColor)
            }

            // Primary metrics row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricBox(
                    label = "总电压",
                    value = String.format(Locale.US, "%.2f V", cell.totalVoltage),
                    modifier = Modifier.weight(1f)
                )
                MetricBox(
                    label = "实时电流",
                    value = String.format(Locale.US, "%+.2f A", cell.current),
                    valueColor = currentColor,
                    modifier = Modifier.weight(1f)
                )
                MetricBox(
                    label = "实时功率",
                    value = String.format(Locale.US, "%+.0f W", cell.power),
                    valueColor = currentColor,
                    modifier = Modifier.weight(1f)
                )
            }

            // SOC bar
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("SOC 剩余电量: ${cell.socPct}%", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = String.format(Locale.US, "%.2f / %.2f Ah", cell.remainCapacityAh, cell.nominalCapacityAh),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LinearProgressIndicator(
                    progress = { (cell.socPct.coerceIn(0, 100)) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                    color = if (cell.socPct <= 20) DischargeOrange else MaterialTheme.colorScheme.primary
                )
            }

            HorizontalDivider()

            // Secondary metrics
            Row(modifier = Modifier.fillMaxWidth()) {
                MetricSmall(
                    label = "MOS 温度",
                    value = formatTemp(cell.tempMosC),
                    modifier = Modifier.weight(1f)
                )
                MetricSmall(
                    label = "电池温度 1",
                    value = formatTemp(cell.tempBat1C),
                    modifier = Modifier.weight(1f)
                )
                MetricSmall(
                    label = "电池温度 2",
                    value = formatTemp(cell.tempBat2C),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                MetricSmall(
                    label = "循环次数",
                    value = "${cell.cycleCount} 次",
                    modifier = Modifier.weight(1f)
                )
                MetricSmall(
                    label = "总循环容量",
                    value = String.format(Locale.US, "%.1f Ah", cell.cycleCapacityAh),
                    modifier = Modifier.weight(1f)
                )
                MetricSmall(
                    label = "均衡电流",
                    value = String.format(Locale.US, "%+.3f A", cell.balanceCurrentA),
                    modifier = Modifier.weight(1f)
                )
            }

            // Status pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusBadge(
                    text = "充电管: ${if (cell.chargeMosOn) "开" else "关"}",
                    bg = if (cell.chargeMosOn) ChargeGreenBg else IdleGrayBg,
                    fg = if (cell.chargeMosOn) ChargeGreen else IdleGray
                )
                StatusBadge(
                    text = "放电管: ${if (cell.dischargeMosOn) "开" else "关"}",
                    bg = if (cell.dischargeMosOn) ChargeGreenBg else IdleGrayBg,
                    fg = if (cell.dischargeMosOn) ChargeGreen else IdleGray
                )
                StatusBadge(
                    text = "均衡: ${cell.balanceActionLabel()}",
                    bg = if (cell.balanceAction != 0) TealContainer else IdleGrayBg,
                    fg = if (cell.balanceAction != 0) OnTealContainer else IdleGray
                )
            }

            // Alarm bar
            val hasAlarm = cell.errorsText != "NONE"
            Surface(
                color = if (hasAlarm) AlarmRedBg else ChargeGreenBg,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (hasAlarm) {
                        "告警 (${cell.errorsHex}): ${cell.errorsText}"
                    } else {
                        "保护状态正常 (${cell.errorsHex})"
                    },
                    color = if (hasAlarm) AlarmRed else ChargeGreen,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun CellGridCard(cell: JkCellInfo) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "单体电压 (${cell.cellCount} 串)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = String.format(Locale.US, "压差 %.3f V", cell.deltaCellVoltage),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (cell.deltaCellVoltage >= 0.05) DischargeOrange else MaterialTheme.colorScheme.primary
                )
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                MetricSmall(
                    label = "最高 (#${cell.maxCellIndex})",
                    value = String.format(Locale.US, "%.3f V", cell.maxCellVoltage),
                    modifier = Modifier.weight(1f)
                )
                MetricSmall(
                    label = "最低 (#${cell.minCellIndex})",
                    value = String.format(Locale.US, "%.3f V", cell.minCellVoltage),
                    modifier = Modifier.weight(1f)
                )
                MetricSmall(
                    label = "平均电压",
                    value = String.format(Locale.US, "%.3f V", cell.avgCellVoltage),
                    modifier = Modifier.weight(1f)
                )
            }

            val displayCells = cell.allCellVoltages
            val rows = displayCells.chunked(4)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEachIndexed { rowIdx, rowValues ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        rowValues.forEachIndexed { colIdx, voltage ->
                            val cellNum = rowIdx * 4 + colIdx + 1
                            val isMax = cellNum == cell.maxCellIndex
                            val isMin = cellNum == cell.minCellIndex
                            val bg = when {
                                isMax -> MaxCellAmberBg
                                isMin -> MinCellBlueBg
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                            val fg = when {
                                isMax -> MaxCellAmber
                                isMin -> MinCellBlue
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(bg, RoundedCornerShape(8.dp))
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "C%02d".format(cellNum),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fg.copy(alpha = 0.8f)
                                )
                                Text(
                                    text = String.format(Locale.US, "%.3f", voltage),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = fg
                                )
                            }
                        }
                        repeat(4 - rowValues.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}

@Composable
private fun MetricSmall(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun StatusBadge(text: String, bg: Color, fg: Color) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private fun formatTemp(temp: Double?): String {
    return if (temp == null) "--" else String.format(Locale.US, "%.1f °C", temp)
}

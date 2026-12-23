package com.jkbms.logger.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.jkbms.logger.MainActivity
import com.jkbms.logger.ble.BleConnectionState
import com.jkbms.logger.ble.JkBleClient
import com.jkbms.logger.logging.CsvLogManager
import com.jkbms.logger.logging.LogFileInfo
import com.jkbms.logger.logging.SamplingConfig
import com.jkbms.logger.logging.SamplingMode
import com.jkbms.logger.protocol.JkBmsProtocolParser
import com.jkbms.logger.protocol.JkCellInfo
import com.jkbms.logger.protocol.JkDeviceInfo
import com.jkbms.logger.protocol.ProtocolSelection
import com.jkbms.logger.protocol.ResolvedProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class BmsUiState(
    val connectionState: BleConnectionState = BleConnectionState.DISCONNECTED,
    val connectedDeviceName: String? = null,
    val connectedDeviceAddress: String? = null,
    val statusNotice: String? = null,
    val protocolSelection: ProtocolSelection = ProtocolSelection.AUTO,
    val resolvedProtocol: ResolvedProtocol = ResolvedProtocol.JK02_32S,
    val deviceInfo: JkDeviceInfo? = null,
    val cellInfo: JkCellInfo? = null,
    val receivedFrameCount: Long = 0L,
    val checksumErrorCount: Long = 0L,
    val estimatedFps: Double = 0.0,
    val samplingConfig: SamplingConfig = SamplingConfig(SamplingMode.EVERY_FRAME, 1000L),
    val isRecording: Boolean = false,
    val selectedLogFile: File? = null,
    val recordingStartedAtMs: Long? = null,
    val sessionWrittenRows: Long = 0L,
    val fileTotalRows: Long = 0L,
    val lastWrittenAtMs: Long? = null,
    val logFiles: List<LogFileInfo> = emptyList(),
    val diagnosticLogs: List<String> = emptyList()
)

/**
 * Shared singleton controller bridging the Foreground Service and Compose UI.
 * All BLE connections and CSV logging operations are strictly manual.
 */
object BmsSessionController {
    private val _state = MutableStateFlow(BmsUiState())
    val state: StateFlow<BmsUiState> = _state.asStateFlow()

    @Volatile
    private var appContext: Context? = null
    private var logManager: CsvLogManager? = null
    private var bleClient: JkBleClient? = null
    private var lastWriteTimestampMs: Long = 0L
    private var lastFrameTimestampMs: Long = 0L
    private var lastNotificationUpdateMs: Long = 0L
    private var notificationUpdater: ((BmsUiState) -> Unit)? = null
    private var serviceStopper: (() -> Unit)? = null

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (appContext != null) return
        val appCtx = context.applicationContext
        appContext = appCtx
        logManager = CsvLogManager(appCtx)
        bleClient = JkBleClient(
            context = appCtx,
            onStateChanged = { newState, errorMsg -> handleBleStateChanged(newState, errorMsg) },
            onFrameReceived = { frame -> handleValidFrame(frame) },
            onChecksumError = { expected, actual ->
                _state.update { it.copy(checksumErrorCount = it.checksumErrorCount + 1) }
                appendDiag("校验和错误: 期望 0x%02X, 实际 0x%02X".format(expected, actual))
            },
            onLog = { msg -> appendDiag(msg) }
        )
        refreshLogFiles()
    }

    internal fun attachService(
        onUpdateNotification: (BmsUiState) -> Unit,
        onStopService: () -> Unit
    ) {
        notificationUpdater = onUpdateNotification
        serviceStopper = onStopService
        onUpdateNotification(_state.value)
    }

    internal fun detachService() {
        notificationUpdater = null
        serviceStopper = null
    }

    fun connectManual(context: Context, name: String, address: String) {
        ensureInitialized(context)
        val current = _state.value
        if (current.isRecording) {
            stopRecordingManual("重新连接前已停止记录")
        }
        _state.update {
            it.copy(
                connectedDeviceName = name,
                connectedDeviceAddress = address,
                statusNotice = null,
                deviceInfo = null,
                cellInfo = null,
                receivedFrameCount = 0L,
                checksumErrorCount = 0L,
                estimatedFps = 0.0
            )
        }
        lastFrameTimestampMs = 0L
        BmsLoggerService.start(context)
        bleClient?.connect(address)
    }

    fun disconnectManual() {
        if (_state.value.isRecording) {
            stopRecordingManual("断开蓝牙前已停止并保存记录")
        }
        bleClient?.disconnect()
        serviceStopper?.invoke()
    }

    fun requestRefreshHandshake() {
        if (_state.value.connectionState == BleConnectionState.CONNECTED) {
            bleClient?.sendReadOnlyHandshake()
        }
    }

    fun setProtocolSelection(selection: ProtocolSelection) {
        _state.update { current ->
            val resolved = when (selection) {
                ProtocolSelection.JK02_32S -> ResolvedProtocol.JK02_32S
                ProtocolSelection.JK02_24S -> ResolvedProtocol.JK02_24S
                ProtocolSelection.AUTO -> {
                    val sw = current.deviceInfo?.softwareVersion.orEmpty()
                    JkBmsProtocolParser.detectProtocolFromSoftware(sw) ?: ResolvedProtocol.JK02_32S
                }
            }
            current.copy(
                protocolSelection = selection,
                resolvedProtocol = resolved
            )
        }
        appendDiag("协议模式切换为: ${selection.label} (当前生效: ${_state.value.resolvedProtocol.code})")
    }

    fun updateSamplingConfig(config: SamplingConfig) {
        val safeInterval = config.intervalMs.coerceIn(100L, 3_600_000L)
        val normalized = config.copy(intervalMs = safeInterval)
        _state.update { it.copy(samplingConfig = normalized) }
        appendDiag("采样间隔已切换为: ${normalized.displayLabel()}")
    }

    fun createNewTargetLogFile(prefix: String = "JK_Cycle"): File? {
        val manager = logManager ?: return null
        if (_state.value.isRecording) {
            _state.update { it.copy(statusNotice = "请先停止当前记录，再新建日志文件") }
            return null
        }
        val file = manager.createNewLogFile(prefix)
        _state.update {
            it.copy(
                selectedLogFile = file,
                fileTotalRows = 0L,
                sessionWrittenRows = 0L,
                statusNotice = "已新建目标日志: ${file.name}"
            )
        }
        appendDiag("新建日志文件: ${file.name}")
        refreshLogFiles()
        return file
    }

    fun selectTargetLogFile(file: File?) {
        if (_state.value.isRecording) {
            _state.update { it.copy(statusNotice = "正在记录中，请先停止记录再更换目标文件") }
            return
        }
        val matching = _state.value.logFiles.firstOrNull { it.file.absolutePath == file?.absolutePath }
        _state.update {
            it.copy(
                selectedLogFile = file,
                fileTotalRows = matching?.dataRowCount ?: 0L,
                sessionWrittenRows = 0L,
                statusNotice = if (file != null) "已选定追加目标: ${file.name}" else "将在开始记录时新建文件"
            )
        }
    }

    fun startRecordingManual() {
        val manager = logManager ?: return
        val current = _state.value
        if (current.connectionState != BleConnectionState.CONNECTED) {
            _state.update { it.copy(statusNotice = "请先手动连接极空 BMS 蓝牙后再开始记录") }
            return
        }
        if (current.isRecording) return

        try {
            val file = manager.openForRecording(current.selectedLogFile)
            lastWriteTimestampMs = 0L
            val existingRows = manager.listLogFiles()
                .firstOrNull { it.file.absolutePath == file.absolutePath }
                ?.dataRowCount ?: 0L

            _state.update {
                it.copy(
                    isRecording = true,
                    selectedLogFile = file,
                    recordingStartedAtMs = System.currentTimeMillis(),
                    sessionWrittenRows = 0L,
                    fileTotalRows = existingRows,
                    lastWrittenAtMs = null,
                    statusNotice = "开始手动记录 -> ${file.name}"
                )
            }
            appendDiag("手动开始记录 -> ${file.name} (模式: ${_state.value.samplingConfig.displayLabel()})")
            refreshLogFiles()
            notificationUpdater?.invoke(_state.value)
        } catch (e: Exception) {
            val msg = "创建/打开日志文件失败: ${e.message}"
            appendDiag(msg)
            _state.update { it.copy(statusNotice = msg) }
        }
    }

    fun stopRecordingManual(notice: String = "已手动停止记录并保存文件") {
        val manager = logManager ?: return
        if (!_state.value.isRecording) return
        val fileName = manager.getActiveRecordingFileName()
        manager.closeRecording()
        _state.update {
            it.copy(
                isRecording = false,
                recordingStartedAtMs = null,
                statusNotice = notice
            )
        }
        appendDiag("停止记录 (${fileName ?: "未知文件"})，本次写入 ${_state.value.sessionWrittenRows} 条")
        refreshLogFiles()
        notificationUpdater?.invoke(_state.value)
    }

    fun deleteLogFile(file: File): Boolean {
        val manager = logManager ?: return false
        if (_state.value.isRecording && manager.getActiveRecordingFileName() == file.name) {
            _state.update { it.copy(statusNotice = "该文件正在记录中，请先停止记录再删除") }
            return false
        }
        val ok = manager.deleteLogFile(file)
        if (ok) {
            appendDiag("已删除日志: ${file.name}")
            _state.update { current ->
                val clearedTarget = if (current.selectedLogFile?.absolutePath == file.absolutePath) {
                    null
                } else {
                    current.selectedLogFile
                }
                current.copy(
                    selectedLogFile = clearedTarget,
                    statusNotice = "已删除 ${file.name}"
                )
            }
            refreshLogFiles()
        }
        return ok
    }

    fun clearAllLogs(): Int {
        val manager = logManager ?: return 0
        if (_state.value.isRecording) {
            _state.update { it.copy(statusNotice = "请先停止当前记录，再执行清空本地日志") }
            return 0
        }
        val count = manager.clearAllLogs()
        appendDiag("一键清理本地日志完成，共删除 $count 个文件")
        _state.update {
            it.copy(
                selectedLogFile = null,
                fileTotalRows = 0L,
                sessionWrittenRows = 0L,
                statusNotice = "已清空 $count 个本地日志文件"
            )
        }
        refreshLogFiles()
        return count
    }

    fun buildShareIntent(file: File): Intent? = logManager?.buildShareIntent(file)

    fun getLogsDirectoryPath(): String = logManager?.getLogsDirectoryPath().orEmpty()

    fun refreshLogFiles() {
        val files = logManager?.listLogFiles().orEmpty()
        _state.update { current ->
            val validSelected = current.selectedLogFile?.takeIf { it.exists() }
            val rows = files.firstOrNull { it.file.absolutePath == validSelected?.absolutePath }?.dataRowCount
                ?: current.fileTotalRows
            current.copy(
                logFiles = files,
                selectedLogFile = validSelected,
                fileTotalRows = if (current.isRecording) current.fileTotalRows else rows
            )
        }
    }

    fun clearStatusNotice() {
        _state.update { it.copy(statusNotice = null) }
    }

    fun clearDiagnostics() {
        _state.update { it.copy(diagnosticLogs = emptyList()) }
    }

    private fun handleBleStateChanged(newState: BleConnectionState, errorMsg: String?) {
        if (newState == BleConnectionState.DISCONNECTED) {
            val wasRecording = _state.value.isRecording
            if (wasRecording) {
                logManager?.closeRecording()
                appendDiag("蓝牙断开，记录已自动刷盘保存并停止 (需手动重新连接后再开始记录)")
            }
            _state.update { current ->
                current.copy(
                    connectionState = BleConnectionState.DISCONNECTED,
                    isRecording = false,
                    recordingStartedAtMs = null,
                    statusNotice = when {
                        wasRecording -> "蓝牙已断开，当前记录已安全保存并停止，请手动重新连接"
                        !errorMsg.isNullOrBlank() -> errorMsg
                        else -> current.statusNotice
                    }
                )
            }
            refreshLogFiles()
            serviceStopper?.invoke()
        } else {
            _state.update {
                it.copy(
                    connectionState = newState,
                    statusNotice = errorMsg ?: it.statusNotice
                )
            }
            notificationUpdater?.invoke(_state.value)
        }
    }

    private fun handleValidFrame(frame: ByteArray) {
        val frameType = frame[4].toInt() and 0xFF
        when (frameType) {
            JkBmsProtocolParser.FRAME_TYPE_DEVICE_INFO -> {
                val info = JkBmsProtocolParser.decodeDeviceInfo(frame)
                val detected = JkBmsProtocolParser.detectProtocolFromSoftware(info.softwareVersion)
                _state.update { current ->
                    val nextResolved = if (current.protocolSelection == ProtocolSelection.AUTO && detected != null) {
                        detected
                    } else {
                        current.resolvedProtocol
                    }
                    current.copy(
                        deviceInfo = info,
                        resolvedProtocol = nextResolved
                    )
                }
                appendDiag(
                    "收到设备信息(0x03): 型号=${info.model}, 硬件=${info.hardwareVersion}, 固件=${info.softwareVersion}, 协议=${_state.value.resolvedProtocol.code}"
                )
            }

            JkBmsProtocolParser.FRAME_TYPE_SETTINGS -> {
                appendDiag("收到保护板参数帧(0x01) [仅只读忽略修改]")
            }

            JkBmsProtocolParser.FRAME_TYPE_CELL_INFO -> {
                val now = System.currentTimeMillis()
                val prevTs = lastFrameTimestampMs
                lastFrameTimestampMs = now
                val instantFps = if (prevTs > 0 && now > prevTs) {
                    1000.0 / (now - prevTs).toDouble()
                } else {
                    _state.value.estimatedFps
                }
                val smoothedFps = if (_state.value.estimatedFps <= 0.0) {
                    instantFps
                } else {
                    _state.value.estimatedFps * 0.7 + instantFps * 0.3
                }

                val protocol = _state.value.resolvedProtocol
                val parsed = JkBmsProtocolParser.decodeCellInfo(frame, protocol, now)

                var nextSessionRows = _state.value.sessionWrittenRows
                var nextTotalRows = _state.value.fileTotalRows
                var nextLastWritten = _state.value.lastWrittenAtMs

                val currentState = _state.value
                if (currentState.isRecording) {
                    val cfg = currentState.samplingConfig
                    val shouldWrite = when (cfg.mode) {
                        SamplingMode.EVERY_FRAME -> true
                        SamplingMode.CUSTOM_INTERVAL ->
                            lastWriteTimestampMs == 0L || (now - lastWriteTimestampMs) >= cfg.intervalMs
                    }
                    if (shouldWrite) {
                        try {
                            val counts = logManager?.appendRow(parsed, cfg)
                            if (counts != null) {
                                lastWriteTimestampMs = now
                                nextSessionRows = counts.first
                                nextTotalRows = counts.second
                                nextLastWritten = now
                            }
                        } catch (e: Exception) {
                            appendDiag("写入 CSV 失败: ${e.message}")
                            stopRecordingManual("写入文件失败，已停止记录: ${e.message}")
                            return
                        }
                    }
                }

                _state.update {
                    it.copy(
                        cellInfo = parsed,
                        receivedFrameCount = it.receivedFrameCount + 1L,
                        estimatedFps = smoothedFps,
                        sessionWrittenRows = nextSessionRows,
                        fileTotalRows = nextTotalRows,
                        lastWrittenAtMs = nextLastWritten
                    )
                }

                if (now - lastNotificationUpdateMs >= 2000L) {
                    lastNotificationUpdateMs = now
                    notificationUpdater?.invoke(_state.value)
                }
            }
        }
    }

    private fun appendDiag(message: String) {
        val prefix = LocalTime.now().format(timeFormatter)
        val line = "[$prefix] $message"
        _state.update { current ->
            val updated = (listOf(line) + current.diagnosticLogs).take(120)
            current.copy(diagnosticLogs = updated)
        }
    }
}

class BmsLoggerService : Service() {

    override fun onCreate() {
        super.onCreate()
        BmsSessionController.ensureInitialized(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val currentState = BmsSessionController.state.value
        val notification = buildNotification(currentState)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            } else {
                0
            }
        )
        if (currentState.connectionState == BleConnectionState.DISCONNECTED) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        BmsSessionController.attachService(
            onUpdateNotification = { uiState ->
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(uiState))
            },
            onStopService = {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        )
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        BmsSessionController.detachService()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "极空 BMS 蓝牙采集服务",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持熄屏时稳定接收极空 BMS 数据与写入本地 CSV 日志"
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(uiState: BmsUiState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cell = uiState.cellInfo
        val title = if (uiState.isRecording) {
            "极空 BMS 记录中 (${uiState.sessionWrittenRows} 条)"
        } else {
            "极空 BMS ${uiState.connectionState.label}"
        }
        val content = if (cell != null) {
            String.format(
                Locale.US,
                "%.2fV | %+.2fA | SOC %d%% | 压差 %.3fV",
                cell.totalVoltage,
                cell.current,
                cell.socPct,
                cell.deltaCellVoltage
            )
        } else {
            uiState.connectedDeviceName?.let { "设备: $it" } ?: "等待保护板数据..."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "jk_bms_logger_channel"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, BmsLoggerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}

package com.jkbms.logger

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jkbms.logger.ble.BleScannerManager
import com.jkbms.logger.service.BmsSessionController
import com.jkbms.logger.ui.components.LogSelectDialog
import com.jkbms.logger.ui.components.ScanDialog
import com.jkbms.logger.ui.screens.DiagnosticsScreen
import com.jkbms.logger.ui.screens.LogsScreen
import com.jkbms.logger.ui.screens.MonitorScreen
import com.jkbms.logger.ui.theme.JkBmsLoggerTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var scannerManager: BleScannerManager
    private var showScanDialogState by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allBleGranted = requiredBlePermissions().all { perm ->
            grants[perm] == true || ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
        if (allBleGranted) {
            showScanDialogState = true
            scannerManager.startScan()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BmsSessionController.ensureInitialized(this)
        scannerManager = BleScannerManager(this)

        setContent {
            JkBmsLoggerTheme {
                MainAppContent()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        scannerManager.stopScan()
    }

    private fun requiredBlePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun requiredAllPermissions(): Array<String> {
        val list = requiredBlePermissions().toMutableList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun hasBlePermissions(): Boolean {
        return requiredBlePermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestPermissionsAndOpenScan() {
        if (hasBlePermissions()) {
            // Optionally request notification permission on Android 13+ without blocking scan
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
            showScanDialogState = true
            scannerManager.startScan()
        } else {
            permissionLauncher.launch(requiredAllPermissions())
        }
    }

    private fun shareLogFile(file: File) {
        val shareIntent = BmsSessionController.buildShareIntent(file) ?: return
        startActivity(Intent.createChooser(shareIntent, "导出 CSV 日志"))
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun MainAppContent() {
        val uiState by BmsSessionController.state.collectAsStateWithLifecycle()
        val isScanning by scannerManager.isScanning.collectAsStateWithLifecycle()
        val scannedDevices by scannerManager.devices.collectAsStateWithLifecycle()
        val scanError by scannerManager.errorMessage.collectAsStateWithLifecycle()

        var selectedTab by remember { mutableIntStateOf(0) }
        var showLogSelectDialog by remember { mutableStateOf(false) }
        val snackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(uiState.statusNotice) {
            val notice = uiState.statusNotice
            if (!notice.isNullOrBlank()) {
                snackbarHostState.showSnackbar(notice)
                BmsSessionController.clearStatusNotice()
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            when (selectedTab) {
                                0 -> "极空 BMS 采集监控"
                                1 -> "本地 CSV 日志"
                                else -> "蓝牙通信诊断"
                            }
                        )
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.BatteryChargingFull, contentDescription = "监控记录") },
                        label = { Text("监控记录") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            BmsSessionController.refreshLogFiles()
                        },
                        icon = { Icon(Icons.Default.Description, contentDescription = "本地日志") },
                        label = { Text("本地日志") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Terminal, contentDescription = "通信诊断") },
                        label = { Text("通信诊断") }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                when (selectedTab) {
                    0 -> MonitorScreen(
                        uiState = uiState,
                        onOpenScanDialog = { requestPermissionsAndOpenScan() },
                        onDisconnect = { BmsSessionController.disconnectManual() },
                        onProtocolSelected = { BmsSessionController.setProtocolSelection(it) },
                        onSamplingChanged = { BmsSessionController.updateSamplingConfig(it) },
                        onOpenLogSelectDialog = {
                            BmsSessionController.refreshLogFiles()
                            showLogSelectDialog = true
                        },
                        onStartRecording = { BmsSessionController.startRecordingManual() },
                        onStopRecording = { BmsSessionController.stopRecordingManual() }
                    )

                    1 -> LogsScreen(
                        uiState = uiState,
                        onRefresh = { BmsSessionController.refreshLogFiles() },
                        onSelectAsTarget = { file ->
                            BmsSessionController.selectTargetLogFile(file)
                            selectedTab = 0
                        },
                        onShareFile = { file -> shareLogFile(file) },
                        onDeleteFile = { file -> BmsSessionController.deleteLogFile(file) },
                        onClearAllLogs = { BmsSessionController.clearAllLogs() }
                    )

                    else -> DiagnosticsScreen(
                        uiState = uiState,
                        logsDirPath = BmsSessionController.getLogsDirectoryPath(),
                        onRefreshHandshake = { BmsSessionController.requestRefreshHandshake() },
                        onClearDiagnostics = { BmsSessionController.clearDiagnostics() }
                    )
                }
            }
        }

        if (showScanDialogState) {
            ScanDialog(
                isScanning = isScanning,
                devices = scannedDevices,
                errorMessage = scanError,
                onRescan = { scannerManager.startScan() },
                onSelectDevice = { device ->
                    scannerManager.stopScan()
                    showScanDialogState = false
                    BmsSessionController.connectManual(this, device.name, device.address)
                },
                onDismiss = {
                    scannerManager.stopScan()
                    showScanDialogState = false
                }
            )
        }

        if (showLogSelectDialog) {
            LogSelectDialog(
                logFiles = uiState.logFiles,
                selectedFile = uiState.selectedLogFile,
                onCreateNew = { prefix -> BmsSessionController.createNewTargetLogFile(prefix) },
                onSelectExisting = { file -> BmsSessionController.selectTargetLogFile(file) },
                onDismiss = { showLogSelectDialog = false }
            )
        }
    }
}

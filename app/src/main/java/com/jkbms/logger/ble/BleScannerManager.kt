package com.jkbms.logger.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.jkbms.logger.protocol.JkBmsProtocolParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScannedBleDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val isLikelyJkBms: Boolean
)

class BleScannerManager(private val context: Context) {

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _devices = MutableStateFlow<List<ScannedBleDevice>>(emptyList())
    val devices: StateFlow<List<ScannedBleDevice>> = _devices.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val deviceMap = LinkedHashMap<String, ScannedBleDevice>()
    private val jkServiceParcelUuid = ParcelUuid(JkBmsProtocolParser.SERVICE_UUID)

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            val rawName = result.scanRecord?.deviceName ?: device.name ?: ""
            val hasJkService = result.scanRecord?.serviceUuids?.contains(jkServiceParcelUuid) == true
            val isLikelyJk = hasJkService ||
                rawName.contains("JK", ignoreCase = true) ||
                rawName.contains("BMS", ignoreCase = true)

            val displayName = rawName.ifBlank { "未命名设备" }
            val item = ScannedBleDevice(
                name = displayName,
                address = address,
                rssi = result.rssi,
                isLikelyJkBms = isLikelyJk
            )
            synchronized(deviceMap) {
                deviceMap[address] = item
                _devices.value = deviceMap.values.sortedWith(
                    compareByDescending<ScannedBleDevice> { it.isLikelyJkBms }
                        .thenByDescending { it.rssi }
                )
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            _errorMessage.value = "蓝牙扫描失败 (错误码: $errorCode)"
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(): Boolean {
        _errorMessage.value = null
        val adapter = bluetoothManager.adapter
        if (adapter == null) {
            _errorMessage.value = "当前设备不支持蓝牙"
            return false
        }
        if (!adapter.isEnabled) {
            _errorMessage.value = "请先在手机设置中开启蓝牙"
            return false
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            _errorMessage.value = "无法获取 BLE 扫描器，请检查蓝牙开关"
            return false
        }

        stopScan()
        synchronized(deviceMap) {
            deviceMap.clear()
            _devices.value = emptyList()
        }

        return try {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            scanner.startScan(null, settings, scanCallback)
            _isScanning.value = true
            true
        } catch (e: SecurityException) {
            _errorMessage.value = "缺少蓝牙扫描权限"
            false
        } catch (e: Exception) {
            _errorMessage.value = "启动扫描失败: ${e.message}"
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!_isScanning.value) return
        try {
            bluetoothManager.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        } finally {
            _isScanning.value = false
        }
    }
}

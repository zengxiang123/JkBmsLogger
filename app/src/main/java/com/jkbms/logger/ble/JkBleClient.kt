package com.jkbms.logger.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.jkbms.logger.protocol.JkBmsProtocolParser
import com.jkbms.logger.protocol.JkFrameAssembler

enum class BleConnectionState(val label: String) {
    DISCONNECTED("未连接"),
    CONNECTING("连接中..."),
    DISCOVERING("发现服务中..."),
    HANDSHAKING("握手中..."),
    CONNECTED("已连接")
}

class JkBleClient(
    private val context: Context,
    private val onStateChanged: (BleConnectionState, String?) -> Unit,
    private val onFrameReceived: (ByteArray) -> Unit,
    private val onChecksumError: (expected: Int, actual: Int) -> Unit,
    private val onLog: (String) -> Unit
) {
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var gatt: BluetoothGatt? = null
    private var ffe1Characteristic: BluetoothGattCharacteristic? = null
    private var isManualDisconnect = false
    private var servicesDiscovered = false

    private val assembler = JkFrameAssembler(
        onValidFrame = { frame -> onFrameReceived(frame) },
        onChecksumError = { expected, actual -> onChecksumError(expected, actual) }
    )

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                onLog("GATT 已连接，准备请求 MTU=512")
                servicesDiscovered = false
                assembler.reset()
                onStateChanged(BleConnectionState.DISCOVERING, null)
                val mtuRequested = gatt.requestMtu(512)
                if (!mtuRequested) {
                    onLog("requestMtu 返回 false，直接开始发现服务")
                    gatt.discoverServices()
                } else {
                    // Fallback in case some Android stacks do not invoke onMtuChanged
                    mainHandler.postDelayed({
                        if (!servicesDiscovered && this@JkBleClient.gatt === gatt) {
                            onLog("MTU 回调超时，回退直接发现服务")
                            gatt.discoverServices()
                        }
                    }, 1500)
                }
            } else {
                val reason = if (isManualDisconnect) {
                    "已手动断开连接"
                } else {
                    "蓝牙连接断开 (status=$status, state=$newState)"
                }
                onLog(reason)
                cleanupGatt()
                onStateChanged(BleConnectionState.DISCONNECTED, if (isManualDisconnect) null else reason)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            onLog("MTU 协商完成: mtu=$mtu (status=$status)")
            if (!servicesDiscovered) {
                servicesDiscovered = true
                gatt.discoverServices()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            servicesDiscovered = true
            if (status != BluetoothGatt.GATT_SUCCESS) {
                val msg = "发现 GATT 服务失败 (status=$status)"
                onLog(msg)
                disconnectInternal(manual = false, errorMsg = msg)
                return
            }

            val service = gatt.getService(JkBmsProtocolParser.SERVICE_UUID)
            if (service == null) {
                val msg = "未找到极空 BMS 服务 UUID (0xFFE0)，请确认选择了正确的保护板"
                onLog(msg)
                disconnectInternal(manual = false, errorMsg = msg)
                return
            }

            val characteristic = service.getCharacteristic(JkBmsProtocolParser.CHARACTERISTIC_UUID)
            if (characteristic == null) {
                val msg = "未找到极空 BMS 通信特征 UUID (0xFFE1)"
                onLog(msg)
                disconnectInternal(manual = false, errorMsg = msg)
                return
            }

            ffe1Characteristic = characteristic
            onStateChanged(BleConnectionState.HANDSHAKING, null)
            onLog("已找到 0xFFE0 / 0xFFE1，开启 Notification")

            val notifyOk = gatt.setCharacteristicNotification(characteristic, true)
            if (!notifyOk) {
                onLog("警告: setCharacteristicNotification 返回 false")
            }

            val cccd = characteristic.getDescriptor(JkBmsProtocolParser.CCCD_UUID)
            if (cccd != null) {
                writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                onLog("未找到 0x2902 CCCD 描述符，尝试直接发送握手指令")
                sendReadOnlyHandshake()
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid == JkBmsProtocolParser.CCCD_UUID) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    onLog("Notification 开启成功，开始只读握手 (0x97 -> 0x96)")
                    sendReadOnlyHandshake()
                } else {
                    val msg = "开启 Notification 失败 (status=$status)"
                    onLog(msg)
                    disconnectInternal(manual = false, errorMsg = msg)
                }
            }
        }

        @Deprecated("Deprecated in API 33, retained for Android 8-12 compatibility")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                val value = characteristic.value ?: return
                assembler.feed(value)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            assembler.feed(value)
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String) {
        val adapter = bluetoothManager.adapter
        if (adapter == null || !adapter.isEnabled) {
            onStateChanged(BleConnectionState.DISCONNECTED, "蓝牙未开启")
            return
        }

        cleanupGatt()
        isManualDisconnect = false
        assembler.reset()

        try {
            val device = adapter.getRemoteDevice(address)
            onStateChanged(BleConnectionState.CONNECTING, null)
            onLog("手动连接设备: $address")
            // Always use TRANSPORT_LE and autoConnect = false (manual control only)
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) {
                onStateChanged(BleConnectionState.DISCONNECTED, "无法创建 GATT 连接")
            }
        } catch (e: SecurityException) {
            onStateChanged(BleConnectionState.DISCONNECTED, "缺少蓝牙连接权限")
        } catch (e: Exception) {
            onStateChanged(BleConnectionState.DISCONNECTED, "连接异常: ${e.message}")
        }
    }

    fun disconnect() {
        disconnectInternal(manual = true, errorMsg = null)
    }

    /**
     * Manually re-sends 0x97 + 0x96 read-only commands if user wants to refresh device info.
     */
    fun sendReadOnlyHandshake() {
        val cmdDeviceInfo = JkBmsProtocolParser.buildReadCommand(JkBmsProtocolParser.CMD_DEVICE_INFO)
        val cmdCellInfo = JkBmsProtocolParser.buildReadCommand(JkBmsProtocolParser.CMD_CELL_INFO)

        writeCommand(cmdDeviceInfo, "0x97 (设备信息)")
        mainHandler.postDelayed({
            if (gatt != null) {
                writeCommand(cmdCellInfo, "0x96 (电芯实时数据流)")
                onStateChanged(BleConnectionState.CONNECTED, null)
            }
        }, 350)
    }

    @SuppressLint("MissingPermission")
    private fun writeCommand(payload: ByteArray, label: String) {
        val currentGatt = gatt ?: return
        val ch = ffe1Characteristic ?: return
        val writeType = if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        val ok = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                currentGatt.writeCharacteristic(ch, payload, writeType) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                ch.writeType = writeType
                @Suppress("DEPRECATION")
                ch.value = payload
                @Suppress("DEPRECATION")
                currentGatt.writeCharacteristic(ch)
            }
        } catch (e: Exception) {
            onLog("发送指令 $label 异常: ${e.message}")
            false
        }
        onLog("发送只读指令 $label -> ${if (ok) "成功" else "失败"}")
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, value)
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
        } catch (e: Exception) {
            onLog("写入 CCCD 异常: ${e.message}")
        }
    }

    private fun disconnectInternal(manual: Boolean, errorMsg: String?) {
        isManualDisconnect = manual
        mainHandler.removeCallbacksAndMessages(null)
        cleanupGatt()
        onStateChanged(BleConnectionState.DISCONNECTED, errorMsg)
    }

    @SuppressLint("MissingPermission")
    private fun cleanupGatt() {
        mainHandler.removeCallbacksAndMessages(null)
        ffe1Characteristic = null
        servicesDiscovered = false
        assembler.reset()
        val oldGatt = gatt
        gatt = null
        if (oldGatt != null) {
            try {
                oldGatt.disconnect()
            } catch (_: Exception) {
            }
            try {
                oldGatt.close()
            } catch (_: Exception) {
            }
        }
    }
}

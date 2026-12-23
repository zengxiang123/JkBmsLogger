package com.jkbms.logger.protocol

import java.nio.charset.StandardCharsets
import java.util.UUID

object JkBmsProtocolParser {

    val SERVICE_UUID: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
    val CHARACTERISTIC_UUID: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val CMD_CELL_INFO: Byte = 0x96.toByte()
    const val CMD_DEVICE_INFO: Byte = 0x97.toByte()

    const val FRAME_TYPE_SETTINGS: Int = 0x01
    const val FRAME_TYPE_CELL_INFO: Int = 0x02
    const val FRAME_TYPE_DEVICE_INFO: Int = 0x03

    const val FRAME_SIZE: Int = 300
    private const val TEMP_NOT_CONNECTED: Int = -2000

    private val RESPONSE_PREAMBLE = byteArrayOf(
        0x55.toByte(),
        0xAA.toByte(),
        0xEB.toByte(),
        0x90.toByte()
    )

    private val COMMAND_PREAMBLE = byteArrayOf(
        0xAA.toByte(),
        0x55.toByte(),
        0x90.toByte(),
        0xEB.toByte()
    )

    /**
     * Builds a read-only 20-byte JK BMS BLE command frame (e.g. 0x96 or 0x97).
     */
    fun buildReadCommand(command: Byte): ByteArray {
        val frame = ByteArray(20)
        System.arraycopy(COMMAND_PREAMBLE, 0, frame, 0, 4)
        frame[4] = command
        frame[5] = 0x00
        frame[19] = computeChecksum(frame, 19)
        return frame
    }

    fun computeChecksum(data: ByteArray, length: Int): Byte {
        var sum = 0
        for (i in 0 until length) {
            sum += data[i].toInt() and 0xFF
        }
        return (sum and 0xFF).toByte()
    }

    fun hasValidChecksum(frame: ByteArray): Boolean {
        if (frame.size < FRAME_SIZE) return false
        val expected = computeChecksum(frame, FRAME_SIZE - 1)
        return expected == frame[FRAME_SIZE - 1]
    }

    fun detectProtocolFromSoftware(softwareVersion: String): ResolvedProtocol? {
        val majorText = softwareVersion.trim().takeWhile { it.isDigit() }
        val major = majorText.toIntOrNull() ?: return null
        if (major <= 0) return null
        return if (major >= 11) ResolvedProtocol.JK02_32S else ResolvedProtocol.JK02_24S
    }

    fun decodeDeviceInfo(data: ByteArray): JkDeviceInfo {
        return JkDeviceInfo(
            model = readAsciiString(data, 6, 16),
            hardwareVersion = readAsciiString(data, 22, 8),
            softwareVersion = readAsciiString(data, 30, 8),
            deviceName = readAsciiString(data, 46, 16)
        )
    }

    fun decodeCellInfo(
        data: ByteArray,
        protocol: ResolvedProtocol,
        timestampMs: Long = System.currentTimeMillis()
    ): JkCellInfo {
        val is32S = protocol == ResolvedProtocol.JK02_32S
        val baseOffset = if (is32S) 16 else 0
        val totalCellSlots = 24 + (baseOffset / 2) // 24 for JK02_24S, 32 for JK02_32S

        val allActiveCells = mutableListOf<Double>()
        val fixed20Cells = MutableList<Double?>(20) { null }

        var sumVoltage = 0.0
        var activeCount = 0
        var minVoltage = Double.MAX_VALUE
        var minIdx = 0
        var maxVoltage = -Double.MAX_VALUE
        var maxIdx = 0

        for (i in 0 until totalCellSlots) {
            val rawMv = getUInt16LE(data, i * 2 + 6)
            val v = rawMv * 0.001
            if (rawMv > 0) {
                activeCount++
                sumVoltage += v
                allActiveCells.add(v)
                if (i < 20) {
                    fixed20Cells[i] = v
                }
                if (v < minVoltage) {
                    minVoltage = v
                    minIdx = i + 1
                }
                if (v > maxVoltage) {
                    maxVoltage = v
                    maxIdx = i + 1
                }
            }
        }

        val avgVoltage = if (activeCount > 0) sumVoltage / activeCount else 0.0
        val safeMin = if (activeCount > 0) minVoltage else 0.0
        val safeMax = if (activeCount > 0) maxVoltage else 0.0
        val delta = if (activeCount > 0) (safeMax - safeMin).coerceAtLeast(0.0) else 0.0

        // After the cell resistance section, JK02_32S shifts by +32 bytes relative to JK02_24S
        val offset = baseOffset * 2

        val totalVoltage = getUInt32LE(data, 118 + offset) * 0.001
        val current = getInt32LE(data, 126 + offset) * 0.001
        val power = totalVoltage * current

        val tempBat1C = decodeTemperature(getInt16LE(data, 130 + offset))
        val tempBat2C = decodeTemperature(getInt16LE(data, 132 + offset))
        val tempMosC = if (is32S) {
            decodeTemperature(getInt16LE(data, 112 + offset))
        } else {
            decodeTemperature(getInt16LE(data, 134 + offset))
        }

        val errorsBitmask: Long
        val errorsBitCount: Int
        if (is32S) {
            errorsBitmask = getUInt32LE(data, 134 + offset)
            errorsBitCount = 32
        } else {
            errorsBitmask = getUInt16LE(data, 136 + offset).toLong()
            errorsBitCount = 16
        }

        val balanceCurrentA = getInt16LE(data, 138 + offset) * 0.001
        val balanceAction = getUInt8(data, 140 + offset)
        val socPct = getUInt8(data, 141 + offset)
        val remainCapacityAh = getUInt32LE(data, 142 + offset) * 0.001
        val nominalCapacityAh = getUInt32LE(data, 146 + offset) * 0.001
        val cycleCount = getUInt32LE(data, 150 + offset)
        val cycleCapacityAh = getUInt32LE(data, 154 + offset) * 0.001

        val chargeMosOn = getUInt8(data, 166 + offset) != 0
        val dischargeMosOn = getUInt8(data, 167 + offset) != 0

        return JkCellInfo(
            timestampMs = timestampMs,
            frameCounter = getUInt8(data, 5),
            protocol = protocol,
            cellCount = activeCount,
            cellVoltages = fixed20Cells,
            allCellVoltages = allActiveCells,
            avgCellVoltage = avgVoltage,
            minCellVoltage = safeMin,
            minCellIndex = minIdx,
            maxCellVoltage = safeMax,
            maxCellIndex = maxIdx,
            deltaCellVoltage = delta,
            totalVoltage = totalVoltage,
            current = current,
            power = power,
            socPct = socPct,
            remainCapacityAh = remainCapacityAh,
            nominalCapacityAh = nominalCapacityAh,
            cycleCount = cycleCount,
            cycleCapacityAh = cycleCapacityAh,
            tempMosC = tempMosC,
            tempBat1C = tempBat1C,
            tempBat2C = tempBat2C,
            chargeMosOn = chargeMosOn,
            dischargeMosOn = dischargeMosOn,
            balanceAction = balanceAction,
            balanceCurrentA = balanceCurrentA,
            errorsBitmask = errorsBitmask,
            errorsHex = JkCellInfo.formatBitmaskHex(errorsBitmask, is32S),
            errorsText = JkCellInfo.decodeErrors(errorsBitmask, errorsBitCount)
        )
    }

    private fun decodeTemperature(raw: Int): Double? {
        return if (raw == TEMP_NOT_CONNECTED) null else raw * 0.1
    }

    private fun readAsciiString(data: ByteArray, start: Int, maxLen: Int): String {
        if (start >= data.size) return ""
        val endLimit = minOf(start + maxLen, data.size)
        var end = start
        while (end < endLimit && data[end] != 0.toByte()) {
            end++
        }
        return String(data, start, end - start, StandardCharsets.UTF_8).trim()
    }

    private fun getUInt8(data: ByteArray, index: Int): Int {
        return data[index].toInt() and 0xFF
    }

    private fun getUInt16LE(data: ByteArray, index: Int): Int {
        return (data[index].toInt() and 0xFF) or
            ((data[index + 1].toInt() and 0xFF) shl 8)
    }

    private fun getInt16LE(data: ByteArray, index: Int): Int {
        val raw = getUInt16LE(data, index)
        return if (raw >= 0x8000) raw - 0x10000 else raw
    }

    private fun getUInt32LE(data: ByteArray, index: Int): Long {
        return (data[index].toLong() and 0xFFL) or
            ((data[index + 1].toLong() and 0xFFL) shl 8) or
            ((data[index + 2].toLong() and 0xFFL) shl 16) or
            ((data[index + 3].toLong() and 0xFFL) shl 24)
    }

    private fun getInt32LE(data: ByteArray, index: Int): Int {
        return (data[index].toInt() and 0xFF) or
            ((data[index + 1].toInt() and 0xFF) shl 8) or
            ((data[index + 2].toInt() and 0xFF) shl 16) or
            ((data[index + 3].toInt() and 0xFF) shl 24)
    }

    internal fun findPreambleIndex(chunk: ByteArray, startOffset: Int = 0): Int {
        val limit = chunk.size - RESPONSE_PREAMBLE.size
        for (i in startOffset..limit) {
            if (chunk[i] == RESPONSE_PREAMBLE[0] &&
                chunk[i + 1] == RESPONSE_PREAMBLE[1] &&
                chunk[i + 2] == RESPONSE_PREAMBLE[2] &&
                chunk[i + 3] == RESPONSE_PREAMBLE[3]
            ) {
                return i
            }
        }
        return -1
    }
}

/**
 * Reassembles fragmented BLE notifications into complete 300-byte JK BMS response frames.
 * Mirrors the framing logic in syssi/esphome-jk-bms so trailing ACKs or AT\r\n noise are safely ignored.
 */
class JkFrameAssembler(
    private val onValidFrame: (ByteArray) -> Unit,
    private val onChecksumError: (expected: Int, actual: Int) -> Unit = { _, _ -> }
) {
    private val buffer = ByteArray(512)
    private var size = 0

    @Synchronized
    fun reset() {
        size = 0
    }

    @Synchronized
    fun feed(chunk: ByteArray) {
        if (chunk.isEmpty()) return

        val preambleIdx = JkBmsProtocolParser.findPreambleIndex(chunk)
        if (preambleIdx < 0) {
            // Entire chunk belongs to the frame currently being assembled
            if (size > 0) {
                appendAndTryFlush(chunk, 0, chunk.size)
            }
            return
        }

        // Bytes before preamble belong to the frame in progress
        if (preambleIdx > 0 && size > 0) {
            appendAndTryFlush(chunk, 0, preambleIdx)
        }

        // Start a fresh frame from preamble onwards
        size = 0
        appendAndTryFlush(chunk, preambleIdx, chunk.size - preambleIdx)
    }

    private fun appendAndTryFlush(src: ByteArray, offset: Int, length: Int) {
        val copyLen = minOf(length, buffer.size - size)
        if (copyLen > 0) {
            System.arraycopy(src, offset, buffer, size, copyLen)
            size += copyLen
        }

        if (size >= JkBmsProtocolParser.FRAME_SIZE) {
            val frame = buffer.copyOf(JkBmsProtocolParser.FRAME_SIZE)
            size = 0
            if (JkBmsProtocolParser.hasValidChecksum(frame)) {
                onValidFrame(frame)
            } else {
                val expected = JkBmsProtocolParser.computeChecksum(frame, JkBmsProtocolParser.FRAME_SIZE - 1).toInt() and 0xFF
                val actual = frame[JkBmsProtocolParser.FRAME_SIZE - 1].toInt() and 0xFF
                onChecksumError(expected, actual)
            }
        }
    }
}

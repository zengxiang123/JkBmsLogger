package com.jkbms.logger.protocol

import java.util.Locale

enum class ProtocolSelection(val label: String) {
    AUTO("自动识别"),
    JK02_32S("JK02_32S (v11+)"),
    JK02_24S("JK02_24S (v10及以下)")
}

enum class ResolvedProtocol(val code: String) {
    JK02_32S("JK02_32S"),
    JK02_24S("JK02_24S")
}

data class JkDeviceInfo(
    val model: String = "",
    val hardwareVersion: String = "",
    val softwareVersion: String = "",
    val deviceName: String = ""
)

data class JkCellInfo(
    val timestampMs: Long,
    val frameCounter: Int,
    val protocol: ResolvedProtocol,
    val cellCount: Int,
    val cellVoltages: List<Double?>, // Fixed 20 slots for JK-BD6A20S4PD CSV output
    val allCellVoltages: List<Double>, // All detected active cells in frame
    val avgCellVoltage: Double,
    val minCellVoltage: Double,
    val minCellIndex: Int,
    val maxCellVoltage: Double,
    val maxCellIndex: Int,
    val deltaCellVoltage: Double,
    val totalVoltage: Double,
    val current: Double, // Positive = charging, Negative = discharging
    val power: Double, // Signed power = totalVoltage * current
    val socPct: Int,
    val remainCapacityAh: Double,
    val nominalCapacityAh: Double,
    val cycleCount: Long,
    val cycleCapacityAh: Double,
    val tempMosC: Double?,
    val tempBat1C: Double?,
    val tempBat2C: Double?,
    val chargeMosOn: Boolean,
    val dischargeMosOn: Boolean,
    val balanceAction: Int, // 0 = off, 1 = charging balancer, 2 = discharging balancer
    val balanceCurrentA: Double,
    val errorsBitmask: Long,
    val errorsHex: String,
    val errorsText: String
) {
    fun balanceActionLabel(): String = when (balanceAction) {
        0 -> "关闭"
        1 -> "充电均衡"
        2 -> "放电均衡"
        else -> "未知($balanceAction)"
    }

    fun workStateLabel(): String = when {
        current > 0.05 -> "充电中"
        current < -0.05 -> "放电中"
        else -> "静置"
    }

    companion object {
        // Error labels aligned with syssi/esphome-jk-bms DEFAULT_ERRORS_JK02
        val JK02_ERROR_LABELS: Array<String> = arrayOf(
            "Wire resistance",                     // bit 0
            "MOSFET overtemperature",              // bit 1
            "Cell count mismatch",                 // bit 2
            "",                                    // bit 3 (ignored per esphome-jk-bms)
            "Battery fully charged",               // bit 4
            "Pack overvoltage",                    // bit 5
            "Charge overcurrent",                  // bit 6
            "Charge short circuit",                // bit 7
            "Charge overtemperature",              // bit 8
            "Charge undertemperature",             // bit 9
            "Coprocessor comm error",              // bit 10
            "Cell undervoltage",                   // bit 11
            "Pack undervoltage",                   // bit 12
            "Discharge overcurrent",               // bit 13
            "Discharge short circuit",             // bit 14
            "Discharge overtemperature",           // bit 15
            "Charge MOS abnormal",                 // bit 16
            "Discharge MOS abnormal",              // bit 17
            "GPS disconnected",                    // bit 18
            "Modify password in time",             // bit 19
            "Discharge on failed",                 // bit 20
            "Battery overtemperature",             // bit 21
            "Temp sensor anomaly",                 // bit 22
            "PL module anomaly",                   // bit 23
            "SCP release failed",                  // bit 24
            "Discharge OCP II",                    // bit 25
            "Discharge OCP III",                   // bit 26
            "Discharge undertemperature",          // bit 27
            "GPS remote lock",                     // bit 28
            "",                                    // bit 29
            "",                                    // bit 30
            ""                                     // bit 31
        )

        fun decodeErrors(bitmask: Long, bitCount: Int): String {
            val active = mutableListOf<String>()
            val limit = minOf(bitCount, JK02_ERROR_LABELS.size)
            for (bit in 0 until limit) {
                if ((bitmask and (1L shl bit)) != 0L) {
                    val label = JK02_ERROR_LABELS[bit]
                    if (label.isNotEmpty()) {
                        active.add(label)
                    }
                }
            }
            return if (active.isEmpty()) "NONE" else active.joinToString("; ")
        }

        fun formatBitmaskHex(bitmask: Long, is32Bit: Boolean): String {
            return if (is32Bit) {
                String.format(Locale.US, "0x%08X", bitmask and 0xFFFFFFFFL)
            } else {
                String.format(Locale.US, "0x%04X", bitmask and 0xFFFFL)
            }
        }
    }
}

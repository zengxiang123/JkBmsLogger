package com.jkbms.logger.logging

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.jkbms.logger.protocol.JkCellInfo
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class LogFileInfo(
    val name: String,
    val file: File,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val dataRowCount: Long
)

class CsvLogManager(private val context: Context) {

    private val logsDir: File = File(context.filesDir, "logs").apply { mkdirs() }

    private var activeFile: File? = null
    private var writer: BufferedWriter? = null
    private var sessionWrittenRows: Long = 0L
    private var totalFileRows: Long = 0L
    private var rowsSinceFlush: Int = 0
    private var lastFlushMs: Long = 0L

    private val fileNameFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
    private val rowTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val zoneId = ZoneId.systemDefault()

    companion object {
        private val CELL_COLUMNS = (1..20).joinToString(",") {
            String.format(Locale.US, "cell_%02d_v", it)
        }

        val CSV_HEADER: String = listOf(
            "timestamp",
            "epoch_ms",
            "sample_mode",
            "total_voltage_v",
            "current_a",
            "power_w",
            "soc_pct",
            "remain_capacity_ah",
            "nominal_capacity_ah",
            "cycle_count",
            "cycle_capacity_ah",
            "cell_count",
            "avg_cell_v",
            "min_cell_v",
            "min_cell_idx",
            "max_cell_v",
            "max_cell_idx",
            "delta_cell_v",
            CELL_COLUMNS,
            "temp_mos_c",
            "temp_bat1_c",
            "temp_bat2_c",
            "charge_mos_on",
            "discharge_mos_on",
            "balance_action",
            "balance_current_a",
            "errors_bitmask",
            "errors_text"
        ).joinToString(",")
    }

    @Synchronized
    fun createNewLogFile(prefix: String = "JK_Cycle"): File {
        logsDir.mkdirs()
        val safePrefix = prefix.trim()
            .replace(Regex("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5]"), "_")
            .ifBlank { "JK_Cycle" }
        val stamp = LocalDateTime.now().format(fileNameFormatter)
        var candidate = File(logsDir, "${safePrefix}_${stamp}.csv")
        var idx = 1
        while (candidate.exists()) {
            candidate = File(logsDir, "${safePrefix}_${stamp}_${idx}.csv")
            idx++
        }
        FileOutputStream(candidate, false).use { fos ->
            OutputStreamWriter(fos, StandardCharsets.UTF_8).use { osw ->
                osw.write(CSV_HEADER)
                osw.write("\n")
            }
        }
        return candidate
    }

    @Synchronized
    fun openForRecording(targetFile: File?): File {
        closeRecording()
        logsDir.mkdirs()
        val file = if (targetFile != null && targetFile.exists()) {
            targetFile
        } else {
            createNewLogFile()
        }

        val needsHeader = !file.exists() || file.length() == 0L
        val existingRows = if (needsHeader) 0L else countDataRows(file)

        val fos = FileOutputStream(file, true)
        val bw = BufferedWriter(OutputStreamWriter(fos, StandardCharsets.UTF_8), 8192)
        if (needsHeader) {
            bw.write(CSV_HEADER)
            bw.newLine()
            bw.flush()
        }

        activeFile = file
        writer = bw
        sessionWrittenRows = 0L
        totalFileRows = existingRows
        rowsSinceFlush = 0
        lastFlushMs = System.currentTimeMillis()
        return file
    }

    @Synchronized
    fun appendRow(info: JkCellInfo, samplingConfig: SamplingConfig): Pair<Long, Long>? {
        val bw = writer ?: return null
        val timestampText = Instant.ofEpochMilli(info.timestampMs)
            .atZone(zoneId)
            .format(rowTimeFormatter)

        val sb = StringBuilder(280)
        sb.append(timestampText).append(',')
        sb.append(info.timestampMs).append(',')
        sb.append(samplingConfig.csvLabel()).append(',')
        sb.append(fmt3(info.totalVoltage)).append(',')
        sb.append(fmt3(info.current)).append(',')
        sb.append(fmt2(info.power)).append(',')
        sb.append(info.socPct).append(',')
        sb.append(fmt3(info.remainCapacityAh)).append(',')
        sb.append(fmt3(info.nominalCapacityAh)).append(',')
        sb.append(info.cycleCount).append(',')
        sb.append(fmt3(info.cycleCapacityAh)).append(',')
        sb.append(info.cellCount).append(',')
        sb.append(fmt3(info.avgCellVoltage)).append(',')
        sb.append(fmt3(info.minCellVoltage)).append(',')
        sb.append(info.minCellIndex).append(',')
        sb.append(fmt3(info.maxCellVoltage)).append(',')
        sb.append(info.maxCellIndex).append(',')
        sb.append(fmt3(info.deltaCellVoltage)).append(',')

        for (i in 0 until 20) {
            val v = info.cellVoltages.getOrNull(i)
            if (v != null) {
                sb.append(fmt3(v))
            }
            sb.append(',')
        }

        sb.append(fmt1OrEmpty(info.tempMosC)).append(',')
        sb.append(fmt1OrEmpty(info.tempBat1C)).append(',')
        sb.append(fmt1OrEmpty(info.tempBat2C)).append(',')
        sb.append(if (info.chargeMosOn) "1" else "0").append(',')
        sb.append(if (info.dischargeMosOn) "1" else "0").append(',')
        sb.append(info.balanceAction).append(',')
        sb.append(fmt3(info.balanceCurrentA)).append(',')
        sb.append(info.errorsHex).append(',')
        sb.append(escapeCsv(info.errorsText))

        bw.write(sb.toString())
        bw.newLine()

        sessionWrittenRows++
        totalFileRows++
        rowsSinceFlush++

        val now = System.currentTimeMillis()
        if (rowsSinceFlush >= 5 || now - lastFlushMs >= 3000L) {
            bw.flush()
            rowsSinceFlush = 0
            lastFlushMs = now
        }

        return sessionWrittenRows to totalFileRows
    }

    @Synchronized
    fun closeRecording() {
        try {
            writer?.flush()
        } catch (_: Exception) {
        }
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        writer = null
        activeFile = null
        rowsSinceFlush = 0
    }

    @Synchronized
    fun getActiveRecordingFileName(): String? = activeFile?.name

    fun listLogFiles(): List<LogFileInfo> {
        logsDir.mkdirs()
        val files = logsDir.listFiles { file ->
            file.isFile && file.name.endsWith(".csv", ignoreCase = true)
        } ?: return emptyList()

        return files
            .sortedByDescending { it.lastModified() }
            .map { file ->
                LogFileInfo(
                    name = file.name,
                    file = file,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    dataRowCount = countDataRows(file)
                )
            }
    }

    @Synchronized
    fun deleteLogFile(file: File): Boolean {
        if (activeFile?.absolutePath == file.absolutePath) {
            return false
        }
        return file.delete()
    }

    @Synchronized
    fun clearAllLogs(): Int {
        val files = logsDir.listFiles { file ->
            file.isFile && file.name.endsWith(".csv", ignoreCase = true)
        } ?: return 0

        var deleted = 0
        for (file in files) {
            if (activeFile?.absolutePath == file.absolutePath) continue
            if (file.delete()) {
                deleted++
            }
        }
        return deleted
    }

    fun buildShareIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun getLogsDirectoryPath(): String = logsDir.absolutePath

    private fun countDataRows(file: File): Long {
        if (!file.exists() || file.length() == 0L) return 0L
        var lines = 0L
        try {
            file.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                while (reader.readLine() != null) {
                    lines++
                }
            }
        } catch (_: Exception) {
            return 0L
        }
        return (lines - 1L).coerceAtLeast(0L)
    }

    private fun fmt3(value: Double): String = String.format(Locale.US, "%.3f", value)
    private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)
    private fun fmt1OrEmpty(value: Double?): String =
        if (value == null) "" else String.format(Locale.US, "%.1f", value)

    private fun escapeCsv(text: String): String {
        return if (text.contains(',') || text.contains('"') || text.contains('\n')) {
            "\"${text.replace("\"", "\"\"")}\""
        } else {
            text
        }
    }
}

package com.jkbms.logger.logging

enum class SamplingMode {
    EVERY_FRAME,
    CUSTOM_INTERVAL
}

data class SamplingConfig(
    val mode: SamplingMode = SamplingMode.EVERY_FRAME,
    val intervalMs: Long = 1000L
) {
    fun csvLabel(): String = when (mode) {
        SamplingMode.EVERY_FRAME -> "RAW"
        SamplingMode.CUSTOM_INTERVAL -> "${intervalMs}ms"
    }

    fun displayLabel(): String = when (mode) {
        SamplingMode.EVERY_FRAME -> "来一帧写一帧 (全量)"
        SamplingMode.CUSTOM_INTERVAL -> {
            if (intervalMs % 1000L == 0L) {
                "每 ${intervalMs / 1000L} 秒"
            } else {
                "每 ${intervalMs / 1000.0} 秒"
            }
        }
    }
}

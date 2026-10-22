package io.github.matchaparfait.classcue.android

import kotlin.math.abs

object DurationMatch {
    const val TOLERANCE_MS = 100L
    fun difference(measuredMs: Long, expectedMs: Long): Long {
        require(measuredMs in 1..3600000 && expectedMs in 1..3600000) { "视频时长无效" }
        val difference = measuredMs - expectedMs
        require(abs(difference) <= TOLERANCE_MS) {
            "视频时长不匹配：探测 $measuredMs ms，学习包 $expectedMs ms，差值 $difference ms；允许最多 $TOLERANCE_MS ms"
        }
        return difference
    }
    fun warning(difference: Long): String? =
        if (abs(difference) > 1) "总时长探测相差 ${abs(difference)} 毫秒；视频哈希和大小一致，按探测误差处理，字幕和考点时间不变。" else null
}

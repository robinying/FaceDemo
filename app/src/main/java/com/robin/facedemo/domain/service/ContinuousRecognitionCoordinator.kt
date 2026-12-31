package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.Conclusion

data class LiveFaceMatchInfo(
    val personId: Long?,
    val personName: String?,
    val similarity: Float,
    val distance: Float,
    val conclusion: Conclusion,
    val isCheckedInCooldown: Boolean = false
)

/**
 * 纯 Kotlin 连续自动识别与签到打卡防重协调器：
 * 1. 按 ML Kit trackingId 缓存识别结果（1.5 秒内免重复跑 ONNX），单帧最多 4 张人脸；
 * 2. 签到打卡模式下执行 5 分钟同人防重复打卡冷却，避免重复写入历史表。
 */
class ContinuousRecognitionCoordinator(
    private val cacheTtlMs: Long = CACHE_TTL_MS,
    private val evictAfterMs: Long = EVICT_AFTER_MS,
    private val checkInCooldownMs: Long = CHECK_IN_COOLDOWN_MS,
    private val maxFacesPerFrame: Int = MAX_FACES_PER_FRAME
) {

    companion object {
        const val CACHE_TTL_MS = 1_500L
        const val EVICT_AFTER_MS = 3_500L
        const val CHECK_IN_COOLDOWN_MS = 5 * 60_000L
        const val MAX_FACES_PER_FRAME = 4
    }

    private data class CachedEntry(
        val match: LiveFaceMatchInfo,
        val inferredAtMs: Long,
        var lastSeenAtMs: Long
    )

    private val trackCache = HashMap<Int, CachedEntry>()
    private val checkInLastAt = HashMap<Long, Long>()

    fun selectTrackingIdsNeedingInference(
        activeIds: List<Int>,
        nowMs: Long
    ): List<Int> {
        val limited = activeIds.take(maxFacesPerFrame)
        val activeSet = limited.toHashSet()

        // Update last-seen timestamp for active tracks & evict stale vanished tracks
        val iterator = trackCache.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entry) = iterator.next()
            if (id in activeSet) {
                entry.lastSeenAtMs = nowMs
            } else if (nowMs - entry.lastSeenAtMs >= evictAfterMs) {
                iterator.remove()
            }
        }

        val needInference = mutableListOf<Int>()
        for (id in limited) {
            val entry = trackCache[id]
            if (entry == null || (nowMs - entry.inferredAtMs) >= cacheTtlMs) {
                needInference.add(id)
            }
        }
        return needInference
    }

    fun putRecognitionResult(
        trackingId: Int,
        match: LiveFaceMatchInfo,
        nowMs: Long
    ) {
        trackCache[trackingId] = CachedEntry(
            match = match,
            inferredAtMs = nowMs,
            lastSeenAtMs = nowMs
        )
    }

    fun getCachedResult(trackingId: Int, nowMs: Long): LiveFaceMatchInfo? {
        val entry = trackCache[trackingId] ?: return null
        val pid = entry.match.personId
        val inCooldown = pid != null && isInCheckInCooldown(pid, nowMs)
        return entry.match.copy(isCheckedInCooldown = inCooldown)
    }

    fun tryAcquireCheckIn(personId: Long, nowMs: Long): Boolean {
        val last = checkInLastAt[personId]
        if (last != null && (nowMs - last) < checkInCooldownMs) {
            return false
        }
        checkInLastAt[personId] = nowMs
        return true
    }

    fun isInCheckInCooldown(personId: Long, nowMs: Long): Boolean {
        val last = checkInLastAt[personId] ?: return false
        return (nowMs - last) < checkInCooldownMs
    }

    fun clearTracks() {
        trackCache.clear()
    }

    fun clearAll() {
        trackCache.clear()
        checkInLastAt.clear()
    }
}

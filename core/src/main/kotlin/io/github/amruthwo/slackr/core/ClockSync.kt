// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

/**
 * Estimates the offset between this device's monotonic clock and the timekeeper's (SPEC §5.2), NTP style.
 *
 * Wi-Fi latency is noisy (power-save on cheap tablets can add 100+ ms), but the delay is
 * mostly one-sided noise added to a stable floor. So we keep a window of samples and trust
 * only those with the smallest round-trip time, which are the least delayed.
 */
class ClockSync(private val windowSize: Int = 40) {
    private data class Sample(val offsetNs: Long, val rttNs: Long)

    private val samples = ArrayDeque<Sample>()

    /** Mesh clock minus local clock, in ns. */
    @Volatile var offsetNs: Long = 0; private set
    @Volatile var bestRttNs: Long = Long.MAX_VALUE; private set
    @Volatile var sampleCount: Int = 0; private set

    val isReady: Boolean get() = sampleCount >= 5

    /**
     * @param t0 local send time, @param t1 upstream receive time, @param t2 upstream send time, @param t3 local receive time.
     */
    @Synchronized
    fun addSample(t0: Long, t1: Long, t2: Long, t3: Long) {
        val rtt = (t3 - t0) - (t2 - t1)
        if (rtt < 0) return
        val offset = ((t1 - t0) + (t2 - t3)) / 2
        samples.addLast(Sample(offset, rtt))
        while (samples.size > windowSize) samples.removeFirst()
        sampleCount++
        recompute()
    }

    private fun recompute() {
        val sorted = samples.sortedBy { it.rttNs }
        val keep = sorted.take(maxOf(1, sorted.size / 4))
        val offsets = keep.map { it.offsetNs }.sorted()
        offsetNs = offsets[offsets.size / 2]
        bestRttNs = sorted.first().rttNs
    }

    fun toServer(localNs: Long): Long = localNs + offsetNs
    fun toLocal(serverNs: Long): Long = serverNs - offsetNs

    @Synchronized
    fun reset() {
        samples.clear()
        sampleCount = 0
        offsetNs = 0
        bestRttNs = Long.MAX_VALUE
    }
}

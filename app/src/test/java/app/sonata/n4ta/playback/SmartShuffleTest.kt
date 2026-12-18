package app.sonata.n4ta.playback

import app.sonata.n4ta.data.SongStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartShuffleTest {
    private val keys = (0 until 20).map { "s$it" }

    /** Song sN has been played N*5 times, never recently. */
    private val stats = keys.associateWith { k -> SongStat(plays = k.drop(1).toInt() * 5) }

    private fun avgPosition(bias: Float, key: String, runs: Int = 3000): Double {
        var sum = 0.0
        repeat(runs) { sum += SmartShuffle.order(keys, { stats.getValue(it) }, bias).indexOf(key) }
        return sum / runs
    }

    @Test
    fun keepsEverySongExactlyOnce() {
        val order = SmartShuffle.order(keys, { stats.getValue(it) }, 1.4f)
        assertEquals(keys.toSet(), order.toSet())
        assertEquals(keys.size, order.size)
    }

    @Test
    fun leastPlayedComesEarlier() {
        val neverPlayed = avgPosition(1.4f, "s0")
        val mostPlayed = avgPosition(1.4f, "s19")
        assertTrue("never-played avg pos $neverPlayed vs most-played $mostPlayed", neverPlayed < 3.0 && mostPlayed > 12.0)
    }

    @Test
    fun zeroBiasIsFair() {
        val a = avgPosition(0f, "s0")
        val b = avgPosition(0f, "s19")
        assertTrue("bias 0 should be uniform: $a vs $b", kotlin.math.abs(a - b) < 1.0)
    }

    @Test
    fun recentlyPlayedIsPushedBack() {
        val now = System.currentTimeMillis()
        val two = listOf("fresh", "old")
        val st = mapOf(
            "fresh" to SongStat(plays = 0, lastPlayed = now - 60_000),
            "old" to SongStat(plays = 0, lastPlayed = 0),
        )
        var freshFirst = 0
        repeat(4000) { if (SmartShuffle.order(two, { st.getValue(it) }, 1.4f, now).first() == "fresh") freshFirst++ }
        assertTrue("song played a minute ago came first $freshFirst/4000 times", freshFirst < 1400)
    }
}

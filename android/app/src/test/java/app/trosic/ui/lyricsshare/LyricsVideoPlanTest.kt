package app.trosic.ui.lyricsshare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The clip arithmetic the video export spends: tiers by device, spans by sing
 * window, audio by continuity, and a byte budget that lands where it says.
 * Pinned here so the renderer's numbers are never rediscovered on a phone.
 */
class LyricsVideoPlanTest {

    @Test fun aCapableDeviceGetsTheHighTier() {
        assertEquals(VIDEO_TIER_HIGH, videoTierFor(totalRamMb = 8_192, isLowRam = false))
    }

    @Test fun aLowRamDeviceDropsATier() {
        assertEquals(VIDEO_TIER_LOW, videoTierFor(totalRamMb = 8_192, isLowRam = true))
    }

    @Test fun aSmallHeapDropsATierEvenWithoutTheFlag() {
        assertEquals(VIDEO_TIER_LOW, videoTierFor(totalRamMb = 2_048, isLowRam = false))
    }

    @Test fun contiguousLinesPlayAsOneTake() {
        val plan = buildVideoPlan(
            lines = listOf(sung("a", 0, 4_000), sung("b", 4_000, 8_000)),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(8_000L, plan.durationMs)
        assertEquals(listOf(AudioClip(0, 8_000)), plan.audioClips)
        assertEquals(6_000L, plan.trackTimeAt(6_000))
    }

    @Test fun aLongInterludeCompressesToItsLeadIn() {
        val plan = buildVideoPlan(
            lines = listOf(
                sung("a", 0, 3_000),
                gap(3_600, 20_000),
                sung("b", 20_000, 23_000),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        // Sung 3s, four seconds of lead-in under the marker, sung 3s.
        assertEquals(10_000L, plan.durationMs)
        assertEquals(
            listOf(AudioClip(0, 3_000), AudioClip(16_000, 23_000)),
            plan.audioClips,
        )
        // Mid-gap output time is mid-lead-in track time.
        assertEquals(18_000L, plan.trackTimeAt(5_000))
        assertEquals(21_000L, plan.trackTimeAt(8_000))
    }

    @Test fun aShortSkipKeepsTheMusicContinuous() {
        val plan = buildVideoPlan(
            lines = listOf(
                sung("a", 0, 4_000),
                gap(4_000, 7_500),
                sung("b", 7_500, 11_000),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(11_000L, plan.durationMs)
        // The skipped line's span is short enough to play straight through.
        assertEquals(listOf(AudioClip(0, 11_000)), plan.audioClips)
    }

    @Test fun theClipNeverRunsPastAMinute() {
        val lines = mutableListOf<LyricsShareLine>()
        var at = 0L
        repeat(6) { i ->
            lines += sung("line $i", at, at + 9_000)
            at += 9_000
            if (i < 5) {
                lines += gap(at + 600, at + 20_000)
                at += 20_000
            }
        }
        val plan = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = false)!!
        assertTrue(plan.durationMs <= MAX_CLIP_MS)
        // 6 sung spans of 9s plus five gap allowances driven down to fit:
        // 4s and 2s still overflow, 1s lands the minute.
        assertEquals(59_000L, plan.durationMs)
    }

    @Test fun theSizeEstimateLandsOnTheTierBudget() {
        val plan = buildVideoPlan(
            lines = listOf(sung("a", 0, 4_000), sung("b", 4_000, 8_000)),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(VIDEO_TIER_HIGH.audioKbps * 1_000, plan.audioBitrateBps)
        assertEquals(VIDEO_TIER_HIGH.targetBytes, plan.estimatedBytes)
    }

    @Test fun aSilentPlanSpendsNothingOnAudio() {
        val lines = listOf(sung("a", 0, 4_000), sung("b", 4_000, 8_000))
        val silent = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = true)!!
        val scored = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = false)!!
        assertEquals(0, silent.audioBitrateBps)
        assertTrue(silent.silent)
        // The audio's share goes to the picture instead.
        assertTrue(silent.videoBitrateBps > scored.videoBitrateBps)
        assertEquals(VIDEO_TIER_HIGH.targetBytes, silent.estimatedBytes)
    }

    @Test fun theBitrateFloorKeepsWordsReadableOnALongClip() {
        val lines = mutableListOf<LyricsShareLine>()
        var at = 0L
        repeat(6) { i ->
            lines += sung("line $i", at, at + 9_000)
            at += 9_000
            if (i < 5) {
                lines += gap(at + 600, at + 20_000)
                at += 20_000
            }
        }
        val plan = buildVideoPlan(lines, VIDEO_TIER_LOW, silent = false)!!
        assertEquals(59_000L, plan.durationMs)
        assertEquals(MIN_VIDEO_BITRATE_BPS, plan.videoBitrateBps)
    }

    @Test fun untimedLinesGetEqualSlotsAndIdentityTime() {
        val lines = listOf(
            LyricsShareLine("a"),
            LyricsShareLine("", isGap = true),
            LyricsShareLine("b"),
            LyricsShareLine("c"),
        )
        val timed = timedShareLines(lines)
        assertEquals(0L, timed[0].startMs)
        assertEquals(3_000L, timed[1].startMs)
        assertEquals(5_000L, timed[1].endMs)
        assertEquals(5_000L, timed[2].startMs)

        val plan = buildVideoPlan(lines, VIDEO_TIER_LOW, silent = true)!!
        assertEquals(11_000L, plan.durationMs)
        assertEquals(7_500L, plan.trackTimeAt(7_500))
    }

    @Test fun nothingSungMeansNoPlan() {
        assertNull(buildVideoPlan(emptyList(), VIDEO_TIER_HIGH, silent = false))
        assertNull(
            buildVideoPlan(
                listOf(LyricsShareLine("", isGap = true, startMs = 0, endMs = 4_000)),
                VIDEO_TIER_HIGH,
                silent = false,
            ),
        )
    }

    @Test fun trackTimeClampsAtBothEnds() {
        val plan = buildVideoPlan(
            lines = listOf(sung("a", 10_000, 14_000)),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(10_000L, plan.trackTimeAt(0))
        assertEquals(10_000L, plan.trackTimeAt(-5_000))
        assertEquals(14_000L, plan.trackTimeAt(60_000))
    }

    @Test fun linesPastAMinuteAreCountedAsDropped() {
        val lines = (0 until 8).map { i -> sung("line $i", i * 10_000L, i * 10_000L + 10_000) }
        val plan = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = false)!!
        assertEquals(MAX_CLIP_MS, plan.durationMs)
        // Six lines play whole; the seventh and eighth never start.
        assertEquals(2, plan.droppedLineCount)
    }

    @Test fun aLineCutByTheCapCountsAsDropped() {
        val lines = listOf(
            sung("a", 0, 30_000),
            sung("b", 30_000, 60_000),
            sung("c", 60_000, 90_000),
        )
        val plan = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = false)!!
        assertEquals(MAX_CLIP_MS, plan.durationMs)
        assertEquals(1, plan.droppedLineCount)
    }

    @Test fun brokenWindowsFallBackToSyntheticSlots() {
        // An inverted window must not poison the plan into emptiness or
        // negative track times: the whole passage re-times synthetically.
        val lines = listOf(
            LyricsShareLine("a", startMs = 5_000, endMs = 1_000),
            LyricsShareLine("b", startMs = -2_000, endMs = 3_000),
        )
        val timed = timedShareLines(lines)
        assertEquals(0L, timed[0].startMs)
        assertEquals(3_000L, timed[0].endMs)
        val plan = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = true)!!
        assertTrue(plan.durationMs > 0L)
        assertTrue(plan.spans.all { it.trackStartMs >= 0L })
    }

    @Test fun gapLeadInNeverReachesBeforeTheTrack() {
        val plan = buildVideoPlan(
            lines = listOf(
                gap(0, 5_000),
                sung("b", 2_000, 5_000),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertTrue(plan.spans.all { it.trackStartMs >= 0L })
        assertEquals(0L, plan.spans.first().trackStartMs)
    }

    @Test fun frameSidesAreEvenForTheEncoder() {
        val oddTier = VideoTier(width = 541, height = 961, fps = 15, targetBytes = 2_500_000L, audioKbps = 64)
        val plan = buildVideoPlan(listOf(sung("a", 0, 4_000)), tier = oddTier, silent = true)!!
        assertEquals(540, plan.tier.width)
        assertEquals(960, plan.tier.height)
    }

    @Test fun abuttingStampsWithinAFrameMergeIntoOneClip() {
        val plan = buildVideoPlan(
            lines = listOf(sung("a", 0, 3_000), sung("b", 3_010, 6_000)),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(listOf(AudioClip(0, 6_000)), plan.audioClips)
    }

    private fun sung(text: String, start: Long, end: Long) = LyricsShareLine(
        text = text,
        startMs = start,
        endMs = end,
    )

    private fun gap(start: Long, end: Long) = LyricsShareLine(
        text = "",
        isGap = true,
        startMs = start,
        endMs = end,
    )
}

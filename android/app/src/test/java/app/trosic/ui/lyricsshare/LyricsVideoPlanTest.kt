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
        // Sung 3s, a quarter-second of lead-in, sung 3s. The interlude
        // itself is not in the clip at all.
        assertEquals(6_250L, plan.durationMs)
        assertEquals(
            listOf(AudioClip(0, 3_000), AudioClip(19_750, 23_000)),
            plan.audioClips,
        )
        // Output time inside the second segment is lead-in track time.
        assertEquals(21_750L, plan.trackTimeAt(5_000))
        assertEquals(23_000L, plan.trackTimeAt(8_000))
    }

    @Test fun aShortSkipCutsToItsLeadIn() {
        val plan = buildVideoPlan(
            lines = listOf(
                sung("a", 0, 4_000),
                gap(4_000, 7_500),
                sung("b", 7_500, 11_000),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        // The skipped stretch is not heard at all, however short: the second
        // segment opens a quarter-second before its line, nothing earlier.
        assertEquals(7_750L, plan.durationMs)
        assertEquals(listOf(AudioClip(0, 4_000), AudioClip(7_250, 11_000)), plan.audioClips)
        assertEquals(9_250L, plan.trackTimeAt(6_000))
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
        // Six sung 9s lines with a quarter-second lead-in each (the first
        // clamped at the track's start); the rests between them are gone.
        assertEquals(55_250L, plan.durationMs)
    }

    @Test fun tiersAreStorySized() {
        assertEquals(1080, VIDEO_TIER_HIGH.width)
        assertEquals(1920, VIDEO_TIER_HIGH.height)
        assertEquals(30, VIDEO_TIER_HIGH.fps)
        assertEquals(720, VIDEO_TIER_LOW.width)
        assertEquals(1280, VIDEO_TIER_LOW.height)
        assertEquals(30, VIDEO_TIER_LOW.fps)
    }

    @Test fun theEstimateIsTheTierRatesOverTheWholeClip() {
        val plan = buildVideoPlan(
            lines = listOf(sung("a", 0, 4_000), sung("b", 4_000, 8_000)),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(8_000L, plan.durationMs)
        assertEquals(5_000_000, plan.videoBitrateBps)
        assertEquals(128_000, plan.audioBitrateBps)
        // Eight seconds at (5 Mbps video + 128 kbps audio).
        assertEquals(5_128_000L, plan.estimatedBytes)
    }

    @Test fun aSilentPlanSpendsNothingOnAudio() {
        val lines = listOf(sung("a", 0, 4_000), sung("b", 4_000, 8_000))
        val silent = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = true)!!
        val scored = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = false)!!
        assertEquals(0, silent.audioBitrateBps)
        assertTrue(silent.silent)
        // The picture's rate is the tier's either way: silence buys the
        // words nothing, and costs them nothing.
        assertEquals(scored.videoBitrateBps, silent.videoBitrateBps)
        assertEquals(5_000_000L, silent.estimatedBytes)
    }

    @Test fun aLongClipKeepsTheTierBitrate() {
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
        assertEquals(55_250L, plan.durationMs)
        // The old byte target spent its whole budget by twenty seconds and
        // floored this clip at 200 kbps; the rate is the tier's at any length.
        assertEquals(VIDEO_TIER_LOW.videoBitrateBps, plan.videoBitrateBps)
        assertEquals(2_500_000, plan.videoBitrateBps)
    }

    @Test fun untimedLinesGetEqualSlots() {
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
        // Slots make segments like any other windows: the last two lines'
        // lead-ins overlap the slots before them and merge into one run.
        assertEquals(9_250L, plan.durationMs)
        assertEquals(9_250L, plan.trackTimeAt(7_500))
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
        // The segment opens one lead-in before the line's stamp.
        assertEquals(9_750L, plan.trackTimeAt(0))
        assertEquals(9_750L, plan.trackTimeAt(-5_000))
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

    @Test
    fun untimedPlanStartsAtTheChosenOffset() {
        val lines = listOf(LyricsShareLine("a"), LyricsShareLine("b"))
        val plan = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = true, untimedStartMs = 65_000L)!!
        assertEquals(65_000L, plan.timedLines.first().startMs)
        // Segments open with the usual 250 ms pre-roll before the first slot.
        assertEquals(65_000L - 250L, plan.spans.first().trackStartMs)
        assertTrue(plan.spans.all { it.trackStartMs >= 65_000L - 250L })
        val timed = timedShareLines(lines, 65_000L)
        assertEquals(65_000L, timed[0].startMs)
    }

    @Test
    fun timedPlanIgnoresTheUntimedOffset() {
        val lines = listOf(sung("A", 4_000, 8_000), sung("B", 10_000, 14_000))
        val plan = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = true, untimedStartMs = 65_000L)!!
        assertEquals(4_000L, plan.timedLines.first().startMs)
    }

    @Test
    fun clockFormatsMatchTheSheetReadout() {
        assertEquals("0:00", formatClock(0))
        assertEquals("0:05", formatClock(5))
        assertEquals("12:34", formatClock(754))
        assertEquals("1:01:01", formatClock(3_661))
        assertEquals("0:00", formatClock(-9))
    }

    @Test
    fun galleryNamesCarryASecondStamp() {
        // 2026-05-17T12:34:56Z in epoch millis.
        val name = galleryFileName("Kyiv Nights (Live)", "mp4", 1_779_021_296_000L)
        assertEquals("trosic-lyrics-kyiv-nights-live-20260517-123456.mp4", name)
        // Two saves of one title a second apart no longer collide.
        val again = galleryFileName("Kyiv Nights (Live)", "mp4", 1_779_021_297_000L)
        assertEquals("trosic-lyrics-kyiv-nights-live-20260517-123457.mp4", again)
        // A blank title still gets the fallback slug; UTC, so the stamp is stable.
        assertEquals(
            "trosic-lyrics-card-19700101-000000.png",
            galleryFileName("", "png", 0L),
        )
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

    @Test fun theLeadInNeverReachesBeforeTheTrack() {
        val plan = buildVideoPlan(
            lines = listOf(
                gap(0, 5_000),
                sung("b", 100, 5_000),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertTrue(plan.spans.all { it.trackStartMs >= 0L })
        assertEquals(0L, plan.spans.first().trackStartMs)
    }

    @Test fun frameSidesAreEvenForTheEncoder() {
        val oddTier = VideoTier(width = 541, height = 961, fps = 15, videoBitrateBps = 5_000_000, audioKbps = 128)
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


    @Test fun skippedLinesAreNotHeard() {
        // Six lines of 3s sung back to back; lines 1 and 5 are picked. The
        // second segment must open just before line 5 — the tail of line 3
        // and all of line 4 stay out of the audio, not just off the screen.
        val plan = buildVideoPlan(
            lines = listOf(
                sung("one", 0, 3_000),
                gap(3_000, 12_000),
                sung("five", 12_000, 15_000),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(listOf(AudioClip(0, 3_000), AudioClip(11_750, 15_000)), plan.audioClips)
        assertEquals(6_250L, plan.durationMs)
    }

    @Test fun audioLengthEqualsVideoLength() {
        // Two lines stamped on the same moment (a duet or echo): the ranges
        // overlap completely and merge into one segment, so the soundtrack
        // is exactly as long as the picture instead of half of it.
        val plan = buildVideoPlan(
            lines = listOf(
                sung("lead", 10_000, 14_600),
                sung("echo", 10_000, 14_600),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(listOf(AudioClip(9_750, 14_600)), plan.audioClips)
        assertEquals(4_850L, plan.durationMs)
        assertEquals(1, plan.spans.size)
        assertEquals(
            plan.durationMs,
            plan.audioClips.sumOf { it.trackEndMs - it.trackStartMs },
        )
    }

    @Test fun theCapCutsASegmentAndCountsItsLostLines() {
        val plan = buildVideoPlan(
            lines = listOf(
                sung("a", 0, 30_000),
                gap(30_000, 40_000),
                sung("b", 40_000, 70_000),
                gap(70_000, 80_000),
                sung("c", 80_000, 110_000),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(MAX_CLIP_MS, plan.durationMs)
        // The second segment is cut at the minute; the third never starts.
        assertEquals(listOf(AudioClip(0, 30_000), AudioClip(39_750, 69_750)), plan.audioClips)
        assertEquals(2, plan.droppedLineCount)
    }


    @Test fun anExactlyFullMinuteLeavesNothingForTheNextSegment() {
        // Two 30s segments fill the minute to the millisecond; a third must
        // be dropped outright, never kept as a zero-length clip.
        val plan = buildVideoPlan(
            lines = listOf(
                sung("a", 0, 30_000),
                gap(30_000, 40_000),
                sung("b", 40_000, 69_750),
                gap(69_750, 80_000),
                sung("c", 80_000, 90_000),
            ),
            tier = VIDEO_TIER_HIGH,
            silent = false,
        )!!
        assertEquals(MAX_CLIP_MS, plan.durationMs)
        assertEquals(listOf(AudioClip(0, 30_000), AudioClip(39_750, 69_750)), plan.audioClips)
        assertEquals(1, plan.droppedLineCount)
        assertTrue(plan.audioClips.all { it.trackEndMs > it.trackStartMs })
        assertTrue(plan.spans.all { it.outEndMs > it.outStartMs })
    }

    @Test
    fun trimKeepsOnlyLinesOverlappingTheWindow() {
        val lines = listOf(
            sung("a", 0, 4_000),
            sung("b", 10_000, 14_000),
            gap(14_000, 16_000),
            sung("c", 20_000, 24_000),
            sung("d", 40_000, 44_000),
        )
        val trimmed = trimShareLines(lines, 18_000L, 30_000L)
        assertEquals(listOf("c"), trimmed.map { it.text })
    }

    @Test
    fun trimKeepsGapMarkersBetweenKeptLinesOnly() {
        val lines = listOf(
            gap(0, 2_000),
            sung("a", 10_000, 14_000),
            gap(14_000, 16_000),
            sung("b", 20_000, 24_000),
            gap(24_000, 26_000),
        )
        val trimmed = trimShareLines(lines, 5_000L, 30_000L)
        assertEquals(listOf("a", "", "b"), trimmed.map { it.text })
        assertTrue(trimmed[1].isGap)
    }

    @Test
    fun trimThatWouldEmptyThePassageLeavesItAlone() {
        val lines = listOf(sung("a", 0, 4_000), sung("b", 10_000, 14_000))
        assertEquals(lines, trimShareLines(lines, 50_000L, 60_000L))
    }

    @Test
    fun aLowerDurationCapCutsTheClipShorter() {
        val lines = listOf(
            sung("a", 0, 10_000),
            sung("b", 20_000, 30_000),
            sung("c", 40_000, 50_000),
        )
        val full = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = true)!!
        // Segment lengths: 10000 (pre-roll clamped at the track's head)
        // + 10250 + 10250.
        assertEquals(30_500L, full.durationMs)
        val capped = buildVideoPlan(lines, VIDEO_TIER_HIGH, silent = true, maxDurationMs = 15_000L)!!
        assertEquals(15_000L, capped.durationMs)
        // The second line loses its tail to the cap; the third never starts.
        assertEquals(2, capped.droppedLineCount)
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

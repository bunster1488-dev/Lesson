package app.lesson

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonLaunchMotionTest {
    @Test fun coldLauncherOnlyAndNeverReplayAfterRestoreDeepLinkOrDisabledAnimations() {
        val process = LessonLaunchGate()
        assertTrue(process.take(launcher = true, restoring = false, animatorsEnabled = true))
        assertFalse(process.take(launcher = true, restoring = false, animatorsEnabled = true))
        for ((launcher, restoring, enabled) in listOf(
            Triple(false, false, true), Triple(true, true, true), Triple(true, false, false),
        )) {
            val gate = LessonLaunchGate()
            assertFalse(gate.take(launcher, restoring, enabled))
            assertFalse(gate.take(launcher = true, restoring = false, animatorsEnabled = true))
        }
    }

    @Test fun firstFrameMatchesStaticLaunchAndLPrecedesTheTwoStaggeredBars() {
        val initial = LessonLaunchFrame(0f)
        assertEquals(.24f, initial.down, .0001f)
        assertEquals(.72f, initial.ink, .0001f)
        assertEquals(0f, initial.across, 0f)
        assertEquals(0f, initial.entry, 0f)
        assertEquals(0f, initial.upperAlpha, 0f)
        val stroke = LessonLaunchFrame(80f)
        assertTrue(stroke.down > .9f && stroke.across > 0f)
        assertTrue(stroke.upperAlpha > 0f)
        assertEquals(0f, stroke.lowerAlpha, 0f)
        assertTrue(LessonLaunchFrame(110f).lowerAlpha > 0f)
    }

    @Test fun rimRespondsOnlyAfterEachBarLandsAndDoesNotMoveUnrelatedEdges() {
        val before = LessonLaunchFrame(110f)
        assertTrue(before.upperOffset > 0f)
        assertEquals(0f, before.edgeInset(31f), 0f)
        val first = LessonLaunchFrame(139f)
        assertTrue(first.upperOffset < 0f && first.lowerOffset > 0f)
        assertEquals(1.65f, first.edgeInset(31f), .01f)
        val second = LessonLaunchFrame(172f)
        assertTrue(second.edgeInset(50.25f) > 1.2f)
        for (ms in 0..510) {
            val frame = LessonLaunchFrame(ms.toFloat())
            assertEquals(0f, frame.edgeInset(80f), 0f)
            assertTrue(frame.opacity in 0f..1f)
        }
    }

    @Test fun springAndShutterSettleBeforeFadeWithNoVideoHold() {
        assertEquals(0f, LessonLaunchFrame(225f).reveal, .001f)
        assertTrue(LessonLaunchFrame(245f).reveal > 0f)
        assertEquals(0f, LessonLaunchFrame(245f).unfold, 0f)
        assertTrue(LessonLaunchFrame(324f).slide > 1.1f)
        val still = LessonLaunchFrame(406f)
        assertEquals(1f, still.reveal, 0f)
        assertEquals(1f, still.slide, 0f)
        assertEquals(0f, still.badgeShutter, 0f)
        assertEquals(0f, still.titleShutter, 0f)
        assertEquals(0f, still.edgeInset(31f), 0f)
        assertEquals(1f, still.opacity, 0f)
        assertEquals(.5f, LessonLaunchFrame(460f).opacity, .001f)
        assertEquals(0f, LessonLaunchFrame(510f).opacity, 0f)
        assertTrue(LessonLaunchFrame.DURATION_MS <= 510f)
    }
}

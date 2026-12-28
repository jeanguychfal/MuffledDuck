package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.record.NoTrackEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the fake does with a tempo, for the tests of the tool and of the search ahead. */
class FakeTempoTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeTrackEngine()

    private fun part(tempo: Int): MixPart {
        val file = File(temporary.root, "a.wav").apply { FakeRecorderEngine.writeWav(this, 10_000) }
        return MixPart(file, 48_000, 480_000, emptyList(), 0, 0, tempo = tempo)
    }

    private fun program(tempo: Int) = Program(listOf(part(tempo)), 48_000, 0, Long.MAX_VALUE)

    @Test
    fun aWritingLastsAsLongAsItsSoundsAtTheirTempoAndSaysHowFarItIs() {
        engine.steps = 2
        val target = File(temporary.root, "out.wav")
        val writing = checkNotNull(engine.write(program(8_000), target, false))
        assertEquals(0, writing.permille)
        assertEquals(MixStep.More, writing.step())
        assertEquals(500, writing.permille)
        assertEquals(MixStep.Done, writing.step())
        assertEquals(1_000, writing.permille)
        // 12.5 s, mono, 24 bits, as the fake writes a WAV.
        val other = File(temporary.root, "other.wav").apply { FakeRecorderEngine.writeWav(this, 12_500) }
        assertEquals(other.length(), target.length())
    }

    @Test
    fun aTempoOutOfTheLimitsIsRefused() {
        val target = File(temporary.root, "out.wav")
        assertNull(engine.write(program(6_999), target, false))
        assertNull(engine.write(program(15_001), target, false))
        assertNull(engine.planning(part(6_999)))
    }

    @Test
    fun aPlanningTakesItsStepsAndFailsForASoundThatIsGone() {
        assertNull("nothing to plan at 1", engine.planning(part(SAME_TEMPO)))
        engine.planSteps = 2
        val part = part(9_000)
        val planning = checkNotNull(engine.planning(part))
        assertEquals(false, planning.step())
        assertEquals(true, planning.step())
        planning.close()
        assertEquals(listOf(part), engine.plannings)
        assertEquals(1, engine.planCloses)
        val again = checkNotNull(engine.planning(part))
        part.file.delete()
        assertNull(again.step())
        assertNotNull(engine.planning(part))
    }

    @Test
    fun anEngineWithoutTheNewMembersPlansNothing() {
        assertNull(NoTrackEngine.planning(part(9_000)))
    }
}

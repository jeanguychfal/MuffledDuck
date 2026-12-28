package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.Gain
import java.io.File
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000

/** Frames of a block of 10 ms at [RATE]. */
private const val BLOCK = 480L

class SoundFinderTest {
    /** The energy of a block at [db] as the volume is told. */
    private fun power(db: Double) = 10.0.pow((db + 0.691) / 10).toFloat()

    private fun db(power: Double) = (-0.691 + 10 * log10(power)).toFloat()

    /** Energies, block by block. */
    private class Blocks {
        val powers = mutableListOf<Float>()
    }

    private fun blocks(build: Blocks.() -> Unit): Loudness =
        Loudness(RATE, Blocks().apply(build).powers.toFloatArray())

    /** [count] blocks at [db]; null: exact silence. */
    private fun Blocks.add(count: Int, db: Double? = null) {
        repeat(count) { powers.add(if (db == null) 0f else power(db)) }
    }

    private fun numFrames(loudness: Loudness) = loudness.powers.size * BLOCK

    private fun sounds(loudness: Loudness) = SoundFinder.sounds(loudness, numFrames(loudness))

    /** A range of whole blocks. */
    private fun range(first: Int, end: Int) = FrameRange(first * BLOCK, end * BLOCK)

    private fun volume(loudness: Loudness, first: Int, end: Int) = SoundFinder.volume(loudness, range(first, end))

    @Test
    fun aBlockIs10MillisecondsToTheNearestFrame() {
        for ((rate, frames) in listOf(8_000 to 80, 11_025 to 110, 22_050 to 221, 44_100 to 441, 48_000 to 480, 192_000 to 1920)) {
            assertEquals(frames, Loudness(rate, FloatArray(0)).blockFrames)
        }
    }

    // Finding the sounds: the steps of ADR 0017.

    @Test
    fun fiveSoundsAreFoundInEachOf40Tracks() {
        // AC14: levels 0 to -18 dB, noise 40 dB under the loudest, 0.5 s apart.
        val random = Random(14)
        repeat(40) { run ->
            val real = mutableListOf<IntRange>()
            val levels = List(5) { if (it == 0) -6.0 else -6.0 - 18 * random.nextDouble() }.shuffled(random)
            val track = blocks {
                add(50, -46.0)
                for (level in levels) {
                    val length = 20 + random.nextInt(80)
                    real.add(powers.size until powers.size + length)
                    repeat(length) { add(1, level + random.nextDouble() - 0.5) }
                    add(50, -46.0)
                }
            }
            val found = sounds(track)
            assertEquals("run $run: $found", 5, found.size)
            for ((sound, blocks) in found.zip(real)) {
                assertTrue("run $run: $sound, $blocks", abs(sound.first - blocks.first * BLOCK) <= RATE / 20)
                assertTrue("run $run: $sound, $blocks", abs(sound.end - (blocks.last + 1) * BLOCK) <= RATE / 20)
            }
        }
    }

    @Test
    fun aSoundHas20MillisecondsMoreAtEachEnd() {
        // The average over 3 blocks finds it 1 block early and late.
        val track = blocks {
            add(100)
            add(50, -10.0)
            add(100)
        }
        assertEquals(listOf(range(97, 153)), sounds(track))
    }

    @Test
    fun aSoundStaysWithinTheTrack() {
        val track = blocks { add(30, -10.0) }
        val numFrames = 29 * BLOCK + 7
        assertEquals(listOf(FrameRange(0, numFrames)), SoundFinder.sounds(track, numFrames))
    }

    @Test
    fun soundsLessThan200MillisecondsApartAreOne() {
        // The average over 3 blocks shortens a pause by 2 blocks: 21 leave 19, 22 leave 20.
        fun two(pause: Int) = sounds(
            blocks {
                add(100)
                add(50, -10.0)
                add(pause)
                add(50, -10.0)
                add(100)
            },
        )
        assertEquals(1, two(10).size)
        assertEquals(1, two(21).size)
        assertEquals(2, two(22).size)
        assertEquals(2, two(25).size)
    }

    /** A sound of [blocks] blocks at -10 dB alone in exact silence. */
    private fun alone(vararg blocks: Double) = sounds(
        blocks {
            add(100)
            for (level in blocks) {
                add(1, level)
            }
            add(100)
        },
    )

    @Test
    fun aRunOf4BlocksIsDroppedAndOneOf5Kept() {
        // The average over 3 blocks makes a run 2 blocks longer than its sound.
        assertEquals(0, alone(-10.0).size)
        assertEquals(0, alone(-10.0, -10.0).size)
        assertEquals(1, alone(-10.0, -10.0, -10.0).size)
    }

    @Test
    fun aToneOf20MillisecondsOrMoreAloneIsFound() {
        // Off the blocks, as a tone mostly is: half a block, one, half a block.
        assertEquals(1, alone(-13.0, -10.0, -13.0).size)
        // On the blocks, with what the filters ring into the next one.
        assertEquals(1, alone(-10.0, -10.0, -40.0).size)
    }

    @Test
    fun shortRunsAreJoinedBeforeTheyAreDropped() {
        val found = sounds(
            blocks {
                add(100, -10.0)
                add(100)
                add(1, -20.0)
                add(10)
                add(1, -20.0)
                add(100)
            },
        )
        assertEquals(2, found.size)
    }

    /** Two phrases, and in the middle of the pause between them the blocks of [click]. */
    private fun clicked(vararg click: Double) = sounds(
        blocks {
            add(50)
            add(100, -12.0)
            add(40)
            for (level in click) {
                add(1, level)
            }
            add(40)
            add(100, -18.0)
            add(50)
        },
    )

    @Test
    fun aClickOf5MillisecondsOrLessInAPauseIsNoSound() {
        for (level in listOf(-20.0, -10.0, 0.0)) {
            // Half a block of sound: 3 dB less. Inside one block, or across two.
            assertEquals("$level", 2, clicked(level - 3).size)
            assertEquals("$level", 2, clicked(level - 6, level - 6).size)
        }
    }

    @Test
    fun aClickOf10To20MillisecondsMayBeASound() {
        assertEquals(2, clicked(-10.0).size)
        assertEquals(2, clicked(-13.0, -13.0).size)
        assertEquals(3, clicked(-13.0, -10.0, -13.0).size)
    }

    // The noise: steps 2 and 4.

    @Test
    fun aSofterSoundBetweenExactSilencesIsNotTakenForTheNoise() {
        fun two(soft: Double, noise: Double? = null) = sounds(
            blocks {
                add(50, noise)
                add(100, -12.0)
                add(50, noise)
                add(100, soft)
                add(50, noise)
            },
        ).size
        for (soft in listOf(-20.0, -28.0, -33.0, -36.0, -44.0)) {
            assertEquals("$soft", 2, two(soft))
        }
        for (noise in listOf(-60.0, -75.0, -90.0)) {
            assertEquals("noise $noise", 2, two(-36.0, noise))
        }
    }

    @Test
    fun threePhrasesInSilenceAreFound() {
        for (last in listOf(100, 20)) {
            val track = blocks {
                add(50)
                add(100, -10.0)
                add(50)
                add(100, -18.0)
                add(50)
                add(last, -33.0)
                add(50)
            }
            assertEquals("$last", 3, sounds(track).size)
        }
    }

    /** A take: two phrases in [noise], with [inside] blocks of exact silence in the pause between them. */
    private fun Blocks.take(noise: Double, inside: Int = 0) {
        add(50, noise)
        add(100, -12.0)
        add(30, noise)
        add(inside)
        add(30, noise)
        add(100, -18.0)
        add(50, noise)
    }

    @Test
    fun twoPhrasesAreFoundInNoiseAlsoWithExactSilencesInTheTrack() {
        for (noise in listOf(-40.0, -60.0, -85.0)) {
            val plain = blocks { take(noise) }
            val cut = blocks { take(noise, inside = 50) }
            val three = blocks {
                repeat(3) {
                    take(noise, inside = 50)
                    add(50)
                }
            }
            val alone = blocks {
                take(noise)
                add(50)
                add(100, noise)
                add(50)
                take(noise)
            }
            assertEquals("noise $noise", listOf(2, 2, 6, 4), listOf(plain, cut, three, alone).map { sounds(it).size })
        }
    }

    @Test
    fun theCopiesOfARepeatWithAGapAreFoundInNoise() {
        for (noise in listOf(-40.0, -60.0, -85.0)) {
            // Two phrases; a Repeat of a part with 0.1 s around what it has, with exact silence before each copy.
            fun track(first: Double, second: Double, copies: Int, both: Boolean) = blocks {
                val phrase: Blocks.(Double) -> Unit = {
                    add(10, noise)
                    add(100, it)
                    add(10, noise)
                }
                add(40, noise)
                phrase(first)
                add(40, noise)
                if (!both) {
                    repeat(copies) {
                        add(50)
                        phrase(first)
                    }
                    add(40, noise)
                }
                phrase(second)
                if (both) {
                    repeat(copies) {
                        add(50)
                        phrase(first)
                        add(40, noise)
                        phrase(second)
                    }
                }
                add(40, noise)
            }
            val found = listOf(
                track(-12.0, -18.0, 4, both = false),
                track(-12.0, -18.0, 3, both = true),
                track(-26.0, -10.0, 3, both = false),
            ).map { sounds(it).size }
            assertEquals("noise $noise", listOf(6, 8, 5), found)
        }
    }

    @Test
    fun heldSoundsInExactSilenceAreAllFound() {
        val random = Random(2000)
        repeat(200) { run ->
            val count = 3 + random.nextInt(4)
            val track = blocks {
                add(50)
                repeat(count) {
                    add(20 + random.nextInt(150), -35 + 25 * random.nextDouble())
                    add(30 + random.nextInt(70))
                }
            }
            assertEquals("run $run", count, sounds(track).size)
        }
    }

    // The tables of ADR 0017 that compare the limits of the sounds.

    /** 1 s at -12 dB. */
    private fun Blocks.loud() = add(100, -12.0)

    /** 0.6 s at [db]. */
    private fun Blocks.pause(db: Double) = add(60, db)

    /** 0.5 s of exact silence. */
    private fun Blocks.silent() = add(50)

    private fun found(build: Blocks.() -> Unit) = sounds(blocks(build))

    @Test
    fun theOtherSideOfAPauseIs10dBOverIt() {
        fun after(soft: Double) = found {
            loud()
            pause(-40.0)
            add(100, soft)
        }
        fun before(soft: Double) = found {
            add(100, soft)
            pause(-40.0)
            loud()
        }
        assertEquals(listOf(range(0, 260)), after(-30.1))
        assertEquals(listOf(range(0, 103), range(159, 260)), after(-29.9))
        assertEquals(listOf(range(0, 260)), before(-30.1))
        assertEquals(listOf(range(0, 101), range(157, 260)), before(-29.9))
    }

    @Test
    fun oneSideOfAPauseIs20dBOverIt() {
        fun before(first: Double) = found {
            add(100, first)
            pause(-40.0)
            add(100, -25.0)
            silent()
            loud()
        }
        fun after(last: Double) = found {
            loud()
            silent()
            add(100, -25.0)
            pause(-40.0)
            add(100, last)
        }
        assertEquals(listOf(range(0, 263), range(307, 410)), before(-20.1))
        assertEquals(listOf(range(0, 103), range(157, 263), range(307, 410)), before(-19.9))
        assertEquals(listOf(range(0, 103), range(147, 410)), after(-20.1))
        assertEquals(listOf(range(0, 103), range(147, 253), range(307, 410)), after(-19.9))
    }

    @Test
    fun theSmallestPauseBetweenTwoSoundsOfAPieceIsTheNoise() {
        fun found(first: Double, second: Double) = found {
            loud()
            pause(first)
            loud()
            pause(second)
            loud()
            silent()
            add(100, -29.0)
        }
        val four = listOf(range(0, 103), range(157, 263), range(317, 423), range(468, 570))
        assertEquals(four, found(-36.0, -42.0))
        assertEquals(four, found(-42.0, -36.0))
    }

    @Test
    fun theSmallestQuietBeforeTheSoundsOfAPieceCounts() {
        fun found(first: Double, second: Double) = found {
            pause(first)
            pause(second)
            loud()
            pause(-42.0)
        }
        assertEquals(listOf(range(117, 223)), found(-36.0, -42.0))
        assertEquals(listOf(range(117, 223)), found(-42.0, -36.0))
    }

    @Test
    fun theSmallestQuietAfterTheSoundsOfAPieceCounts() {
        fun found(first: Double, second: Double) = found {
            pause(-42.0)
            loud()
            pause(first)
            pause(second)
        }
        assertEquals(listOf(range(57, 163)), found(-42.0, -36.0))
        assertEquals(listOf(range(57, 163)), found(-36.0, -42.0))
    }

    @Test
    fun ofTheQuietOnTheTwoSidesTheQuieterIsTheNoise() {
        val found = found {
            pause(-41.0)
            loud()
            pause(-39.0)
            silent()
            add(100, -30.0)
        }
        assertEquals(listOf(range(57, 163), range(269, 370)), found)
    }

    @Test
    fun theSmallestNoiseOfAllThePiecesCounts() {
        val found = found {
            loud()
            pause(-36.0)
            loud()
            silent()
            loud()
            pause(-42.0)
            loud()
            silent()
            add(100, -29.0)
        }
        assertEquals(
            listOf(range(0, 103), range(157, 263), range(307, 413), range(467, 573), range(618, 720)),
            found,
        )
    }

    @Test
    fun theSmallestNoiseOfAllThePiecesCountsWhicheverPieceHasIt() {
        val found = found {
            loud()
            pause(-42.0)
            loud()
            silent()
            loud()
            pause(-36.0)
            loud()
            silent()
            add(100, -29.0)
        }
        assertEquals(
            listOf(range(0, 103), range(157, 263), range(307, 413), range(467, 573), range(618, 720)),
            found,
        )
    }

    @Test
    fun aPauseBetweenTwoSoundsCountsAlsoWithQuietOnTheTwoSidesOfThem() {
        // Quiet at -36 before and after, of one level, and a pause at -42 between: the sound apart at -29 is 10 dB
        // over the pause, and not over the quiet around.
        val found = found {
            pause(-36.0)
            loud()
            pause(-42.0)
            loud()
            pause(-36.0)
            silent()
            add(100, -29.0)
        }
        assertEquals(listOf(range(57, 163), range(217, 323), range(428, 530)), found)
    }

    @Test
    fun aTakeTrimmedCloseKeepsItsSofterPhrase() {
        val found = found {
            add(10, -45.0)
            loud()
            add(50, -45.0)
            add(100, -27.0)
            add(10, -45.0)
        }
        assertEquals(2, found.size)
    }

    @Test
    fun theTwoHalvesOfAPauseDifferBy1Point5dBAtMost() {
        // Without the noise the soft sound apart is heard too.
        fun found(step: Double) = sounds(
            blocks {
                add(100, -12.0)
                add(10, -40.0)
                add(10, -40.0 + step)
                add(100, -12.0)
                add(100)
                add(100, -33.0)
                add(100)
            },
        ).size
        assertEquals(1, found(1.4))
        assertEquals(2, found(1.6))
        assertEquals(1, found(-1.4))
        assertEquals(2, found(-1.6))
    }

    @Test
    fun quietOfOneLevelOnBothSidesOfASoundIsNoise() {
        fun found(before: Double, after: Double) = sounds(
            blocks {
                add(60, before)
                add(100, -12.0)
                add(60, after)
            },
        )
        val phrase = listOf(range(57, 163))
        val all = listOf(range(0, 220))
        // 3 dB apart at most, whichever side is the louder.
        assertEquals(phrase, found(-40.0, -42.9))
        assertEquals(all, found(-40.0, -43.1))
        assertEquals(phrase, found(-42.9, -40.0))
        assertEquals(all, found(-43.1, -40.0))
        assertEquals(phrase, found(-42.0, -42.0))
    }

    @Test
    fun theNoiseOfTwoSidesIsTheQuieter() {
        // A sound apart, 11 dB above -42.9 and 9 above -40: found with the quieter side only.
        fun found(before: Double, after: Double) = sounds(
            blocks {
                add(60, before)
                add(100, -12.0)
                add(60, after)
                add(100)
                add(100, -31.5)
                add(100)
            },
        ).size
        assertEquals(2, found(-40.0, -42.9))
        assertEquals(2, found(-42.9, -40.0))
    }

    @Test
    fun noiseOnOneSideOfASoundOnlyIsPartOfIt() {
        fun found(noiseFirst: Boolean) = sounds(
            blocks {
                add(if (noiseFirst) 100 else 0, -42.0)
                add(100, -10.0)
                add(if (noiseFirst) 0 else 100, -42.0)
            },
        )
        assertEquals(listOf(range(0, 200)), found(true))
        assertEquals(listOf(range(0, 200)), found(false))
    }

    /** A pause of [blocks] between two sounds, and apart from them a soft one that only noise would hide. */
    private fun paused(blocks: Int) = sounds(
        blocks {
            add(100, -12.0)
            add(blocks, -40.0)
            add(100, -12.0)
            add(100)
            add(100, -33.0)
            add(100)
        },
    ).size

    @Test
    fun aPauseTellsTheNoiseFrom20BlocksOn() {
        // Without the noise, the pause and the soft sound are both heard: one sound of the pause and its two, and it.
        assertEquals(2, paused(18))
        assertEquals(2, paused(19))
        assertEquals(1, paused(20))
        assertEquals(2, paused(22))
    }

    @Test
    fun theNoiseIsTheQuietestThatAnyPieceTells() {
        val track = blocks {
            add(100, -12.0)
            add(60, -30.5)
            add(100, -12.0)
            add(100)
            add(100, -12.0)
            add(60, -40.0)
            add(100, -12.0)
            add(100)
            add(100, -25.0)
            add(100)
        }
        // With the noise at -30 dB the sound of -25 would be lost.
        assertEquals(5, sounds(track).size)
    }

    @Test
    fun theEndOfASoundThatFallsBetweenSilencesIsNotTheNoise() {
        // 0.2 s and more at one level, 22 dB down: a sound before it only.
        val found = sounds(
            blocks {
                add(100, -12.0)
                add(100, -34.0)
                add(100)
                add(100, -30.0)
            },
        )
        assertEquals(2, found.size)
        assertEquals(range(0, 203), found[0])
    }

    @Test
    fun soundsThatDieAwayInExactSilenceAreAllFound() {
        val random = Random(29)
        repeat(200) { run ->
            val count = 3 + random.nextInt(4)
            val track = blocks {
                add(50)
                repeat(count) {
                    val level = -35 + 25 * random.nextDouble()
                    // dB a second.
                    val fall = 5 + 35 * random.nextDouble()
                    repeat(50 + random.nextInt(150)) { add(1, level - fall * it / 100) }
                    add(30 + random.nextInt(70))
                }
            }
            assertEquals("run $run", count, sounds(track).size)
        }
    }

    @Test
    fun aShortToneIsFoundAloneAndInNoise() {
        for (length in listOf(20, 100)) {
            for (total in listOf(1_000, 12_000)) {
                for (noise in listOf<Double?>(null, -46.0, -60.0)) {
                    val track = blocks {
                        add(total / 2, noise)
                        add(length, -10.0)
                        add(total / 2, noise)
                    }
                    assertEquals("$length in $total, $noise", 1, sounds(track).size)
                }
            }
        }
        val short = blocks {
            add(500, -46.0)
            add(5, -10.0)
            add(500, -46.0)
        }
        assertEquals(listOf(range(497, 508)), sounds(short))
        // In the loudest noise the whole track is the sound.
        val drowned = blocks {
            add(500, -28.0)
            add(5, -10.0)
            add(500, -28.0)
        }
        assertEquals(listOf(range(0, 1005)), sounds(drowned))
    }

    @Test
    fun oneShortSoundInALongSilenceIsFound() {
        // 0.05 s in 2 minutes: the 20th loudest block is silent, and the loudest less 10 counts.
        val track = blocks {
            add(6000)
            add(5, -20.0)
            add(6000)
        }
        assertEquals(listOf(range(5997, 6008)), sounds(track))
    }

    @Test
    fun theLevelIsThatOfThe20thLoudestRatherThanOfOneSpike() {
        // The level is the long sound's, not the spike's: the soft one, 41 dB under the spike, is 33 under the level.
        val track = blocks {
            add(100)
            add(1, 0.0)
            add(100)
            add(100, -8.0)
            add(100)
            add(10, -41.0)
            add(100)
        }
        assertEquals(2, sounds(track).size)
    }

    @Test
    fun aSoundMoreThan35dBUnderTheLevelIsNone() {
        val track = blocks {
            add(100)
            add(100, -10.0)
            add(100)
            add(100, -47.0)
            add(100)
        }
        assertEquals(1, sounds(track).size)
    }

    @Test
    fun aSoundUnderMinus55IsNone() {
        val track = blocks {
            add(100)
            add(100, -40.0)
            add(100)
            add(100, -58.0)
            add(100)
        }
        assertEquals(1, sounds(track).size)
    }

    @Test
    fun aShortSoundWhoseLevelIsUnderMinus55IsNone() {
        // 5 blocks alone: the level is the loudest less 10.
        fun short(db: Double) = sounds(
            blocks {
                add(100)
                add(5, db)
                add(100)
            },
        )
        assertEquals(0, short(-46.0).size)
        assertEquals(1, short(-44.0).size)
    }

    @Test
    fun theNoiseIsNotPartOfASoundAndExactSilenceSaysNothingAboutIt() {
        val track = blocks {
            add(100, -45.0)
            add(100, -20.0)
            add(100, -45.0)
            add(100)
            add(100, -20.0)
            add(100)
        }
        assertEquals(listOf(range(97, 203), range(397, 503)), sounds(track))
    }

    @Test
    fun theNoiseIsThatOf200MillisecondsNotOfOneQuietBlock() {
        val track = blocks {
            add(100, -45.0)
            add(3, -70.0)
            add(100, -45.0)
            add(100, -20.0)
            add(100, -45.0)
        }
        assertEquals(listOf(range(200, 306)), sounds(track))
    }

    @Test
    fun silenceAndSoftNoiseHaveNoSound() {
        assertEquals(emptyList<FrameRange>(), sounds(blocks { add(1000) }))
        assertEquals(emptyList<FrameRange>(), sounds(blocks { add(1000, -60.0) }))
        assertEquals(emptyList<FrameRange>(), sounds(blocks { add(1000, -56.0) }))
        assertEquals(emptyList<FrameRange>(), SoundFinder.sounds(Loudness(RATE, FloatArray(0)), 0))
    }

    @Test
    fun louderSteadyNoiseAndASoundWithoutAPauseAreOne() {
        for (level in listOf(-54.0, -50.0, -10.0)) {
            val track = blocks { add(1000, level) }
            assertEquals("$level", listOf(range(0, 1000)), sounds(track))
        }
        val random = Random(22)
        val band = blocks { repeat(1000) { add(1, -20.0 + 8 * random.nextDouble()) } }
        assertEquals(listOf(range(0, 1000)), sounds(band))
    }

    // The figures of steps 2 and 4, at their edges.

    @Test
    fun exactSilenceIsUnderMinus75() {
        // One block in the pause: at -75.1 dB it parts the piece, and neither half has sounds on both sides.
        fun found(quiet: Double) = sounds(
            blocks {
                add(100, -10.0)
                add(30, -40.0)
                add(1, quiet)
                add(30, -40.0)
                add(100, -10.0)
            },
        )
        assertEquals(listOf(range(0, 103), range(158, 261)), found(-74.9))
        assertEquals(listOf(range(0, 261)), found(-75.1))
    }

    @Test
    fun aSoundIsMoreThan10dBOverTheNoise() {
        fun found(soft: Double) = sounds(
            blocks {
                add(100, -40.0)
                add(100, -10.0)
                add(100, -40.0)
                add(100, soft)
                add(100, -40.0)
            },
        ).size
        assertEquals(1, found(-30.1))
        assertEquals(2, found(-29.9))
    }

    @Test
    fun aThresholdWithin10dBOfTheLevelIsNotThatOfTheNoise() {
        // The level is that of the long phrases, -10; the short spike lets the piece tell its noise.
        fun found(noise: Double) = sounds(
            blocks {
                add(100, noise)
                add(100, -10.0)
                add(100, noise)
                add(10, -2.0)
                add(100, noise)
                add(100, -10.0)
                add(100, noise)
            },
        ).size
        assertEquals(3, found(-30.1))
        assertEquals(1, found(-29.9))
    }

    @Test
    fun theQuietestOfAPieceIsThatOf20Blocks() {
        fun found(pause: Int) = sounds(
            blocks {
                add(100, -10.0)
                add(pause, -40.0)
                add(100, -10.0)
                add(100)
                add(100, -40.0)
                add(100)
            },
        ).size
        // 20 blocks of pause tell the noise, and the noise alone further on is then no sound. 19 do not.
        assertEquals(1, found(20))
        assertEquals(2, found(19))
    }

    @Test
    fun theLoudestOfAPieceIsThatOfTheAverageOver3Blocks() {
        // One block alone is 4.8 dB less in the average: -19 is then not 20 dB above the noise, -14 is.
        fun found(spike: Double) = sounds(
            blocks {
                add(100, -40.0)
                add(1, spike)
                add(100, -40.0)
                add(100)
                add(10, -5.0)
                add(100)
            },
        ).size
        assertEquals(2, found(-19.0))
        assertEquals(1, found(-14.0))
    }

    @Test
    fun quietWithoutASoundInItsPieceSaysNothingAboutTheNoise() {
        // The noise is -37.1, not the quieter piece alone: the sound 8 dB above it is not found.
        val track = blocks {
            add(100, -37.1)
            add(100, -10.0)
            add(100, -37.1)
            add(100, -29.0)
            add(100, -37.1)
            add(100)
            add(100, -40.0)
            add(100)
        }
        assertEquals(listOf(range(97, 203)), sounds(track))
    }

    // The volume of a range.

    @Test
    fun aSteadySoundHasTheVolumeOfItsBlocks() {
        val track = blocks { add(200, -23.0) }
        assertEquals(-23f, volume(track, 0, 200)!!, 0.001f)
        assertEquals(-23f, volume(track, 50, 90)!!, 0.001f)
    }

    @Test
    fun aShortSoundCountsAsItsEnergyOver400Milliseconds() {
        val track = blocks { add(200, -20.0) }
        assertEquals(-20f - 6.0206f, volume(track, 10, 20)!!, 0.001f)
        // 39 blocks.
        assertEquals(-20f + 10 * log10(39f / 40), volume(track, 10, 49)!!, 0.001f)
    }

    @Test
    fun theVolumeIsThatOfTheWindowsWithin10dBOfTheLoudest() {
        // Windows with 40, 39, ... 0 loud blocks: those of 4 and more count, and their mean is 22 of 40.
        val track = Loudness(RATE, FloatArray(80) { if (it < 40) 1f else 0f })
        assertEquals(db(22.0 / 40), volume(track, 0, 80)!!, 0.001f)
        // A block beside the range is not looked at.
        assertEquals(db(1.0), volume(track, 0, 40)!!, 0.001f)
    }

    @Test
    fun aBlockBelongsToTheRangeThatHasItsMiddle() {
        val track = Loudness(RATE, floatArrayOf(1f))
        assertNull(SoundFinder.volume(track, FrameRange(0, 240)))
        assertNotNull(SoundFinder.volume(track, FrameRange(0, 241)))
        assertNotNull(SoundFinder.volume(track, FrameRange(240, 480)))
        assertNull(SoundFinder.volume(track, FrameRange(241, 480)))
        // Half a frame: blocks of 221 frames.
        val odd = Loudness(22_050, floatArrayOf(1f))
        assertNull(SoundFinder.volume(odd, FrameRange(0, 110)))
        assertNotNull(SoundFinder.volume(odd, FrameRange(0, 111)))
        assertNotNull(SoundFinder.volume(odd, FrameRange(110, 221)))
        assertNull(SoundFinder.volume(odd, FrameRange(111, 221)))
    }

    @Test
    fun silenceAndWhatIsOutsideHaveNoVolume() {
        val track = blocks { add(100) }
        assertNull(volume(track, 0, 100))
        assertNull(volume(track, 10, 20))
        assertNull(volume(track, 200, 300))
    }

    @Test
    fun underMinus75ThereIsNoVolume() {
        // As the tail that the filters leave after a sound.
        for (db in listOf(-75.1, -139.0, -442.0)) {
            assertNull("$db", volume(blocks { add(100, db) }, 0, 100))
        }
        assertEquals(-74.9f, volume(blocks { add(100, -74.9) }, 0, 100)!!, 0.001f)
        // A short range counts as its energy over 400 ms.
        assertNull(volume(blocks { add(10, -70.0) }, 0, 10))
    }

    @Test
    fun anEnergyBeyondAnyNumberHasNoVolume() {
        for (power in listOf(Float.POSITIVE_INFINITY, Float.NaN)) {
            for (at in listOf(0, 99)) {
                val powers = FloatArray(100) { if (it == at) power else 1f }
                assertNull("$power at $at", volume(Loudness(RATE, powers), 0, 100))
            }
            assertNull("$power", volume(Loudness(RATE, FloatArray(10) { power }), 0, 10))
        }
    }

    @Test
    fun theSharedVolumeIsTheMedian() {
        assertNull(SoundFinder.shared(emptyList()))
        assertEquals(-20f, SoundFinder.shared(listOf(-20f))!!, 0f)
        assertEquals(-18f, SoundFinder.shared(listOf(-10f, -30f, -18f))!!, 0f)
        assertEquals(-19f, SoundFinder.shared(listOf(-10f, -30f, -18f, -20f))!!, 0f)
    }

    // A change of volume in memory.

    @Test
    fun aChangeOfVolumeMultipliesTheEnergiesOfItsRange() {
        val track = blocks { add(100, -20.0) }
        val changed = SoundFinder.changed(track, listOf(Gain(range(10, 20), 600), Gain(range(20, 30), -3000)))
        assertEquals(-14f, volume(changed, 10, 20)!! + 6.0206f, 0.001f)
        assertEquals(-50f, volume(changed, 20, 30)!! + 6.0206f, 0.001f)
        for (block in 0 until 100) {
            val factor = when (block) {
                in 10..19 -> 10f.pow(0.6f)
                in 20..29 -> 0.001f
                else -> 1f
            }
            assertEquals("block $block", track.powers[block] * factor, changed.powers[block], track.powers[block] * 1e-4f)
        }
        assertEquals("the energies given are not changed", power(-20.0), track.powers[15], 0f)
        assertEquals(track.sampleRate, changed.sampleRate)
    }

    @Test
    fun aChangedBlockIsThatWhoseMiddleIsInTheRange() {
        val track = Loudness(RATE, floatArrayOf(1f, 1f, 1f))
        val changed = SoundFinder.changed(track, listOf(Gain(FrameRange(241, 1201), -1000)))
        assertEquals(1f, changed.powers[0], 0f)
        assertEquals(0.1f, changed.powers[1], 1e-6f)
        assertEquals(0.1f, changed.powers[2], 1e-6f)
        val end = SoundFinder.changed(track, listOf(Gain(FrameRange(0, 1200), -1000)))
        assertEquals(1f, end.powers[2], 0f)
    }

    @Test
    fun evenedOutSoundsHaveOneVolumeAndASecondTimeChangesNothing() {
        // AC15, the rules: the gains that the tool makes from these volumes.
        val random = Random(15)
        repeat(20) { run ->
            val track = blocks {
                add(50)
                repeat(6) {
                    val level = -30 + 18 * random.nextDouble()
                    repeat(20 + random.nextInt(100)) { add(1, level - 6 * random.nextDouble()) }
                    add(50)
                }
            }
            val found = sounds(track)
            assertEquals("run $run", 6, found.size)
            val volumes = found.map { SoundFinder.volume(track, it)!! }
            val shared = SoundFinder.shared(volumes)!!
            val gains = found.zip(volumes).map { (sound, volume) -> Gain(sound, ((shared - volume) * 100).roundToInt()) }
            val even = SoundFinder.changed(track, gains)
            for (sound in found) {
                assertEquals("run $run", shared, SoundFinder.volume(even, sound)!!, 0.25f)
            }
        }
    }

    // The new kind of edit.

    private val volume = Edit(EditKind.Volume, FrameRange(100, 5000), gains = listOf(Gain(FrameRange(100, 5000), 300)))

    @Test
    fun aVolumeMovesNoFrame() {
        assertEquals(10_000L, lengthAfter(10_000, listOf(volume)))
        assertNull(lengthAfter(4999, listOf(volume)))
        assertEquals(EditedTime.pieces(10_000, emptyList()), EditedTime.pieces(10_000, listOf(volume)))
    }

    @Test
    fun theFakeRefusesWhatTheLibraryRefusesOfAVolume() {
        val file = File.createTempFile("sound", ".wav").apply { deleteOnExit() }
        val engine = FakeTrackEngine(numFrames = 1_000_000)
        fun edit(vararg gains: Gain) =
            Edit(EditKind.Volume, FrameRange(gains.first().range.first, gains.last().range.end), gains = gains.toList())

        fun taken(vararg edits: Edit) = engine.read(file, edits.toList()) != null

        fun gain(first: Long, end: Long, centibels: Int = 100) = Gain(FrameRange(first, end), centibels)

        assertTrue(taken(edit(gain(5, 6))))
        assertTrue(taken(edit(gain(0, 1), gain(1, 2, -3000), gain(5, 1_000_000, 1800))))
        assertTrue(!taken(Edit(EditKind.Volume, FrameRange(0, 10_000))))
        assertTrue(!taken(edit(gain(0, 10, 0))))
        assertTrue(!taken(edit(gain(0, 10, -3001))))
        assertTrue(!taken(edit(gain(0, 10, 1801))))
        assertTrue(!taken(edit(gain(10, 10))))
        assertTrue(!taken(edit(gain(0, 10), gain(9, 20))))
        assertTrue(!taken(edit(gain(0, 1_000_001))))
        assertTrue(!taken(edit(gain(0, 10)).copy(range = FrameRange(0, 11))))
        val many = edit(*Array(4000) { gain(it * 2L, it * 2L + 1) })
        assertTrue(taken(many, many))
        assertTrue(!taken(many, many, edit(gain(0, 10))))
    }

    @Test
    fun theFakeGivesTheEnergiesOfTheEditedSound() {
        val file = File.createTempFile("sound", ".wav").apply { deleteOnExit() }
        val engine = FakeTrackEngine(numFrames = 1000)
        val loudness = engine.loudness(file, emptyList())!!
        assertEquals(48_000, loudness.sampleRate)
        assertEquals(3, loudness.powers.size)
        engine.unreadable.add(file)
        assertNull(engine.loudness(file, emptyList()))
    }
}

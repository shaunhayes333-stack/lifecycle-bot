package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.AdmissionBirth8144
import com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440
import com.lifecyclebot.engine.truth.HeardClock9075
import com.lifecyclebot.engine.truth.LaunchBirth8169
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.HeliusCurveTape8354
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** The decoded, authenticated producer through the existing birth consumers; no invented first-seen birth. */
class Aate9465BirthClockTest {
    companion object { private val next = AtomicInteger(140) }
    private data class Create(val mint: String, val logs: List<String>)
    private fun create(seconds: Long?, program: String = HeliusCurveTape8354.PUMP_PROGRAM_8354): Create {
        val seed = next.incrementAndGet()
        val b = ByteBuffer.allocate(8 + 12 + 32 * 4 + if (seconds == null) 0 else 8).order(ByteOrder.LITTLE_ENDIAN)
            .put(byteArrayOf(27, 114, -87, 77, -34, -21, 99, 118)).putInt(0).putInt(0).putInt(0)
        repeat(4) { k -> b.put(ByteArray(32) { i -> (seed + k * 17 + i).toByte() }) }
        seconds?.let(b::putLong)
        val event = ChainLaunchFeed8179.decodeCreateEvent8840(b.array())!!
        return Create(event.mint, listOf("Program $program invoke [1]",
            "Program data: " + Base64.getEncoder().encodeToString(b.array()), "Program $program success"))
    }
    private fun receipt(): Long = (System.currentTimeMillis() - 30_000L) / 1000L * 1000L + 500L
    private fun accept(c: Create, receipt: Long) = assertEquals(1, HeliusCurveTape8354.creates8840(c.logs, "create-${c.mint}", receipt))

    @Test fun delayedProgramCreateDatesBirthButDoesNotBackdateHearing() {
        val heard = receipt(); val second = heard / 1000L - 20L; val c = create(second)
        accept(c, heard)
        val decided = heard + 9_000L
        val read = AdmissionBirth8144.readFor8144(TokenState(c.mint), decided)
        assertEquals(second * 1000L, read.birthMs)
        assertEquals(29_500L, read.minAgeMs)
        assertEquals(AdmissionBirth8144.PROGRAM_CREATE_TIME_9465, read.source)
        val canonical = CanonicalTokenBirthTime7440.resolve(c.mint, decided)!!
        assertEquals(read.birthMs, canonical.birthMs)
        assertEquals(CanonicalTokenBirthTime7440.Source.PROGRAM_CREATE_TIME_9465, canonical.source)
        assertEquals(AdmissionBirth8144.PROGRAM_CREATE_TIME_9465, LaunchBirth8169.launchBirth8169(c.mint, decided)!!.source)
        HeardClock9075.decided9075(c.mint, decided, 0L)
        assertArrayEquals(longArrayOf(heard, decided), HeardClock9075.timing9087(c.mint))
    }

    @Test fun aValidOldSourceEventDoesNotBecomeAYoungLaunch() {
        val heard = receipt(); val second = heard / 1000L - 7_200L; val c = create(second)
        accept(c, heard)
        val read = AdmissionBirth8144.readFor8144(TokenState(c.mint), heard + 9_000L)
        assertEquals(second * 1000L, read.birthMs)
        assertEquals(7_209_500L, read.minAgeMs)
        assertEquals(AdmissionBirth8144.Window8144.PAST_WINDOW, AdmissionBirth8144.window8144(read, 180_000L))
    }

    @Test fun timelySourceKeepsSecondPrecisionAndItsExistingLaunchWindow() {
        val heard = receipt(); val c = create(heard / 1000L)
        accept(c, heard)
        val read = AdmissionBirth8144.readFor8144(TokenState(c.mint), heard + 9_000L)
        assertEquals(9_500L, read.minAgeMs)
        assertEquals(AdmissionBirth8144.Window8144.IN_WINDOW, AdmissionBirth8144.window8144(read, 180_000L))
    }

    @Test fun oldLayoutAndInvalidProgramTimesKeepExplicitArrivalFallback() {
        val heard = receipt()
        for (second in listOf(null, 0L, -1L, 1L, heard / 1000L + 1L, heard, Long.MAX_VALUE)) {
            val c = create(second); accept(c, heard)
            val read = AdmissionBirth8144.readFor8144(TokenState(c.mint), heard + 9_000L)
            assertEquals("source=$second", heard, read.birthMs)
            assertEquals("CREATE_FRAME", read.source)
            assertEquals(CanonicalTokenBirthTime7440.Source.PUMP_CREATE_EVENT,
                CanonicalTokenBirthTime7440.resolve(c.mint, heard + 9_000L)!!.source)
        }
    }

    @Test fun unsupportedOrUnbracketedLogsNeverCreateABirth() {
        val heard = receipt(); val c = create(heard / 1000L, "unrelated-program")
        assertEquals(0, HeliusCurveTape8354.creates8840(c.logs, "unsupported", heard))
        assertNull(AdmissionBirth8144.createFrameMs8169(c.mint))
        val live = create(heard / 1000L)
        assertEquals(0, HeliusCurveTape8354.creates8840(live.logs.drop(1), "unbracketed", heard))
        assertNull(AdmissionBirth8144.createFrameMs8169(live.mint))
    }

    @Test fun earliestWitnessSurvivesDuplicateAndOutOfOrderDeliveries() {
        val heard = receipt(); val c = create(heard / 1000L - 20L)
        AdmissionBirth8144.noteCreateFrame8144(c.mint, heard)
        val frozen = AdmissionBirth8144.witnessFor8144(TokenState(c.mint))
        accept(c, heard + 1_000L)
        val sourceBirth = (heard / 1000L - 20L) * 1000L
        assertEquals(sourceBirth, AdmissionBirth8144.createFrameMs8169(c.mint))
        AdmissionBirth8144.noteCreateFrame8144(c.mint, heard + 2_000L)
        AdmissionBirth8144.noteCreateFrame8144(c.mint, heard + 3_000L, heard / 1000L - 10L)
        assertEquals(sourceBirth, AdmissionBirth8144.createFrameMs8169(c.mint))
        assertTrue(AdmissionBirth8144.createFrameRead9465(c.mint)!!.chainTime)
        // A value already frozen for an earlier decision remains its original evidence.
        assertEquals(heard, AdmissionBirth8144.read8144(frozen, heard + 9_000L).birthMs)
        assertEquals("CREATE_FRAME", AdmissionBirth8144.read8144(frozen, heard + 9_000L).source)
    }

    @Test fun equalTimeCanGainProvenanceButLaterSourceCannotEraseEarlierWitness() {
        val heard = receipt(); val same = create(heard / 1000L)
        AdmissionBirth8144.noteCreateFrame8144(same.mint, heard / 1000L * 1000L)
        accept(same, heard)
        assertTrue(AdmissionBirth8144.createFrameRead9465(same.mint)!!.chainTime)
        val older = create(heard / 1000L)
        AdmissionBirth8144.noteCreateFrame8144(older.mint, heard - 30_000L)
        accept(older, heard)
        assertEquals(heard - 30_000L, AdmissionBirth8144.createFrameMs8169(older.mint))
        assertFalse(AdmissionBirth8144.createFrameRead9465(older.mint)!!.chainTime)
    }

    @Test fun anOlderProvedInitializationStillWins() {
        val heard = receipt(); val c = create(heard / 1000L - 20L)
        val proved = heard - 100_000L
        AdmissionBirth8144.noteOldestSignature8144(c.mint, proved)
        accept(c, heard)
        assertEquals(proved, CanonicalTokenBirthTime7440.resolve(c.mint, heard)!!.birthMs)
        assertEquals(proved, AdmissionBirth8144.readFor8144(TokenState(c.mint), heard).birthMs)
    }

    @Test fun sourceValidationKeepsMillisAndCannotOverflow() {
        val heard = receipt()
        assertEquals(heard, AdmissionBirth8144.createFrame9465(heard, 0L).birthMs)
        assertFalse(AdmissionBirth8144.createFrame9465(heard, heard).chainTime)
        assertFalse(AdmissionBirth8144.createFrame9465(heard, Long.MAX_VALUE).chainTime)
        assertFalse(AdmissionBirth8144.createFrame9465(heard, Long.MIN_VALUE).chainTime)
        val earliest = AdmissionBirth8144.MIN_VALID_MS_8144 / 1000L
        assertTrue(AdmissionBirth8144.createFrame9465(heard, earliest).chainTime)
        assertFalse(AdmissionBirth8144.createFrame9465(heard, earliest - 1L).chainTime)
    }
}

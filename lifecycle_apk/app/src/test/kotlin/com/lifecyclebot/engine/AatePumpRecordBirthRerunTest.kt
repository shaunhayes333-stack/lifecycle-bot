package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionBirth8144 as Birth
import com.lifecyclebot.engine.truth.InputLanded9411 as Inputs
import com.lifecyclebot.engine.truth.LaunchBirth8169 as Launch
import com.lifecyclebot.engine.truth.ProofLanded9409 as Proof
import org.junit.Assert.assertEquals
import org.junit.Test

class AatePumpRecordBirthRerunTest {
    @Test fun validNewBirthWakesOnlyItsDeferredMintOnceAfterPublication() {
        val now = System.currentTimeMillis()
        val mint = "BirthA".padEnd(36, 'a')
        val neighbour = "BirthB".padEnd(36, 'b')
        val stale = "BirthC".padEnd(36, 'c')
        val chainHeld = "BirthD".padEnd(36, 'd')
        val future = "BirthE".padEnd(36, 'e')
        val watchedNotDeferred = "BirthF".padEnd(36, 'f')
        val at = now - 4_000L
        val calls = mutableListOf<Pair<String, Long?>>()
        val prior = Proof.rerun9409
        Proof.rerun9409 = { id, _ ->
            calls.add(id to Launch.launchBirth8169(id, now)?.birthMs)
        }
        try {
            listOf(mint, neighbour, stale, chainHeld, future).forEach {
                Inputs.noteOpinions9411(it, listOf("BIRTH_METADATA_HYDRATING"), now - 1_000L)
            }
            Birth.noteChainMintInit8179(chainHeld, now - 350_000L)
            Birth.notePumpCoinRecord8144(stale, now - 400_000L)
            Birth.notePumpCoinRecord8144(chainHeld, at)
            Birth.notePumpCoinRecord8144(future, now + 10_000L)
            Birth.notePumpCoinRecord8144(watchedNotDeferred, at)
            assertEquals(emptyList<Pair<String, Long?>>(), calls)
            Birth.notePumpCoinRecord8144(mint, at)
            Birth.notePumpCoinRecord8144(mint, at)
            Birth.notePumpCoinRecord8144(mint, at + 1L)
            assertEquals(listOf(mint to at), calls)
            Birth.notePumpCoinRecord8144(future, at)
            assertEquals(listOf(mint to at, future to at), calls)
        } finally {
            Proof.rerun9409 = prior
        }
    }
}

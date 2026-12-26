package com.lifecyclebot.engine

import com.lifecyclebot.ui.ReportSave8381
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.*
import org.junit.Test

class ReportSave8381Test {
    private val text = "🧾 growthAccounting9528 retainedClosedLots=1"
    private val complete = text + "\nCASH_AUDIT_BEGIN\ncashLot {}\ncashLeg {}\nCASH_AUDIT_END lots=1 legs=1\n"
    private fun save(source: File?, body: String): String {
        val out = ByteArrayOutputStream()
        ReportSave8381.write(source, body, out)
        out.write(33)
        assertEquals(33, out.toByteArray().last().toInt())
        return out.toString("UTF-8").dropLast(1)
    }

    @Test fun saveAndShareRetainAllBytesOnBothPaths() {
        val f = File.createTempFile("cash-", ".txt")
        val target = File.createTempFile("target-", ".txt")
        try {
            f.writeText(complete)
            assertEquals(complete, save(f, text))
            ReportSave8381.saveFile(target.parentFile!!, target.name, f, text)
            assertArrayEquals(f.readBytes(), target.readBytes())
        } finally { f.delete(); target.delete() }
    }

    @Test fun absentOrEvictedCacheRetainsTextAndDisclosesMissingCash() {
        val f = File.createTempFile("empty-", ".txt")
        try {
            val expected = text + "\nCASH_AUDIT_UNAVAILABLE reason=REPORT_FILE_MISSING\n"
            assertEquals(expected, save(f, text))
            assertTrue(f.delete())
            assertEquals(expected, save(f, text))
            assertEquals(expected, save(null, text))
            assertEquals(complete, save(null, complete))
            assertEquals("small", save(null, "small"))
        } finally { f.delete() }
    }

    @Test fun keepFailureEvidenceFromExporter() {
        val f = File.createTempFile("failed", ".txt")
        try {
            f.writeText(text + "\nCASH_AUDIT_INCOMPLETE\n")
            assertEquals(f.readText(), save(f, text))
        } finally { f.delete() }
    }

    @Test fun destinationFailureIsPropagatedWithoutRetryingText() {
        val f = File.createTempFile("cash", ".txt")
        try {
            f.writeText(complete)
            var attempts = 0
            val out = object : OutputStream() {
                override fun write(b: Int) { attempts++; throw IOException("full") }
            }
            assertThrows(IOException::class.java) { ReportSave8381.write(f, text, out) }
            assertEquals(1, attempts)
        } finally { f.delete() }
    }
}

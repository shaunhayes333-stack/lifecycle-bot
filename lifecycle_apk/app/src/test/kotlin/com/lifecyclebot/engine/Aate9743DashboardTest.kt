package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class Aate9743DashboardTest {
    @Test fun everyIndexedControlBelongsToTheSameLayoutExactlyOnce() {
        val main = File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val body = main.substringAfter("private fun bindViews() {").substringBefore("private fun disableSavedState")
        val calls = Regex("""boundView9743\(R\.id\.(\w+)\)""").findAll(body).map { it.groupValues[1] }.toList()
        val views = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/layout/activity_main.xml")).getElementsByTagName("*")
        val ids = (0 until views.length).map {
            views.item(it).attributes.getNamedItem("android:id")?.nodeValue?.substringAfterLast('/')
        }
        assertTrue(calls.size >= 228)
        calls.forEach { key -> assertEquals(key, 1, ids.count { it == key }) }
        assertTrue(calls.sumOf { ids.indexOf(it) + 1 } > views.length * 100)
        assertTrue(body.contains("controls9743[id] ?: findViewById<View>(id)"))
        assertTrue(body.contains("controls9743[view.id] == null"))
        assertTrue(body.contains("index9743(findViewById<View>(android.R.id.content))"))
    }

    @Test fun disabledClientCannotReadPreferencesOnEveryScanOrSkipConsentOnReconnect() {
        val src = File("src/main/kotlin/com/lifecyclebot/collective/CollectiveLearning.kt").readText()
            .substringAfter("fun isEnabled(): Boolean {").substringBefore("suspend fun ensureConnected")
        val disconnected = src.indexOf("if (!isInitialized || client == null) return false")
        val consent = src.indexOf("val enabled = sharingEnabled8077() && isInitialized && client != null")
        assertTrue(disconnected >= 0 && consent > disconnected)
        assertTrue(src.indexOf("return enabled") > consent)
    }
}

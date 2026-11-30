package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9113 — the markets screen builds its asset rows once per tab and sets their texts in place (the 9112 smoke ANR). */
class Aate9113AssetRowsTest {
    @Test fun theRowsAreNotRebuiltOnEveryRefresh() {
        val s = File("src/main/kotlin/com/lifecyclebot/ui/MultiAssetActivity.kt").readText()
        val body = s.substringAfter("private fun updateAvailableAssets() {").substringBefore("// AI SIGNALS")
        assertTrue(body.contains("val rebuild = assetRowsTab9112 != currentTab || assetRows9112.map { it.first } != markets"))
        assertTrue(body.indexOf("assetsContainer.removeAllViews()") > body.indexOf("if (rebuild) {"))
        assertTrue(body.contains("if (priceView.text.toString() != priceText) priceView.text = priceText"))
        assertFalse("no view is built outside the rebuild", body.substringAfter("for ((market, priceView, changeView) in assetRows9112)").contains("TextView(this)"))
    }
}

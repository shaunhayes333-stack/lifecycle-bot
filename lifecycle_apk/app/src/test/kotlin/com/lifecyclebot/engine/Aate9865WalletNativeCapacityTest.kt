package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9865WalletNativeCapacityTest {
    @Test fun wrappedSolCannotOverwriteNativeSourceCapacity() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/UniversalBridgeEngine.kt").readText()
        val scan = source.substringAfter("suspend fun scanWalletCapacity(")
            .substringBefore("suspend fun bridgeToUsdc(")
        val native = scan.indexOf("balances[SOL_MINT] = sol")
        val loop = scan.indexOf("tokens.forEach")
        val separate = scan.indexOf("if (mint == SOL_MINT)", loop)
        val exit = scan.indexOf("return@forEach", separate)
        val generic = scan.indexOf("balances[mint] = amount", loop)
        assertTrue(native in 0 until loop)
        assertTrue(separate in loop until exit)
        assertTrue(exit in separate until generic)
        assertTrue(scan.contains("usdValues.values.sum() + wrappedSolUsd9865"))
        assertTrue(scan.contains("wrappedSolUi9865   = wrappedSolUi9865"))
    }
}

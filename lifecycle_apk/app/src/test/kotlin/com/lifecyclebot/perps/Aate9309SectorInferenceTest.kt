package com.lifecyclebot.perps

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale
import kotlin.random.Random

/** The existing ordered classification contract, including overlapping symbols and normalization. */
class Aate9309SectorInferenceTest {
    private val baselineGroups = listOf(
        "L1" to "BTC ETH SOL BNB ADA XRP AVAX DOT ATOM NEAR APT SUI SEI TON TRX FTM ONE ALGO HBAR EGLD ICP THETA ZIL NEAR",
        "L2" to "ARB OP STRK IMX MANTA BLAST LINEA SCROLL BASE ZKSYNC METIS BOBA",
        "DEX" to "UNI SUSHI CAKE RAY ORCA JUP 1INCH CRV BAL AERO DODO RUNE OSMO ASTRO",
        "Lending" to "AAVE COMP MKR SNX PENDLE ENA LIDO RPL FRAX LIQUITY EULER RADIANT",
        "Oracle" to "LINK PYTH BAND API3 DIA UMA TELLOR",
        "DePIN" to "RNDR FIL AR STORJ HNT WIFI MOBILE GEODNET DIMO",
        "Gaming" to "AXS SAND MANA ILV GALA IMX RON MAGIC GME BEAM PYR SLP GODS NYAN",
        "Meme" to "WIF BONK POPCAT PEPE SHIB DOGE FLOKI BRETT MOG LADYS TURBO BOME SLERF PONKE MYRO WEN SILLY MEW CATWIFHAT HARAMBE PNUT GOAT MOODENG CHILLGUY",
        "Political" to "TRUMP MELANIA JOE BODEN KAMALA MAGA BLAZE JAVIER MILEI",
        "AI/Agent" to "WLD TAO AGIX FET OCEAN RENDER NMR AI16Z AIXBT ZEREBRO VIRTUAL CLANKER LUNA FARTCOIN GRIFFAIN",
        "Move2Earn" to "GMT STEPN GENOPETS WALKEN DUSTY ATLAS",
        "NFT" to "BLUR X2Y2 LOOKS TENSOR MAGIC FRACTAL",
        "LST" to "JTO JITO MSOL STSOL BSOL JSOL HPSOL LSOL RISKSOL",
        "Stablecoin" to "PYUSD USDC USDT DAI FRAX LUSD USDE SUSD",
    )

    @Test fun allExistingSymbolsKeepTheirOrderedSectorForMixedCaseInputs() {
        val expected = linkedMapOf<String, String>()
        baselineGroups.forEach { (sector, symbols) -> symbols.split(' ').forEach { expected.putIfAbsent(it, sector) } }
        assertEquals(165, expected.size)
        expected.forEach { (symbol, sector) ->
            for (variant in listOf(symbol, symbol.lowercase(Locale.ROOT), symbol.lowercase(Locale.ROOT).replaceFirstChar { it.uppercaseChar() })) {
                assertEquals(variant, sector, DynamicAltTokenRegistry.inferSector(variant))
            }
        }
    }

    @Test fun earlierGroupsKeepTheThreeCrossSectorOverlapWinners() {
        assertEquals("L2", DynamicAltTokenRegistry.inferSector("IMX"))
        assertEquals("Gaming", DynamicAltTokenRegistry.inferSector("MAGIC"))
        assertEquals("Lending", DynamicAltTokenRegistry.inferSector("FRAX"))
        assertEquals("L1", DynamicAltTokenRegistry.inferSector("NEAR"))
    }

    @Test fun unknownAndWhitespaceInputsAreNotReclassifiedOrTrimmed() {
        for (symbol in listOf("", " ", " SOL", "SOL ", "SOL\u0000", "SOLANA", "NEW_PUMP_TOKEN", "🚀", "frαx")) {
            assertEquals(symbol, "Other", DynamicAltTokenRegistry.inferSector(symbol))
        }
    }

    @Test fun unicodeUppercaseAndLocaleIndependenceRemainUnchanged() {
        val prior = Locale.getDefault()
        try {
            for (locale in listOf(Locale.US, Locale.forLanguageTag("tr-TR"), Locale.forLanguageTag("lt-LT"))) {
                Locale.setDefault(locale)
                assertEquals("L1", DynamicAltTokenRegistry.inferSector("ſol"))
                assertEquals("L2", DynamicAltTokenRegistry.inferSector("ımx"))
                assertEquals("Gaming", DynamicAltTokenRegistry.inferSector("magıc"))
                assertEquals("Other", DynamicAltTokenRegistry.inferSector("İMX"))
            }
        } finally { Locale.setDefault(prior) }
    }

    @Test fun mixedKnownAndGeneratedInputsAgreeWithTheUnchangedPriorMethod() {
        val random = Random(9309)
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 _|\u0000ßıſα漢"
        val inputs = baselineGroups.flatMap { it.second.split(' ') }.toMutableList()
        repeat(2_000) { inputs += buildString { repeat(random.nextInt(0, 25)) { append(alphabet[random.nextInt(alphabet.length)]) } } }
        inputs.forEach { assertEquals(it, baselineInferSector(it), DynamicAltTokenRegistry.inferSector(it)) }
    }

    private fun baselineInferSector(symbol: String): String {
        val s = symbol.uppercase()
        return when {
            s in setOf("BTC","ETH","SOL","BNB","ADA","XRP","AVAX","DOT","ATOM","NEAR","APT","SUI","SEI","TON","TRX","FTM","ONE","ALGO","HBAR","EGLD","ICP","THETA","ZIL","NEAR") -> "L1"
            s in setOf("ARB","OP","STRK","IMX","MANTA","BLAST","LINEA","SCROLL","BASE","ZKSYNC","METIS","BOBA") -> "L2"
            s in setOf("UNI","SUSHI","CAKE","RAY","ORCA","JUP","1INCH","CRV","BAL","AERO","DODO","RUNE","OSMO","ASTRO") -> "DEX"
            s in setOf("AAVE","COMP","MKR","SNX","PENDLE","ENA","LIDO","RPL","FRAX","LIQUITY","EULER","RADIANT") -> "Lending"
            s in setOf("LINK","PYTH","BAND","API3","DIA","UMA","TELLOR") -> "Oracle"
            s in setOf("RNDR","FIL","AR","STORJ","HNT","WIFI","MOBILE","GEODNET","DIMO") -> "DePIN"
            s in setOf("AXS","SAND","MANA","ILV","GALA","IMX","RON","MAGIC","GME","BEAM","PYR","SLP","GODS","NYAN") -> "Gaming"
            s in setOf("WIF","BONK","POPCAT","PEPE","SHIB","DOGE","FLOKI","BRETT","MOG","LADYS","TURBO","BOME","SLERF","PONKE","MYRO","WEN","SILLY","MEW","CATWIFHAT","HARAMBE","PNUT","GOAT","MOODENG","CHILLGUY") -> "Meme"
            s in setOf("TRUMP","MELANIA","JOE","BODEN","KAMALA","MAGA","BLAZE","JAVIER","MILEI") -> "Political"
            s in setOf("WLD","TAO","AGIX","FET","OCEAN","RENDER","NMR","AI16Z","AIXBT","ZEREBRO","VIRTUAL","CLANKER","LUNA","FARTCOIN","GRIFFAIN") -> "AI/Agent"
            s in setOf("GMT","STEPN","GENOPETS","WALKEN","DUSTY","ATLAS") -> "Move2Earn"
            s in setOf("BLUR","X2Y2","LOOKS","TENSOR","MAGIC","FRACTAL") -> "NFT"
            s in setOf("JTO","JITO","MSOL","STSOL","BSOL","JSOL","HPSOL","LSOL","RISKSOL") -> "LST"
            s in setOf("PYUSD","USDC","USDT","DAI","FRAX","LUSD","USDE","SUSD") -> "Stablecoin"
            else -> "Other"
        }
    }

}

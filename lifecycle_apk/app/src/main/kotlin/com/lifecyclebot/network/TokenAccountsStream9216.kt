package com.lifecyclebot.network

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9216 §A_WALLETS_TOKEN_ACCOUNTS_ARE_READ_FROM_THE_STREAM — 3 Dec 10:11 on 5.0.9215: the largest response body of the
 * session was api.mainnet-beta.solana.com at 7,494 KB (bodyCap8305), InsiderWalletTracker's getTokenAccountsByOwner
 * (jsonParsed, both token programs) for a wallet with thousands of token accounts. The reader took the body as one String and
 * parsed it into an org.json tree, both alive together: the 05:14 heap map (5.0.9212) holds two byte[] of 7.6 MB and a char[]
 * of 7.2 MB as String values. That session ended in OutOfMemoryError after 2 h 51 min at the 512 MB limit; this one spent
 * 667 s of 1,666 s inside blocking GC with the heap at 89-94 %.
 *
 * The response is decoded from the socket's stream. Each account's `data` is reduced, as it is read, to the three values
 * the scan uses (mint, uiAmount, decimals); an account whose data the node could not parse (a base64 array) reads as empty.
 * Nothing of the body is held as text and no tree of the whole response is built.
 */
object TokenAccountsStream9216 {
    class Holding(val mint: String, val uiAmount: Double, val decimals: Int)

    @Serializable(with = DataSerializer::class)
    internal class Data(val mint: String, val uiAmount: Double, val decimals: Int)

    internal object DataSerializer : KSerializer<Data> {
        override val descriptor: SerialDescriptor = buildClassSerialDescriptor("TokenAccountData9216")
        override fun serialize(encoder: Encoder, value: Data) { throw SerializationException("TokenAccountData9216 is read only") }
        override fun deserialize(decoder: Decoder): Data {
            val dec = decoder as? JsonDecoder ?: throw SerializationException("TokenAccountData9216 reads JSON only")
            val info = (((dec.decodeJsonElement() as? JsonObject)?.get("parsed") as? JsonObject)?.get("info")) as? JsonObject
            val amount = info?.get("tokenAmount") as? JsonObject
            return Data(
                mint = (info?.get("mint") as? JsonPrimitive)?.contentOrNull ?: "",
                uiAmount = (amount?.get("uiAmount") as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                decimals = (amount?.get("decimals") as? JsonPrimitive)?.intOrNull ?: 0,
            )
        }
    }

    @Serializable internal class Account(val data: Data? = null)
    @Serializable internal class Item(val account: Account? = null)
    @Serializable internal class Result(val value: List<Item> = emptyList())
    @Serializable internal class Rpc(val result: Result? = null)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val accountsRead = AtomicLong(0L)
    private val holdingsKept = AtomicLong(0L)
    private val reads = AtomicLong(0L)
    private val largestAccounts = AtomicLong(0L)

    /**
     * The token accounts of a getTokenAccountsByOwner (jsonParsed) response that hold a balance, read from [stream].
     * Throws what the decoder throws on a body that is not that response; the caller treats it as a failed read.
     */
    fun read9216(stream: java.io.InputStream): List<Holding> = readAnswered9732(stream) ?: emptyList()

    /** V5.0.9732 — as [read9216], but null when the body carries no result (an RPC error): that is no answer, not an empty wallet. */
    @OptIn(ExperimentalSerializationApi::class)
    fun readAnswered9732(stream: java.io.InputStream): List<Holding>? {
        val rpc = json.decodeFromStream(Rpc.serializer(), stream)
        val result: Result? = rpc.result
        val items: List<Item> = (result ?: return null).value
        val out = ArrayList<Holding>()
        for (item in items) {
            val d = item.account?.data ?: continue
            if (d.uiAmount > 0.0 && d.mint.isNotEmpty()) out.add(Holding(d.mint, d.uiAmount, d.decimals))
        }
        reads.incrementAndGet(); accountsRead.addAndGet(items.size.toLong()); holdingsKept.addAndGet(out.size.toLong())
        if (items.size > largestAccounts.get()) largestAccounts.set(items.size.toLong())
        return out
    }

    fun line9216(): String = "tokenAccountsStream9216[reads=${reads.get()} accounts=${accountsRead.get()} withBalance=${holdingsKept.get()} " +
        "largestWallet=${largestAccounts.get()} accounts rule=a wallet's token accounts are decoded from the response stream; the body is never held as text]"
}

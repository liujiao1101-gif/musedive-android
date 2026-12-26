// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.link

import gg.neighbor.musedive.core.muse.MuseChatAck
import gg.neighbor.musedive.core.muse.MuseChatRow
import gg.neighbor.musedive.core.muse.MuseChatTurn
import gg.neighbor.musedive.core.muse.MuseHeader
import gg.neighbor.musedive.core.muse.MuseJson
import gg.neighbor.musedive.core.muse.MuseServiceFrame.Payload
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * A text turn over the gadget's own session, the counterpart of [VoiceTurn]: the reply subscription opens
 * first, then the message goes up as the `/chat/stream` body's `message` with no items attached. Used to
 * wake Muse for something that happened on the phone (a notification the owner chose to forward); Muse may
 * call this phone's tools while it works on the turn, and [run] returns only once the replies have settled
 * or [REPLY_TIMEOUT_MS] has passed, so callers can treat the wait as "Muse is busy".
 */
class TextTurn(
    private val session: GadgetSession,
    private val onReply: (String) -> Unit = {},
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val newRequestId: () -> String = { "musedive-" + UUID.randomUUID() },
) {
    sealed class Outcome {
        data class Replied(val count: Int) : Outcome()
        data object NoReply : Outcome()
        data class Failed(val reason: Failure, val httpStatus: Int = 0) : Outcome()
    }

    enum class Failure { SUBSCRIBE, NO_ANSWER, REFUSED }

    private val turn = MuseChatTurn()
    private val pending = ByteArrayOutputStream()
    @Volatile private var subscribed = true
    @Volatile private var lastReplyAt: Long? = null

    private class Subscription(val id: Long, val status: CompletableDeferred<Int>)

    private suspend fun subscribe(chat: UUID): Subscription? {
        val status = CompletableDeferred<Int>()
        val data = """{"session_id":"$chat"}""".encodeToByteArray()
        subscribed = true
        val id = session.openStream("POST", "/chat/subscribe", data, headers("application/x-ndjson")) { frame ->
            synchronized(this) {
                when (val p = frame.payload) {
                    is Payload.Response -> {
                        if (p.response.status in 200..299) take(p.response.body, chat)
                        subscribed = p.response.status in 200..299 && !p.response.endBody
                        status.complete(p.response.status)
                    }
                    is Payload.Body -> {
                        if (subscribed) take(p.chunk.data, chat)
                        if (p.chunk.endBody) subscribed = false
                    }
                    is Payload.Reset -> {
                        subscribed = false
                        status.complete(0)
                    }
                    is Payload.Request, null -> Unit
                }
            }
        } ?: return null
        return Subscription(id, status)
    }

    suspend fun run(chat: UUID, nodeId: String, message: String): Outcome {
        require(chat.version() == 4 && chat.variant() == 2)
        var subscription = subscribe(chat) ?: return Outcome.Failed(Failure.SUBSCRIBE)
        try {
            val status = withTimeoutOrNull(ACK_TIMEOUT_MS) { subscription.status.await() } ?: 0
            val fresh = status == 404
            if (!fresh && !subscribed) return Outcome.Failed(Failure.SUBSCRIBE, status)
            if (!fresh && status !in 200..299) return Outcome.Failed(Failure.SUBSCRIBE, status)
            val body = MuseJson.sorted(textBody(chat, nodeId, message)).encodeToByteArray()
            val reply = session.request("POST", "/chat/stream", body, headers = headers("application/json"), timeoutMs = ACK_TIMEOUT_MS)
                ?: return Outcome.Failed(Failure.NO_ANSWER)
            val ack = MuseChatAck.parse(reply.body, chat)
            if (reply.status !in 200..299 || ack == null) return Outcome.Failed(Failure.REFUSED, reply.status)
            // Muse creates an unknown side chat on the first message. Retry only the subscription.
            if (fresh) {
                session.closeStream(subscription.id, "new side chat")
                subscription = subscribe(chat) ?: return Outcome.Failed(Failure.SUBSCRIBE)
                val reopened = withTimeoutOrNull(ACK_TIMEOUT_MS) { subscription.status.await() } ?: 0
                if (reopened !in 200..299) return Outcome.Failed(Failure.SUBSCRIBE, reopened)
            }
            synchronized(this) {
                turn.acknowledged(ack).forEach(::reply)
            }
            val began = nowMs()
            while (subscribed) {
                delay(POLL_MS)
                val last = lastReplyAt
                if (last != null) {
                    if (nowMs() - last >= SETTLE_AFTER_REPLY_MS) break
                } else if (nowMs() - began >= REPLY_TIMEOUT_MS) {
                    break
                }
            }
            val count = synchronized(this) { turn.replies.size }
            return if (count == 0) Outcome.NoReply else Outcome.Replied(count)
        } finally {
            session.closeStream(subscription.id, "turn over")
        }
    }

    private fun take(data: ByteArray, chat: UUID) {
        pending.write(data)
        var bytes = pending.toByteArray()
        var newline = bytes.indexOf('\n'.code.toByte())
        while (newline >= 0) {
            val line = bytes.copyOfRange(0, newline).decodeToString()
            bytes = bytes.copyOfRange(newline + 1, bytes.size)
            MuseChatRow.parse(line, chat)?.let { row -> turn.accept(row)?.let(::reply) }
            newline = bytes.indexOf('\n'.code.toByte())
        }
        pending.reset()
        pending.write(bytes)
    }

    private fun reply(text: String) {
        lastReplyAt = nowMs()
        onReply(text)
    }

    private fun headers(accept: String) = listOf(
        MuseHeader("x-request-id", newRequestId()),
        MuseHeader("x-app-id", "hatch-web"),
        MuseHeader("content-type", "application/json"),
        MuseHeader("accept", accept),
    )

    companion object {
        /**
         * The `/chat/stream` body for a plain text message: the same shape as the voice note's, with the
         * text in `message` and no `items`. `mcu-wearable` matches the voice turn, so Muse answers in
         * the same short plain style the SDK's gadgets get.
         */
        fun textBody(chat: UUID, nodeId: String, message: String): JsonObject = buildJsonObject {
            put("session_id", JsonPrimitive(chat.toString()))
            put("node_id", JsonPrimitive(nodeId))
            put("message", JsonPrimitive(message))
            put("output_modality", JsonPrimitive("text"))
            put("device", JsonPrimitive("mcu-wearable"))
        }

        /** How long Muse may take to acknowledge the message. */
        const val ACK_TIMEOUT_MS = 20_000L
        /** How long Muse may take to start answering; it may be opening the app and reading first. */
        const val REPLY_TIMEOUT_MS = 180_000L
        /** Quiet after Muse's last reply that ends the turn (it may say more than once while it works). */
        const val SETTLE_AFTER_REPLY_MS = 6_000L
        const val POLL_MS = 200L
    }
}

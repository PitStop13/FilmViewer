package com.filmviewer.standalone.data.jam

import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Minimal MQTT 3.1.1 over WebSocket binary codec (QoS 0/1 decode, QoS 0 publish/LWT)
 * compatible with HiveMQ and EMQX public WSS brokers (`wss://.../mqtt`).
 */
object MqttWebSocketCodec {
    const val TYPE_CONNACK = 2
    const val TYPE_PUBLISH = 3
    const val TYPE_PUBACK = 4
    const val TYPE_SUBACK = 9
    const val TYPE_PINGRESP = 13

    data class MqttPacket(
        val type: Int,
        val flags: Int = 0,
        val topic: String = "",
        val payload: String = "",
        val rawPayload: ByteArray = ByteArray(0),
        val packetId: Int = 0
    )

    /**
     * Stateful accumulator for WebSocket binary frames in case an MQTT packet
     * spans multiple WebSocket frames or several packets arrive in one frame.
     */
    class StreamDecoder {
        private var buffer = ByteArray(0)

        @Synchronized
        fun feed(chunk: ByteArray): List<MqttPacket> {
            if (chunk.isEmpty()) return emptyList()
            val combined = ByteArray(buffer.size + chunk.size)
            System.arraycopy(buffer, 0, combined, 0, buffer.size)
            System.arraycopy(chunk, 0, combined, buffer.size, chunk.size)

            val out = mutableListOf<MqttPacket>()
            var pos = 0
            while (pos < combined.size) {
                if (pos + 2 > combined.size) break
                val first = combined[pos].toInt() and 0xFF
                val type = (first shr 4) and 0x0F
                val flags = first and 0x0F

                var len = 0
                var multiplier = 1
                var lenIdx = pos + 1
                var malformed = false
                var incompleteLen = false
                while (true) {
                    if (lenIdx >= combined.size) {
                        incompleteLen = true
                        break
                    }
                    val digit = combined[lenIdx].toInt() and 0xFF
                    len += (digit and 0x7F) * multiplier
                    lenIdx++
                    if ((digit and 0x80) == 0) break
                    multiplier *= 128
                    if (multiplier > 128 * 128 * 128) {
                        malformed = true
                        break
                    }
                }
                if (malformed) {
                    buffer = ByteArray(0)
                    return out
                }
                if (incompleteLen) break

                val bodyStart = lenIdx
                val bodyEnd = bodyStart + len
                if (bodyEnd > combined.size) break

                val body = combined.copyOfRange(bodyStart, bodyEnd)
                out += parsePacketBody(type, flags, body)
                pos = bodyEnd
            }

            buffer = if (pos < combined.size) combined.copyOfRange(pos, combined.size) else ByteArray(0)
            return out
        }

        @Synchronized
        fun clear() {
            buffer = ByteArray(0)
        }
    }

    fun encodeConnect(
        clientId: String,
        willTopic: String? = null,
        willPayload: String? = null,
        keepAliveSec: Int = 25
    ): ByteString {
        val body = ByteArrayOutputStream()
        writeUtf8(body, "MQTT")
        body.write(0x04) // MQTT 3.1.1

        var flags = 0x02 // Clean session
        if (!willTopic.isNullOrBlank() && willPayload != null) {
            flags = flags or 0x04 // Will flag (QoS 0, retain 0)
        }
        body.write(flags)
        body.write((keepAliveSec shr 8) and 0xFF)
        body.write(keepAliveSec and 0xFF)

        writeUtf8(body, clientId)
        if (!willTopic.isNullOrBlank() && willPayload != null) {
            writeUtf8(body, willTopic)
            writeUtf8(body, willPayload)
        }
        return wrapPacket(0x10, body.toByteArray())
    }

    fun encodeSubscribe(packetId: Int, topicFilter: String): ByteString {
        val body = ByteArrayOutputStream()
        body.write((packetId shr 8) and 0xFF)
        body.write(packetId and 0xFF)
        writeUtf8(body, topicFilter)
        body.write(0x00) // Requested QoS 0
        return wrapPacket(0x82, body.toByteArray())
    }

    fun encodePublish(topic: String, payloadJson: String): ByteString {
        val body = ByteArrayOutputStream()
        writeUtf8(body, topic)
        body.write(payloadJson.toByteArray(StandardCharsets.UTF_8))
        return wrapPacket(0x30, body.toByteArray())
    }

    fun encodePubAck(packetId: Int): ByteString {
        return byteArrayOf(
            0x40.toByte(),
            0x02.toByte(),
            ((packetId shr 8) and 0xFF).toByte(),
            (packetId and 0xFF).toByte()
        ).toByteString()
    }

    fun encodePingReq(): ByteString = byteArrayOf(0xC0.toByte(), 0x00).toByteString()

    fun encodeDisconnect(): ByteString = byteArrayOf(0xE0.toByte(), 0x00).toByteString()

    fun decodePackets(bytes: ByteArray): List<MqttPacket> {
        return StreamDecoder().feed(bytes)
    }

    fun connackReturnCode(packet: MqttPacket): Int {
        if (packet.type != TYPE_CONNACK || packet.rawPayload.size < 2) return -1
        return packet.rawPayload[1].toInt() and 0xFF
    }

    private fun parsePacketBody(type: Int, flags: Int, body: ByteArray): MqttPacket {
        if (type == TYPE_PUBLISH && body.size >= 2) {
            val tLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
            val topicEnd = (2 + tLen).coerceAtMost(body.size)
            val topic = String(body, 2, topicEnd - 2, StandardCharsets.UTF_8)
            val qos = (flags shr 1) and 0x03
            var payloadStart = topicEnd
            var packetId = 0
            if (qos > 0 && payloadStart + 2 <= body.size) {
                packetId = ((body[payloadStart].toInt() and 0xFF) shl 8) or (body[payloadStart + 1].toInt() and 0xFF)
                payloadStart += 2
            }
            val raw = if (payloadStart < body.size) body.copyOfRange(payloadStart, body.size) else ByteArray(0)
            val text = if (raw.isNotEmpty()) String(raw, StandardCharsets.UTF_8) else ""
            return MqttPacket(type = type, flags = flags, topic = topic, payload = text, rawPayload = raw, packetId = packetId)
        }
        return MqttPacket(type = type, flags = flags, rawPayload = body)
    }

    private fun wrapPacket(headerByte: Int, body: ByteArray): ByteString {
        val out = ByteArrayOutputStream(body.size + 5)
        out.write(headerByte)
        var rem = body.size
        do {
            var digit = rem % 128
            rem /= 128
            if (rem > 0) digit = digit or 0x80
            out.write(digit)
        } while (rem > 0)
        out.write(body)
        return out.toByteArray().toByteString()
    }

    private fun writeUtf8(out: ByteArrayOutputStream, text: String) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        out.write((bytes.size shr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }
}

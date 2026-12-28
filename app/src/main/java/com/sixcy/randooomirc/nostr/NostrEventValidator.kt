package com.sixcy.randooomirc.nostr

import java.security.MessageDigest

fun interface SchnorrVerifier {
    fun verify(signatureHex: String, messageHashHex: String, publicKeyHex: String): Boolean
}

/**
 * Verifikator default: fail-closed.
 * Implementasi produksi harus diganti dengan verifikator Schnorr BIP-340 nyata.
 */
object FailClosedSchnorrVerifier : SchnorrVerifier {
    override fun verify(signatureHex: String, messageHashHex: String, publicKeyHex: String): Boolean = false
}

class NostrEventValidator(
    private val schnorrVerifier: SchnorrVerifier = FailClosedSchnorrVerifier,
) {
    fun isValid(event: NostrEvent): Boolean {
        return isIdValid(event) && isSignatureValid(event)
    }

    fun isIdValid(event: NostrEvent): Boolean {
        val expected = computeEventId(event)
        return expected.equals(event.id, ignoreCase = true)
    }

    fun isSignatureValid(event: NostrEvent): Boolean {
        if (event.sig.length != 128 || event.pubkey.length != 64 || event.id.length != 64) return false
        return runCatching {
            schnorrVerifier.verify(
                signatureHex = event.sig,
                messageHashHex = event.id,
                publicKeyHex = event.pubkey,
            )
        }.getOrDefault(false)
    }

    companion object {
        fun computeEventId(event: NostrEvent): String {
            val json = buildCanonicalEventJson(event)
            val digest = MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun buildCanonicalEventJson(event: NostrEvent): String {
            val sb = StringBuilder()
            sb.append("[0,")
            sb.append("\"").append(escapeJson(event.pubkey)).append("\",")
            sb.append(event.createdAt).append(",")
            sb.append(event.kind).append(",")
            sb.append("[")
            event.tags.forEachIndexed { i, tag ->
                if (i > 0) sb.append(",")
                sb.append("[")
                tag.forEachIndexed { j, value ->
                    if (j > 0) sb.append(",")
                    sb.append("\"").append(escapeJson(value)).append("\"")
                }
                sb.append("]")
            }
            sb.append("],")
            sb.append("\"").append(escapeJson(event.content)).append("\"")
            sb.append("]")
            return sb.toString()
        }

        private fun escapeJson(value: String): String {
            val out = StringBuilder(value.length + 8)
            value.forEach { ch ->
                when (ch) {
                    '\\' -> out.append("\\\\")
                    '"' -> out.append("\\\"")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    '\b' -> out.append("\\b")
                    '\u000C' -> out.append("\\f")
                    else -> {
                        if (ch.code < 0x20) {
                            out.append("\\u%04x".format(ch.code))
                        } else {
                            out.append(ch)
                        }
                    }
                }
            }
            return out.toString()
        }
    }
}
package com.sixcy.randooomirc.nostr.crypto

import com.sixcy.randooomirc.nostr.SchnorrVerifier
import java.math.BigInteger
import java.security.MessageDigest

/**
 * Verifikator Schnorr BIP-340 untuk secp256k1 (x-only pubkey).
 * Memakai koordinat Jacobian agar hanya butuh 1 modInverse per verifikasi.
 */
class Bip340SchnorrVerifier : SchnorrVerifier {

    override fun verify(signatureHex: String, messageHashHex: String, publicKeyHex: String): Boolean {
        return runCatching {
            verifyInternal(signatureHex.lowercase(), messageHashHex.lowercase(), publicKeyHex.lowercase())
        }.getOrDefault(false)
    }

    private fun verifyInternal(sigHex: String, msgHex: String, pubHex: String): Boolean {
        if (sigHex.length != 128 || msgHex.length != 64 || pubHex.length != 64) return false
        val r = BigInteger(sigHex.substring(0, 64), 16)
        val s = BigInteger(sigHex.substring(64, 128), 16)
        val px = BigInteger(pubHex, 16)
        val m = hexToBytes(msgHex)

        if (r >= P || s >= N || px >= P) return false

        val pPoint = liftX(px) ?: return false
        val challengeInput = ByteArray(32 + 32 + m.size)
        val rBytes = bytesOf(r)
        val pxBytes = bytesOf(pPoint.x)
        System.arraycopy(rBytes, 0, challengeInput, 0, 32)
        System.arraycopy(pxBytes, 0, challengeInput, 32, 32)
        System.arraycopy(m, 0, challengeInput, 64, m.size)
        val e = BigInteger(1, taggedHash("BIP0340/challenge", challengeInput)).mod(N)

        // R = s*G - e*P dalam koordinat Jacobian
        val sG = multiplyJacobian(G_JAC, s)
        val negEP = multiplyJacobian(JacPoint(pPoint.x, P.subtract(pPoint.y).mod(P), ONE), e)
        val rJac = addJacobian(sG, negEP)
        if (rJac.isInfinity) return false

        val zInv = rJac.z.modInverse(P)
        val zInv2 = zInv.multiply(zInv).mod(P)
        val rx = rJac.x.multiply(zInv2).mod(P)
        if (rx != r) return false

        val zInv3 = zInv2.multiply(zInv).mod(P)
        val ry = rJac.y.multiply(zInv3).mod(P)
        return !ry.testBit(0)
    }

    private data class Point(val x: BigInteger, val y: BigInteger)

    private class JacPoint(val x: BigInteger, val y: BigInteger, val z: BigInteger) {
        val isInfinity: Boolean get() = z.signum() == 0
    }

    private fun liftX(x: BigInteger): Point? {
        if (x >= P) return null
        val ySq = x.modPow(THREE, P).add(SEVEN).mod(P)
        val y = ySq.modPow(SQRT_EXP, P)
        if (y.multiply(y).mod(P) != ySq) return null
        val evenY = if (y.testBit(0)) P.subtract(y) else y
        return Point(x, evenY)
    }

    private fun doubleJacobian(a: JacPoint): JacPoint {
        if (a.isInfinity || a.y.signum() == 0) return INFINITY
        val y2 = a.y.multiply(a.y).mod(P)
        val s = a.x.multiply(y2).shiftLeft(2).mod(P)
        val m = a.x.multiply(a.x).multiply(THREE).mod(P)
        val x3 = m.multiply(m).subtract(s.shiftLeft(1)).mod(P)
        val y4 = y2.multiply(y2).mod(P)
        val y3 = m.multiply(s.subtract(x3)).subtract(y4.shiftLeft(3)).mod(P)
        val z3 = a.y.multiply(a.z).shiftLeft(1).mod(P)
        return JacPoint(x3, y3, z3)
    }

    private fun addJacobian(a: JacPoint, b: JacPoint): JacPoint {
        if (a.isInfinity) return b
        if (b.isInfinity) return a

        val z1z1 = a.z.multiply(a.z).mod(P)
        val z2z2 = b.z.multiply(b.z).mod(P)
        val u1 = a.x.multiply(z2z2).mod(P)
        val u2 = b.x.multiply(z1z1).mod(P)
        val s1 = a.y.multiply(b.z).mod(P).multiply(z2z2).mod(P)
        val s2 = b.y.multiply(a.z).mod(P).multiply(z1z1).mod(P)

        val h = u2.subtract(u1).mod(P)
        val r = s2.subtract(s1).mod(P)
        if (h.signum() == 0) {
            return if (r.signum() == 0) doubleJacobian(a) else INFINITY
        }

        val h2 = h.multiply(h).mod(P)
        val h3 = h2.multiply(h).mod(P)
        val u1h2 = u1.multiply(h2).mod(P)
        val x3 = r.multiply(r).subtract(h3).subtract(u1h2.shiftLeft(1)).mod(P)
        val y3 = r.multiply(u1h2.subtract(x3)).subtract(s1.multiply(h3)).mod(P)
        val z3 = a.z.multiply(b.z).mod(P).multiply(h).mod(P)
        return JacPoint(x3, y3, z3)
    }

    private fun multiplyJacobian(point: JacPoint, scalar: BigInteger): JacPoint {
        var result = INFINITY
        var addend = point
        var k = scalar.mod(N)
        while (k.signum() > 0) {
            if (k.testBit(0)) {
                result = addJacobian(result, addend)
            }
            k = k.shiftRight(1)
            if (k.signum() > 0) {
                addend = doubleJacobian(addend)
            }
        }
        return result
    }

    private fun taggedHash(tag: String, data: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val tagHash = md.digest(tag.toByteArray(Charsets.UTF_8))
        md.reset()
        md.update(tagHash)
        md.update(tagHash)
        return md.digest(data)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length / 2
        val out = ByteArray(len)
        var i = 0
        while (i < len) {
            out[i] = ((hexDigit(hex[i * 2]) shl 4) or hexDigit(hex[i * 2 + 1])).toByte()
            i++
        }
        return out
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> throw IllegalArgumentException("Invalid hex char: $c")
    }

    private fun bytesOf(x: BigInteger): ByteArray {
        val b = x.toByteArray()
        if (b.size == 32) return b
        val out = ByteArray(32)
        if (b.size > 32) {
            System.arraycopy(b, b.size - 32, out, 0, 32)
        } else {
            System.arraycopy(b, 0, out, 32 - b.size, b.size)
        }
        return out
    }

    companion object {
        private val ONE: BigInteger = BigInteger.ONE
        private val THREE: BigInteger = BigInteger.valueOf(3)
        private val SEVEN: BigInteger = BigInteger.valueOf(7)
        private val P: BigInteger = BigInteger.valueOf(2).pow(256)
            .subtract(BigInteger.valueOf(2).pow(32))
            .subtract(BigInteger.valueOf(977))
        private val N: BigInteger = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16)
        private val SQRT_EXP: BigInteger = P.add(ONE).shiftRight(2)
        private val INFINITY: JacPoint = JacPoint(BigInteger.ZERO, ONE, BigInteger.ZERO)
        private val G_JAC: JacPoint = JacPoint(
            x = BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16),
            y = BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16),
            z = ONE,
        )
    }
}

package com.sixcy.randooomirc.nostr.crypto

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

object Bip340 {
    private val P: BigInteger = BigInteger.valueOf(2).pow(256)
        .subtract(BigInteger.valueOf(2).pow(32))
        .subtract(BigInteger.valueOf(977))
    private val N: BigInteger = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16)
    private val SEVEN: BigInteger = BigInteger.valueOf(7)
    private val G: Point = Point(
        x = BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16),
        y = BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16),
    )
    private val random = SecureRandom()

    private data class Point(val x: BigInteger, val y: BigInteger, val infinity: Boolean = false)

    fun generatePrivateKey(): ByteArray {
        while (true) {
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            val d = BigInteger(1, bytes)
            if (d > BigInteger.ZERO && d < N) return bytes
            bytes.fill(0)
        }
    }

    fun publicKeyXOnly(privateKey32: ByteArray): String {
        val d = normalizePrivateKey(privateKey32)
        val p = multiply(G, d)
        if (p.infinity) throw IllegalArgumentException("Kunci privat tidak valid.")
        return bytesToHex(bytesOf(p.x))
    }

    fun sharedSecretX(privateKeyHex: String, pubKeyXHex: String): ByteArray {
        val d = normalizePrivateKey(hexToBytes(privateKeyHex))
        val x = BigInteger(1, hexToBytes(pubKeyXHex.lowercase()))
        val p = liftX(x) ?: throw IllegalArgumentException("Pubkey tidak valid untuk ECDH.")
        val shared = multiply(p, d)
        if (shared.infinity) throw IllegalArgumentException("Shared secret tidak valid.")
        return bytesOf(shared.x)
    }

    fun sign(messageHashHex: String, privateKey32: ByteArray, auxRand32: ByteArray? = null): String {
        val msg = hexToBytes(messageHashHex.lowercase())
        require(msg.size == 32) { "Message hash harus 32 byte." }
        val d0 = BigInteger(1, privateKey32)
        require(d0 > BigInteger.ZERO && d0 < N) { "Kunci privat tidak valid." }

        val pFull = multiply(G, d0)
        if (pFull.infinity) throw IllegalArgumentException("Kunci privat tidak valid.")
        val d = if (pFull.y.testBit(0)) N.subtract(d0) else d0
        val px = bytesOf(pFull.x)

        val aux = auxRand32?.copyOf() ?: ByteArray(32).also { random.nextBytes(it) }
        try {
            val t = xor(bytesOf(d), taggedHash("BIP0340/aux", aux))
            val k0 = BigInteger(1, taggedHash("BIP0340/nonce", t + px + msg)).mod(N)
            require(k0 != BigInteger.ZERO) { "Nonce tidak valid." }
            val rPoint = multiply(G, k0)
            if (rPoint.infinity) throw IllegalArgumentException("Nonce R tidak valid.")
            val k = if (rPoint.y.testBit(0)) N.subtract(k0) else k0
            val e = BigInteger(1, taggedHash("BIP0340/challenge", bytesOf(rPoint.x) + px + msg)).mod(N)
            val sig = bytesOf(rPoint.x) + bytesOf(k.add(e.multiply(d)).mod(N))
            return bytesToHex(sig)
        } finally {
            aux.fill(0)
        }
    }

    private fun normalizePrivateKey(privateKey32: ByteArray): BigInteger {
        val d0 = BigInteger(1, privateKey32)
        require(d0 > BigInteger.ZERO && d0 < N) { "Kunci privat tidak valid." }
        val p = multiply(G, d0)
        return if (p.y.testBit(0)) N.subtract(d0) else d0
    }

    private fun liftX(x: BigInteger): Point? {
        if (x >= P) return null
        val ySq = x.modPow(BigInteger.valueOf(3), P).add(SEVEN).mod(P)
        val y = sqrtModP(ySq) ?: return null
        val evenY = if (y.testBit(0)) P.subtract(y) else y
        return Point(x, evenY)
    }

    private fun sqrtModP(a: BigInteger): BigInteger? {
        val y = a.modPow(P.add(BigInteger.ONE).divide(BigInteger.valueOf(4)), P)
        return if (y.multiply(y).mod(P) == a.mod(P)) y else null
    }

    private fun isOnCurve(p: Point): Boolean {
        if (p.infinity) return true
        if (p.x >= P || p.y >= P) return false
        val left = p.y.multiply(p.y).mod(P)
        val right = p.x.modPow(BigInteger.valueOf(3), P).add(SEVEN).mod(P)
        return left == right
    }

    private fun negate(p: Point): Point = if (p.infinity) p else Point(p.x, P.subtract(p.y).mod(P), false)

    private fun add(a: Point, b: Point): Point? {
        if (a.infinity) return b
        if (b.infinity) return a
        if (a.x == b.x && a.y == b.y) return doublePoint(a)
        if (a.x == b.x) return Point(BigInteger.ZERO, BigInteger.ZERO, true)
        val slope = b.y.subtract(a.y).mod(P).multiply(b.x.subtract(a.x).mod(P).modInverse(P)).mod(P)
        val x3 = slope.multiply(slope).subtract(a.x).subtract(b.x).mod(P)
        val y3 = slope.multiply(a.x.subtract(x3)).subtract(a.y).mod(P)
        val r = Point(x3, y3)
        return if (isOnCurve(r)) r else null
    }

    private fun doublePoint(a: Point): Point? {
        if (a.infinity) return a
        if (a.y.signum() == 0) return Point(BigInteger.ZERO, BigInteger.ZERO, true)
        val slope = BigInteger.valueOf(3).multiply(a.x).multiply(a.x).mod(P)
            .multiply(BigInteger.valueOf(2).multiply(a.y).mod(P).modInverse(P)).mod(P)
        val x3 = slope.multiply(slope).subtract(a.x).subtract(a.x).mod(P)
        val y3 = slope.multiply(a.x.subtract(x3)).subtract(a.y).mod(P)
        val r = Point(x3, y3)
        return if (isOnCurve(r)) r else null
    }

    private fun multiply(point: Point, scalar: BigInteger): Point {
        var result = Point(BigInteger.ZERO, BigInteger.ZERO, true)
        var addend = point
        var k = scalar.mod(N)
        while (k.signum() > 0) {
            if (k.testBit(0)) {
                result = add(result, addend) ?: return Point(BigInteger.ZERO, BigInteger.ZERO, true)
            }
            addend = doublePoint(addend) ?: return Point(BigInteger.ZERO, BigInteger.ZERO, true)
            k = k.shiftRight(1)
        }
        return result
    }

    private fun taggedHash(tag: String, data: ByteArray): ByteArray {
        val tagHash = sha256(tag.toByteArray(Charsets.UTF_8))
        return sha256(tagHash + tagHash + data)
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun xor(a: ByteArray, b: ByteArray): ByteArray = ByteArray(a.size) { i -> (a[i].toInt() xor b[i].toInt()).toByte() }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.lowercase()
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun bytesOf(x: BigInteger): ByteArray {
        val b = x.toByteArray()
        val out = ByteArray(32)
        when {
            b.size == 32 -> return b
            b.size > 32 -> System.arraycopy(b, b.size - 32, out, 0, 32)
            else -> System.arraycopy(b, 0, out, 32 - b.size, b.size)
        }
        return out
    }

    private fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
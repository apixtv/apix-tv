package com.apix.theme.core

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Pure-Kotlin Ed25519 signature verification (RFC 8032, verify only).
 * Kept dependency-free so Android (API 24+, where the platform has no Ed25519) and the JVM
 * desktop app use the identical, tested implementation. Not constant-time — it only checks
 * public data (signatures over package checksums), so timing is not a secret here.
 */
object Ed25519 {
    private val P: BigInteger = BigInteger.valueOf(2).pow(255).subtract(BigInteger.valueOf(19))
    private val L: BigInteger = BigInteger.valueOf(2).pow(252).add(BigInteger("27742317777372353535851937790883648493"))
    private val D: BigInteger = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
    private val I: BigInteger = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).divide(BigInteger.valueOf(4)), P)
    private val D2 = D.shiftLeft(1).mod(P)

    private class Pt(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private fun add(a: Pt, b: Pt): Pt {
        val aa = a.y.subtract(a.x).multiply(b.y.subtract(b.x)).mod(P)
        val bb = a.y.add(a.x).multiply(b.y.add(b.x)).mod(P)
        val c = a.t.multiply(D2).multiply(b.t).mod(P)
        val dd = a.z.shiftLeft(1).multiply(b.z).mod(P)
        val e = bb.subtract(aa); val f = dd.subtract(c); val g = dd.add(c); val h = bb.add(aa)
        return Pt(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P))
    }

    private fun mul(s: BigInteger, p: Pt): Pt {
        var q = Pt(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
        var base = p
        for (i in 0 until s.bitLength()) {
            if (s.testBit(i)) q = add(q, base)
            base = add(base, base)
        }
        return q
    }

    private fun recoverX(y: BigInteger, sign: Int): BigInteger? {
        if (y >= P) return null
        val y2 = y.multiply(y).mod(P)
        val x2 = y2.subtract(BigInteger.ONE).multiply(D.multiply(y2).add(BigInteger.ONE).modInverse(P)).mod(P)
        if (x2.signum() == 0) return if (sign == 1) null else BigInteger.ZERO
        var x = x2.modPow(P.add(BigInteger.valueOf(3)).divide(BigInteger.valueOf(8)), P)
        if (x.multiply(x).subtract(x2).mod(P).signum() != 0) x = x.multiply(I).mod(P)
        if (x.multiply(x).subtract(x2).mod(P).signum() != 0) return null
        if (x.testBit(0) != (sign == 1)) x = P.subtract(x)
        return x
    }

    private fun le(b: ByteArray): BigInteger = BigInteger(1, b.reversedArray())

    private fun decode(b: ByteArray): Pt? {
        if (b.size != 32) return null
        val sign = (b[31].toInt() ushr 7) and 1
        val yb = b.copyOf(); yb[31] = (yb[31].toInt() and 0x7f).toByte()
        val y = le(yb)
        val x = recoverX(y, sign) ?: return null
        return Pt(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    private val B: Pt by lazy {
        val y = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
        val x = recoverX(y, 0)!!
        Pt(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    private fun same(a: Pt, b: Pt) =
        a.x.multiply(b.z).subtract(b.x.multiply(a.z)).mod(P).signum() == 0 &&
            a.y.multiply(b.z).subtract(b.y.multiply(a.z)).mod(P).signum() == 0

    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean = try {
        if (publicKey.size != 32 || signature.size != 64) false else {
            val a = decode(publicKey); val r = decode(signature.copyOfRange(0, 32))
            val s = le(signature.copyOfRange(32, 64))
            if (a == null || r == null || s >= L) false else {
                val h = MessageDigest.getInstance("SHA-512").apply {
                    update(signature, 0, 32); update(publicKey); update(message)
                }.digest()
                val k = le(h).mod(L)
                same(mul(s, B), add(r, mul(k, a)))
            }
        }
    } catch (_: Exception) { false }

    fun hex(s: String): ByteArray {
        val c = s.trim().lowercase()
        require(c.length % 2 == 0 && c.all { it in '0'..'9' || it in 'a'..'f' }) { "bad hex" }
        return ByteArray(c.length / 2) { c.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

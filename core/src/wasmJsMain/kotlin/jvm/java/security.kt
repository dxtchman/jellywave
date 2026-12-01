package java.security

import okio.Buffer

/** MD5, SHA-1, SHA-256 and SHA-512 from okio. */
class MessageDigest private constructor(private val algorithm: String) {
    private val buf = Buffer()
    fun update(b: ByteArray) { buf.write(b) }
    fun update(b: ByteArray, off: Int, len: Int) { buf.write(b, off, len) }
    fun update(b: Byte) { buf.writeByte(b.toInt()) }
    fun digest(): ByteArray {
        val bs = buf.readByteString()
        return when (algorithm) {
            "MD5" -> bs.md5()
            "SHA-1", "SHA1" -> bs.sha1()
            "SHA-256", "SHA256" -> bs.sha256()
            "SHA-512", "SHA512" -> bs.sha512()
            else -> throw NoSuchAlgorithmException(algorithm)
        }.toByteArray()
    }
    fun digest(b: ByteArray): ByteArray { update(b); return digest() }
    fun reset() { buf.clear() }
    fun getAlgorithm() = algorithm
    companion object {
        fun getInstance(algorithm: String): MessageDigest {
            val a = algorithm.uppercase()
            if (a !in setOf("MD5", "SHA-1", "SHA1", "SHA-256", "SHA256", "SHA-512", "SHA512")) throw NoSuchAlgorithmException(algorithm)
            return MessageDigest(a)
        }
    }
}

open class GeneralSecurityException(message: String? = null) : Exception(message)
class NoSuchAlgorithmException(message: String? = null) : GeneralSecurityException(message)

private fun jsRandomByte(): Int = js("(typeof crypto !== 'undefined' && crypto.getRandomValues) ? crypto.getRandomValues(new Uint8Array(1))[0] : Math.floor(Math.random() * 256)")

/** Random bytes from the browser's crypto. */
class SecureRandom {
    fun nextBytes(b: ByteArray) { for (i in b.indices) b[i] = jsRandomByte().toByte() }
    fun nextInt(): Int { var v = 0; repeat(4) { v = (v shl 8) or jsRandomByte() }; return v }
    fun nextInt(bound: Int): Int = ((nextInt().toLong() and 0xFFFFFFFFL) % bound).toInt()
    fun nextLong(): Long = (nextInt().toLong() shl 32) or (nextInt().toLong() and 0xFFFFFFFFL)
    fun nextDouble(): Double = (nextLong() ushr 11) * (1.0 / (1L shl 53))
    fun nextBoolean() = jsRandomByte() and 1 == 1
}

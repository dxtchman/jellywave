package java.nio

class ByteOrder private constructor(private val name: String) {
    override fun toString() = name
    companion object {
        val BIG_ENDIAN = ByteOrder("BIG_ENDIAN")
        val LITTLE_ENDIAN = ByteOrder("LITTLE_ENDIAN")
        fun nativeOrder() = LITTLE_ENDIAN
    }
}

class BufferUnderflowException : RuntimeException()
class BufferOverflowException : RuntimeException()

abstract class Buffer(protected var cap: Int) {
    protected var pos = 0
    protected var lim = cap
    protected var mrk = -1
    fun capacity() = cap
    fun position() = pos
    open fun position(p: Int): Buffer { pos = p; return this }
    fun limit() = lim
    open fun limit(l: Int): Buffer { lim = l; if (pos > l) pos = l; return this }
    fun remaining() = lim - pos
    fun hasRemaining() = pos < lim
    open fun clear(): Buffer { pos = 0; lim = cap; mrk = -1; return this }
    open fun flip(): Buffer { lim = pos; pos = 0; mrk = -1; return this }
    open fun rewind(): Buffer { pos = 0; mrk = -1; return this }
    open fun mark(): Buffer { mrk = pos; return this }
    open fun reset(): Buffer { pos = mrk; return this }
}

/** Bytes with ordered reads and writes of numbers (what the voice and audio code needs). */
class ByteBuffer private constructor(private val a: ByteArray, private val off: Int, size: Int) : Buffer(size) {
    private var order = ByteOrder.BIG_ENDIAN
    private val le get() = order == ByteOrder.LITTLE_ENDIAN

    fun order() = order
    fun order(o: ByteOrder): ByteBuffer { order = o; return this }
    fun array(): ByteArray = a
    fun arrayOffset() = off
    fun hasArray() = true

    private fun idx(i: Int): Int { if (i < 0 || i >= lim) throw IndexOutOfBoundsException(); return off + i }
    private fun next(n: Int): Int { if (pos + n > lim) throw BufferUnderflowException(); val p = pos; pos += n; return p }

    fun get(): Byte = a[idx(next(1))]
    fun get(i: Int): Byte = a[idx(i)]
    fun get(dst: ByteArray): ByteBuffer = get(dst, 0, dst.size)
    fun get(dst: ByteArray, o: Int, n: Int): ByteBuffer { val p = next(n); a.copyInto(dst, o, off + p, off + p + n); return this }
    fun put(b: Byte): ByteBuffer { a[idx(next(1))] = b; return this }
    fun put(i: Int, b: Byte): ByteBuffer { a[idx(i)] = b; return this }
    fun put(src: ByteArray): ByteBuffer = put(src, 0, src.size)
    fun put(src: ByteArray, o: Int, n: Int): ByteBuffer { val p = next(n); src.copyInto(a, off + p, o, o + n); return this }
    fun put(src: ByteBuffer): ByteBuffer { val n = src.remaining(); val tmp = ByteArray(n); src.get(tmp); return put(tmp) }

    private fun readN(i: Int, n: Int): Long {
        var v = 0L
        for (k in 0 until n) {
            val b = a[idx(i + k)].toLong() and 0xFF
            v = if (le) v or (b shl (8 * k)) else (v shl 8) or b
        }
        return v
    }
    private fun writeN(i: Int, n: Int, v: Long) {
        for (k in 0 until n) {
            val shift = if (le) 8 * k else 8 * (n - 1 - k)
            a[idx(i + k)] = (v shr shift).toByte()
        }
    }

    fun getShort(): Short = readN(next(2), 2).toShort()
    fun getShort(i: Int): Short = readN(i, 2).toShort()
    fun getChar(): Char = readN(next(2), 2).toInt().toChar()
    fun getInt(): Int = readN(next(4), 4).toInt()
    fun getInt(i: Int): Int = readN(i, 4).toInt()
    fun getLong(): Long = readN(next(8), 8)
    fun getLong(i: Int): Long = readN(i, 8)
    fun getFloat(): Float = Float.fromBits(getInt())
    fun getFloat(i: Int): Float = Float.fromBits(getInt(i))
    fun getDouble(): Double = Double.fromBits(getLong())
    fun putShort(v: Short): ByteBuffer { writeN(next(2), 2, v.toLong()); return this }
    fun putShort(i: Int, v: Short): ByteBuffer { writeN(i, 2, v.toLong()); return this }
    fun putChar(v: Char): ByteBuffer { writeN(next(2), 2, v.code.toLong()); return this }
    fun putInt(v: Int): ByteBuffer { writeN(next(4), 4, v.toLong()); return this }
    fun putInt(i: Int, v: Int): ByteBuffer { writeN(i, 4, v.toLong()); return this }
    fun putLong(v: Long): ByteBuffer { writeN(next(8), 8, v); return this }
    fun putFloat(v: Float): ByteBuffer = putInt(v.toBits())
    fun putFloat(i: Int, v: Float): ByteBuffer = putInt(i, v.toBits())
    fun putDouble(v: Double): ByteBuffer = putLong(v.toBits())

    fun slice(): ByteBuffer = ByteBuffer(a, off + pos, remaining()).order(order)
    fun duplicate(): ByteBuffer = ByteBuffer(a, off, cap).also { it.pos = pos; it.lim = lim }.order(order)

    /** The remaining bytes as 16-bit numbers (a copy: writes to it don't reach these bytes). */
    fun asShortBuffer(): ShortBuffer {
        val n = remaining() / 2
        val out = ShortArray(n) { readN(pos + it * 2, 2).toShort() }
        return ShortBuffer.wrap(out)
    }
    fun asFloatBuffer(): FloatBuffer {
        val n = remaining() / 4
        return FloatBuffer.wrap(FloatArray(n) { Float.fromBits(readN(pos + it * 4, 4).toInt()) })
    }
    fun asIntBuffer(): IntBuffer {
        val n = remaining() / 4
        return IntBuffer.wrap(IntArray(n) { readN(pos + it * 4, 4).toInt() })
    }

    override fun position(p: Int): ByteBuffer { super.position(p); return this }
    override fun limit(l: Int): ByteBuffer { super.limit(l); return this }
    override fun clear(): ByteBuffer { super.clear(); return this }
    override fun flip(): ByteBuffer { super.flip(); return this }
    override fun rewind(): ByteBuffer { super.rewind(); return this }

    companion object {
        fun allocate(n: Int) = ByteBuffer(ByteArray(n), 0, n)
        fun allocateDirect(n: Int) = allocate(n)
        fun wrap(a: ByteArray) = ByteBuffer(a, 0, a.size)
        fun wrap(a: ByteArray, off: Int, len: Int) = ByteBuffer(a, 0, a.size).also { it.pos = off; it.lim = off + len }
    }
}

class ShortBuffer private constructor(private val a: ShortArray) : Buffer(a.size) {
    fun array() = a
    fun arrayOffset() = 0
    fun hasArray() = true
    fun get(): Short { if (pos >= lim) throw BufferUnderflowException(); return a[pos++] }
    fun get(i: Int): Short = a[i]
    fun get(dst: ShortArray): ShortBuffer = get(dst, 0, dst.size)
    fun get(dst: ShortArray, o: Int, n: Int): ShortBuffer { if (pos + n > lim) throw BufferUnderflowException(); a.copyInto(dst, o, pos, pos + n); pos += n; return this }
    fun put(v: Short): ShortBuffer { if (pos >= lim) throw BufferOverflowException(); a[pos++] = v; return this }
    fun put(i: Int, v: Short): ShortBuffer { a[i] = v; return this }
    fun put(src: ShortArray): ShortBuffer = put(src, 0, src.size)
    fun put(src: ShortArray, o: Int, n: Int): ShortBuffer { if (pos + n > lim) throw BufferOverflowException(); src.copyInto(a, pos, o, o + n); pos += n; return this }
    override fun position(p: Int): ShortBuffer { super.position(p); return this }
    override fun limit(l: Int): ShortBuffer { super.limit(l); return this }
    override fun clear(): ShortBuffer { super.clear(); return this }
    override fun flip(): ShortBuffer { super.flip(); return this }
    override fun rewind(): ShortBuffer { super.rewind(); return this }
    fun duplicate(): ShortBuffer = ShortBuffer(a).also { it.pos = pos; it.lim = lim }
    companion object {
        fun allocate(n: Int) = ShortBuffer(ShortArray(n))
        fun wrap(a: ShortArray) = ShortBuffer(a)
    }
}

class FloatBuffer private constructor(private val a: FloatArray) : Buffer(a.size) {
    fun array() = a
    fun get(): Float = a[pos++]
    fun get(i: Int): Float = a[i]
    fun get(dst: FloatArray): FloatBuffer { a.copyInto(dst, 0, pos, pos + dst.size); pos += dst.size; return this }
    fun put(v: Float): FloatBuffer { a[pos++] = v; return this }
    fun put(i: Int, v: Float): FloatBuffer { a[i] = v; return this }
    fun put(src: FloatArray): FloatBuffer { src.copyInto(a, pos); pos += src.size; return this }
    override fun flip(): FloatBuffer { super.flip(); return this }
    override fun clear(): FloatBuffer { super.clear(); return this }
    companion object {
        fun allocate(n: Int) = FloatBuffer(FloatArray(n))
        fun wrap(a: FloatArray) = FloatBuffer(a)
    }
}

class IntBuffer private constructor(private val a: IntArray) : Buffer(a.size) {
    fun array() = a
    fun get(): Int = a[pos++]
    fun get(i: Int): Int = a[i]
    fun put(v: Int): IntBuffer { a[pos++] = v; return this }
    companion object {
        fun allocate(n: Int) = IntBuffer(IntArray(n))
        fun wrap(a: IntArray) = IntBuffer(a)
    }
}

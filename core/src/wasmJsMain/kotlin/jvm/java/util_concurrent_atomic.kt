package java.util.concurrent.atomic

/* One thread: the atomics are plain values. */

class AtomicInteger(private var v: Int = 0) : Number() {
    fun get() = v
    fun set(x: Int) { v = x }
    fun lazySet(x: Int) { v = x }
    fun getAndSet(x: Int): Int { val o = v; v = x; return o }
    fun incrementAndGet() = ++v
    fun decrementAndGet() = --v
    fun getAndIncrement() = v++
    fun getAndDecrement() = v--
    fun addAndGet(d: Int): Int { v += d; return v }
    fun getAndAdd(d: Int): Int { val o = v; v += d; return o }
    fun compareAndSet(expect: Int, update: Int): Boolean = if (v == expect) { v = update; true } else false
    fun updateAndGet(f: (Int) -> Int): Int { v = f(v); return v }
    fun getAndUpdate(f: (Int) -> Int): Int { val o = v; v = f(v); return o }
    override fun toByte() = v.toByte()
    override fun toDouble() = v.toDouble()
    override fun toFloat() = v.toFloat()
    override fun toInt() = v
    override fun toLong() = v.toLong()
    override fun toShort() = v.toShort()
    override fun toString() = v.toString()
}

class AtomicLong(private var v: Long = 0) : Number() {
    fun get() = v
    fun set(x: Long) { v = x }
    fun getAndSet(x: Long): Long { val o = v; v = x; return o }
    fun incrementAndGet() = ++v
    fun decrementAndGet() = --v
    fun getAndIncrement() = v++
    fun addAndGet(d: Long): Long { v += d; return v }
    fun getAndAdd(d: Long): Long { val o = v; v += d; return o }
    fun compareAndSet(expect: Long, update: Long): Boolean = if (v == expect) { v = update; true } else false
    fun updateAndGet(f: (Long) -> Long): Long { v = f(v); return v }
    override fun toByte() = v.toByte()
    override fun toDouble() = v.toDouble()
    override fun toFloat() = v.toFloat()
    override fun toInt() = v.toInt()
    override fun toLong() = v
    override fun toShort() = v.toShort()
    override fun toString() = v.toString()
}

class AtomicBoolean(private var v: Boolean = false) {
    fun get() = v
    fun set(x: Boolean) { v = x }
    fun getAndSet(x: Boolean): Boolean { val o = v; v = x; return o }
    fun compareAndSet(expect: Boolean, update: Boolean): Boolean = if (v == expect) { v = update; true } else false
    override fun toString() = v.toString()
}

class AtomicReference<V>(private var v: V) {
    fun get(): V = v
    fun set(x: V) { v = x }
    fun getAndSet(x: V): V { val o = v; v = x; return o }
    fun compareAndSet(expect: V, update: V): Boolean = if (v === expect) { v = update; true } else false
    fun updateAndGet(f: (V) -> V): V { v = f(v); return v }
    fun getAndUpdate(f: (V) -> V): V { val o = v; v = f(v); return o }
    override fun toString() = v.toString()
}

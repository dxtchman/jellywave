package org.json

/*
 * org.json for the browser, behaving like the version the PC app uses (stleary 20240303): opt* fall back to a
 * default for missing or null values, get* throw JSONException when the value isn't there or isn't that type, put
 * with null removes the key, and numbers print without a trailing ".0".
 */

class JSONException(message: String?, cause: Throwable? = null) : RuntimeException(message, cause)

private fun jsNum(d: Double): String = js("String(d)")

// ---------------------------------------------------------------- the browser's own JSON reader

private fun jsParse(s: String): JsAny? = js("JSON.parse(s)")
/** 0 null, 1 string, 2 number, 3 boolean, 4 array, 5 object. */
private fun jsKind(v: JsAny?): Int = js("(v === null || v === undefined) ? 0 : typeof v === 'string' ? 1 : typeof v === 'number' ? 2 : typeof v === 'boolean' ? 3 : Array.isArray(v) ? 4 : 5")
private fun jsGet(o: JsAny, k: String): JsAny? = js("o[k]")
private fun jsHasKey(o: JsAny, k: String): Boolean = js("Object.prototype.hasOwnProperty.call(o, k)")
private fun jsKeyList(o: JsAny): String = js("Object.keys(o).join('\\u0001')")
private fun jsKeyCount(o: JsAny): Int = js("Object.keys(o).length")
private fun jsLength(a: JsAny): Int = js("a.length")
private fun jsAt(a: JsAny, i: Int): JsAny? = js("a[i]")
private fun jsAsString(v: JsAny): String = js("v")
private fun jsAsNumber(v: JsAny): Double = js("v")
private fun jsAsBoolean(v: JsAny): Boolean = js("v")
private fun jsIsSafeInt(v: JsAny): Boolean = js("Number.isSafeInteger(v)")
private fun jsStringify(v: JsAny): String = js("JSON.stringify(v)")

/** A value the browser's JSON reader gave, as org.json would hold it. */
internal fun fromJs(v: JsAny?): Any = when (jsKind(v)) {
    1 -> jsAsString(v!!)
    2 -> {
        val d = jsAsNumber(v!!)
        if (jsIsSafeInt(v)) { if (d >= Int.MIN_VALUE && d <= Int.MAX_VALUE) d.toInt() else d.toLong() } else d
    }
    3 -> jsAsBoolean(v!!)
    4 -> JSONArray(JsBacked(v!!))
    5 -> JSONObject(JsBacked(v!!))
    else -> JSONObject.NULL
}

/** A JSON object or array still in the browser's hands: fields are converted only when asked for. */
internal class JsBacked(val v: JsAny)

/** The browser's parse of [s], or null when it isn't strict JSON (then the lenient reader below takes it). */
internal fun browserParse(s: String): JsAny? = try { jsParse(s) } catch (e: Throwable) { null }

internal object Json {
    fun numberToString(n: Number): String = when (n) {
        is Double -> { if (n.isNaN() || n.isInfinite()) throw JSONException("JSON does not allow non-finite numbers."); jsNum(n) }
        is Float -> { if (n.isNaN() || n.isInfinite()) throw JSONException("JSON does not allow non-finite numbers."); jsNum(n.toDouble()) }
        else -> n.toString()
    }

    fun quote(s: String, sb: StringBuilder) {
        sb.append('"')
        // Most strings need no escaping: copied in one go (a character at a time made saving a big library slow).
        var plain = true
        for (c in s) {
            if (c < ' ' || c == '"' || c == '\\' || c == '/' || c in '\u0080'..'\u009f' || c in '\u2000'..'\u20ff') { plain = false; break }
        }
        if (plain) { sb.append(s).append('"'); return }
        var prev = ' '
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '/' -> { if (prev == '<') sb.append('\\'); sb.append('/') }
                '\b' -> sb.append("\\b")
                '\t' -> sb.append("\\t")
                '\n' -> sb.append("\\n")
                '\u000C' -> sb.append("\\f")
                '\r' -> sb.append("\\r")
                else -> if (c < ' ' || c in '\u0080'..'\u009f' || c in ' '..'⃿') {
                    sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                } else sb.append(c)
            }
            prev = c
        }
        sb.append('"')
    }

    fun wrap(v: Any?): Any? = when (v) {
        null -> null
        JSONObject.NULL -> JSONObject.NULL
        is JSONObject, is JSONArray, is String, is Boolean, is Number -> v
        is Char -> v.toString()
        is Map<*, *> -> JSONObject(v)
        is Collection<*> -> JSONArray(v)
        is Array<*> -> JSONArray(v.toList())
        is IntArray -> JSONArray(v.toList())
        is LongArray -> JSONArray(v.toList())
        is DoubleArray -> JSONArray(v.toList())
        is FloatArray -> JSONArray(v.toList())
        is BooleanArray -> JSONArray(v.toList())
        is Enum<*> -> v.name
        else -> v.toString()
    }

    fun write(v: Any?, sb: StringBuilder, indent: Int, level: Int) {
        when (v) {
            null, JSONObject.NULL -> sb.append("null")
            is JSONObject -> v.write(sb, indent, level)
            is JSONArray -> v.write(sb, indent, level)
            is String -> quote(v, sb)
            is Number -> sb.append(numberToString(v))
            is Boolean -> sb.append(v.toString())
            else -> quote(v.toString(), sb)
        }
    }

    fun newline(sb: StringBuilder, indent: Int, level: Int) {
        if (indent > 0) { sb.append('\n'); repeat(indent * level) { sb.append(' ') } }
    }

    fun toInt(v: Any?): Int? = when (v) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull() ?: v.trim().toDoubleOrNull()?.toInt()
        else -> null
    }
    fun toLong(v: Any?): Long? = when (v) {
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull() ?: v.trim().toDoubleOrNull()?.toLong()
        else -> null
    }
    fun toDouble(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }
    fun toBoolean(v: Any?): Boolean? = when {
        v is Boolean -> v
        v is String && v.equals("true", true) -> true
        v is String && v.equals("false", true) -> false
        else -> null
    }
}

/** Reads JSON text (also accepts what org.json does: single quotes, unquoted keys and words, trailing commas). */
class JSONTokener(private val s: String) {
    private var i = 0

    fun more() = i < s.length

    private fun skip() {
        while (i < s.length) {
            val c = s[i]
            if (c.isWhitespace()) { i++; continue }
            if (c == '/' && i + 1 < s.length && s[i + 1] == '/') { while (i < s.length && s[i] != '\n') i++; continue }
            if (c == '/' && i + 1 < s.length && s[i + 1] == '*') { val e = s.indexOf("*/", i + 2); i = if (e < 0) s.length else e + 2; continue }
            if (c == '#') { while (i < s.length && s[i] != '\n') i++; continue }
            break
        }
    }

    fun syntaxError(message: String) = JSONException("$message at $i [character ${i + 1} line 1]")

    fun nextClean(): Char { skip(); return if (i < s.length) s[i++] else 0.toChar() }
    fun back() { if (i > 0) i-- }

    fun nextValue(): Any {
        val c = nextClean()
        when (c) {
            '{' -> { back(); return JSONObject(this) }
            '[' -> { back(); return JSONArray(this) }
            '"', '\'' -> return nextString(c)
        }
        back()
        val start = i
        while (i < s.length && s[i] !in ",:]}/\\\"[{;=#" && !s[i].isWhitespace()) i++
        val word = s.substring(start, i).trim()
        if (word.isEmpty()) throw syntaxError("Missing value")
        return stringToValue(word)
    }

    fun nextString(quote: Char): String {
        val sb = StringBuilder()
        while (true) {
            if (i >= s.length) throw syntaxError("Unterminated string")
            val c = s[i++]
            when (c) {
                quote -> return sb.toString()
                '\n', '\r' -> throw syntaxError("Unterminated string")
                '\\' -> {
                    if (i >= s.length) throw syntaxError("Illegal escape.")
                    when (val e = s[i++]) {
                        'b' -> sb.append('\b'); 't' -> sb.append('\t'); 'n' -> sb.append('\n'); 'f' -> sb.append('\u000C'); 'r' -> sb.append('\r')
                        'u' -> {
                            if (i + 4 > s.length) throw syntaxError("Illegal escape.")
                            sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw syntaxError("Illegal escape."))
                            i += 4
                        }
                        '"', '\'', '\\', '/' -> sb.append(e)
                        else -> throw syntaxError("Illegal escape.")
                    }
                }
                else -> sb.append(c)
            }
        }
    }

    companion object {
        fun stringToValue(word: String): Any {
            if (word.isEmpty()) return word
            if (word.equals("true", true)) return true
            if (word.equals("false", true)) return false
            if (word.equals("null", true)) return JSONObject.NULL
            val c = word[0]
            if (c in '0'..'9' || c == '-') {
                if (word.any { it == '.' || it == 'e' || it == 'E' } || word == "-0") {
                    word.toDoubleOrNull()?.let { return it }
                } else {
                    word.toIntOrNull()?.let { return it }
                    word.toLongOrNull()?.let { return it }
                    word.toDoubleOrNull()?.let { return it }
                }
            }
            return word
        }
    }
}

class JSONObject() {
    private val map = LinkedHashMap<String, Any>()
    /** Still the browser's object: fields come over from it as they're read (into [map]); null once all are here. */
    private var js: JsAny? = null
    private var fetched: HashSet<String>? = null

    internal constructor(b: JsBacked) : this() { js = b.v; fetched = HashSet() }

    /** Fast: the browser reads it (strict JSON); anything else goes through the lenient reader. */
    constructor(source: String) : this() {
        val t = source.trimStart()
        val parsed = if (t.startsWith("{")) browserParse(source) else null
        if (parsed != null && jsKind(parsed) == 5) { js = parsed; fetched = HashSet() }
        else readFrom(JSONTokener(source))
    }

    /** The value of [key] from the browser's object, brought over once. */
    private fun pull(key: String) {
        val o = js ?: return
        val f = fetched!!
        if (key in f) return
        f += key
        if (jsHasKey(o, key)) map[key] = fromJs(jsGet(o, key)) else map.remove(key)
    }

    /** Everything over from the browser's object (before writing, or listing the keys). */
    private fun pullAll() {
        val o = js ?: return
        val keys = jsKeyList(o)
        if (keys.isNotEmpty()) for (k in keys.split('\u0001')) pull(k)
        js = null
        fetched = null
    }

    constructor(m: Map<*, *>?) : this() {
        m?.forEach { (k, v) -> if (v != null) map[k.toString()] = Json.wrap(v)!! }
    }

    constructor(x: JSONTokener) : this() { readFrom(x) }

    private fun readFrom(x: JSONTokener) {
        if (x.nextClean() != '{') throw x.syntaxError("A JSONObject text must begin with '{'")
        while (true) {
            when (x.nextClean()) {
                0.toChar() -> throw x.syntaxError("A JSONObject text must end with '}'")
                '}' -> return
                else -> {
                    x.back()
                    val key = x.nextValue().toString()
                    if (x.nextClean() != ':') throw x.syntaxError("Expected a ':' after a key")
                    val v = x.nextValue()
                    if (map.containsKey(key)) throw JSONException("Duplicate key \"$key\"")
                    map[key] = v
                    when (x.nextClean()) {
                        ';', ',' -> { if (x.nextClean() == '}') return; x.back() }
                        '}' -> return
                        else -> throw x.syntaxError("Expected a ',' or '}'")
                    }
                }
            }
        }
    }

    constructor(o: JSONObject, names: Array<String>) : this() { for (n in names) o.opt(n)?.let { map[n] = it } }

    // ---------------------------------------------------------------- reading

    /** The value for [key], from the browser's object if it's still there. */
    private fun v(key: String): Any? { if (js != null) pull(key); return map[key] }

    fun opt(key: String?): Any? = if (key == null) null else v(key)
    fun has(key: String) = js?.let { jsHasKey(it, key) } ?: map.containsKey(key)
    fun isNull(key: String) = v(key).let { it == null || it == NULL }
    fun length() = js?.let { jsKeyCount(it) } ?: map.size
    fun isEmpty() = length() == 0
    fun keys(): MutableIterator<String> { pullAll(); return map.keys.toMutableList().iterator() }
    fun keySet(): MutableSet<String> { pullAll(); return map.keys }
    fun names(): JSONArray? { pullAll(); return if (map.isEmpty()) null else JSONArray(map.keys.toList()) }
    fun toMap(): Map<String, Any?> = run { pullAll(); map }.mapValues { (_, v) -> when (v) { is JSONObject -> v.toMap(); is JSONArray -> v.toList(); NULL -> null; else -> v } }

    private fun wrong(key: String, type: String): JSONException = JSONException("JSONObject[\"$key\"] is not a $type (${v(key)?.let { it::class.simpleName }} : ${v(key)}).")

    fun get(key: String): Any = v(key) ?: throw JSONException("JSONObject[\"$key\"] not found.")
    fun getString(key: String): String = get(key).let { it as? String ?: throw wrong(key, "string") }
    fun getInt(key: String): Int = Json.toInt(get(key)) ?: throw wrong(key, "int")
    fun getLong(key: String): Long = Json.toLong(get(key)) ?: throw wrong(key, "long")
    fun getDouble(key: String): Double = Json.toDouble(get(key)) ?: throw wrong(key, "double")
    fun getFloat(key: String): Float = getDouble(key).toFloat()
    fun getNumber(key: String): Number = get(key).let { it as? Number ?: Json.toDouble(it) ?: throw wrong(key, "number") }
    fun getBoolean(key: String): Boolean = Json.toBoolean(get(key)) ?: throw wrong(key, "Boolean")
    fun getJSONObject(key: String): JSONObject = get(key).let { it as? JSONObject ?: throw wrong(key, "JSONObject") }
    fun getJSONArray(key: String): JSONArray = get(key).let { it as? JSONArray ?: throw wrong(key, "JSONArray") }

    fun optString(key: String): String = optString(key, "")
    fun optString(key: String, defaultValue: String?): String = v(key).let { if (it == null || it == NULL) defaultValue ?: "" else it.toString() }
    fun optInt(key: String): Int = optInt(key, 0)
    fun optInt(key: String, defaultValue: Int): Int = Json.toInt(v(key)) ?: defaultValue
    fun optLong(key: String): Long = optLong(key, 0L)
    fun optLong(key: String, defaultValue: Long): Long = Json.toLong(v(key)) ?: defaultValue
    fun optDouble(key: String): Double = optDouble(key, Double.NaN)
    fun optDouble(key: String, defaultValue: Double): Double = Json.toDouble(v(key)) ?: defaultValue
    fun optFloat(key: String): Float = optDouble(key, Double.NaN).toFloat()
    fun optFloat(key: String, defaultValue: Float): Float = Json.toDouble(v(key))?.toFloat() ?: defaultValue
    fun optBoolean(key: String): Boolean = optBoolean(key, false)
    fun optBoolean(key: String, defaultValue: Boolean): Boolean = Json.toBoolean(v(key)) ?: defaultValue
    fun optNumber(key: String): Number? = v(key).let { it as? Number ?: Json.toDouble(it) }
    fun optJSONObject(key: String): JSONObject? = v(key) as? JSONObject
    fun optJSONArray(key: String): JSONArray? = v(key) as? JSONArray

    // ---------------------------------------------------------------- writing

    fun put(key: String, value: Any?): JSONObject { pullAll(); val w = Json.wrap(value); if (w == null) map.remove(key) else map[key] = w; return this }
    fun put(key: String, value: Boolean): JSONObject { pullAll(); map[key] = value; return this }
    fun put(key: String, value: Int): JSONObject { pullAll(); map[key] = value; return this }
    fun put(key: String, value: Long): JSONObject { pullAll(); map[key] = value; return this }
    fun put(key: String, value: Double): JSONObject { pullAll(); if (value.isNaN() || value.isInfinite()) throw JSONException("JSON does not allow non-finite numbers."); map[key] = value; return this }
    fun put(key: String, value: Float): JSONObject { pullAll(); if (value.isNaN() || value.isInfinite()) throw JSONException("JSON does not allow non-finite numbers."); map[key] = value; return this }
    fun put(key: String, value: Collection<*>?): JSONObject = put(key, value?.let { JSONArray(it) } as Any?)
    fun put(key: String, value: Map<*, *>?): JSONObject = put(key, value?.let { JSONObject(it) } as Any?)
    fun putOpt(key: String?, value: Any?): JSONObject { if (key != null && value != null) put(key, value); return this }
    fun putOnce(key: String?, value: Any?): JSONObject {
        if (key != null && value != null) { if (map.containsKey(key)) throw JSONException("Duplicate key \"$key\""); put(key, value) }
        return this
    }
    fun accumulate(key: String, value: Any?): JSONObject {
        pullAll()
        val old = map[key]
        when {
            old == null -> put(key, if (value is JSONArray) JSONArray().put(value) else value)
            old is JSONArray -> old.put(value)
            else -> map[key] = JSONArray().put(old).put(value)
        }
        return this
    }
    fun append(key: String, value: Any?): JSONObject {
        pullAll()
        val old = map[key]
        when (old) {
            null -> map[key] = JSONArray().put(value)
            is JSONArray -> old.put(value)
            else -> throw wrong(key, "JSONArray")
        }
        return this
    }
    fun increment(key: String): JSONObject {
        pullAll()
        when (val v = map[key]) {
            null -> map[key] = 1
            is Int -> map[key] = v + 1
            is Long -> map[key] = v + 1
            is Double -> map[key] = v + 1
            is Float -> map[key] = v + 1
            else -> throw JSONException("Unable to increment [$key].")
        }
        return this
    }
    fun remove(key: String): Any? { pullAll(); return map.remove(key) }
    fun clear() { js = null; fetched = null; map.clear() }
    fun similar(other: Any?): Boolean = other is JSONObject && other.toString() == toString()

    internal fun write(sb: StringBuilder, indent: Int, level: Int) {
        val o = js
        if (o != null && indent == 0 && fetched!!.isEmpty()) { sb.append(jsStringify(o)); return }
        pullAll()
        sb.append('{')
        var first = true
        for ((k, v) in map) {
            if (!first) sb.append(',')
            first = false
            Json.newline(sb, indent, level + 1)
            Json.quote(k, sb)
            sb.append(':')
            if (indent > 0) sb.append(' ')
            Json.write(v, sb, indent, level + 1)
        }
        if (!first) Json.newline(sb, indent, level)
        sb.append('}')
    }

    override fun toString(): String = StringBuilder().also { write(it, 0, 0) }.toString()
    fun toString(indentFactor: Int): String = StringBuilder().also { write(it, indentFactor, 0) }.toString()
    override fun equals(other: Any?) = other is JSONObject && run { pullAll(); other.pullAll(); other.map == map }
    override fun hashCode() = run { pullAll(); map.hashCode() }

    companion object {
        /** JSON's null: equals null, prints "null". */
        val NULL: Any = object {
            override fun equals(other: Any?) = other == null || other === this
            override fun hashCode() = 0
            override fun toString() = "null"
        }
        fun quote(s: String?): String = if (s == null) "\"\"" else StringBuilder().also { Json.quote(s, it) }.toString()
        fun numberToString(n: Number) = Json.numberToString(n)
        fun wrap(o: Any?): Any? = Json.wrap(o)
        fun stringToValue(s: String): Any = JSONTokener.stringToValue(s)
        fun getNames(o: JSONObject): Array<String>? = if (o.isEmpty()) null else o.keySet().toTypedArray()
    }
}

class JSONArray() : Iterable<Any?> {
    private val list = ArrayList<Any>()
    /** Still the browser's array: elements come over as they're read; null once all are here. */
    private var js: JsAny? = null
    private var got: Array<Any?>? = null

    internal constructor(b: JsBacked) : this() { js = b.v; got = arrayOfNulls(jsLength(b.v)) }

    /** Fast: the browser reads it (strict JSON); anything else goes through the lenient reader. */
    constructor(source: String) : this() {
        val t = source.trimStart()
        val parsed = if (t.startsWith("[")) browserParse(source) else null
        if (parsed != null && jsKind(parsed) == 4) { js = parsed; got = arrayOfNulls(jsLength(parsed)) }
        else readFrom(JSONTokener(source))
    }

    private fun at(i: Int): Any? {
        val a = js ?: return list.getOrNull(i)
        val g = got!!
        if (i < 0 || i >= g.size) return null
        return g[i] ?: fromJs(jsAt(a, i)).also { g[i] = it }
    }

    private fun pullAll() {
        val a = js ?: return
        val g = got!!
        list.clear()
        for (i in g.indices) list.add(g[i] ?: fromJs(jsAt(a, i)))
        js = null
        got = null
    }

    constructor(c: Collection<*>?) : this() { c?.forEach { list.add(Json.wrap(it) ?: JSONObject.NULL) } }

    constructor(x: JSONTokener) : this() { readFrom(x) }

    private fun readFrom(x: JSONTokener) {
        if (x.nextClean() != '[') throw x.syntaxError("A JSONArray text must start with '['")
        var c = x.nextClean()
        if (c == 0.toChar()) throw x.syntaxError("Expected a ',' or ']'")
        if (c == ']') return
        x.back()
        while (true) {
            if (x.nextClean() == ',') { x.back(); list.add(JSONObject.NULL) } else { x.back(); list.add(x.nextValue()) }
            c = x.nextClean()
            when (c) {
                ',' -> { c = x.nextClean(); if (c == ']') return; x.back() }
                ']' -> return
                else -> throw x.syntaxError("Expected a ',' or ']'")
            }
        }
    }

    constructor(array: Any?) : this() {
        when (array) {
            is Array<*> -> array.forEach { list.add(Json.wrap(it) ?: JSONObject.NULL) }
            is Collection<*> -> array.forEach { list.add(Json.wrap(it) ?: JSONObject.NULL) }
            is Iterable<*> -> array.forEach { list.add(Json.wrap(it) ?: JSONObject.NULL) }
            null -> {}
            else -> throw JSONException("JSONArray initial value should be a string or collection or array.")
        }
    }

    constructor(@Suppress("UNUSED_PARAMETER") initialCapacity: Int) : this()

    override fun iterator(): Iterator<Any?> { pullAll(); return list.iterator() }
    fun length() = got?.size ?: list.size
    fun isEmpty() = length() == 0
    fun opt(i: Int): Any? = at(i)
    fun isNull(i: Int) = opt(i).let { it == null || it == JSONObject.NULL }
    fun toList(): List<Any?> = run { pullAll(); list }.map { when (it) { is JSONObject -> it.toMap(); is JSONArray -> it.toList(); JSONObject.NULL -> null; else -> it } }

    private fun wrong(i: Int, type: String) = JSONException("JSONArray[$i] is not a $type (${opt(i)?.let { it::class.simpleName }} : ${opt(i)}).")

    fun get(i: Int): Any = opt(i) ?: throw JSONException("JSONArray[$i] not found.")
    fun getString(i: Int): String = get(i).let { it as? String ?: throw wrong(i, "String") }
    fun getInt(i: Int): Int = Json.toInt(get(i)) ?: throw wrong(i, "int")
    fun getLong(i: Int): Long = Json.toLong(get(i)) ?: throw wrong(i, "long")
    fun getDouble(i: Int): Double = Json.toDouble(get(i)) ?: throw wrong(i, "double")
    fun getFloat(i: Int): Float = getDouble(i).toFloat()
    fun getNumber(i: Int): Number = get(i).let { it as? Number ?: Json.toDouble(it) ?: throw wrong(i, "number") }
    fun getBoolean(i: Int): Boolean = Json.toBoolean(get(i)) ?: throw wrong(i, "boolean")
    fun getJSONObject(i: Int): JSONObject = get(i).let { it as? JSONObject ?: throw wrong(i, "JSONObject") }
    fun getJSONArray(i: Int): JSONArray = get(i).let { it as? JSONArray ?: throw wrong(i, "JSONArray") }

    fun optString(i: Int): String = optString(i, "")
    fun optString(i: Int, defaultValue: String?): String = opt(i).let { if (it == null || it == JSONObject.NULL) defaultValue ?: "" else it.toString() }
    fun optInt(i: Int): Int = optInt(i, 0)
    fun optInt(i: Int, defaultValue: Int): Int = Json.toInt(opt(i)) ?: defaultValue
    fun optLong(i: Int): Long = optLong(i, 0L)
    fun optLong(i: Int, defaultValue: Long): Long = Json.toLong(opt(i)) ?: defaultValue
    fun optDouble(i: Int): Double = optDouble(i, Double.NaN)
    fun optDouble(i: Int, defaultValue: Double): Double = Json.toDouble(opt(i)) ?: defaultValue
    fun optFloat(i: Int): Float = optDouble(i, Double.NaN).toFloat()
    fun optFloat(i: Int, defaultValue: Float): Float = Json.toDouble(opt(i))?.toFloat() ?: defaultValue
    fun optBoolean(i: Int): Boolean = optBoolean(i, false)
    fun optBoolean(i: Int, defaultValue: Boolean): Boolean = Json.toBoolean(opt(i)) ?: defaultValue
    fun optJSONObject(i: Int): JSONObject? = opt(i) as? JSONObject
    fun optJSONArray(i: Int): JSONArray? = opt(i) as? JSONArray

    fun put(value: Any?): JSONArray { pullAll(); list.add(Json.wrap(value) ?: JSONObject.NULL); return this }
    fun put(value: Boolean): JSONArray { pullAll(); list.add(value); return this }
    fun put(value: Int): JSONArray { pullAll(); list.add(value); return this }
    fun put(value: Long): JSONArray { pullAll(); list.add(value); return this }
    fun put(value: Double): JSONArray { pullAll(); if (value.isNaN() || value.isInfinite()) throw JSONException("JSON does not allow non-finite numbers."); list.add(value); return this }
    fun put(value: Float): JSONArray { pullAll(); if (value.isNaN() || value.isInfinite()) throw JSONException("JSON does not allow non-finite numbers."); list.add(value); return this }
    fun put(value: Collection<*>?): JSONArray = put(value?.let { JSONArray(it) } as Any?)
    fun put(value: Map<*, *>?): JSONArray = put(value?.let { JSONObject(it) } as Any?)
    fun put(i: Int, value: Any?): JSONArray {
        pullAll()
        if (i < 0) throw JSONException("JSONArray[$i] not found.")
        val w = Json.wrap(value) ?: JSONObject.NULL
        if (i < list.size) list[i] = w else { while (list.size < i) list.add(JSONObject.NULL); list.add(w) }
        return this
    }
    fun putAll(c: Collection<*>): JSONArray { pullAll(); c.forEach { put(it) }; return this }
    fun putAll(a: JSONArray): JSONArray { pullAll(); a.pullAll(); list.addAll(a.list); return this }
    fun remove(i: Int): Any? { pullAll(); return if (i in list.indices) list.removeAt(i) else null }
    fun clear() { js = null; got = null; list.clear() }
    fun join(separator: String): String = run { pullAll(); list }.joinToString(separator) { StringBuilder().also { sb -> Json.write(it, sb, 0, 0) }.toString() }
    fun similar(other: Any?): Boolean = other is JSONArray && other.toString() == toString()
    fun toJSONObject(names: JSONArray?): JSONObject? {
        if (names == null || names.isEmpty() || isEmpty()) return null
        val o = JSONObject()
        for (i in 0 until names.length()) o.put(names.getString(i), opt(i))
        return o
    }

    internal fun write(sb: StringBuilder, indent: Int, level: Int) {
        val a = js
        if (a != null && indent == 0 && got!!.all { it == null }) { sb.append(jsStringify(a)); return }
        pullAll()
        sb.append('[')
        for ((n, v) in list.withIndex()) {
            if (n > 0) sb.append(',')
            Json.newline(sb, indent, level + 1)
            Json.write(v, sb, indent, level + 1)
        }
        if (list.isNotEmpty()) Json.newline(sb, indent, level)
        sb.append(']')
    }

    override fun toString(): String = StringBuilder().also { write(it, 0, 0) }.toString()
    fun toString(indentFactor: Int): String = StringBuilder().also { write(it, indentFactor, 0) }.toString()
    override fun equals(other: Any?) = other is JSONArray && run { pullAll(); other.pullAll(); other.list == list }
    override fun hashCode() = run { pullAll(); list.hashCode() }
}

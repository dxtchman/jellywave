package com.andy.jellywave.core

import com.russhwolf.settings.Settings

/**
 * [base] with every key starting with [prefix]. Served from inside Jellyfin, Sonicwave Web shares localStorage
 * with Jellyfin's own web page, so its keys ("volume", "servers"…) mustn't meet that page's.
 */
class PrefixedSettings(private val base: Settings, private val prefix: String) : Settings {
    private fun k(key: String) = prefix + key

    override val keys: Set<String> get() = base.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
    override val size: Int get() = keys.size
    override fun clear() = keys.forEach { base.remove(k(it)) }
    override fun remove(key: String) = base.remove(k(key))
    override fun hasKey(key: String) = base.hasKey(k(key))

    override fun putInt(key: String, value: Int) = base.putInt(k(key), value)
    override fun getInt(key: String, defaultValue: Int) = base.getInt(k(key), defaultValue)
    override fun getIntOrNull(key: String) = base.getIntOrNull(k(key))
    override fun putLong(key: String, value: Long) = base.putLong(k(key), value)
    override fun getLong(key: String, defaultValue: Long) = base.getLong(k(key), defaultValue)
    override fun getLongOrNull(key: String) = base.getLongOrNull(k(key))
    override fun putString(key: String, value: String) = base.putString(k(key), value)
    override fun getString(key: String, defaultValue: String) = base.getString(k(key), defaultValue)
    override fun getStringOrNull(key: String) = base.getStringOrNull(k(key))
    override fun putFloat(key: String, value: Float) = base.putFloat(k(key), value)
    override fun getFloat(key: String, defaultValue: Float) = base.getFloat(k(key), defaultValue)
    override fun getFloatOrNull(key: String) = base.getFloatOrNull(k(key))
    override fun putDouble(key: String, value: Double) = base.putDouble(k(key), value)
    override fun getDouble(key: String, defaultValue: Double) = base.getDouble(k(key), defaultValue)
    override fun getDoubleOrNull(key: String) = base.getDoubleOrNull(k(key))
    override fun putBoolean(key: String, value: Boolean) = base.putBoolean(k(key), value)
    override fun getBoolean(key: String, defaultValue: Boolean) = base.getBoolean(k(key), defaultValue)
    override fun getBooleanOrNull(key: String) = base.getBooleanOrNull(k(key))
}

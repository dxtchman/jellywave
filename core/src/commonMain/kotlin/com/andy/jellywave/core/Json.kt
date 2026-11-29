package com.andy.jellywave.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Reading server JSON loosely: missing or null values give the default, like Android's optString/optInt. */
val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }

fun parseObj(text: String): JsonObject = (json.parseToJsonElement(text.trimStart('﻿').ifBlank { "{}" }) as? JsonObject) ?: JsonObject(emptyMap())
fun parseArr(text: String): JsonArray = (json.parseToJsonElement(text.trimStart('﻿').ifBlank { "[]" }) as? JsonArray) ?: JsonArray(emptyList())

private fun JsonObject.prim(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }

fun JsonObject.str(k: String, def: String = ""): String = prim(k)?.contentOrNull ?: def
fun JsonObject.long(k: String, def: Long = 0): Long = prim(k)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() ?: it.contentOrNull?.toLongOrNull() } ?: def
fun JsonObject.int(k: String, def: Int = 0): Int = long(k, def.toLong()).toInt()
fun JsonObject.double(k: String, def: Double = 0.0): Double = prim(k)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } ?: def
fun JsonObject.doubleOrNull(k: String): Double? = prim(k)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
fun JsonObject.bool(k: String, def: Boolean = false): Boolean = prim(k)?.let { it.booleanOrNull ?: it.contentOrNull?.toBooleanStrictOrNull() } ?: def
fun JsonObject.has(k: String): Boolean = this[k] != null && this[k] !is JsonNull
fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
fun JsonObject.arr(k: String): JsonArray = (this[k] as? JsonArray) ?: JsonArray(emptyList())
fun JsonArray.objs(): List<JsonObject> = mapNotNull { it as? JsonObject }
fun JsonArray.strings(): List<String> = mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { it.isNotBlank() }

fun JsonElement?.asObj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

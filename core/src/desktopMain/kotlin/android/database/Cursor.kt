package android.database

import java.io.Closeable

/** Desktop stand-in: one row with one text column (a picked file's name). */
interface Cursor : Closeable {
    fun moveToFirst(): Boolean
    fun getString(i: Int): String?
    fun getColumnIndex(name: String): Int = 0

    companion object {
        fun single(value: String?): Cursor = object : Cursor {
            override fun moveToFirst() = value != null
            override fun getString(i: Int) = value
            override fun close() {}
        }
    }
}

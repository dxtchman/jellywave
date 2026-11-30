package android.widget

import android.content.Context

/** Desktop stand-in: shows the message in the app's own message bar. */
class Toast private constructor(private val text: CharSequence) {
    fun show() { shower?.invoke(text.toString()) }

    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1
        /** Set by the app. */
        var shower: ((String) -> Unit)? = null
        fun makeText(ctx: Context?, text: CharSequence, length: Int) = Toast(text)
    }
}

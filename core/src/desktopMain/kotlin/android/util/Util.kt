package android.util

object Log {
    private val on = System.getenv("JELLYWAVE_LOG") != null
    fun i(tag: String, msg: String): Int { if (on) System.err.println("I/$tag: $msg"); return 0 }
    fun d(tag: String, msg: String): Int { if (on) System.err.println("D/$tag: $msg"); return 0 }
    fun w(tag: String, msg: String): Int { System.err.println("W/$tag: $msg"); return 0 }
    fun w(tag: String, msg: String, t: Throwable?): Int { System.err.println("W/$tag: $msg $t"); return 0 }
    fun e(tag: String, msg: String): Int { System.err.println("E/$tag: $msg"); return 0 }
    fun e(tag: String, msg: String, t: Throwable?): Int { System.err.println("E/$tag: $msg $t"); return 0 }
}

object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val URL_SAFE = 8

    fun encodeToString(b: ByteArray, flags: Int): String {
        var e = if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()
        if (flags and NO_PADDING != 0) e = e.withoutPadding()
        return e.encodeToString(b)
    }

    fun decode(s: String, flags: Int): ByteArray =
        (if (flags and URL_SAFE != 0) java.util.Base64.getUrlDecoder() else java.util.Base64.getMimeDecoder()).decode(s.trim())
}

object Xml {
    fun newPullParser() = org.xmlpull.v1.XmlPullParser()
}

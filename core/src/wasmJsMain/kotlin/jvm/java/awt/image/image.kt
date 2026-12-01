package java.awt.image

/** A picture kept as its PNG bytes. */
class BufferedImage(val png: ByteArray) {
    constructor(width: Int, height: Int, @Suppress("UNUSED_PARAMETER") type: Int) : this(ByteArray(0)) { w = width; h = height }
    private var w = 0
    private var h = 0
    val width: Int get() = w
    val height: Int get() = h
    fun getWidth() = w
    fun getHeight() = h
    companion object { const val TYPE_INT_ARGB = 2; const val TYPE_INT_RGB = 1 }
}

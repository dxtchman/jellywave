package javax.imageio

import java.awt.image.BufferedImage

/** Pictures stay PNG bytes in the browser. */
object ImageIO {
    fun read(input: java.io.InputStream): BufferedImage = BufferedImage(input.readBytes())
    fun read(file: java.io.File): BufferedImage = BufferedImage(file.readBytes())
    fun write(img: BufferedImage, @Suppress("UNUSED_PARAMETER") format: String, out: java.io.OutputStream): Boolean { out.write(img.png); return true }
    fun write(img: BufferedImage, @Suppress("UNUSED_PARAMETER") format: String, file: java.io.File): Boolean { file.writeBytes(img.png); return true }
}

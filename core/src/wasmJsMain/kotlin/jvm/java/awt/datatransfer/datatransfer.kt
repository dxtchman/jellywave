package java.awt.datatransfer

class DataFlavor private constructor(val name: String) {
    companion object {
        val stringFlavor = DataFlavor("text/plain")
        val imageFlavor = DataFlavor("image/png")
    }
}

interface Transferable {
    fun getTransferDataFlavors(): Array<DataFlavor>
    fun isDataFlavorSupported(flavor: DataFlavor): Boolean
    fun getTransferData(flavor: DataFlavor): Any
}

interface ClipboardOwner

class StringSelection(private val text: String) : Transferable {
    override fun getTransferDataFlavors() = arrayOf(DataFlavor.stringFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.stringFlavor
    override fun getTransferData(flavor: DataFlavor): Any = text
}

private fun jsCopyText(s: String): Unit = js("{ try { navigator.clipboard.writeText(s).catch(function(){}); } catch (e) {} }")
private fun jsCopyPng(latin1: String): Unit = js(
    """{ try {
        var b = new Uint8Array(latin1.length); for (var i = 0; i < latin1.length; i++) b[i] = latin1.charCodeAt(i) & 255;
        navigator.clipboard.write([new ClipboardItem({ 'image/png': new Blob([b], { type: 'image/png' }) })]).catch(function(){});
    } catch (e) {} }"""
)

/** The browser's clipboard (it may ask, or refuse outside a click). */
class Clipboard {
    fun setContents(t: Transferable, @Suppress("UNUSED_PARAMETER") owner: ClipboardOwner?) {
        when {
            t.isDataFlavorSupported(DataFlavor.imageFlavor) -> {
                val img = t.getTransferData(DataFlavor.imageFlavor) as? java.awt.image.BufferedImage ?: return
                val sb = StringBuilder(img.png.size)
                for (x in img.png) sb.append((x.toInt() and 0xFF).toChar())
                jsCopyPng(sb.toString())
            }
            t.isDataFlavorSupported(DataFlavor.stringFlavor) -> jsCopyText(t.getTransferData(DataFlavor.stringFlavor).toString())
        }
    }
    fun getContents(@Suppress("UNUSED_PARAMETER") requestor: Any?): Transferable? = null
}

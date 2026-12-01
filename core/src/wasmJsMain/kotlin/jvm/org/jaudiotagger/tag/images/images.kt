package org.jaudiotagger.tag.images

interface Artwork {
    val binaryData: ByteArray
    val mimeType: String
    fun getBinaryData() = binaryData
    fun getMimeType() = mimeType
}

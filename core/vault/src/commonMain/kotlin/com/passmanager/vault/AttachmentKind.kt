package com.passmanager.vault

/** Which viewer draws an attachment. */
public enum class AttachmentKind {
    Image,
    Pdf,
    Text,

    /** Nothing here can draw it. */
    Opaque,
}

/**
 * The first bytes decide and the declared type only fills in: it comes from outside, and is often
 * just `application/octet-stream`.
 */
public object AttachmentKinds {

    /** Bytes to pass as [of]'s prefix. */
    public const val SniffSize: Int = 1024

    public fun of(declaredType: String, prefix: ByteArray): AttachmentKind {
        signature(prefix)?.let { return it }
        fromDeclaredType(declaredType)?.let { return it }
        return if (looksLikeText(prefix)) AttachmentKind.Text else AttachmentKind.Opaque
    }

    /** Only at offset zero, where every decoder starts reading. */
    private fun signature(bytes: ByteArray): AttachmentKind? = when {
        bytes.startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> AttachmentKind.Image
        bytes.startsWith(0xFF, 0xD8, 0xFF) -> AttachmentKind.Image
        bytes.matchesAt(0, "GIF8") -> AttachmentKind.Image
        bytes.matchesAt(0, "BM") -> AttachmentKind.Image
        // RIFF holds other things too; only WEBP is an image.
        bytes.matchesAt(0, "RIFF") && bytes.matchesAt(8, "WEBP") -> AttachmentKind.Image
        // TIFF, both byte orders.
        bytes.startsWith(0x49, 0x49, 0x2A, 0x00) -> AttachmentKind.Image
        bytes.startsWith(0x4D, 0x4D, 0x00, 0x2A) -> AttachmentKind.Image
        // ISO base media: a size, "ftyp", then a brand. HEIC, from iPhone cameras, is one.
        bytes.matchesAt(4, "ftyp") && bytes.isoBrandIsImage() -> AttachmentKind.Image
        bytes.matchesAt(0, "%PDF-") -> AttachmentKind.Pdf
        else -> null
    }

    private fun fromDeclaredType(declaredType: String): AttachmentKind? {
        val type = declaredType.substringBefore(';').trim().lowercase()
        return when {
            type == "application/pdf" -> AttachmentKind.Pdf
            type.startsWith("image/") -> AttachmentKind.Image
            type.startsWith("text/") -> AttachmentKind.Text
            type == "application/json" || type == "application/xml" -> AttachmentKind.Text
            else -> null
        }
    }

    /** Up to three trailing bytes may be dropped: the prefix can end in the middle of a character. */
    private fun looksLikeText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        for (trimmed in 0..minOf(3, bytes.size - 1)) {
            val text = runCatching {
                bytes.decodeToString(0, bytes.size - trimmed, throwOnInvalidSequence = true)
            }.getOrNull() ?: continue
            return text.none { it.isBinaryControl() }
        }
        return false
    }

    private fun Char.isBinaryControl(): Boolean =
        this != '\t' && this != '\n' && this != '\r' && (this < ' ' || code == 0x7F)

    private fun ByteArray.startsWith(vararg expected: Int): Boolean {
        if (size < expected.size) return false
        for (i in expected.indices) if ((this[i].toInt() and 0xff) != expected[i]) return false
        return true
    }

    private fun ByteArray.matchesAt(offset: Int, text: String): Boolean {
        if (size < offset + text.length) return false
        for (i in text.indices) {
            if ((this[offset + i].toInt() and 0xff) != text[i].code) return false
        }
        return true
    }

    /** Other brands, such as `isom`, `mp42` and `qt`, are film. */
    private fun ByteArray.isoBrandIsImage(): Boolean =
        matchesAt(8, "heic") || matchesAt(8, "heix") ||
            matchesAt(8, "hevc") || matchesAt(8, "hevx") ||
            matchesAt(8, "mif1") || matchesAt(8, "msf1") ||
            matchesAt(8, "avif")
}

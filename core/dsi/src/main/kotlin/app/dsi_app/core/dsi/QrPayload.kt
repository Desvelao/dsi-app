package app.dsi_app.core.dsi

/** What a QR code can carry for a vCard: the card text, or a "too large" verdict (QR v40-L holds 2953 bytes in byte mode). */
sealed interface QrResult {
    data class Fits(val text: String) : QrResult
    data class TooLarge(val bytes: Int) : QrResult
}

object QrPayload {
    const val MAX_BYTES = 2900

    /** Normalises line endings to LF and trims, then checks the size limit. */
    fun forCard(vcardText: String): QrResult {
        val text = vcardText.replace("\r\n", "\n").replace('\r', '\n').trim()
        val size = text.toByteArray(Charsets.UTF_8).size
        return if (size <= MAX_BYTES) QrResult.Fits(text) else QrResult.TooLarge(size)
    }
}

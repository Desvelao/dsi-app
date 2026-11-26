package app.dsi_app.core.dsi

/** A TEL value: free text (`+34 600 11 22 33 ext. 4`) or a vCard 4 URI (`tel:+34600112233;ext=4`). */
class PhoneNumber(raw: String, private val types: Set<String> = emptySet()) {
    private val text = raw.trim().let { if (it.startsWith(SCHEME, true)) it.substring(SCHEME.length).replace("%23", "#") else it }
    private val suffix = EXTENSION.find(text)
    private val main = text.substring(0, suffix?.range?.first ?: text.length).substringBefore(';')

    /** The value as written, without the `tel:` scheme. */
    val display: String get() = text

    /**
     * What to hand to the dialer, without any extension: digits, `*`, `#` and a leading `+`. Null when there is no
     * digit, or when the number is spelled with letters (dropping them would dial a different number).
     */
    val dialable: String? = main.takeIf { m -> m.none { it.isLetter() } && m.any { it.isDigit() } }?.let { m ->
        val kept = m.filter { it in '0'..'9' || it == '*' || it == '#' }
        if (m.trimStart(' ', '(').startsWith('+')) "+$kept" else kept
    }

    /** The one address-book label that best matches the card's TYPE values. */
    val label: PhoneLabel
        get() {
            val work = "work" in types
            val home = "home" in types
            return when {
                "fax" in types -> if (work) PhoneLabel.WORK_FAX else if (home) PhoneLabel.HOME_FAX else PhoneLabel.FAX
                "pager" in types -> if (work) PhoneLabel.WORK_PAGER else PhoneLabel.PAGER
                "cell" in types -> if (work) PhoneLabel.WORK_MOBILE else PhoneLabel.MOBILE
                work -> PhoneLabel.WORK
                home -> PhoneLabel.HOME
                else -> PhoneLabel.OTHER
            }
        }

    val extension: String? get() = suffix?.groupValues?.get(1)

    /** The form to store in an address book: an extension follows `;`, which dialers treat as "wait, then send". */
    val storable: String get() = dialable?.let { n -> extension?.let { "$n;$it" } ?: display } ?: display

    private companion object {
        const val SCHEME = "tel:"
        val EXTENSION = Regex("""(?:;\s*ext=|[\s,;]*\b(?:extension|ext\.?|x)\s*|(?<=\d)x)(\d+)(?:;.*)?$""", RegexOption.IGNORE_CASE)
    }
}

enum class PhoneLabel { MOBILE, WORK_MOBILE, HOME, WORK, FAX, HOME_FAX, WORK_FAX, PAGER, WORK_PAGER, OTHER }

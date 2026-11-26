package app.dsi_app.core.dsi

import java.util.Base64

data class DsiKey(val b64: String, val pref: Boolean, val alg: String)

data class DsiRevKey(val keyB64: String, val reason: String, val date: String?)

data class DsiFeed(val url: String, val language: String?, val tags: List<String>)

data class DsiEndorsement(val endorseeKeyB64: String, val sigHex: String, val date: String?, val confidence: String?)

data class DsiSocial(val platform: String, val value: String)

/** Typed, read-only view over a [VCard] with the DSI draft-01 properties. */
class DsiCard(val vcard: VCard) {
    val fn: String get() = vcard.first("FN")?.text ?: ""
    val org: String? get() = vcard.first("ORG")?.text?.replace(';', ' ')?.trim()?.ifEmpty { null }
    val title: String? get() = vcard.first("TITLE")?.text
    val email: String? get() = vcard.first("EMAIL")?.text
    val tel: String? get() = vcard.first("TEL")?.text
    val emails: List<EmailAddress> get() = typedValues("EMAIL").map { (v, types) -> EmailAddress(v, types) }
    val phones: List<PhoneNumber> get() = typedValues("TEL").map { (v, types) -> PhoneNumber(v, types) }

    /** Web addresses of the card: URL properties and the social entries that are links. */
    val webLinks: List<String>
        get() = (values("URL") + socials.map { it.value.trim() })
            .filter { it.startsWith("https://", true) || it.startsWith("http://", true) }.distinct()
    val source: String? get() = vcard.first("SOURCE")?.value?.trim()?.ifEmpty { null }
    val version: String? get() = vcard.first("VERSION")?.value

    val dsiRevision: String
        get() = vcard.first("X-DSI-VERSION")?.value?.trim()?.ifEmpty { null } ?: "00"
    val features: List<String>
        get() = vcard.first("X-DSI-VERSION")?.param("FEATURES")?.split(',')?.map { it.trim() }.orEmpty()

    /** KEY properties with ALG=ed25519 (a missing ALG is read as ed25519, the only one DSI defines). */
    val keys: List<DsiKey>
        get() = vcard.all("KEY").mapNotNull { p ->
            val alg = p.param("ALG")?.lowercase() ?: "ed25519"
            val b64 = keyValue(p) ?: return@mapNotNull null
            DsiKey(b64, pref = p.param("PREF") == "1", alg = alg)
        }

    val revokedKeys: List<DsiRevKey>
        get() = vcard.all("REVKEY").mapNotNull { p ->
            val k = keyValue(p) ?: return@mapNotNull null
            DsiRevKey(k, p.param("REASON")?.lowercase() ?: "compromised", p.param("DATE"))
        }

    val feeds: List<DsiFeed>
        get() = vcard.all("X-FEED").map { p ->
            DsiFeed(
                url = p.value.trim(),
                language = p.param("LANGUAGE"),
                tags = p.param("TAGS")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
            )
        }

    val endorsements: List<DsiEndorsement>
        get() = vcard.all("X-ENDORSE").map { p ->
            DsiEndorsement(p.value.trim(), p.param("SIG").orEmpty(), p.param("DATE"), p.param("CONFIDENCE"))
        }

    val socials: List<DsiSocial>
        get() = vcard.all("X-SOCIAL").map { DsiSocial(it.param("PLATFORM").orEmpty(), it.text) }

    /** The current key: the non-revoked one with PREF=1, else the first non-revoked key. */
    fun currentKey(): DsiKey? {
        val revoked = revokedKeys.map { it.keyB64 }.toSet()
        val live = keys.filter { it.b64 !in revoked }
        return live.firstOrNull { it.pref } ?: live.firstOrNull()
    }

    fun knowsKey(keyB64: String): Boolean = keys.any { it.b64 == keyB64 } || revokedKeys.any { it.keyB64 == keyB64 }

    private fun values(name: String): List<String> =
        vcard.all(name).map { it.text.trim() }.filter { it.isNotEmpty() }.distinct()

    /** Each distinct value with its lower-case TYPE parameters; a value listed twice gets the types of both lines. */
    private fun typedValues(name: String): List<Pair<String, Set<String>>> =
        vcard.all(name).groupBy({ it.text.trim() }) { p ->
            p.params.filter { it.first.equals("TYPE", true) }.flatMap { it.second.split(',') }
                .map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        }.filterKeys { it.isNotEmpty() }.map { (value, types) -> value to types.flatten().toSet() }

    private fun keyValue(p: VProperty): String? {
        var v = p.value.trim()
        // Some cards use a data URI; accept it as well as the plain base64 of ENCODING=b.
        if (v.startsWith("data:")) v = v.substringAfter("base64,", "")
        if (v.isEmpty()) return null
        return v
    }

    companion object {
        fun parse(text: String) = DsiCard(VCard.parse(text))

        fun decodeB64(s: String): ByteArray? = try {
            Base64.getDecoder().decode(s)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

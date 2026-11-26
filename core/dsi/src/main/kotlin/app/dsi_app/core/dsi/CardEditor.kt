package app.dsi_app.core.dsi

import java.util.Base64

/** Fields the vCard editor shows. Everything else in an existing card is kept untouched. */
data class EditorForm(
    val fn: String,
    val title: String = "",
    val org: String = "",
    val email: String = "",
    val tel: String = "",
    val socials: List<DsiSocial> = emptyList(),
    val feeds: List<DsiFeed> = emptyList(),
)

object CardEditor {
    fun formOf(card: DsiCard) = EditorForm(
        fn = card.fn, title = card.title.orEmpty(), org = card.org.orEmpty(),
        email = card.email.orEmpty(), tel = card.tel.orEmpty(), socials = card.socials, feeds = card.feeds,
    )

    /**
     * Starts from [base] (or a new card) and changes only what the form actually changed: a field equal to what the
     * card already shows is left as it is, so extra EMAIL/TEL lines, parameters, groups and a multi-part ORG survive.
     */
    fun apply(base: VCard?, f: EditorForm): VCard {
        var v = base ?: VCard(listOf(VProperty("VERSION", value = "4.0")))
        if (v.first("VERSION") == null) v = VCard(listOf(VProperty("VERSION", value = "4.0")) + v.properties)
        val current = formOf(DsiCard(v))
        fun text(name: String, value: String, shown: String) {
            if (value.trim() == shown.trim()) return
            val i = v.properties.indexOfFirst { it.name.equals(name, true) }
            val props = v.properties.toMutableList()
            when {
                value.isBlank() -> if (i >= 0) props.removeAt(i)
                i < 0 -> props.add(VProperty(name, value = VCardCodec.escape(value.trim())))
                else -> props[i] = props[i].copy(value = VCardCodec.escape(value.trim()), raw = null)
            }
            v = VCard(props)
        }
        text("FN", f.fn, current.fn)
        text("TITLE", f.title, current.title)
        text("ORG", f.org, current.org)
        text("EMAIL", f.email, current.email)
        text("TEL", f.tel, current.tel)
        val socials = f.socials.filter { it.value.isNotBlank() }
        if (socials != current.socials) {
            v = v.with(
                "X-SOCIAL",
                socials.map { VProperty("X-SOCIAL", listOf("PLATFORM" to it.platform), VCardCodec.escape(it.value.trim())) },
            )
        }
        val feeds = f.feeds.filter { it.url.isNotBlank() }
        if (feeds != current.feeds) {
            v = v.with(
                "X-FEED",
                feeds.map {
                    val params = buildList {
                        it.language?.takeIf(String::isNotBlank)?.let { l -> add("LANGUAGE" to l) }
                        if (it.tags.isNotEmpty()) add("TAGS" to it.tags.joinToString(","))
                    }
                    VProperty("X-FEED", params, it.url.trim())
                },
            )
        }
        return v
    }

    /** Adds SOURCE, a PREF=1 Ed25519 public key and the DSI version marker for "use as my identity". */
    fun withIdentity(card: VCard, sourceUrl: String, publicKeyB64: String): VCard {
        var v = card.with("SOURCE", listOf(VProperty("SOURCE", value = sourceUrl.trim())))
        // Earlier keys stay but lose PREF so the new one is the current key.
        v = VCard(v.properties.map { p ->
            if (p.name == "KEY" && p.param("PREF") != null) p.copy(params = p.params.filterNot { it.first.equals("PREF", true) }, raw = null) else p
        })
        // Re-using a key already on the card (re-run, restored backup) promotes it instead of adding a second identical KEY line.
        val present = v.properties.indexOfFirst { it.name == "KEY" && it.value.trim() == publicKeyB64 }
        v = if (present >= 0) {
            val props = v.properties.toMutableList()
            val k = props[present]
            props[present] = k.copy(params = k.params.filterNot { it.first.equals("PREF", true) } + ("PREF" to "1"), raw = null)
            VCard(props)
        } else {
            VCard(v.properties + VProperty("KEY", listOf("TYPE" to "public", "ALG" to "ed25519", "PREF" to "1", "ENCODING" to "b"), publicKeyB64))
        }
        if (v.first("X-DSI-VERSION") == null) v = VCard(v.properties + VProperty("X-DSI-VERSION", value = "01"))
        return v
    }
}

/** Ed25519 public keys travel as SubjectPublicKeyInfo DER in base64 (the `MCowBQYDK2VwAyEA…` prefix). */
object Ed25519Keys {
    private val spkiPrefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

    fun spkiB64(raw32: ByteArray): String {
        require(raw32.size == 32) { "Ed25519 public key must be 32 bytes" }
        return Base64.getEncoder().encodeToString(spkiPrefix + raw32)
    }

    /** Raw 32-byte key from SPKI DER (44 bytes) or an already raw key; null when malformed. */
    fun rawFromB64(b64: String): ByteArray? {
        val der = DsiCard.decodeB64(b64) ?: return null
        return when {
            der.size == 32 -> der
            der.size == 44 && der.copyOfRange(0, 12).contentEquals(spkiPrefix) -> der.copyOfRange(12, 44)
            else -> null
        }
    }
}

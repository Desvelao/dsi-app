package app.dsi_app.core.dsi

enum class EmailLabel { HOME, WORK, OTHER }

/** An EMAIL value with its lower-case TYPE parameters. */
class EmailAddress(val address: String, private val types: Set<String> = emptySet()) {
    val label: EmailLabel
        get() = when {
            "work" in types -> EmailLabel.WORK
            "home" in types -> EmailLabel.HOME
            else -> EmailLabel.OTHER
        }
}

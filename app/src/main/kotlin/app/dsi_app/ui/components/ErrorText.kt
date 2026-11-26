package app.dsi_app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.TextUnit
import app.dsi_app.R
import app.dsi_app.net.ErrorKind
import app.dsi_app.net.classifyError
import app.dsi_app.ui.theme.Dsi

/** The user-facing sentence for a failure, or null when the raw message is not recognised. */
@Composable
fun friendlyError(raw: String): String? = when (classifyError(raw)) {
    ErrorKind.UNREACHABLE -> R.string.err_unreachable
    ErrorKind.HOST_NOT_FOUND -> R.string.err_host_not_found
    ErrorKind.TIMEOUT -> R.string.err_timeout
    ErrorKind.TLS -> R.string.err_tls
    ErrorKind.DENIED -> R.string.err_denied
    ErrorKind.NOT_FOUND -> R.string.err_not_found
    ErrorKind.SERVER -> R.string.err_server
    ErrorKind.TOO_LARGE -> R.string.err_too_large
    ErrorKind.NOT_A_CARD -> R.string.err_not_a_card
    ErrorKind.OTHER -> null
}?.let { stringResource(it) }

/**
 * A failure in the user's language with the technical message behind a tap. [format] wraps the sentence
 * (for example "Last error: %s"); unrecognised messages are shown as they are.
 */
@Composable
fun ErrorText(raw: String, color: Color, fontSize: TextUnit, modifier: Modifier = Modifier, format: @Composable (String) -> String = { it }) {
    val friendly = friendlyError(raw)
    var showDetails by rememberSaveable(raw) { mutableStateOf(false) }
    if (friendly == null) { Text(format(raw), modifier, color = color, fontSize = fontSize); return }
    Column(modifier.clickable(role = Role.Button) { showDetails = !showDetails }) {
        Text(format(friendly), color = color, fontSize = fontSize)
        Text(
            if (showDetails) raw else stringResource(R.string.error_details),
            color = if (showDetails) Dsi.colors.textSecondary else Dsi.colors.link, fontSize = fontSize,
        )
    }
}

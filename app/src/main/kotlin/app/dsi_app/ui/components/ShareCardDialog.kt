package app.dsi_app.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dsi_app.R
import app.dsi_app.core.dsi.QrPayload
import app.dsi_app.core.dsi.QrResult
import app.dsi_app.ui.theme.Dsi

/**
 * Shares a vCard as a QR code (the card text itself, so it works offline) with a system "Share" fallback.
 * A card too large for a QR code is shared as its SOURCE URL (when it has one). Used for my identity and for any contact.
 */
@Composable
fun ShareCardDialog(name: String, vcardText: String, sourceUrl: String?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = Dsi.colors
    val payload = remember(vcardText) { QrPayload.forCard(vcardText) }
    val shareUrl = sourceUrl.takeIf { payload is QrResult.TooLarge }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.share_card_title, name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (payload) {
                    is QrResult.Fits -> {
                        QrCode(payload.text, 260.dp, stringResource(R.string.share_qr_description, name), Modifier.align(Alignment.CenterHorizontally))
                        Text(stringResource(R.string.share_qr_hint), color = c.textSecondary, fontSize = 13.sp)
                    }
                    is QrResult.TooLarge -> Text(
                        stringResource(if (shareUrl != null) R.string.share_qr_too_large_url else R.string.share_qr_too_large, payload.bytes),
                        color = c.warnFg, fontSize = 14.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton({
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareUrl ?: vcardText).putExtra(Intent.EXTRA_SUBJECT, name)
                ctx.startActivity(Intent.createChooser(send, null))
            }) { Text(stringResource(R.string.share)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

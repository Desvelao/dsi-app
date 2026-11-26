package app.dsi_app.features.settings

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.dsi_app.R
import app.dsi_app.ui.components.PrimaryButton
import app.dsi_app.ui.theme.Dsi

private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/** True when the device has a fingerprint/face or a screen lock the app lock can use. */
fun canUseAppLock(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

private fun prompt(activity: AppCompatActivity, onSuccess: () -> Unit) {
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(activity.getString(R.string.lock_prompt_title, activity.getString(R.string.app_name)))
        .setAllowedAuthenticators(AUTHENTICATORS).build()
    BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
    }).authenticate(info)
}

/** Shown instead of the app while it is locked; asks for authentication on its own and again on the button. */
@Composable
fun LockScreen(activity: AppCompatActivity, onUnlocked: () -> Unit) {
    val c = Dsi.colors
    // No lock screen on the device any more (it was removed after the lock was enabled): do not lock the user out.
    val available = canUseAppLock(activity)
    LaunchedEffect(available) { if (available) prompt(activity, onUnlocked) else onUnlocked() }
    Column(
        Modifier.fillMaxSize().background(c.background).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.lock_title, stringResource(R.string.app_name)), fontSize = 22.sp, color = c.text)
        PrimaryButton(stringResource(R.string.lock_unlock), c.text, { if (available) prompt(activity, onUnlocked) else onUnlocked() })
    }
}

package id.dwiki.pusatpribadi.lock

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import id.dwiki.pusatpribadi.ui.common.TerasLogo
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle

const val LOCK_AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/** True when the phone has a fingerprint/face or at least a PIN/pattern to unlock Teras with. */
fun canLock(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(LOCK_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

fun promptUnlock(activity: FragmentActivity, onUnlocked: () -> Unit) {
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onUnlocked()
        },
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Buka Teras")
            .setSubtitle("Pakai sidik jari, wajah, atau PIN HP")
            .setAllowedAuthenticators(LOCK_AUTHENTICATORS)
            .build(),
    )
}

/** Covers the whole app (nothing is drawn underneath) until the owner unlocks. */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    LaunchedEffect(Unit) { onUnlock() }
    Column(
        Modifier.fillMaxSize().background(PusatColors.bgCream),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (LocalUiStyle.current == UiStyle.Siluet) {
            Box(
                Modifier.size(84.dp).background(PusatColors.orangeTint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                TerasLogo(modifier = Modifier.size(42.dp), tint = PusatColors.orangeDeep)
            }
        } else {
            Icon(Icons.Outlined.Lock, null, tint = PusatColors.orangeDeep, modifier = Modifier.size(48.dp))
        }
        Text("Teras terkunci", style = MaterialTheme.typography.titleLarge, color = PusatColors.textInk)
        Button(
            onClick = onUnlock,
            colors = ButtonDefaults.buttonColors(
                containerColor = PusatColors.orangeDeep,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Text("Buka kunci")
        }
    }
}

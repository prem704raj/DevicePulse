package com.devicepulse.app

import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
internal fun PrivacyNotice() {
    val uriHandler = LocalUriHandler.current
    if (BuildConfig.PRIVACY_POLICY_URL.isNotBlank()) {
        TextButton(onClick = { runCatching { uriHandler.openUri(BuildConfig.PRIVACY_POLICY_URL) } }) {
            Text("Privacy policy")
        }
    }
    Text("Offline-only battery monitoring", style = MaterialTheme.typography.titleMedium)
    Text("Charge Monitor declares no internet permission and includes no accounts, ads, or analytics SDKs. Telemetry and diagnostics stay local on your device.")
    Text("Local data & optional permissions", style = MaterialTheme.typography.titleMedium)
    Text("Battery history, saved charging tests, preferences, and user-assisted self-test results are stored privately on this device. Automatic cloud backup is disabled. You can export and share records using Android's system pickers and share menu.")
    Text("Optional Usage Access & notifications", style = MaterialTheme.typography.titleMedium)
    Text("Optional Usage Access enables foreground app-time summaries inside recorded battery percentage ranges. Foreground time is not a measurement of per-app battery energy. Notifications are optional and used only for active monitoring status and charge, temperature or optional unusual idle-drain alerts.")
}

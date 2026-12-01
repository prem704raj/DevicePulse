package com.devicepulse.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
internal fun PrivacyNotice() {
    Text("100% offline & zero internet access", style = MaterialTheme.typography.titleMedium)
    Text("DevicePulse does not declare the Android INTERNET permission. No telemetry, ads, or battery records can leave your device over the network.")
    Text("Local data & backups", style = MaterialTheme.typography.titleMedium)
    Text("Charging sessions, drain trends, and charger benchmarks are stored privately on your device with cloud auto-backup disabled. JSON backups and CSV session exports are saved only to a file location you explicitly pick.")
}

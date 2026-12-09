package com.devicepulse.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickChargeTargets(p: Preferences, monitoring: Boolean, save: (Preferences) -> Unit) {
    Text("Charge reminder", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val selected = if (p.chargeAlert) p.chargeLimit else if (p.fullAlert) 100 else null
        listOf<Int?>(null, 80, 90, 100).forEach { target ->
            FilterChip(selected = target == selected, onClick = {
                save(if (target == null) p.copy(chargeAlert = false, fullAlert = false)
                    else p.copy(chargeAlert = true, chargeLimit = target, fullAlert = false))
            }, label = { Text(target?.let { "$it%" } ?: "Off") }, modifier = Modifier.testTag("charge_target_${target ?: "off"}"))
        }
    }
    Text(if (monitoring) "Monitoring is on. A reached target may alert immediately." else "May alert immediately if the target is reached. Start monitoring for background reminders.", style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun WeeklySummaryCard(sessions: List<Session>, days: List<Daily>) {
    val now = System.currentTimeMillis()
    val facts = remember(sessions, days, now / 60_000) { BatteryFeatureMath.weekly(sessions, days, now) }
    PulseCard(modifier = Modifier.testTag("weekly_summary")) {
        PulseSection("Your last 7 days", subtitle = "${facts.daysRecorded} of 7 days have recordings")
        if (facts.count == 0) Text("No completed charges recorded in this period yet.") else {
            Text("${facts.count} completed ${if (facts.count == 1) "charge" else "charges"} recorded", style = MaterialTheme.typography.titleMedium)
            facts.averageMs?.let { Text("Average recorded charging time: ${EverydayBatteryMath.shortTime(it)}") }
        }
        Text("Completed charges with a recorded increase only. Interrupted sessions and unrecorded time are excluded.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun DischargeHistoryCard(period: DischargeRecord) {
    PulseCard(modifier = Modifier.testTag("discharge_period")) {
        Text("${period.startLevel?.let { "$it%" } ?: "—"} → ${period.endLevel?.let { "$it%" } ?: "—"}", style = MaterialTheme.typography.titleLarge)
        Text("${timestamp(period.startWall)} → ${timestamp(period.endWall)}", style = MaterialTheme.typography.bodySmall)
        Text(period.reason)
        MetricGrid(listOf("Screen use" to EverydayBatteryMath.shortTime(period.screenOnMs), "Screen off" to EverydayBatteryMath.shortTime(period.screenOffMs)))
        Text("${EverydayBatteryMath.shortTime(period.recordedMs)} recorded · ${period.coverage}% coverage")
        if (period.coverage < 95) Text("Part of this period was not recorded. Times include recorded intervals only.", style = MaterialTheme.typography.bodySmall)
    }
}

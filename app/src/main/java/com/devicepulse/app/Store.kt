package com.devicepulse.app

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.DeleteTable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

@Entity(tableName = "samples", indices = [Index("wall"), Index("sessionId")])
data class Sample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val wall: Long,
    val elapsed: Long,
    val boot: Int?,
    val level: Int?,
    val plug: Int?,
    val currentUa: Int?,
    val voltageMv: Int?,
    val temperatureC: Double?,
    val chargeUah: Int?,
    val screenOn: Boolean,
    val runId: String,
    val sessionId: Long?,
    val status: Int? = null,
    val continuousFromPrevious: Boolean? = null,
    val screenTransition: Boolean? = null,
    @ColumnInfo(defaultValue = "NULL") val uptimeMs: Long? = null
) {
    fun reading() = Reading(
        wall = wall,
        elapsed = elapsed,
        boot = boot,
        level = level?.takeIf { it in 0..100 },
        plug = plug?.takeIf { it >= 0 },
        status = status,
        currentUa = currentUa?.let(Measurements::current),
        voltageMv = voltageMv?.let(Measurements::voltage),
        temperatureC = temperatureC?.takeIf { it in -50.0..150.0 },
        chargeUah = chargeUah?.let(Measurements::charge),
        health = null,
        cycleCount = null,
        etaMs = null,
        screenOn = screenOn,
        thermal = null,
        technology = null,
        uptimeMs = uptimeMs
    )

    fun follows(a: Sample): Boolean =
        continuousFromPrevious != false && runId == a.runId && Measurements.contiguous(a.reading(), reading())
}

@Entity(tableName = "sessions")
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startWall: Long,
    val endWall: Long,
    val startLevel: Int?,
    val endLevel: Int?,
    val plug: Int,
    val durationMs: Long = 0,
    val peakW: Double? = null,
    val maxTemp: Double? = null,
    val energyWh: Double = 0.0,
    val powerMs: Long = 0,
    val endReason: String? = null,
    val startCharge: Int?,
    val endCharge: Int?,
    val profileId: Long? = null,
    val counterMs: Long? = 0,
    val tempMs: Long? = 0,
    val counterAnomalies: Int? = 0,
    val minTemp: Double? = null,
    @ColumnInfo(defaultValue = "0") val screenOffPowerMs: Long = 0,
    @ColumnInfo(defaultValue = "0.0") val screenOffEnergyWh: Double = 0.0,
    val screenOffPeakW: Double? = null,
    val peakVoltageMv: Int? = null
) {
    fun powerMultiplier(dualCell: Boolean): Int =
        if (dualCell && peakVoltageMv != null && peakVoltageMv < 5_500) 2 else 1

    fun displayAvgW(dualCell: Boolean): Double? =
        if (powerMs > 0) energyWh * powerMultiplier(dualCell) * 3_600_000 / powerMs else null

    fun displayScreenOffAvgW(dualCell: Boolean): Double? =
        if (screenOffPowerMs >= 60_000) screenOffEnergyWh * powerMultiplier(dualCell) * 3_600_000 / screenOffPowerMs else null

    fun displayPeakW(dualCell: Boolean): Double? =
        peakW?.times(powerMultiplier(dualCell))

    fun displayScreenOffPeakW(dualCell: Boolean): Double? =
        screenOffPeakW?.times(powerMultiplier(dualCell))

    fun displayEnergyWh(dualCell: Boolean): Double? =
        energyWh.takeIf { powerMs > 0 }?.times(powerMultiplier(dualCell))

    fun displayChargeAddedMah(dualCell: Boolean): Double? =
        if (startCharge != null && endCharge != null) {
            (endCharge.toLong() - startCharge) / 1000.0 * Measurements.chargeMultiplier(dualCell)
        } else {
            null
        }
}

@Entity(tableName = "gaps")
data class Gap(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val afterWall: Long,
    val beforeWall: Long,
    val reason: String
)

@Dao
interface PulseDao {
    @androidx.room.Upsert suspend fun putCableTest(test: CableTestRecord)
    @Query("SELECT * FROM cable_tests ORDER BY completedAtWall DESC LIMIT 1000") fun cableTests(): Flow<List<CableTestRecord>>
    @Query("UPDATE cable_tests SET charger = :charger, cable = :cable WHERE completedAtWall = :wall") suspend fun nameCableTest(wall: Long, charger: String, cable: String)
    @Query("DELETE FROM cable_tests WHERE completedAtWall = :wall") suspend fun deleteCableTest(wall: Long)
    @Query("DELETE FROM cable_tests") suspend fun clearCableTests()
    @Query("DELETE FROM cable_tests WHERE completedAtWall NOT IN (SELECT completedAtWall FROM cable_tests ORDER BY completedAtWall DESC LIMIT 1000)") suspend fun pruneCableTests()
    @Insert suspend fun sample(s: Sample): Long
    @Insert suspend fun session(s: Session): Long
    @Update suspend fun update(s: Session)
    @Insert suspend fun gap(g: Gap)
    @Query("SELECT * FROM samples ORDER BY id DESC LIMIT 1") suspend fun last(): Sample?
    @Query("SELECT * FROM sessions WHERE endReason IS NULL ORDER BY id DESC LIMIT 1") suspend fun active(): Session?
    @Query("SELECT * FROM samples ORDER BY id DESC LIMIT 6000") fun samples(): Flow<List<Sample>>
    @Query("SELECT * FROM samples WHERE wall >= :start AND wall <= :end ORDER BY wall ASC LIMIT 20000") suspend fun nightSamples(start: Long, end: Long): List<Sample>
    @Query("SELECT * FROM samples WHERE wall >= :sinceWall ORDER BY wall DESC LIMIT 50000") suspend fun rangeSamplesSince(sinceWall: Long): List<Sample>
    @Query("SELECT * FROM sessions ORDER BY id DESC LIMIT 3001") fun sessions(): Flow<List<Session>>
    @Query("SELECT * FROM samples WHERE sessionId = :id ORDER BY id DESC LIMIT 20000") fun sessionSamples(id: Long): Flow<List<Sample>>
    @Query("SELECT * FROM gaps ORDER BY id DESC LIMIT 3000") fun gaps(): Flow<List<Gap>>
    @Query("SELECT * FROM daily ORDER BY day DESC LIMIT 730") fun days(): Flow<List<Daily>>
    @Query("SELECT * FROM daily WHERE day = :day") suspend fun day(day: Long): Daily?
    @Upsert suspend fun putDay(day: Daily)
    @Query("SELECT * FROM profiles ORDER BY charger, cable, id") fun profiles(): Flow<List<ChargerProfile>>
    @Query("SELECT * FROM profiles ORDER BY id") suspend fun allProfiles(): List<ChargerProfile>
    @Insert suspend fun addProfile(profile: ChargerProfile): Long
    @Query("UPDATE sessions SET profileId = NULL WHERE profileId = :profileId") suspend fun unassignProfile(profileId: Long)
    @Query("DELETE FROM profiles WHERE id = :profileId") suspend fun deleteProfile(profileId: Long)
    @Query("UPDATE samples SET sessionId = NULL WHERE sessionId = :sessionId") suspend fun unlinkSessionSamples(sessionId: Long)
    @Query("DELETE FROM sessions WHERE id = :sessionId AND endReason IS NOT NULL") suspend fun deleteSession(sessionId: Long): Int
    @Query("SELECT * FROM sessions WHERE profileId IS NOT NULL AND endReason IS NOT NULL ORDER BY id DESC LIMIT 3000") fun attributed(): Flow<List<Session>>
    @Query("UPDATE sessions SET profileId = :profile WHERE id = :id AND endReason IS NOT NULL AND (:profile IS NULL OR EXISTS (SELECT 1 FROM profiles WHERE id = :profile))")
    suspend fun attribute(id: Long, profile: Long?): Int
    @Query("DELETE FROM daily WHERE day < :cutoff") suspend fun pruneDays(cutoff: Long)
    @Query("DELETE FROM samples WHERE wall < :cutoff OR id <= (SELECT COALESCE(MAX(id),0)-200000 FROM samples)") suspend fun pruneSamples(cutoff: Long)
    @Query("DELETE FROM sessions WHERE endReason IS NOT NULL AND (endWall < :cutoff OR id <= (SELECT COALESCE(MAX(id),0)-3000 FROM sessions))") suspend fun pruneSessions(cutoff: Long)
    @Query("DELETE FROM gaps WHERE beforeWall < :cutoff OR id <= (SELECT COALESCE(MAX(id),0)-3000 FROM gaps)") suspend fun pruneGaps(cutoff: Long)
    @Query("DELETE FROM samples") suspend fun clearSamples()
    @Query("DELETE FROM sessions") suspend fun clearSessions()
    @Query("DELETE FROM daily") suspend fun clearDays()
    @Query("DELETE FROM gaps") suspend fun clearGaps()
    @Query("SELECT COUNT(*) FROM samples WHERE wall = :wall AND elapsed = :elapsed AND runId = :runId")
    suspend fun countSample(wall: Long, elapsed: Long, runId: String): Int
    @Query("SELECT id FROM sessions WHERE startWall = :startWall AND endWall = :endWall AND plug = :plug LIMIT 1")
    suspend fun findSessionId(startWall: Long, endWall: Long, plug: Int): Long?
    @Query("SELECT COUNT(*) FROM sessions WHERE startWall = :startWall AND endWall = :endWall AND plug = :plug")
    suspend fun countSession(startWall: Long, endWall: Long, plug: Int): Int
    @Query("SELECT COUNT(*) FROM gaps WHERE afterWall = :afterWall AND beforeWall = :beforeWall")
    suspend fun countGap(afterWall: Long, beforeWall: Long): Int
    @Upsert suspend fun putDischargeRecord(record: DischargeRecord)
    @Query("SELECT * FROM discharge_history ORDER BY endWall DESC LIMIT 1000") fun dischargeHistory(): Flow<List<DischargeRecord>>
    @Query("DELETE FROM discharge_history") suspend fun clearDischargeHistory()
    @Query("DELETE FROM discharge_history WHERE startWall NOT IN (SELECT startWall FROM discharge_history ORDER BY endWall DESC LIMIT 1000)") suspend fun pruneDischargeHistory()
    @Query("SELECT * FROM discharge_cycle WHERE id = 1") fun dischargeCycle(): Flow<DischargeCycle?>
    @Query("SELECT * FROM discharge_cycle WHERE id = 1") suspend fun getDischargeCycle(): DischargeCycle?
    @Upsert suspend fun putDischargeCycle(cycle: DischargeCycle)
    @Query("DELETE FROM discharge_cycle") suspend fun clearDischargeCycle()
}

@DeleteTable(tableName = "network_observations")
class DropNetworkMigration : AutoMigrationSpec

@Database(
    entities = [Sample::class, Session::class, Gap::class, Daily::class, ChargerProfile::class, DischargeCycle::class, CableTestRecord::class, DischargeRecord::class],
    version = 7,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = HistoryMigration::class),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4, spec = DropNetworkMigration::class),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7)
    ]
)
abstract class PulseDb : RoomDatabase() {
    abstract fun dao(): PulseDao
}

object SessionMath {
    fun add(s: Session, a: Reading, b: Reading, screenTransition: Boolean = false): Session {
        val dt = b.elapsed - a.elapsed
        if (!Measurements.contiguous(a, b) || a.plugged != true || a.plug != b.plug) return s
        val wa = a.usablePowerW
        val wb = b.usablePowerW
        val validPower = wa != null && wb != null
        val stepWh = if (validPower) (wa + wb) / 2 * dt / 3_600_000 else 0.0
        val screenOffPower = validPower && !a.screenOn && !b.screenOn && !screenTransition
        val validCounter = a.chargeUah != null && b.chargeUah != null
        val anomalous = validCounter &&
            kotlin.math.abs(b.chargeUah.toLong() - a.chargeUah) > maxOf(150_000.0, 30_000_000.0 * dt / 3_600_000)
        return s.copy(
            endWall = b.wall,
            endLevel = b.level,
            endCharge = b.chargeUah,
            durationMs = s.durationMs + dt,
            peakW = listOfNotNull(s.peakW, wb).maxOrNull(),
            maxTemp = listOfNotNull(s.maxTemp, b.temperatureC).maxOrNull(),
            energyWh = s.energyWh + stepWh,
            powerMs = s.powerMs + if (validPower) dt else 0,
            counterMs = s.counterMs?.plus(if (validCounter && !anomalous) dt else 0),
            tempMs = s.tempMs?.plus(if (a.temperatureC != null && b.temperatureC != null) dt else 0),
            counterAnomalies = s.counterAnomalies?.plus(if (anomalous) 1 else 0),
            minTemp = listOfNotNull(s.minTemp, b.temperatureC).minOrNull(),
            screenOffPowerMs = s.screenOffPowerMs + if (screenOffPower) dt else 0L,
            screenOffEnergyWh = s.screenOffEnergyWh + if (screenOffPower) stepWh else 0.0,
            screenOffPeakW = if (screenOffPower) listOfNotNull(s.screenOffPeakW, wb).maxOrNull() else s.screenOffPeakW,
            peakVoltageMv = listOfNotNull(s.peakVoltageMv, a.voltageMv, b.voltageMv).maxOrNull()
        )
    }
}

class Recorder(private val db: PulseDb) {
    private val dao = db.dao()
    private val lock = Mutex()
    private var agePruneSafe = true

    private suspend fun archiveDischarge(c: DischargeCycle, reason: String) {
        if (c.endWall > c.startWall && c.screenOnMs + c.screenOffMs >= 60_000) dao.putDischargeRecord(DischargeRecord.from(c, reason))
    }
    fun newRun(): String = UUID.randomUUID().toString()

    private suspend fun accumulate(delta: Daily) {
        dao.putDay((dao.day(delta.day) ?: Daily(delta.day)) + delta)
    }

    suspend fun record(
        r: Reading,
        run: String,
        intervalSec: Int,
        screenTransition: Boolean = false,
        powerTransition: Boolean = false
    ) = lock.withLock {
        db.withTransaction {
            val previous = dao.last()
            val old = dao.active()
            if (previous != null && Measurements.clockChanged(previous.reading(), r)) agePruneSafe = false
            val continuous = previous != null && previous.runId == run &&
                Measurements.contiguous(previous.reading(), r, Measurements.gapLimit(previous.plug, intervalSec)) &&
                !(powerTransition && previous.plug == r.plug)
            if (previous != null && !continuous) {
                dao.gap(
                    Gap(
                        afterWall = previous.wall,
                        beforeWall = r.wall,
                        reason = if (powerTransition && previous.plug == r.plug) {
                            "Power transition between samples"
                        } else {
                            "Recording interrupted or clock changed"
                        }
                    )
                )
            }
            val same = continuous && previous.plug == r.plug && r.plugged == true && old != null
            if (old != null && !same) {
                dao.update(
                    old.copy(
                        endReason = if (!continuous) "Interrupted" else if (r.plugged == false) "Unplugged" else "Source changed or unknown"
                    )
                )
            }
            val plugValue = r.plug
            val sessionId = when {
                same -> {
                    dao.update(SessionMath.add(old, previous.reading(), r, screenTransition))
                    old.id
                }
                r.plugged == true && plugValue != null -> dao.session(
                    Session(
                        startWall = r.wall,
                        endWall = r.wall,
                        startLevel = r.level,
                        endLevel = r.level,
                        plug = plugValue,
                        peakW = r.usablePowerW,
                        maxTemp = r.temperatureC,
                        startCharge = r.chargeUah,
                        endCharge = r.chargeUah,
                        minTemp = r.temperatureC,
                        peakVoltageMv = r.voltageMv
                    )
                )
                else -> null
            }
            val existingCycle = dao.getDischargeCycle()
            when {
                r.plugged == false -> {
                    val prevReading = previous?.reading()
                    val cycle = when {
                        continuous && prevReading?.plugged == true -> {
                            if (existingCycle?.active == true) archiveDischarge(existingCycle, "Charging resumed")
                            DischargeCycleMath.start(r)
                        }
                        existingCycle == null || !existingCycle.active -> DischargeCycleMath.start(r)
                        continuous && prevReading?.plugged == false ->
                            DischargeCycleMath.add(existingCycle, prevReading, r, screenTransition)
                        else -> existingCycle.copy(endWall = r.wall, endLevel = r.level, endChargeUah = r.chargeUah, active = true)
                    }
                    dao.putDischargeCycle(cycle)
                }
                r.plugged == true && existingCycle != null && existingCycle.active -> {
                    archiveDischarge(existingCycle, "Charging resumed")
                    dao.putDischargeCycle(existingCycle.copy(active = false))
                }
            }
            if (continuous) {
                DailyMath.interval(previous.reading(), r, screenTransition = screenTransition).forEach { accumulate(it) }
            }
            accumulate(
                Daily(
                    day = DailyMath.day(r.wall),
                    starts = if (sessionId != null && !same) 1 else 0,
                    maxTemp = r.temperatureC,
                    minLevel = r.level,
                    maxLevel = r.level,
                    sampleCount = 1
                )
            )
            dao.sample(
                Sample(
                    wall = r.wall,
                    elapsed = r.elapsed,
                    boot = r.boot,
                    level = r.level,
                    plug = r.plug,
                    currentUa = r.currentUa,
                    voltageMv = r.voltageMv,
                    temperatureC = r.temperatureC,
                    chargeUah = r.chargeUah,
                    screenOn = r.screenOn,
                    runId = run,
                    sessionId = sessionId,
                    status = r.status,
                    continuousFromPrevious = continuous,
                    screenTransition = screenTransition,
                    uptimeMs = r.uptimeMs
                )
            )
        }
    }

    suspend fun stop() = lock.withLock {
        db.withTransaction { dao.active()?.let { dao.update(it.copy(endReason = "Recording stopped")) } }
    }

    suspend fun reconcile(isRunning: () -> Boolean) = lock.withLock {
        if (!isRunning()) db.withTransaction { dao.active()?.let { dao.update(it.copy(endReason = "Interrupted")) } }
    }

    suspend fun deleteProfile(profileId: Long) = lock.withLock {
        db.withTransaction {
            dao.unassignProfile(profileId)
            dao.deleteProfile(profileId)
        }
    }

    suspend fun deleteSession(sessionId: Long): Boolean = lock.withLock {
        db.withTransaction {
            if (dao.deleteSession(sessionId) > 0) {
                dao.unlinkSessionSamples(sessionId)
                true
            } else {
                false
            }
        }
    }

    suspend fun clearHistory() = lock.withLock {
        db.withTransaction {
            dao.clearSamples()
            dao.clearSessions()
            dao.clearDays()
            dao.clearGaps()
            dao.clearDischargeCycle()
            dao.clearDischargeHistory()
            dao.clearCableTests()
        }
    }

    suspend fun resetDischargeCycle(r: Reading?) = lock.withLock {
        db.withTransaction {
            dao.getDischargeCycle()?.let { archiveDischarge(it, "Reset by user") }
            if (r != null) dao.putDischargeCycle(DischargeCycleMath.start(r).copy(active = r.plugged == false))
            else dao.clearDischargeCycle()
        }
    }

    suspend fun prune(days: Int) = lock.withLock {
        db.withTransaction {
            val cutoff = if (agePruneSafe) System.currentTimeMillis() - days * 86_400_000L else Long.MIN_VALUE
            dao.pruneDischargeHistory()
            dao.pruneSamples(cutoff)
            dao.pruneSessions(if (agePruneSafe) System.currentTimeMillis() - 365 * 86_400_000L else Long.MIN_VALUE)
            dao.pruneGaps(cutoff)
            if (agePruneSafe) dao.pruneDays(DailyMath.day(System.currentTimeMillis()) - 729)
        }
    }
}

private val Context.pulseSettings by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    private val ca = booleanPreferencesKey("chargeAlert")
    private val cl = intPreferencesKey("chargeLimit")
    private val lba = booleanPreferencesKey("lowBatteryAlert")
    private val lbl = intPreferencesKey("lowBatteryLimit")
    private val ha = booleanPreferencesKey("heatAlert")
    private val uda = booleanPreferencesKey("unusualDrainAlert")
    private val hl = intPreferencesKey("heatLimit")
    private val iv = intPreferencesKey("interval")
    private val th = stringPreferencesKey("theme")
    private val dc = booleanPreferencesKey("dynamicColor")
    private val am = booleanPreferencesKey("amoledDark")
    private val cap = intPreferencesKey("designCapacity")
    private val cola = booleanPreferencesKey("coldAlert")
    private val coll = intPreferencesKey("coldLimit")
    private val qhe = booleanPreferencesKey("quietHoursEnabled")
    private val qhs = intPreferencesKey("quietStartMin")
    private val qheEnd = intPreferencesKey("quietEndMin")
    private val dcb = booleanPreferencesKey("dualCellBattery")
    private val pcm = booleanPreferencesKey("partialCapacityMode")
    private val sim = stringPreferencesKey("statusIconMode")
    private val tu = stringPreferencesKey("tempUnit")
    private val fa = booleanPreferencesKey("fullAlert")
    private val rc = booleanPreferencesKey("repeatChargeAlert")
    private val wt = stringPreferencesKey("widgetTheme")
    private val sic = booleanPreferencesKey("siliconCarbonBattery")
    private val aca = booleanPreferencesKey("audibleChargeAlarm")
    private val cav = booleanPreferencesKey("chargeAlarmVibrate")
    private val afi = booleanPreferencesKey("alarmFadeIn")
    private val asu = stringPreferencesKey("alarmSoundUri")
    private val cum = stringPreferencesKey("currentUnitMode")
    private val ics = booleanPreferencesKey("invertCurrentSign")
    private val diagResults = stringPreferencesKey("diagnosticOutcomes")
    private val onboardingDone = booleanPreferencesKey("onboardingCompleted")

    private val portableInts get() = listOf(cl, lbl, hl, iv, cap, coll, qhs, qheEnd)
    private val portableBooleans get() = listOf(ca, lba, ha, uda, dc, am, cola, qhe, dcb, pcm, fa, rc, sic, aca, cav, afi, ics)
    private val portableStrings get() = listOf(th, sim, tu, wt, cum, diagResults)

    suspend fun exportBackup(): Map<String, Any> = context.pulseSettings.data.first().asMap()
        .filterKeys { key -> key in portableInts || key in portableBooleans || key in portableStrings }
        .mapKeys { it.key.name }

    suspend fun restoreBackup(rows: org.json.JSONArray) {
        val incoming = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            .associate { it.optString("key") to it.opt("value") }
        // Ringtone URIs are device-specific and are never restored.
        context.pulseSettings.edit { target ->
            portableInts.forEach { key ->
                target.remove(key)
                (incoming[key.name] as? Number)?.toLong()?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }
                    ?.let { target[key] = it.toInt() }
            }
            portableBooleans.forEach { key -> target.remove(key); (incoming[key.name] as? Boolean)?.let { target[key] = it } }
            portableStrings.forEach { key -> target.remove(key); (incoming[key.name] as? String)?.takeIf { it.length <= 100_000 }?.let { target[key] = it } }
            target.remove(asu)
        }
    }

    val flow = context.pulseSettings.data.map { p ->
        Preferences(
            chargeAlert = p[ca] ?: false,
            chargeLimit = (p[cl] ?: 80).coerceIn(50, 100),
            lowBatteryAlert = p[lba] ?: false,
            lowBatteryLimit = (p[lbl] ?: 20).coerceIn(5, 40),
            heatAlert = p[ha] ?: true,
            unusualDrainAlert = p[uda] ?: false,
            heatLimit = (p[hl] ?: 42).coerceIn(30, 55),
            intervalSec = (p[iv] ?: 15).coerceIn(5, 60),
            theme = p[th] ?: "System",
            dynamicColor = p[dc] ?: false,
            amoledDark = p[am] ?: false,
            designCapacityMah = p[cap]?.takeIf { it in 500..40000 },
            coldAlert = p[cola] ?: false,
            coldLimit = (p[coll] ?: 5).coerceIn(0, 15),
            quietHoursEnabled = p[qhe] ?: false,
            quietStartMin = (p[qhs] ?: 1380).coerceIn(0, 1439),
            quietEndMin = (p[qheEnd] ?: 420).coerceIn(0, 1439),
            dualCellBattery = p[dcb] ?: false,
            partialCapacityMode = p[pcm] ?: false,
            statusIconMode = p[sim]?.takeIf { it in setOf("App", "Percent", "Temp") } ?: "App",
            tempUnit = p[tu]?.takeIf { it in setOf("C", "F") } ?: "C",
            fullAlert = p[fa] ?: false,
            repeatChargeAlert = p[rc] ?: false,
            widgetTheme = p[wt]?.takeIf { it in setOf("Dark", "Light", "Transparent") } ?: "Dark",
            siliconCarbonBattery = p[sic] ?: false,
            audibleChargeAlarm = p[aca] ?: true,
            chargeAlarmVibrate = p[cav] ?: true,
            alarmFadeIn = p[afi] ?: false,
            alarmSoundUri = p[asu]?.takeIf { it.isNotBlank() },
            currentUnitMode = p[cum]?.takeIf { it in setOf("Auto", "uA", "mA") } ?: "Auto",
            invertCurrentSign = p[ics] ?: false
        )
    }

    val diagnosticOutcomesFlow: Flow<Map<HardwareTestId, HardwareTestOutcome>> =
        context.pulseSettings.data.map { p -> DiagnosticPersistence.decode(p[diagResults]) }

    suspend fun saveTestOutcome(id: HardwareTestId, outcome: HardwareTestOutcome) {
        context.pulseSettings.edit { prefs ->
            val updated = DiagnosticPersistence.decode(prefs[diagResults]).toMutableMap()
            updated[id] = outcome
            prefs[diagResults] = DiagnosticPersistence.encode(updated)
        }
    }

    suspend fun clearTestOutcomes() {
        context.pulseSettings.edit { it.remove(diagResults) }
    }

    val onboardingCompletedFlow: Flow<Boolean> =
        context.pulseSettings.data.map { p -> p[onboardingDone] ?: false }

    suspend fun completeOnboarding() {
        context.pulseSettings.edit { it[onboardingDone] = true }
    }

    suspend fun save(p: Preferences) {
        context.pulseSettings.edit {
            it[ca] = p.chargeAlert
            it[cl] = p.chargeLimit
            it[lba] = p.lowBatteryAlert
            it[lbl] = p.lowBatteryLimit
            it[ha] = p.heatAlert
            it[uda] = p.unusualDrainAlert
            it[hl] = p.heatLimit
            it[iv] = p.intervalSec
            it[th] = p.theme
            it[dc] = p.dynamicColor
            it[am] = p.amoledDark
            if (p.designCapacityMah == null) it.remove(cap) else it[cap] = p.designCapacityMah
            it[cola] = p.coldAlert
            it[coll] = p.coldLimit
            it[qhe] = p.quietHoursEnabled
            it[qhs] = p.quietStartMin
            it[qheEnd] = p.quietEndMin
            it[dcb] = p.dualCellBattery
            it[pcm] = p.partialCapacityMode
            it[sim] = p.statusIconMode
            it[tu] = p.tempUnit
            it[fa] = p.fullAlert
            it[rc] = p.repeatChargeAlert
            it[wt] = p.widgetTheme
            it[sic] = p.siliconCarbonBattery
            it[aca] = p.audibleChargeAlarm
            it[cav] = p.chargeAlarmVibrate
            it[afi] = p.alarmFadeIn
            if (p.alarmSoundUri.isNullOrBlank()) it.remove(asu) else it[asu] = p.alarmSoundUri
            it[cum] = p.currentUnitMode
            it[ics] = p.invertCurrentSign
        }
    }
}

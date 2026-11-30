package io.github.nabin47.uptimeloom.data

import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Back up everything to one JSON file, and restore it -- to move to a new
 * phone or reinstall without losing anything. Restore also accepts the CSV
 * spreadsheet export (sessions and days off).
 */
object Backup {
    private const val FORMAT = "uptime-loom-backup"

    data class Result(val places: Int, val sessions: Int, val daysOff: Int, val fromSpreadsheet: Boolean)

    suspend fun export(db: AppDb, settings: AppSettings): String {
        val root = JSONObject()
            .put("format", FORMAT).put("version", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("settings", JSONObject()
                .put("weekStart", settings.weekStart.value)
                .put("weekend", JSONArray(settings.weekend.map { it.value }))
                .put("weeklyTargetH", settings.weeklyTargetH.toDouble())
                .put("workStartMin", settings.workStartMin ?: -1)
                .put("workEndMin", settings.workEndMin ?: -1)
                .put("arriveDelayMin", settings.arriveDelayMin)
                .put("leaveDelayMin", settings.leaveDelayMin)
                .put("notifications", settings.notifications)
                .put("theme", settings.theme.name)
                .put("dynamicColor", settings.dynamicColor)
                .put("trackOnOpenOnly", settings.trackOnOpenOnly))
            .put("places", JSONArray(db.places().all().map {
                JSONObject().put("id", it.id).put("name", it.name).put("lat", it.lat).put("lng", it.lng)
                    .put("radiusM", it.radiusM).put("enabled", it.enabled)
            }))
            .put("sessions", JSONArray(db.sessions().all().map {
                JSONObject().put("id", it.id).put("start", it.start).put("end", it.end ?: JSONObject.NULL)
                    .put("placeId", it.placeId ?: JSONObject.NULL).put("source", it.source)
                    .put("note", it.note).put("edited", it.edited)
            }))
            .put("daysOff", JSONArray(db.daysOff().all().map { JSONObject().put("date", it.date).put("note", it.note) }))
        return root.toString(2)
    }

    /** Replaces current data with the file's contents. Throws with a readable message if the file isn't usable. */
    suspend fun restore(db: AppDb, settingsRepo: SettingsRepo, text: String): Result {
        val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return if (trimmed.startsWith("{")) restoreJson(db, settingsRepo, trimmed) else restoreCsv(db, trimmed)
    }

    private suspend fun restoreJson(db: AppDb, settingsRepo: SettingsRepo, text: String): Result {
        val root = runCatching { JSONObject(text) }.getOrElse { error("This isn't an Uptime Loom backup file.") }
        if (root.optString("format") != FORMAT) error("This isn't an Uptime Loom backup file.")
        val places = root.optJSONArray("places").objects().map {
            Place(it.getLong("id"), it.getString("name"), it.getDouble("lat"), it.getDouble("lng"), it.getInt("radiusM"), it.optBoolean("enabled", true))
        }
        val sessions = root.optJSONArray("sessions").objects().map {
            Session(
                id = it.getLong("id"), start = it.getLong("start"),
                end = if (it.isNull("end")) null else it.getLong("end"),
                placeId = if (it.isNull("placeId")) null else it.getLong("placeId"),
                source = it.optString("source", Session.SOURCE_AUTO), note = it.optString("note", ""),
                edited = it.optBoolean("edited", false),
            )
        }
        val days = root.optJSONArray("daysOff").objects().map { DayOff(it.getString("date"), it.optString("note", "")) }
        db.withTransaction {
            db.presence().clear(); db.sessions().clear(); db.places().clear(); db.daysOff().clear()
            db.places().insertAll(places); db.sessions().insertAll(sessions); db.daysOff().insertAll(days)
        }
        root.optJSONObject("settings")?.let { s ->
            settingsRepo.update { cur ->
                cur.copy(
                    weekStart = runCatching { DayOfWeek.of(s.getInt("weekStart")) }.getOrDefault(cur.weekStart),
                    weekend = s.optJSONArray("weekend")?.let { a -> (0 until a.length()).mapNotNull { i -> runCatching { DayOfWeek.of(a.getInt(i)) }.getOrNull() }.toSet() } ?: cur.weekend,
                    weeklyTargetH = s.optDouble("weeklyTargetH", cur.weeklyTargetH.toDouble()).toFloat(),
                    workStartMin = s.optInt("workStartMin", cur.workStartMin ?: -1).takeIf { it >= 0 },
                    workEndMin = s.optInt("workEndMin", cur.workEndMin ?: -1).takeIf { it >= 0 },
                    arriveDelayMin = s.optInt("arriveDelayMin", cur.arriveDelayMin),
                    leaveDelayMin = s.optInt("leaveDelayMin", cur.leaveDelayMin),
                    notifications = s.optBoolean("notifications", cur.notifications),
                    theme = runCatching { ThemeMode.valueOf(s.getString("theme")) }.getOrDefault(cur.theme),
                    dynamicColor = s.optBoolean("dynamicColor", cur.dynamicColor),
                    trackOnOpenOnly = s.optBoolean("trackOnOpenOnly", cur.trackOnOpenOnly),
                    onboarded = true,
                )
            }
        }
        return Result(places.size, sessions.size, days.size, fromSpreadsheet = false)
    }

    /** The CSV from "Export" (Date,Day,Type,Start,End,Hours,Area,Note). Areas are matched by name. */
    private suspend fun restoreCsv(db: AppDb, text: String): Result {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty() || !lines.first().startsWith("Date,Day,Type,Start,End")) {
            error("This file isn't an Uptime Loom backup or spreadsheet export.")
        }
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val zone = ZoneId.systemDefault()
        fun ms(v: String) = LocalDateTime.parse(v.trim(), fmt).atZone(zone).toInstant().toEpochMilli()
        val placesByName = db.places().all().associateBy { it.name.trim().lowercase() }
        val sessions = ArrayList<Session>(); val days = ArrayList<DayOff>()
        for (line in lines.drop(1)) {
            val f = parseCsvLine(line)
            if (f.size < 5) continue
            val type = f[2].trim()
            val note = f.getOrElse(7) { "" }
            when (type) {
                "day off" -> days += DayOff(f[0].trim(), note)
                "day total" -> Unit
                else -> runCatching {
                    sessions += Session(
                        start = ms(f[3]),
                        end = if (f[4].trim() == "running" || f[4].isBlank()) null else ms(f[4]),
                        placeId = placesByName[f.getOrElse(6) { "" }.trim().lowercase()]?.id,
                        source = if (type == "manual") Session.SOURCE_MANUAL else Session.SOURCE_AUTO,
                        note = note, edited = type == "edited",
                    )
                }
            }
        }
        if (sessions.isEmpty() && days.isEmpty()) error("No sessions found in this file.")
        // Only the latest open session may stay running.
        val lastOpen = sessions.lastOrNull { it.end == null }
        val cleaned = sessions.map { if (it.end == null && it !== lastOpen) it.copy(end = it.start) else it }
        db.withTransaction {
            db.presence().clear(); db.sessions().clear(); db.daysOff().clear()
            db.sessions().insertAll(cleaned); db.daysOff().insertAll(days)
        }
        return Result(0, cleaned.size, days.size, fromSpreadsheet = true)
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    /** Splits one CSV line, honouring "quoted, fields" and doubled quotes. */
    fun parseCsvLine(line: String): List<String> {
        val out = ArrayList<String>(); val sb = StringBuilder(); var quoted = false; var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += sb.toString(); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out
    }
}

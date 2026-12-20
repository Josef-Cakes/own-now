package app.own.launcher

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.Instant

data class OwnSettings(
    val schedule: Schedule = Schedule(),
    val delay: Int = 20,
    val onboarded: Boolean = false,
    val morningApps: Set<String>? = null,
    val sessionApps: Set<String>? = null,
    val morningDelay: Int = 20
)

/** Null means never configured; an empty set is a deliberate selection. */
fun initializeMissingAppSelections(
    settings: OwnSettings, morningDefaults: Set<String>, sessionDefaults: Set<String>
): OwnSettings = settings.copy(
    morningApps = settings.morningApps ?: morningDefaults.toSet(),
    sessionApps = settings.sessionApps ?: sessionDefaults.toSet()
)

data class Thought(val id: Long, val body: String, val created: Instant)

class OwnStore(context: Context) : SQLiteOpenHelper(context, "own.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE settings (name TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE thoughts (id INTEGER PRIMARY KEY, body TEXT NOT NULL, created INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE access (app TEXT PRIMARY KEY, period TEXT NOT NULL, " +
                "ready INTEGER, expiry INTEGER, duration_minutes INTEGER)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2 && newVersion >= 2) {
            db.execSQL("ALTER TABLE access ADD COLUMN duration_minutes INTEGER")
        }
        if (newVersion > 2) error("Missing OWN database migration to $newVersion")
    }

    fun settings(): OwnSettings {
        val values = readValues()
        val start = values["start"]?.toIntOrNull() ?: 300
        val end = values["end"]?.toIntOrNull() ?: 540
        val days = values["days"]?.toIntOrNull() ?: ALL_DAYS
        val enabled = values["enabled"] != "0"
        val schedule = if (Schedule.valid(start, end, days)) {
            Schedule(enabled, start, end, days)
        } else {
            Schedule(enabled = false)
        }
        return OwnSettings(
            schedule,
            values["delay"]?.toIntOrNull()?.takeIf { it in 1..60 } ?: 20,
            values["onboarded"] == "1",
            decodeApps(values["morningApps"]),
            decodeApps(values["sessionApps"]),
            (values["morningDelay"] ?: values["delay"])?.toIntOrNull()?.takeIf { it in 5..60 } ?: 20
        )
    }

    fun saveSettings(settings: OwnSettings, resetAccess: Boolean) = inTransaction {
        if (resetAccess) delete("access", null, null)
        put("enabled", if (settings.schedule.enabled) "1" else "0")
        put("start", settings.schedule.startMinute.toString())
        put("end", settings.schedule.endMinute.toString())
        put("days", settings.schedule.days.toString())
        put("delay", settings.delay.toString())
        put("morningDelay", settings.morningDelay.toString())
        put("onboarded", if (settings.onboarded) "1" else "0")
        put("morningApps", settings.morningApps?.joinToString(","))
        put("sessionApps", settings.sessionApps?.joinToString(","))
    }

    /** Initialize only missing lists, preserving even intentionally empty saved lists. */
    fun initializeAppSelections(morningDefaults: Set<String>, sessionDefaults: Set<String>): OwnSettings {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val previous = settings()
            val initialized = initializeMissingAppSelections(previous, morningDefaults, sessionDefaults)
            if (previous.morningApps == null) db.put("morningApps", initialized.morningApps!!.joinToString(","))
            if (previous.sessionApps == null) db.put("sessionApps", initialized.sessionApps!!.joinToString(","))
            db.setTransactionSuccessful()
            return initialized
        } finally {
            db.endTransaction()
        }
    }

    fun ensureBoot(token: String) {
        if (readValue("boot") == token) return
        inTransaction {
            clearSession()
            delete("access", null, null)
            put("boot", token)
        }
    }

    fun session(): Session? {
        val values = readValues()
        return sessionFrom(values)
    }

    private fun sessionFrom(values: Map<String, String>): Session? {
        val wall = values["sessionWall"]?.toLongOrNull() ?: return null
        val elapsed = values["sessionElapsed"]?.toLongOrNull() ?: return null
        val (baseline, shortcuts) = sessionAppSnapshot(decodeApps(values["sessionApps"]),
            decodeApps(values["sessionBaselineApps"]), decodeApps(values["sessionShortcutApps"]))
        return Session(Instant.ofEpochMilli(wall), elapsed,
            values["sessionExpiry"]?.toLongOrNull()?.let(Instant::ofEpochMilli), baseline, shortcuts)
    }

    fun startSession(session: Session, apps: Set<String>) = inTransaction {
        put("sessionApps", apps.joinToString(","))
        put("sessionWall", session.started.toEpochMilli().toString())
        put("sessionElapsed", session.elapsedStart.toString())
        put("sessionExpiry", session.expiresAt?.toEpochMilli()?.toString())
        put("sessionBaselineApps", (apps + PHONE).joinToString(","))
        put("sessionShortcutApps", (apps + PHONE).joinToString(","))
        delete("access", null, null)
    }

    /** Session key is checked inside the same transaction as the shortcut write. */
    fun updateShortcuts(expectedKey: String, app: String, add: Boolean): Session? {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = sessionFrom(readValues()) ?: return null
            if (current.key != expectedKey || app == PHONE) return null
            val updated = if (add) current.shortcutApps + app else current.shortcutApps - app
            db.put("sessionShortcutApps", updated.joinToString(","))
            // A session membership change supersedes any earlier one-off grant.
            // In particular, removing an app must not resurrect temporary access.
            db.delete("access", "app=? AND period=?", arrayOf(app, expectedKey))
            db.setTransactionSuccessful()
            return current.copy(shortcutApps = updated)
        } finally { db.endTransaction() }
    }

    fun endSession() = inTransaction {
        clearSession()
        delete("access", "period LIKE ?", arrayOf("session:%"))
    }

    fun endSession(expectedKey: String): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (sessionFrom(readValues())?.key != expectedKey) return false
            db.clearSession()
            db.delete("access", "period=?", arrayOf(expectedKey))
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction() }
    }

    fun clearGrantsForPreviousPeriods(period: String?) {
        if (period == null) writableDatabase.delete("access", null, null)
        else writableDatabase.delete("access", "period<>?", arrayOf(period))
    }

    fun access(app: String): AppAccess? =
        readableDatabase.rawQuery("SELECT period,ready,expiry,duration_minutes FROM access WHERE app=?", arrayOf(app)).use {
            if (it.moveToFirst()) {
                AppAccess(
                    it.getString(0),
                    if (it.isNull(1)) null else it.getLong(1),
                    if (it.isNull(2)) null else it.getLong(2),
                    if (it.isNull(3)) null else it.getInt(3)
                )
            } else null
        }

    fun grants(period: String): Map<String, AppAccess> = readableDatabase.rawQuery(
        "SELECT app,expiry FROM access WHERE period=? AND expiry IS NOT NULL", arrayOf(period)
    ).use { cursor ->
        buildMap {
            while (cursor.moveToNext()) put(cursor.getString(0), AppAccess(period, grantUntil = cursor.getLong(1)))
        }
    }

    fun saveAccess(app: String, access: AppAccess) {
        writableDatabase.replaceOrThrow("access", null, ContentValues().apply {
            put("app", app)
            put("period", access.period)
            put("ready", access.readyAt)
            put("expiry", access.grantUntil)
            put("duration_minutes", access.durationMinutes)
        })
    }

    /** Replace only the exact expired grant the user chose to extend. */
    fun extendAccess(app: String, period: String, oldDeadline: Long, elapsed: Long, newDeadline: Long): Boolean =
        writableDatabase.update("access", ContentValues().apply { put("expiry", newDeadline) },
            "app=? AND period=? AND expiry=? AND expiry<=? AND duration_minutes BETWEEN 1 AND 60",
            arrayOf(app, period, oldDeadline.toString(), elapsed.toString())) == 1

    fun replaceExpiry(app: String, period: String, expected: Long, replacement: Long): Boolean =
        writableDatabase.update("access", ContentValues().apply { put("expiry", replacement) },
            "app=? AND period=? AND expiry=?", arrayOf(app, period, expected.toString())) == 1

    fun removeAccess(app: String, period: String, expected: Long) {
        writableDatabase.delete("access", "app=? AND period=? AND expiry=?",
            arrayOf(app, period, expected.toString()))
    }

    fun thoughts(): List<Thought> = readableDatabase.rawQuery(
        "SELECT id,body,created FROM thoughts ORDER BY created DESC,id DESC", null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(Thought(cursor.getLong(0), cursor.getString(1), Instant.ofEpochMilli(cursor.getLong(2))))
            }
        }
    }

    fun thought(id: Long): Thought? = readableDatabase.rawQuery(
        "SELECT body,created FROM thoughts WHERE id=?", arrayOf(id.toString())
    ).use {
        if (it.moveToFirst()) Thought(id, it.getString(0), Instant.ofEpochMilli(it.getLong(1))) else null
    }

    fun saveThought(body: String, created: Instant) {
        writableDatabase.insertOrThrow("thoughts", null, ContentValues().apply {
            put("body", body)
            put("created", created.toEpochMilli())
        })
    }

    fun deleteThought(id: Long) {
        writableDatabase.delete("thoughts", "id=?", arrayOf(id.toString()))
    }

    private fun readValues(): Map<String, String> =
        readableDatabase.rawQuery("SELECT name,value FROM settings", null).use { cursor ->
            buildMap {
                while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1))
            }
        }

    private fun readValue(name: String): String? =
        readableDatabase.rawQuery("SELECT value FROM settings WHERE name=?", arrayOf(name)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private fun decodeApps(value: String?): Set<String>? =
        value?.split(',')?.filter(String::isNotEmpty)?.toSet()

    private fun SQLiteDatabase.clearSession() {
        delete("settings", "name IN ('sessionWall','sessionElapsed','sessionExpiry','sessionBaselineApps','sessionShortcutApps')", null)
    }

    private fun SQLiteDatabase.put(name: String, value: String?) {
        if (value == null) {
            delete("settings", "name=?", arrayOf(name))
        } else {
            replaceOrThrow("settings", null, ContentValues().apply {
                put("name", name)
                put("value", value)
            })
        }
    }

    private inline fun inTransaction(block: SQLiteDatabase.() -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

package io.github.simbridge

import android.content.Context
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import java.io.File

/**
 * Where the texts are kept: "texts.db", encrypted with SQLCipher and a key only this phone can open.
 * Versions before 2.14 used the unencrypted "messages.db": it is copied once, the copy is checked, and
 * only then is the old file deleted. If anything goes wrong the old file stays in use until next time.
 */
internal object TextsDb {
    private const val PLAIN = "messages.db"
    private const val SAFE = "texts.db"
    private val TABLES = listOf("m", "c", "sched")

    /** Never deletes a damaged file by itself, unlike the default. */
    private val keepFile = DatabaseErrorHandler { _, e -> Log.w("texts database: damaged", e) }

    fun helper(ctx: Context, version: Int, create: (SQLiteDatabase) -> Unit, upgrade: (SQLiteDatabase, Int) -> Unit): SQLiteOpenHelper {
        System.loadLibrary("sqlcipher")
        val (name, key) = choose(ctx, version)
        return object : SQLiteOpenHelper(ctx, name, key, null, version, 0, keepFile, null, false) {
            override fun onCreate(db: SQLiteDatabase) = create(db)
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = upgrade(db, oldVersion)
        }
    }

    /** The file to open and its key (empty: not encrypted). */
    private fun choose(ctx: Context, version: Int): Pair<String, String> {
        val plain = ctx.getDatabasePath(PLAIN)
        val safe = ctx.getDatabasePath(SAFE)
        safe.parentFile?.mkdirs()
        val key = Vault.databaseKey(ctx)
        if (safe.exists() && key != null) {
            if (plain.exists()) ctx.deleteDatabase(PLAIN)   // the copy was finished, the clean-up wasn't
            return SAFE to key
        }
        if (safe.exists()) {
            // The phone lost the key, so nothing can read this file. The SIM phone still has the texts.
            Log.w("texts database: key lost, starting a new one")
            move(safe, File(safe.path + ".lost"))
        }
        val k = key ?: Vault.newDatabaseKey(ctx) ?: return PLAIN to ""
        if (!plain.exists()) return SAFE to k
        return if (encrypt(plain, safe, k, version)) { ctx.deleteDatabase(PLAIN); SAFE to k } else PLAIN to ""
    }

    private fun encrypt(plain: File, safe: File, key: String, version: Int): Boolean {
        val tmp = File(safe.path + ".tmp")
        SIDE.forEach { File(tmp.path + it).delete() }
        return runCatching {
            val before = open(plain, "").use { db ->
                check(db.version in 1..version) { "version ${db.version}" }
                db.execSQL("ATTACH DATABASE ? AS safe KEY ?", arrayOf<Any>(tmp.path, key))
                db.rawExecSQL("SELECT sqlcipher_export('safe')")
                db.rawExecSQL("PRAGMA safe.user_version = ${db.version}")
                db.rawExecSQL("DETACH DATABASE safe")
                fingerprint(db)
            }
            val after = open(tmp, key).use { db ->
                check(one(db, "PRAGMA quick_check") == "ok") { "copy damaged" }
                fingerprint(db)
            }
            check(before == after) { "copy differs: $before, $after" }
            check(tmp.renameTo(safe)) { "can't rename" }
            Log.i("texts database: encrypted ($after)")
            true
        }.onFailure { Log.w("texts database: not encrypted yet", it); SIDE.forEach { s -> File(tmp.path + s).delete() } }.getOrDefault(false)
    }

    // "Create" also applies to files attached to this one: without it the copy could not be made.
    private fun open(f: File, key: String) = SQLiteDatabase.openDatabase(f.path, key, null,
        SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY, keepFile, null)

    private fun one(db: SQLiteDatabase, sql: String): String =
        db.rawQuery(sql, emptyArray<String>()).use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }

    /** Version, rows per table and total length of the texts: equal before and after. */
    private fun fingerprint(db: SQLiteDatabase): String {
        val have = TABLES.filter { one(db, "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='$it'") == "1" }
        return "v${db.version} " + have.joinToString { "$it=${one(db, "SELECT COUNT(*) FROM $it")}" } +
            " chars=" + one(db, "SELECT COALESCE(SUM(LENGTH(body)), 0) FROM m")
    }

    private val SIDE = listOf("", "-journal", "-wal", "-shm")
    private fun move(from: File, to: File) = SIDE.forEach { File(to.path + it).delete(); File(from.path + it).renameTo(File(to.path + it)) }
}
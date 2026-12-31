package io.github.simbridge

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri

class LinkApp : Application() {
    val core by lazy { LinkCore(this) }

    override fun onCreate() {
        super.onCreate()
        AppLock.install(this)
        dropPhotoBackup()
    }

    /** What the photo backup of older versions left: its list of files and the access to the chosen folders. */
    private fun dropPhotoBackup() {
        core.prefs.takeOldBackupFolders().forEach {
            runCatching { contentResolver.releasePersistableUriPermission(Uri.parse(it),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        }
        if (getDatabasePath("backup.db").exists()) deleteDatabase("backup.db")
    }

    companion object {
        fun core(context: Context): LinkCore = (context.applicationContext as LinkApp).core
    }
}

object Log {
    private const val TAG = "SimBridge"
    fun i(msg: String) { android.util.Log.i(TAG, msg) }
    fun w(msg: String, t: Throwable? = null) { android.util.Log.w(TAG, msg, t) }
}

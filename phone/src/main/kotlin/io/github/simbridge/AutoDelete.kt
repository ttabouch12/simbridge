package io.github.simbridge

import java.io.File

/** Deletes texts, call transcripts and recordings older than [Prefs.autoDeleteDays]. Starred texts stay. */
object AutoDelete {
    fun run(core: LinkCore) {
        val days = core.prefs.autoDeleteDays
        if (days <= 0) return
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        val ctx = core.context
        Thread({
            runCatching {
                val (files, sys) = core.store.deleteBefore(cutoff)
                files.forEach { File(File(ctx.filesDir, "mms"), it).delete() }
                SystemSms.delete(ctx, sys)
            }.onFailure { Log.w("auto-delete: texts", it) }
            runCatching { Transcripts.all(ctx).filter { it.start < cutoff }.forEach(Transcripts::delete) }.onFailure { Log.w("auto-delete: transcripts", it) }
            if (!BuildConfig.PLAY) Recordings.list(ctx).filter { it.date < cutoff }.forEach { r ->
                runCatching { ctx.contentResolver.delete(r.uri, null, null) }.onFailure { Log.w("auto-delete: recording", it) }
            }
        }, "auto-delete").start()
    }
}

package io.github.simbridge

import android.content.Context

/** The Google Play edition has no call translation. */
@Suppress("UNUSED_PARAMETER")
object OfflineTranslate {
    fun translate(ctx: Context, text: String, from: String, to: String): String? = null
    fun prepare(ctx: Context, a: String, b: String) = Unit
}

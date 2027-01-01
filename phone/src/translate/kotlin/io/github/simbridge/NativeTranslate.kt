package io.github.simbridge

/** The C++ translation engine (src/translate/cpp). Paths and text cross as UTF-8 bytes. */
internal object NativeTranslate {
    /** False on phones the engine isn't built for (32-bit ones). */
    val available: Boolean = runCatching { System.loadLibrary("simbridge_translate") }
        .onFailure { Log.w("translate: no offline engine on this phone", it) }.isSuccess

    /** Loads a model and returns its handle. [target] is empty when both languages share one vocabulary. */
    @JvmStatic external fun open(model: ByteArray, lex: ByteArray, source: ByteArray, target: ByteArray): Long
    /** Translates with [first], then with [second] (0: none). Never call it with a closed handle. */
    @JvmStatic external fun translate(first: Long, second: Long, text: ByteArray): ByteArray
    @JvmStatic external fun close(model: Long)
}
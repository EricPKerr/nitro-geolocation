package com.margelo.nitro.geolocation.background

import android.util.Log

/**
 * Lightweight tagged logger for the background location pipeline.
 *
 * The background delivery path runs across a foreground service and broadcast receivers, where a
 * misconfiguration can silently stop location delivery with no error. This logger makes that
 * path observable from logcat.
 *
 * Verbose [d] logs are gated behind [verbose]. NitroUI compiles module sources into its runtime
 * library, so this module has no BuildConfig of its own to read a debug flag from; enable them
 * with `adb shell setprop log.tag.NitroGeolocation DEBUG`. [w] and [e] always emit because they
 * mark real delivery or registration failures.
 */
internal object NitroGeoLog {
    @PublishedApi
    internal const val TAG = "NitroGeolocation"

    @Volatile
    var verbose: Boolean = Log.isLoggable(TAG, Log.DEBUG)

    fun d(message: String) {
        if (verbose) Log.d(TAG, message)
    }

    inline fun d(message: () -> String) {
        if (verbose) Log.d(TAG, message())
    }

    fun w(message: String, error: Throwable? = null) {
        Log.w(TAG, message, error)
    }

    fun e(message: String, error: Throwable? = null) {
        Log.e(TAG, message, error)
    }
}

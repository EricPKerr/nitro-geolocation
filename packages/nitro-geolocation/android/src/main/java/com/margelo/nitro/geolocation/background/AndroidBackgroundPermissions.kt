package com.margelo.nitro.geolocation.background

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.margelo.nitro.geolocation.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class AndroidBackgroundPermissions(
    private val appContext: Context,
    private val configProvider: () -> BackgroundLocationOptions?
) {
    fun checkBackgroundPermission(activity: Activity? = null): BackgroundPermissionResult {
        val foreground = foregroundPermission()
        val background = backgroundPermission()
        return BackgroundPermissionResult(
            foreground = foreground,
            background = background,
            accuracyAuthorization = accuracyAuthorization(),
            canRequestBackgroundInline = Build.VERSION.SDK_INT < Build.VERSION_CODES.R,
            needsSettingsRedirect = background != BackgroundPermissionStatus.GRANTED,
            canAskAgain = foregroundCanAskAgain(activity, foreground)
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    // Bumped whenever the host Activity goes away. A request only touches the UI while the epoch
    // it started under is still current, which also covers an interrupt that arrives before its prompt.
    private val promptEpoch = AtomicInteger()
    private var inFlightRequest: Deferred<BackgroundPermissionResult>? = null
    private var inFlightEpoch = -1

    /** The prompt on screen: the epoch it was launched under and how to end it without a result. */
    private class ActivePrompt(val epoch: Int, val interrupt: () -> Unit)

    // Main thread only.
    private var activePrompt: ActivePrompt? = null

    /** Shows the system prompts this app still needs. Concurrent calls share one request. */
    suspend fun requestBackgroundPermission(
        activity: ComponentActivity?,
        epoch: Int
    ): BackgroundPermissionResult {
        val request = synchronized(this) {
            // Only calls made for the same Activity share a request. A retry after recreation
            // must not join the request that was interrupted.
            inFlightRequest?.takeIf { it.isActive && inFlightEpoch == epoch }
                ?: scope.async { performRequest(activity, epoch) }.also { started ->
                    inFlightRequest = started
                    inFlightEpoch = epoch
                    // This object lives for the whole process. Drop the finished request so it
                    // does not keep the Activity it captured alive after recreation.
                    started.invokeOnCompletion {
                        synchronized(this@AndroidBackgroundPermissions) {
                            if (inFlightRequest === started) inFlightRequest = null
                        }
                    }
                }
        }
        return request.await()
    }

    /** The epoch to pass to [requestBackgroundPermission]. Read it where the Activity is captured. */
    fun currentPromptEpoch(): Int = promptEpoch.get()

    /** Ends the prompt on screen, if any, so its caller gets the current state and can retry. */
    fun interruptPrompt() {
        promptEpoch.incrementAndGet()
        // Read the epoch when this runs, not when it was posted: a prompt launched for the
        // replacement Activity in between is current and must be left alone.
        mainHandler.post {
            val current = promptEpoch.get()
            activePrompt?.takeIf { it.epoch != current }?.interrupt?.invoke()
        }
    }

    private suspend fun performRequest(
        activity: ComponentActivity?,
        epoch: Int
    ): BackgroundPermissionResult {
        if (activity != null) {
            val permissions = mutableListOf<String>()
            if (foregroundPermission() != PermissionStatus.GRANTED) {
                permissions += Manifest.permission.ACCESS_FINE_LOCATION
                permissions += Manifest.permission.ACCESS_COARSE_LOCATION
            }
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q &&
                backgroundPermission() != BackgroundPermissionStatus.GRANTED) {
                permissions += Manifest.permission.ACCESS_BACKGROUND_LOCATION
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                configProvider()?.android?.requestNotificationPermission != false &&
                notificationPermission() != PermissionStatus.GRANTED) {
                permissions += Manifest.permission.POST_NOTIFICATIONS
            }
            if (permissions.isNotEmpty()) {
                val answered = requestPermissionsAndWait(activity, permissions.toTypedArray(), epoch)
                // An interrupted or timed-out prompt must not go on to open the settings screen.
                if (!answered) return checkBackgroundPermission()
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            backgroundPermission() != BackgroundPermissionStatus.GRANTED) {
            // Check the epoch and launch in one main-thread step, so a detach cannot slip between them.
            withContext(Dispatchers.Main.immediate) {
                if (promptEpoch.get() == epoch) openAppLocationSettings()
            }
        }
        return checkBackgroundPermission(activity)
    }

    fun openAppLocationSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", appContext.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
    }

    fun foregroundPermission(): PermissionStatus {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return if (fine || coarse) PermissionStatus.GRANTED else PermissionStatus.DENIED
    }

    fun backgroundPermission(): BackgroundPermissionStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return BackgroundPermissionStatus.GRANTED
        }
        return if (
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            BackgroundPermissionStatus.GRANTED
        } else {
            BackgroundPermissionStatus.DENIED
        }
    }

    fun notificationPermission(): PermissionStatus? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return if (
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            PermissionStatus.GRANTED
        } else {
            PermissionStatus.DENIED
        }
    }

    fun accuracyAuthorization(): AccuracyAuthorization {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return when {
            fine -> AccuracyAuthorization.FULL
            coarse -> AccuracyAuthorization.REDUCED
            else -> AccuracyAuthorization.UNKNOWN
        }
    }

    private fun foregroundCanAskAgain(
        activity: Activity?,
        foreground: PermissionStatus
    ): Boolean? {
        if (foreground == PermissionStatus.GRANTED) return false
        if (activity == null) return null

        val showsRationale =
            ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) || ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        return if (showsRationale) true else null
    }

    /** Returns true when the user answered the prompt, false when it was interrupted or timed out. */
    private suspend fun requestPermissionsAndWait(
        activity: ComponentActivity,
        permissions: Array<String>,
        epoch: Int
    ): Boolean {
        val answered = withTimeoutOrNull(PROMPT_TIMEOUT_MS) {
            // Registering and launching touch the Activity, so they run on the main thread.
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine<Boolean> { continuation ->
                    var launcher: ActivityResultLauncher<Array<String>>? = null
                    var prompt: ActivePrompt? = null
                    // Releases only this prompt, so cleanup that runs late cannot touch a newer one.
                    fun release() {
                        launcher?.unregister()
                        launcher = null
                        if (activePrompt === prompt) activePrompt = null
                    }
                    fun finish(answered: Boolean) {
                        release()
                        if (continuation.isActive) continuation.resume(answered)
                    }
                    if (promptEpoch.get() != epoch) {
                        // The Activity this request was made for is gone.
                        finish(false)
                        return@suspendCancellableCoroutine
                    }
                    try {
                        // A fresh key per prompt keeps a late result from settling a later request.
                        // The registry delivers the result without an Activity subclass hook.
                        val registered = activity.activityResultRegistry.register(
                            "$PERMISSION_RESULT_KEY.${UUID.randomUUID()}",
                            ActivityResultContracts.RequestMultiplePermissions()
                        ) { finish(true) }
                        launcher = registered
                        val current = ActivePrompt(epoch) { finish(false) }
                        prompt = current
                        activePrompt = current
                        registered.launch(permissions)
                    } catch (_: Exception) {
                        finish(false)
                    }
                    continuation.invokeOnCancellation { mainHandler.post { release() } }
                }
            }
        }
        return answered == true
    }

    private companion object {
        const val PERMISSION_RESULT_KEY = "com.margelo.nitro.geolocation.backgroundPermission"
        const val PROMPT_TIMEOUT_MS = 60_000L
    }
}

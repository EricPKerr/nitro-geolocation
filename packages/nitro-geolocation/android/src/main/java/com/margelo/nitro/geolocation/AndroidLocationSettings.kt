package com.margelo.nitro.geolocation

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager as AndroidLocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest as GmsLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.LocationSettingsStatusCodes
import com.google.android.gms.location.Priority
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private const val LOCATION_SETTINGS_RESULT_KEY = "com.margelo.nitro.geolocation.locationSettings"
private const val GOOGLE_LOCATION_ACCURACY_TIMEOUT_MS = 2_000L

internal class AndroidLocationSettings(
    private val context: Context,
    private val currentActivity: () -> ComponentActivity?,
    private val locationManager: AndroidLocationManager,
    private val createLocationError: (LocationErrorCode, String) -> LocationError
) {
    private data class ParsedSettingsOptions(
        val androidAccuracy: AndroidAccuracyResolution,
        val intervalMillis: Long,
        val fastestIntervalMillis: Long,
        val distanceFilterMeters: Float,
        val alwaysShow: Boolean,
        val needBle: Boolean
    ) {
        companion object {
            private const val DEFAULT_INTERVAL_MS = 5_000.0
            private const val DEFAULT_FASTEST_INTERVAL_MS = 1_000.0
            private const val DEFAULT_DISTANCE_FILTER_METERS = 0.0

            fun parse(options: LocationSettingsOptions?): ParsedSettingsOptions {
                return ParsedSettingsOptions(
                    androidAccuracy = resolveAndroidAccuracy(
                        options?.accuracy,
                        enableHighAccuracy = true
                    ),
                    intervalMillis = coercePositiveMillis(
                        options?.interval,
                        DEFAULT_INTERVAL_MS
                    ),
                    fastestIntervalMillis = coercePositiveMillis(
                        options?.fastestInterval,
                        DEFAULT_FASTEST_INTERVAL_MS
                    ),
                    distanceFilterMeters = (options?.distanceFilter
                        ?: DEFAULT_DISTANCE_FILTER_METERS)
                        .coerceAtLeast(0.0)
                        .toFloat(),
                    alwaysShow = options?.alwaysShow ?: true,
                    needBle = options?.needBle ?: false
                )
            }

            private fun coercePositiveMillis(value: Double?, defaultValue: Double): Long {
                val nextValue = value ?: defaultValue
                return when {
                    nextValue.isNaN() || nextValue <= 0.0 -> defaultValue.toLong()
                    nextValue.isInfinite() || nextValue >= Long.MAX_VALUE.toDouble() -> Long.MAX_VALUE
                    else -> nextValue.toLong()
                }
            }
        }
    }

    private data class PendingLocationSettingsRequest(
        val success: (LocationSettingsResult) -> Unit,
        val error: ((LocationError) -> Unit)?,
        val options: ParsedSettingsOptions
    )

    private val locationSettingsRequestGate =
        LocationSettingsRequestGate<PendingLocationSettingsRequest>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val disposed = AtomicBoolean(false)

    private var resolutionLauncher: ActivityResultLauncher<IntentSenderRequest>? = null

    private fun onResolutionResult(resultCode: Int) {
        releaseResolutionLauncher()
        val pendingRequest =
            locationSettingsRequestGate.consumeResolutionResult() ?: return

        if (resultCode == Activity.RESULT_OK) {
            checkLocationSettings(pendingRequest, shouldShowResolution = false)
            return
        }

        completeRequest(pendingRequest, LocationSettingsOutcome.CANCELLED)
    }

    private fun releaseResolutionLauncher() {
        resolutionLauncher?.unregister()
        resolutionLauncher = null
    }

    /**
     * The Activity showing the resolution dialog went away, and NitroUI does not restore its
     * pending result. Completes the request so the caller can ask again.
     */
    fun onActivityDetached() {
        if (resolutionLauncher == null) return
        releaseResolutionLauncher()
        val pendingRequest =
            locationSettingsRequestGate.consumeResolutionResult() ?: return
        completeRequest(pendingRequest, LocationSettingsOutcome.ACTIVITYMISSING)
    }

    /** Stops delivering results. A request still in flight is dropped without calling back. */
    fun dispose() {
        if (disposed.compareAndSet(false, true)) {
            locationSettingsRequestGate.clear()
            mainHandler.post { releaseResolutionLauncher() }
        }
    }

    fun hasServicesEnabled(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager.isLocationEnabled
        } else {
            isProviderEnabled(AndroidLocationManager.GPS_PROVIDER) ||
                isProviderEnabled(AndroidLocationManager.NETWORK_PROVIDER)
        }
    }

    fun getProviderStatus(
        failure: (Exception) -> Unit = { throw it },
        success: (LocationProviderStatus) -> Unit
    ) {
        runLocationSettingsOperation(onFailure = failure) {
            getGoogleLocationAccuracyEnabled providerStatus@{ googleLocationAccuracyEnabled ->
                val status = runLocationSettingsOperation(onFailure = failure) {
                    createProviderStatus(googleLocationAccuracyEnabled)
                } ?: return@providerStatus

                success(status)
            }
        }
    }

    private fun createProviderStatus(
        googleLocationAccuracyEnabled: Boolean?
    ): LocationProviderStatus {
        val googlePlayServicesAvailable = isGooglePlayServicesAvailable()

        return LocationProviderStatus(
            authorizationStatus = currentLocationAuthorizationStatus(),
            locationServicesEnabled = hasServicesEnabled(),
            backgroundModeEnabled = hasBackgroundLocationPermission(),
            gpsAvailable = isProviderEnabled(AndroidLocationManager.GPS_PROVIDER),
            networkAvailable = isProviderEnabled(AndroidLocationManager.NETWORK_PROVIDER),
            passiveAvailable = isProviderEnabled(AndroidLocationManager.PASSIVE_PROVIDER),
            googlePlayServicesAvailable = googlePlayServicesAvailable,
            googleLocationAccuracyEnabled = googleLocationAccuracyEnabled
        )
    }

    fun requestLocationSettings(
        success: (LocationSettingsResult) -> Unit,
        error: ((LocationError) -> Unit)?,
        options: LocationSettingsOptions?
    ) {
        if (disposed.get()) return

        val pendingRequest = PendingLocationSettingsRequest(
            success = success,
            error = error,
            options = ParsedSettingsOptions.parse(options)
        )

        if (!locationSettingsRequestGate.tryBegin(pendingRequest)) {
            error?.invoke(createLocationError(
                INTERNAL_ERROR,
                "A location settings request is already in progress."
            ))
            return
        }
        // dispose() may have cleared the gate between the check above and tryBegin.
        if (disposed.get()) {
            locationSettingsRequestGate.finish(pendingRequest)
            return
        }

        val playServicesAvailable = runLocationSettingsOperation(
            onFailure = { exception ->
                rejectRequest(
                    pendingRequest,
                    "Failed to inspect Google Play Services: ${exception.message ?: exception.javaClass.simpleName}"
                )
            }
        ) {
            isGooglePlayServicesAvailable()
        } ?: return

        if (!playServicesAvailable) {
            completeRequest(pendingRequest, LocationSettingsOutcome.UNAVAILABLE)
            return
        }

        checkLocationSettings(pendingRequest, shouldShowResolution = true)
    }

    private fun checkLocationSettings(
        pendingRequest: PendingLocationSettingsRequest,
        shouldShowResolution: Boolean
    ) {
        try {
            val settingsClient = LocationServices.getSettingsClient(context)
            settingsClient
                .checkLocationSettings(buildLocationSettingsRequest(pendingRequest.options))
                .addOnSuccessListener {
                    completeRequest(pendingRequest, LocationSettingsOutcome.SATISFIED)
                }
                .addOnFailureListener { exception ->
                    handleLocationSettingsFailure(
                        pendingRequest = pendingRequest,
                        shouldShowResolution = shouldShowResolution,
                        failureKind = classifyLocationSettingsFailure(exception),
                        exception = exception
                    )
                }
                .addOnCanceledListener {
                    handleLocationSettingsFailure(
                        pendingRequest = pendingRequest,
                        shouldShowResolution = shouldShowResolution,
                        failureKind = LocationSettingsFailureKind.CANCELLED
                    )
                }
        } catch (exception: Exception) {
            rejectRequest(
                pendingRequest,
                "Failed to start the location settings check: ${exception.message ?: exception.javaClass.simpleName}"
            )
        }
    }

    private fun handleLocationSettingsFailure(
        pendingRequest: PendingLocationSettingsRequest,
        shouldShowResolution: Boolean,
        failureKind: LocationSettingsFailureKind,
        exception: Exception? = null
    ) {
        val activity = currentActivity()
        when (selectLocationSettingsFailureAction(
            shouldShowResolution = shouldShowResolution,
            failureKind = failureKind,
            hasActivity = activity != null
        )) {
            LocationSettingsFailureAction.SHOW_RESOLUTION -> {
                showResolutionDialog(
                    exception as ResolvableApiException,
                    activity!!,
                    pendingRequest
                )
            }
            LocationSettingsFailureAction.COMPLETE_ACTIVITY_MISSING -> {
                completeRequest(
                    pendingRequest,
                    LocationSettingsOutcome.ACTIVITYMISSING
                )
            }
            LocationSettingsFailureAction.COMPLETE_UNAVAILABLE -> {
                completeRequest(
                    pendingRequest,
                    LocationSettingsOutcome.UNAVAILABLE
                )
            }
            LocationSettingsFailureAction.REJECT_REQUEST -> {
                val message = if (failureKind == LocationSettingsFailureKind.CANCELLED) {
                    "The location settings check was cancelled before it completed."
                } else {
                    "Failed to check location settings: ${exception?.message ?: exception?.javaClass?.simpleName ?: "unknown error"}"
                }
                rejectRequest(pendingRequest, message)
            }
        }
    }

    private fun showResolutionDialog(
        exception: ResolvableApiException,
        activity: ComponentActivity,
        pendingRequest: PendingLocationSettingsRequest
    ) {
        if (!locationSettingsRequestGate.beginAwaitingResolution(pendingRequest)) return

        // The registry delivers the result without an Activity subclass hook, so any NitroUI host works.
        // A fresh key per dialog keeps a late result from settling a later request.
        releaseResolutionLauncher()
        try {
            check(!disposed.get()) { "The geolocation object was disposed." }
            val launcher = activity.activityResultRegistry.register(
                "$LOCATION_SETTINGS_RESULT_KEY.${UUID.randomUUID()}",
                ActivityResultContracts.StartIntentSenderForResult()
            ) { result -> onResolutionResult(result.resultCode) }
            resolutionLauncher = launcher
            launcher.launch(IntentSenderRequest.Builder(exception.resolution).build())
        } catch (_: Exception) {
            // Registration or launch failed: take the request back from the dialog phase and finish it.
            releaseResolutionLauncher()
            locationSettingsRequestGate.consumeResolutionResult()
            completeRequest(pendingRequest, LocationSettingsOutcome.UNAVAILABLE)
        }
    }

    private fun completeRequest(
        pendingRequest: PendingLocationSettingsRequest,
        outcome: LocationSettingsOutcome
    ) {
        if (!locationSettingsRequestGate.beginCompleting(pendingRequest)) return

        getProviderStatus(
            success = { providerStatus ->
                if (!locationSettingsRequestGate.finish(pendingRequest)) {
                    return@getProviderStatus
                }
                if (disposed.get()) return@getProviderStatus

                pendingRequest.success(LocationSettingsResult(
                    outcome = outcome,
                    providerStatus = providerStatus
                ))
            },
            failure = { exception ->
                rejectRequest(
                    pendingRequest,
                    "Failed to read location provider status: ${exception.message ?: exception.javaClass.simpleName}"
                )
            }
        )
    }

    private fun rejectRequest(
        pendingRequest: PendingLocationSettingsRequest,
        message: String
    ) {
        if (!locationSettingsRequestGate.finish(pendingRequest)) return
        if (disposed.get()) return

        pendingRequest.error?.invoke(createLocationError(INTERNAL_ERROR, message))
    }

    private fun buildLocationSettingsRequest(
        options: ParsedSettingsOptions
    ): LocationSettingsRequest {
        val priority = when (options.androidAccuracy.mode) {
            AndroidAccuracyMode.HIGH -> Priority.PRIORITY_HIGH_ACCURACY
            AndroidAccuracyMode.BALANCED -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
            AndroidAccuracyMode.LOW -> Priority.PRIORITY_LOW_POWER
            AndroidAccuracyMode.PASSIVE -> Priority.PRIORITY_PASSIVE
        }

        val request = GmsLocationRequest
            .Builder(priority, options.intervalMillis)
            .setMinUpdateIntervalMillis(options.fastestIntervalMillis)
            .setMinUpdateDistanceMeters(options.distanceFilterMeters)
            .build()

        return LocationSettingsRequest
            .Builder()
            .addLocationRequest(request)
            .setAlwaysShow(options.alwaysShow)
            .setNeedBle(options.needBle)
            .build()
    }

    private fun isProviderEnabled(provider: String): Boolean {
        return try {
            locationManager.isProviderEnabled(provider)
        } catch (e: Exception) {
            false
        }
    }

    private fun hasBackgroundLocationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true

        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun currentLocationAuthorizationStatus(): LocationAuthorizationStatus {
        val foregroundGranted = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ).any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        return when {
            !foregroundGranted -> LocationAuthorizationStatus.DENIED
            hasBackgroundLocationPermission() -> LocationAuthorizationStatus.ALWAYS
            else -> LocationAuthorizationStatus.WHENINUSE
        }
    }

    private fun getGoogleLocationAccuracyEnabled(success: (Boolean?) -> Unit) {
        if (!isGooglePlayServicesAvailable()) {
            success(null)
            return
        }

        val didComplete = AtomicBoolean(false)
        val timeoutRunnable = Runnable {
            if (didComplete.compareAndSet(false, true)) {
                success(null)
            }
        }

        fun complete(value: Boolean?) {
            if (didComplete.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                success(value)
            }
        }

        mainHandler.postDelayed(timeoutRunnable, GOOGLE_LOCATION_ACCURACY_TIMEOUT_MS)

        try {
            LocationServices
                .getSettingsClient(context)
                .isGoogleLocationAccuracyEnabled
                .addOnSuccessListener { enabled ->
                    complete(enabled)
                }
                .addOnFailureListener {
                    complete(null)
                }
                .addOnCanceledListener {
                    complete(null)
                }
        } catch (e: Exception) {
            complete(null)
        }
    }

    private fun isGooglePlayServicesAvailable(): Boolean {
        return GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }

    private companion object {
        private val INTERNAL_ERROR = LocationErrorCode.INTERNALERROR
        private val SETTINGS_NOT_SATISFIED = LocationErrorCode.SETTINGSNOTSATISFIED
    }
}

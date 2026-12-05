package com.margelo.nitro.geolocation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager as AndroidLocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.Keep
import androidx.core.app.ActivityCompat
import com.facebook.proguard.annotations.DoNotStrip
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationServices
import com.margelo.nitro.core.Callback
import com.margelo.nitro.core.Promise
import com.margelo.nitro.core.RuntimeResources
import com.margelo.nitro.core.callAndForget
import androidx.fragment.app.FragmentActivity
import com.margelo.nitro.renderer.ActivityAttachment
import com.margelo.nitro.renderer.AndroidHost
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Geolocation implementation for Android.
 *
 * Uses Google Play Services fused location when available and falls back to the platform
 * `LocationManager`. Failures are reported as structured `LocationError` values through the
 * `error` callbacks.
 */
@Keep
@DoNotStrip
class HybridGeolocation : HybridGeolocationSpec(), ActivityAttachment, AutoCloseable {

    // The application context outlives Activity recreation; AndroidHost throws until the Activity attaches.
    private val appContext: Context
        get() = AndroidHost.context.applicationContext

    private fun currentActivity() = runCatching { AndroidHost.activity }.getOrNull()

    // MARK: - Properties

    private var configuration: NativeGeolocationConfiguration? = null
    private val locationManager: AndroidLocationManager by lazy {
        appContext.getSystemService(Context.LOCATION_SERVICE) as AndroidLocationManager
    }
    private val locationSettingsDelegate = lazy {
        AndroidLocationSettings(
            context = appContext,
            currentActivity = ::currentActivity,
            locationManager = locationManager,
            createLocationError = ::createLocationError
        )
    }
    private val locationSettings by locationSettingsDelegate
    private val providerStatusWatcherDelegate = lazy { AndroidProviderStatusWatcher(appContext, ::currentActivity, locationSettings) }
    private val providerStatusWatcher by providerStatusWatcherDelegate
    private val fusedLocationClient by lazy {
        LocationServices.getFusedLocationProviderClient(appContext)
    }
    private val fusedLocationProvider by lazy {
        AndroidFusedLocationProvider(
            fusedLocationClient = fusedLocationClient,
            isCachedLocationValid = ::isCachedLocationValid,
            effectiveMaximumAge = ::effectiveMaximumAge,
            locationToPosition = ::locationToPosition
        )
    }
    private val currentPositionManager by lazy {
        AndroidCurrentPositionManager(
            locationManager = locationManager,
            isCachedLocationValid = ::isCachedLocationValid,
            effectiveMaximumAge = ::effectiveMaximumAge,
            createNoProviderError = ::createNoLocationProviderError,
            createTimeoutError = ::createPositionTimeoutError,
            locationToPosition = { location -> locationToPosition(location) }
        )
    }
    private val positionWatchManagerDelegate = lazy {
        AndroidPositionWatchManager(
            locationManager = locationManager,
            fusedLocationClient = fusedLocationClient,
            fusedLocationProvider = fusedLocationProvider,
            providerRoute = {
                currentProviderRoute(isGooglePlayServicesAvailable())
            },
            configuredProvider = { configuration?.locationProvider },
            getValidProvider = ::getValidProvider,
            getNoProviderMessage = ::getNoLocationProviderMessage,
            locationToPosition = ::locationToPosition
        )
    }
    private val positionWatchManager by positionWatchManagerDelegate
    private val headingManagerDelegate = lazy {
        AndroidHeadingManager(
            context = appContext,
            createLocationError = ::createLocationError,
            getReferenceLocation = ::getHeadingReferenceLocation
        )
    }
    private val headingManager: AndroidHeadingManager by headingManagerDelegate
    private val geocoder by lazy { AndroidGeocoder(appContext) }
    private var lastLocation: Location? = null
    private var cachedHeadingReferenceLocation: Location? = null
    private var didResolveHeadingReferenceLocation = false

    // Permission requests waiting on the system prompt (main thread only)
    private class PermissionRequest(
        val success: (PermissionStatus) -> Unit,
        val error: ((LocationError) -> Unit)?
    )
    private val pendingPermissionRequests = mutableListOf<PermissionRequest>()
    private var permissionLauncher: ActivityResultLauncher<Array<String>>? = null
    private var hostAttachmentRegistered = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean(false)

    // getCurrentPosition requests
    private val cancellablePositionRequests =
        ConcurrentHashMap<String, CurrentPositionCancellationState>()

    init {
        // Closes this object when the JavaScript session ends or reloads, which dispose() alone
        // does not cover. RuntimeResources is NitroUI-internal; it is reachable because NitroUI
        // compiles every module into one library, and it is the only session-close hook there is.
        RuntimeResources.register(this)
    }

    // MARK: - Configuration

    override fun setConfiguration(config: NativeGeolocationConfiguration) {
        this.configuration = config
    }

    // MARK: - Permission API

    override fun checkPermission(): Promise<PermissionStatus> {
        return Promise.resolved(getCurrentPermissionStatus())
    }

    override fun getPermissionSnapshot(): Promise<PermissionSnapshot> {
        val foreground = getCurrentPermissionStatus()
        val backgroundGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        return Promise.resolved(
            PermissionSnapshot(
                foreground = foreground,
                background = if (backgroundGranted) PermissionStatus.GRANTED else PermissionStatus.DENIED,
                accuracy = getCurrentAccuracyAuthorization(),
                canAskAgain = foregroundCanAskAgain(foreground)
            )
        )
    }

    override fun requestPermission(
        success: Callback<(status: PermissionStatus) -> Unit>,
        error: Callback<(error: LocationError) -> Unit>?
    ): Unit {
        // A closed object has no JavaScript side left to answer.
        if (closed.get()) return

        // Android reports missing location permission as DENIED even before a
        // runtime prompt has been shown, so denied must still request.
        val currentStatus = getCurrentPermissionStatus()
        if (currentStatus == PermissionStatus.GRANTED) {
            success.callAndForget(currentStatus)
            return
        }

        val activity = currentActivity()
        if (activity == null) {
            error?.callAndForget(createLocationError(
                INTERNAL_ERROR,
                "No activity available"
            ))
            return
        }

        // One system prompt answers every request made while it is on screen.
        pendingPermissionRequests.add(PermissionRequest(success.toFunction(), error?.toFunction()))
        if (permissionLauncher != null) return

        // The registry delivers the result without an Activity subclass hook, so any NitroUI host works.
        // A fresh key per prompt keeps a late result from settling a later request.
        try {
            registerHostAttachment()
            val launcher = activity.activityResultRegistry.register(
                "$PERMISSION_RESULT_KEY.${UUID.randomUUID()}",
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants -> onPermissionResult(grants.values.any { it }) }
            permissionLauncher = launcher
            launcher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } catch (exception: Exception) {
            failPermissionRequests(
                "Unable to show the permission prompt: ${exception.message ?: exception.javaClass.simpleName}"
            )
        }
    }

    // MARK: - Activity attachment

    private fun registerHostAttachment() {
        if (hostAttachmentRegistered) return
        // AndroidHost holds attachments weakly; JavaScript keeps this object alive.
        AndroidHost.register(this)
        hostAttachmentRegistered = true
    }

    override fun onActivityAttached(activity: FragmentActivity) = Unit

    /**
     * NitroUI does not restore Activity results after recreation, so a prompt that was on screen
     * can never report back. Settle its requests so callers can ask again.
     */
    override fun onActivityDetached() {
        // A detach that ends the session also drops AndroidHost's attachments.
        hostAttachmentRegistered = false
        if (permissionLauncher != null) {
            failPermissionRequests(
                "The permission prompt was interrupted because the Activity was recreated. Call requestPermission() again."
            )
        }
        locationSettingsDelegate.takeIf { it.isInitialized() }?.value?.onActivityDetached()
    }

    // MARK: - Provider/Settings API

    override fun hasServicesEnabled(): Promise<Boolean> {
        return Promise.resolved(locationSettings.hasServicesEnabled())
    }

    override fun getProviderStatus(): Promise<LocationProviderStatus> {
        val promise = Promise<LocationProviderStatus>()
        locationSettings.getProviderStatus { status ->
            promise.resolve(status)
        }
        return promise
    }

    override fun watchProviderStatus(success: Callback<(status: LocationProviderStatus) -> Unit>): String =
        providerStatusWatcher.watch(success.toFunction())

    override fun getLocationAvailability(): Promise<LocationAvailability> {
        val promise = Promise<LocationAvailability>()

        if (!hasLocationPermission()) {
            promise.resolve(createLocationAvailability(false, "permissionDenied"))
            return promise
        }

        if (!locationSettings.hasServicesEnabled()) {
            promise.resolve(createLocationAvailability(false, "locationServicesDisabled"))
            return promise
        }

        if (currentProviderRoute(isGooglePlayServicesAvailable()) == AndroidProviderRoute.FUSED) {
            fusedLocationClient.locationAvailability
                .addOnSuccessListener { availability ->
                    if (availability.isLocationAvailable) {
                        promise.resolve(createLocationAvailability(true, null))
                        return@addOnSuccessListener
                    }

                    promise.resolve(getPlatformLocationAvailability())
                }
                .addOnFailureListener {
                    promise.resolve(getPlatformLocationAvailability())
                }
                .addOnCanceledListener {
                    promise.resolve(getPlatformLocationAvailability())
                }
            return promise
        }

        promise.resolve(getPlatformLocationAvailability())
        return promise
    }

    override fun requestLocationSettings(
        success: Callback<(result: LocationSettingsResult) -> Unit>,
        options: LocationSettingsOptions,
        error: Callback<(error: LocationError) -> Unit>?
    ) =
        requestLocationSettingsInternal(success.toFunction(), options, error?.toFunction())

    private fun requestLocationSettingsInternal(
        success: (LocationSettingsResult) -> Unit,
        options: LocationSettingsOptions,
        error: ((LocationError) -> Unit)?
    ) {
        // Watch for Activity recreation before a resolution dialog can be on screen.
        runCatching { registerHostAttachment() }
        locationSettings.requestLocationSettings(success, error, options)
    }

    override fun getAccuracyAuthorization(): Promise<AccuracyAuthorization> {
        return Promise.resolved(getCurrentAccuracyAuthorization())
    }

    override fun requestTemporaryFullAccuracy(
        purposeKey: String,
        success: Callback<(authorization: AccuracyAuthorization) -> Unit>,
        error: Callback<(error: LocationError) -> Unit>?
    ) =
        requestTemporaryFullAccuracyInternal(purposeKey, success.toFunction(), error?.toFunction())

    private fun requestTemporaryFullAccuracyInternal(
        purposeKey: String,
        success: (AccuracyAuthorization) -> Unit,
        error: ((LocationError) -> Unit)?
    ) {
        if (purposeKey.isBlank()) {
            error?.invoke(createLocationError(
                INTERNAL_ERROR,
                "purposeKey must not be empty."
            ))
            return
        }

        success(getCurrentAccuracyAuthorization())
    }

    // MARK: - Get Current Position

    override fun getCurrentPosition(
        requestId: String,
        success: Callback<(position: GeolocationResponse) -> Unit>,
        options: LocationRequestOptions,
        error: Callback<(error: LocationError) -> Unit>?
    ) =
        getCurrentPositionInternal(requestId, success.toFunction(), options, error?.toFunction())

    private fun getCurrentPositionInternal(
        requestId: String,
        success: (GeolocationResponse) -> Unit,
        options: LocationRequestOptions,
        error: ((LocationError) -> Unit)?
    ) {
        val cancellationState = CurrentPositionCancellationState()
        cancellablePositionRequests.put(requestId, cancellationState)?.cancel()

        val finishRequest = {
            cancellablePositionRequests.remove(requestId)
        }
        resolveCurrentPosition(
            success = { position ->
                if (cancellationState.finish()) {
                    finishRequest()
                    success(position)
                }
            },
            options = options,
            error = { locationError ->
                if (cancellationState.finish()) {
                    finishRequest()
                    error?.invoke(locationError)
                }
            },
            requestId = requestId,
            cancellationState = cancellationState
        )
    }

    override fun cancelCurrentPositionRequest(requestId: String) {
        cancellablePositionRequests.remove(requestId)?.cancel()
    }

    private fun resolveCurrentPosition(
        success: (GeolocationResponse) -> Unit,
        options: LocationRequestOptions,
        error: ((LocationError) -> Unit)?,
        requestId: String?,
        cancellationState: CurrentPositionCancellationState?
    ) {
        if (cancellationState?.isActive() == false) return

        // Check permission
        if (!hasLocationPermission()) {
            error?.invoke(createLocationError(
                PERMISSION_DENIED,
                "Location permission not granted"
            ))
            return
        }

        val parsedOptions = ParsedOptions.parse(options)
        val validationError = validateParsedOptions(parsedOptions)
        if (validationError != null) {
            error?.invoke(validationError)
            return
        }
        val permissionError = validateRequestPermission(parsedOptions)
        if (permissionError != null) {
            error?.invoke(permissionError)
            return
        }
        val deadlineElapsedRealtime = createRequestDeadlineElapsedRealtime(parsedOptions.timeout)
        if (currentProviderRoute(isGooglePlayServicesAvailable()) == AndroidProviderRoute.FUSED) {
            fusedLocationProvider.getCurrentPosition(
                success,
                { fusedError ->
                    if (cancellationState?.isActive() == false) return@getCurrentPosition
                    runAndroidCurrentPositionFallbackAfterFusedFailure(
                        locationProvider = configuration?.locationProvider,
                        runPlatformFallback = {
                            getCurrentPositionWithPlatform(
                                success,
                                error,
                                parsedOptions,
                                deadlineElapsedRealtime,
                                requestId,
                                cancellationState
                            )
                        },
                        failWithoutFallback = {
                            error?.invoke(fusedError)
                        }
                    )
                },
                parsedOptions,
                deadlineElapsedRealtime,
                onCancellationReady = { action ->
                    cancellationState?.setCancellationAction(action)
                }
            )
            return
        }

        getCurrentPositionWithPlatform(
            success,
            error,
            parsedOptions,
            deadlineElapsedRealtime,
            requestId,
            cancellationState
        )
    }

    private fun getCurrentPositionWithPlatform(
        success: (GeolocationResponse) -> Unit,
        error: ((LocationError) -> Unit)?,
        parsedOptions: ParsedOptions,
        deadlineElapsedRealtime: Long = createRequestDeadlineElapsedRealtime(parsedOptions.timeout),
        requestId: String? = null,
        cancellationState: CurrentPositionCancellationState? = null
    ) {
        if (cancellationState?.isActive() == false) return

        val providers = getValidProviders(parsedOptions)
        if (providers.isEmpty()) {
            error?.invoke(createNoLocationProviderError(parsedOptions))
            return
        }

        val cachedLocation = getBestCachedLocation(providers, parsedOptions)
        if (cachedLocation != null) {
            success(locationToPosition(cachedLocation))
            return
        }

        if (remainingTimeoutMillis(deadlineElapsedRealtime) <= 0L) {
            error?.invoke(createPositionTimeoutError(parsedOptions))
            return
        }

        // Request fresh location
        currentPositionManager.requestFreshLocation(
            providers,
            parsedOptions,
            deadlineElapsedRealtime,
            { result ->
                when (result) {
                    is PositionResult.Success -> success(result.position)
                    is PositionResult.Failure -> error?.invoke(result.error)
                }
            },
            requestId,
            onCancellationReady = { action ->
                cancellationState?.setCancellationAction(action)
            }
        )
    }

    override fun getLastKnownPosition(
        success: Callback<(position: GeolocationResponse) -> Unit>,
        options: LocationRequestOptions,
        error: Callback<(error: LocationError) -> Unit>?
    ) =
        getLastKnownPositionInternal(success.toFunction(), options, error?.toFunction())

    private fun getLastKnownPositionInternal(
        success: (GeolocationResponse) -> Unit,
        options: LocationRequestOptions,
        error: ((LocationError) -> Unit)?
    ) {
        if (!hasLocationPermission()) {
            error?.invoke(createLocationError(
                PERMISSION_DENIED,
                "Location permission not granted"
            ))
            return
        }

        val parsedOptions = ParsedOptions.parseLastKnown(options)
        val validationError = validateParsedOptions(parsedOptions)
        if (validationError != null) {
            error?.invoke(validationError)
            return
        }
        val permissionError = validateRequestPermission(parsedOptions)
        if (permissionError != null) {
            error?.invoke(permissionError)
            return
        }
        if (currentProviderRoute(isGooglePlayServicesAvailable()) == AndroidProviderRoute.FUSED) {
            fusedLocationProvider.getLastKnownPosition(
                success,
                { fusedError ->
                    runAndroidLastKnownPositionFallbackAfterFusedFailure(
                        locationProvider = configuration?.locationProvider,
                        runPlatformFallback = {
                            getLastKnownPositionWithPlatform(success, error, parsedOptions)
                        },
                        failWithoutFallback = {
                            error?.invoke(fusedError)
                        }
                    )
                },
                parsedOptions
            )
            return
        }

        getLastKnownPositionWithPlatform(success, error, parsedOptions)
    }

    private fun getLastKnownPositionWithPlatform(
        success: (GeolocationResponse) -> Unit,
        error: ((LocationError) -> Unit)?,
        parsedOptions: ParsedOptions
    ) {
        val providers = getValidProviders(parsedOptions)
        if (providers.isEmpty()) {
            error?.invoke(createNoLocationProviderError(parsedOptions))
            return
        }

        val cachedLocation = getBestCachedLocation(providers, parsedOptions)
        if (cachedLocation != null) {
            success(locationToPosition(cachedLocation))
            return
        }

        error?.invoke(createLocationError(
            POSITION_UNAVAILABLE,
            "No cached location available"
        ))
    }

    // MARK: - Geocoding

    override fun geocode(
        address: String,
        success: Callback<(locations: Array<GeocodedLocation>) -> Unit>,
        error: Callback<(error: LocationError) -> Unit>?
    ) =
        geocodeInternal(address, success.toFunction(), error?.toFunction())

    private fun geocodeInternal(
        address: String,
        success: (Array<GeocodedLocation>) -> Unit,
        error: ((LocationError) -> Unit)?
    ) {
        geocoder.geocode(address, success, error)
    }

    override fun reverseGeocode(
        coords: GeocodingCoordinates,
        success: Callback<(addresses: Array<ReverseGeocodedAddress>) -> Unit>,
        error: Callback<(error: LocationError) -> Unit>?
    ) =
        reverseGeocodeInternal(coords, success.toFunction(), error?.toFunction())

    private fun reverseGeocodeInternal(
        coords: GeocodingCoordinates,
        success: (Array<ReverseGeocodedAddress>) -> Unit,
        error: ((LocationError) -> Unit)?
    ) {
        geocoder.reverseGeocode(coords, success, error)
    }

    // MARK: - Watch Position (Callback-based with tokens)

    override fun watchPosition(
        success: Callback<(position: GeolocationResponse) -> Unit>,
        options: LocationRequestOptions,
        error: Callback<(error: LocationError) -> Unit>?
    ): String =
        watchPositionInternal(success.toFunction(), options, error?.toFunction())

    private fun watchPositionInternal(
        success: (GeolocationResponse) -> Unit,
        options: LocationRequestOptions,
        error: ((LocationError) -> Unit)?
    ): String {
        val parsedOptions = ParsedOptions.parse(options)
        val validationError = validateParsedOptions(parsedOptions)
        if (validationError != null) {
            error?.invoke(validationError)
            return UUID.randomUUID().toString()
        }
        val permissionError = if (!hasLocationPermission()) {
            createLocationError(
                PERMISSION_DENIED,
                "Location permission not granted"
            )
        } else {
            validateRequestPermission(parsedOptions)
        }
        if (permissionError != null) {
            error?.invoke(permissionError)
            return UUID.randomUUID().toString()
        }

        return positionWatchManager.watch(success, error, parsedOptions)
    }

    override fun getHeading(
        success: Callback<(heading: Heading) -> Unit>,
        error: Callback<(error: LocationError) -> Unit>?
    ) =
        getHeadingInternal(success.toFunction(), error?.toFunction())

    private fun getHeadingInternal(
        success: (Heading) -> Unit,
        error: ((LocationError) -> Unit)?
    ) {
        if (!hasLocationPermission()) {
            error?.invoke(createLocationError(
                PERMISSION_DENIED,
                "Location permission not granted"
            ))
            return
        }

        headingManager.getHeading(success, error)
    }

    override fun watchHeading(
        success: Callback<(heading: Heading) -> Unit>,
        options: HeadingOptions,
        error: Callback<(error: LocationError) -> Unit>?
    ): String =
        watchHeadingInternal(success.toFunction(), options, error?.toFunction())

    private fun watchHeadingInternal(
        success: (Heading) -> Unit,
        options: HeadingOptions,
        error: ((LocationError) -> Unit)?
    ): String {
        if (!hasLocationPermission()) {
            val token = UUID.randomUUID().toString()
            error?.invoke(createLocationError(
                PERMISSION_DENIED,
                "Location permission not granted"
            ))
            return token
        }

        return headingManager.watchHeading(success, error, options)
    }

    override fun unwatch(token: String) {
        positionWatchManager.unwatch(token)
        headingManager.unwatch(token)
        providerStatusWatcherDelegate.takeIf { it.isInitialized() }?.value?.unwatch(token)
    }

    override fun getActiveWatches(): Array<ActiveWatch> {
        val watches = positionWatchManager.activeWatches()
        val headings = headingManager.getActiveWatchTokens().map {
            ActiveWatch(token = it, kind = ActiveWatchKind.HEADING)
        }
        return (watches + headings).sortedBy { it.token }.toTypedArray()
    }

    override fun stopObserving() {
        positionWatchManager.stopObserving()
        headingManager.stopObserving()
        providerStatusWatcherDelegate.takeIf { it.isInitialized() }?.value?.stopObserving()
    }

    /**
     * Releases everything this object holds for JavaScript: watches, in-flight requests and
     * prompts. Runs once, from dispose() or when the JavaScript session closes.
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { RuntimeResources.unregister(this) }
        cancellablePositionRequests.values.toList().forEach { it.cancel() }
        cancellablePositionRequests.clear()
        runCatching { positionWatchManagerDelegate.takeIf { it.isInitialized() }?.value?.stopObserving() }
        runCatching { headingManagerDelegate.takeIf { it.isInitialized() }?.value?.stopObserving() }
        runCatching { providerStatusWatcherDelegate.takeIf { it.isInitialized() }?.value?.dispose() }
        runCatching {
            locationSettingsDelegate.takeIf { it.isInitialized() }?.value?.dispose()
        }
        // The launcher belongs to the main thread; the callbacks are dropped, not called.
        runOnMain {
            pendingPermissionRequests.clear()
            releasePermissionLauncher()
        }
    }

    override fun dispose() {
        close()
        super.dispose()
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
    }

    // MARK: - Helper Functions - Permission

    private fun getCurrentPermissionStatus(): PermissionStatus {
        // Android < 6.0 uses install-time permission grants.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return PermissionStatus.GRANTED
        }

        val fineLocationGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseLocationGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return when {
            fineLocationGranted || coarseLocationGranted -> PermissionStatus.GRANTED
            else -> {
                // On Android, there's no "restricted" state like iOS
                // We could check if permission was previously denied, but for simplicity:
                PermissionStatus.DENIED
            }
        }
    }

    private fun hasLocationPermission(): Boolean {
        return getCurrentPermissionStatus() == PermissionStatus.GRANTED
    }

    private fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasCoarseLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun getCurrentAccuracyAuthorization(): AccuracyAuthorization {
        return when {
            hasFineLocationPermission() -> AccuracyAuthorization.FULL
            hasCoarseLocationPermission() -> AccuracyAuthorization.REDUCED
            else -> AccuracyAuthorization.UNKNOWN
        }
    }

    private fun validateRequestPermission(options: ParsedOptions): LocationError? {
        if (options.granularity == AndroidGranularity.FINE && !hasFineLocationPermission()) {
            return createLocationError(
                PERMISSION_DENIED,
                "Fine location permission is required for granularity=fine."
            )
        }

        return null
    }

    private fun foregroundCanAskAgain(foreground: PermissionStatus): Boolean? {
        if (foreground == PermissionStatus.GRANTED) return false
        val activity = currentActivity() ?: return null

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

    private fun releasePermissionLauncher() {
        permissionLauncher?.unregister()
        permissionLauncher = null
    }

    private fun onPermissionResult(granted: Boolean) {
        releasePermissionLauncher()
        if (closed.get()) {
            pendingPermissionRequests.clear()
            return
        }
        val status = if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED

        // Resolve all pending permission requests
        val requests = pendingPermissionRequests.toList()
        pendingPermissionRequests.clear()
        for (request in requests) {
            request.success(status)
        }
    }

    private fun failPermissionRequests(message: String) {
        releasePermissionLauncher()
        val requests = pendingPermissionRequests.toList()
        pendingPermissionRequests.clear()
        if (closed.get()) return
        val locationError = createLocationError(INTERNAL_ERROR, message)
        for (request in requests) {
            request.error?.invoke(locationError)
        }
    }

    // MARK: - Helper Functions - Provider Selection

    private fun currentProviderRoute(
        googlePlayServicesAvailable: Boolean
    ): AndroidProviderRoute {
        return selectAndroidProviderRoute(
            locationProvider = configuration?.locationProvider,
            googlePlayServicesAvailable = googlePlayServicesAvailable
        )
    }

    private fun isGooglePlayServicesAvailable(): Boolean {
        return GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
    }

    private fun getPlatformLocationAvailability(): LocationAvailability {
        val providers = getValidProviders(resolveAndroidAccuracy(null, enableHighAccuracy = false))
        val reason = if (providers.isEmpty()) "providerUnavailable" else null
        return createLocationAvailability(providers.isNotEmpty(), reason)
    }

    private fun getValidProvider(accuracy: AndroidAccuracyResolution): String? {
        return getValidProviders(accuracy).firstOrNull()
    }

    private fun getValidProvider(options: ParsedOptions): String? {
        return getValidProviders(options).firstOrNull()
    }

    private fun getValidProviders(options: ParsedOptions): List<String> {
        return getValidProviders(options.androidAccuracy, options.granularity)
    }

    private fun getValidProviders(
        accuracy: AndroidAccuracyResolution,
        granularity: AndroidGranularity? = null
    ): List<String> {
        val fineGranted = hasFineLocationPermission()
        val coarseGranted = fineGranted || hasCoarseLocationPermission()
        return accuracy.providerOrder()
            .filter { provider ->
                granularity.allowsProvider(provider) &&
                    isProviderValid(provider, fineGranted, coarseGranted)
            }
    }

    private fun isProviderValid(
        provider: String,
        fineGranted: Boolean,
        coarseGranted: Boolean
    ): Boolean {
        return try {
            if (!locationManager.isProviderEnabled(provider)) return false

            when (provider) {
                AndroidLocationManager.GPS_PROVIDER -> fineGranted
                AndroidLocationManager.NETWORK_PROVIDER -> coarseGranted
                AndroidLocationManager.PASSIVE_PROVIDER -> coarseGranted
                else -> coarseGranted
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun createNoLocationProviderError(options: ParsedOptions): LocationError {
        return createLocationError(
            SETTINGS_NOT_SATISFIED,
            getNoLocationProviderMessage(options)
        )
    }

    private fun getNoLocationProviderMessage(options: ParsedOptions): String {
        if (
            options.androidAccuracy.mode != AndroidAccuracyMode.HIGH &&
            hasCoarseLocationPermission() &&
            !hasFineLocationPermission()
        ) {
            return NO_APPROXIMATE_LOCATION_PROVIDER_AVAILABLE_MESSAGE
        }

        return NO_LOCATION_PROVIDER_AVAILABLE_MESSAGE
    }

    // MARK: - Helper Functions - Cache Validation

    private fun isCachedLocationValid(location: Location, options: ParsedOptions): Boolean {
        val maximumAge = effectiveMaximumAge(options)
        if (maximumAge <= 0.0) return false

        val locationAge = SystemClock.elapsedRealtime() - location.elapsedRealtimeNanos / 1_000_000
        if (locationAge.coerceAtLeast(0L) >= maximumAge) {
            return false
        }

        if (options.waitForAccurateLocation && !isLocationAccurateEnough(location, options)) {
            return false
        }

        return true
    }

    private fun effectiveMaximumAge(options: ParsedOptions): Double {
        val maxUpdateAge = options.maxUpdateAge ?: return options.maximumAge
        return minOf(options.maximumAge, maxUpdateAge)
    }

    private fun isLocationAccurateEnough(location: Location, options: ParsedOptions): Boolean {
        if (!location.hasAccuracy()) return false

        val requiredAccuracy = when (options.androidAccuracy.mode) {
            AndroidAccuracyMode.HIGH -> 25f
            AndroidAccuracyMode.BALANCED -> 100f
            AndroidAccuracyMode.LOW -> 500f
            AndroidAccuracyMode.PASSIVE -> Float.MAX_VALUE
        }

        return location.accuracy <= requiredAccuracy
    }

    private fun getBestCachedLocation(providers: List<String>, options: ParsedOptions): Location? {
        var bestLocation: Location? = null

        for (provider in providers) {
            val lastKnownLocation = try {
                locationManager.getLastKnownLocation(provider)
            } catch (e: SecurityException) {
                null
            }

            if (
                lastKnownLocation != null &&
                (isCachedLocationValid(lastKnownLocation, options) ||
                    (options.maximumAge == Double.POSITIVE_INFINITY && options.maxUpdateAge == null))
            ) {
                bestLocation = selectBestLocation(lastKnownLocation, bestLocation)
            }
        }

        return bestLocation
    }

    private fun getHeadingReferenceLocation(): Location? {
        lastLocation?.let { return it }
        if (!didResolveHeadingReferenceLocation) {
            cachedHeadingReferenceLocation = getBestCachedLocation(
                getValidProviders(resolveAndroidAccuracy(null, enableHighAccuracy = false)),
                ParsedOptions.parseLastKnown(null)
            )
            didResolveHeadingReferenceLocation = true
        }
        return cachedHeadingReferenceLocation
    }

    // MARK: - Helper Functions - Conversion

    private fun locationToPosition(
        location: Location,
        providerOverride: LocationProviderUsed? = null
    ): GeolocationResponse {
        lastLocation = location

        return location.toGeolocationResponse(providerOverride)
    }

    companion object : HybridGeolocationSpec.Companion {
        private const val PERMISSION_RESULT_KEY = "com.margelo.nitro.geolocation.permission"

        override fun constructor() = HybridGeolocation()
    }
}

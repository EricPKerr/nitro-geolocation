package com.margelo.nitro.geolocation

import android.content.Context
import android.location.LocationManager
import androidx.annotation.Keep
import com.facebook.proguard.annotations.DoNotStrip
import com.margelo.nitro.core.Callback
import com.margelo.nitro.core.Promise
import com.margelo.nitro.core.RuntimeResources
import com.margelo.nitro.geolocation.background.NitroBackgroundLocationController
import com.margelo.nitro.geolocation.background.createProviderChangeBackgroundEvent
import com.margelo.nitro.geolocation.background.disposeIfInitialized
import com.margelo.nitro.geolocation.background.registerUnifiedEventListener
import androidx.fragment.app.FragmentActivity
import com.margelo.nitro.renderer.ActivityAttachment
import com.margelo.nitro.renderer.AndroidHost
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Background location for Android: a foreground service, geofences, activity recognition,
 * the on-device store and HTTP sync, all owned by the process-wide controller so they keep
 * working while no Activity is attached.
 */
@Keep
@DoNotStrip
class HybridBackgroundGeolocation : HybridBackgroundGeolocationSpec(), ActivityAttachment, AutoCloseable {

    // The application context outlives Activity recreation; AndroidHost throws until the Activity attaches.
    private val appContext: Context
        get() = AndroidHost.context.applicationContext

    private fun currentActivity() = runCatching { AndroidHost.activity }.getOrNull()

    private val providerListenerTokens = ConcurrentHashMap<String, String>()

    // Tokens this object added to the process-wide hub, so close() can remove exactly those.
    private val locationListenerTokens = ConcurrentHashMap.newKeySet<String>()
    private val errorListenerTokens = ConcurrentHashMap.newKeySet<String>()
    private var hostAttachmentRegistered = false
    private val closed = AtomicBoolean(false)

    private val locationSettingsDelegate = lazy {
        val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        AndroidLocationSettings(
            context = appContext,
            currentActivity = ::currentActivity,
            locationManager = locationManager,
            createLocationError = ::createLocationError
        )
    }
    private val providerStatusWatcherDelegate = lazy {
        AndroidProviderStatusWatcher(appContext, ::currentActivity, locationSettingsDelegate.value)
    }
    private val providerStatusWatcher by providerStatusWatcherDelegate

    // Resolved at construction, on the JavaScript (main) thread while the Activity is attached,
    // so Promise workers never read AndroidHost.
    private val controller =
        NitroBackgroundLocationController.getInstance(AndroidHost.context.applicationContext)

    init {
        // Closes this object when the JavaScript session ends or reloads, which dispose() alone
        // does not cover. RuntimeResources is NitroUI-internal; it is reachable because NitroUI
        // compiles every module into one library, and it is the only session-close hook there is.
        RuntimeResources.register(this)
    }

    override fun onActivityAttached(activity: FragmentActivity) = Unit

    /** NitroUI does not restore Activity results after recreation, so end a prompt that was on screen. */
    override fun onActivityDetached() {
        // A detach that ends the session also drops AndroidHost's attachments.
        hostAttachmentRegistered = false
        controller.interruptPermissionPrompt()
    }

    override fun checkBackgroundPermission(): Promise<BackgroundPermissionResult> {
        val activity = currentActivity()
        return Promise.async { controller.checkBackgroundPermission(activity) }
    }

    override fun requestBackgroundPermission(): Promise<BackgroundPermissionResult> {
        // Runs on the JavaScript (main) thread: capture the Activity and watch for its recreation here.
        val activity = currentActivity()
        if (!hostAttachmentRegistered) {
            // AndroidHost holds attachments weakly; JavaScript keeps this object alive.
            AndroidHost.register(this)
            hostAttachmentRegistered = true
        }
        val promptEpoch = controller.currentPermissionPromptEpoch()
        return Promise.async { controller.requestBackgroundPermission(activity, promptEpoch) }
    }

    override fun openAppLocationSettings(): Promise<Unit> {
        return Promise.async { controller.openAppLocationSettings() }
    }

    override fun configureBackgroundLocation(options: BackgroundLocationOptions): Promise<Unit> {
        return Promise.async { controller.configure(options) }
    }

    override fun getBackgroundConfiguration(): Promise<BackgroundLocationOptions?> {
        return Promise.async { controller.getConfigOrNull() }
    }

    override fun startBackgroundLocation(options: BackgroundLocationOptions?): Promise<Unit> {
        return Promise.async { controller.start(options) }
    }

    override fun stopBackgroundLocation(): Promise<Unit> {
        return Promise.async { controller.stop() }
    }

    override fun resetBackgroundLocation(): Promise<Unit> {
        return Promise.async { controller.reset() }
    }

    override fun getBackgroundLocationStatus(): Promise<BackgroundLocationStatus> {
        return Promise.async { controller.getStatus() }
    }

    override fun addBackgroundEventListener(listener: Callback<(event: BackgroundEventEnvelope) -> Unit>): String {
        val eventListener = listener.toFunction()
        val (eventToken, providerToken) = registerUnifiedEventListener(
            addEventListener = { controller.eventHub.addEventListener(eventListener) },
            removeEventListener = controller.eventHub::removeEventListener,
            addProviderListener = { token ->
                providerStatusWatcher.watch { status ->
                    controller.eventHub.emitToEventListener(
                        token,
                        createProviderChangeBackgroundEvent(status)
                    )
                }
            }
        )
        providerListenerTokens[eventToken] = providerToken
        return eventToken
    }

    override fun removeBackgroundEventListener(token: String) {
        controller.eventHub.removeEventListener(token)
        providerListenerTokens.remove(token)?.let(providerStatusWatcher::unwatch)
    }

    override fun addBackgroundLocationListener(listener: Callback<(location: BackgroundLocation) -> Unit>): String {
        return controller.eventHub.addLocationListener(listener.toFunction()).also { locationListenerTokens.add(it) }
    }

    override fun removeBackgroundLocationListener(token: String) {
        locationListenerTokens.remove(token)
        controller.eventHub.removeLocationListener(token)
    }

    override fun addBackgroundErrorListener(listener: Callback<(error: LocationError) -> Unit>): String {
        return controller.eventHub.addErrorListener(listener.toFunction()).also { errorListenerTokens.add(it) }
    }

    override fun removeBackgroundErrorListener(token: String) {
        errorListenerTokens.remove(token)
        controller.eventHub.removeErrorListener(token)
    }

    override fun getStoredBackgroundLocations(
        options: GetStoredBackgroundLocationsOptions?
    ): Promise<Array<StoredBackgroundLocation>> {
        return Promise.async { controller.store.getLocations(options) }
    }

    override fun clearStoredBackgroundLocations(ids: Array<String>?): Promise<Unit> {
        return Promise.async { controller.store.clearLocations(ids) }
    }

    override fun markStoredBackgroundLocationsDelivered(ids: Array<String>): Promise<Unit> {
        return Promise.async { controller.store.markLocationsDelivered(ids) }
    }

    override fun getStoredBackgroundEvents(
        options: GetStoredBackgroundEventsOptions?
    ): Promise<Array<StoredBackgroundEventEnvelope>> {
        return Promise.async { controller.store.getEvents(options) }
    }

    override fun clearStoredBackgroundEvents(ids: Array<String>?): Promise<Unit> {
        return Promise.async { controller.store.clearEvents(ids) }
    }

    override fun markStoredBackgroundEventsDelivered(ids: Array<String>): Promise<Unit> {
        return Promise.async { controller.store.markEventsDelivered(ids) }
    }

    override fun addGeofences(
        regions: Array<GeofenceRegion>,
        options: GeofencingOptions?
    ): Promise<Unit> {
        return Promise.async { controller.addGeofences(regions, options) }
    }

    override fun removeGeofences(identifiers: Array<String>?): Promise<Unit> {
        return Promise.async { controller.removeGeofences(identifiers) }
    }

    override fun getRegisteredGeofences(): Promise<Array<GeofenceRegion>> {
        return Promise.async { controller.store.getGeofences() }
    }

    override fun startActivityRecognition(options: ActivityRecognitionOptions?): Promise<Unit> {
        return Promise.async { controller.startActivityRecognition(options) }
    }

    override fun stopActivityRecognition(): Promise<Unit> {
        return Promise.async { controller.stopActivityRecognition() }
    }

    override fun syncStoredLocations(): Promise<BackgroundHttpSyncResult> {
        return Promise.async { controller.syncStoredLocations() }
    }

    /**
     * Removes the JavaScript listeners this object added and ends its prompt. Runs once, from
     * dispose() or when the JavaScript session closes. Tracking itself belongs to the
     * process-wide controller and keeps running.
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { RuntimeResources.unregister(this) }
        val eventTokens = providerListenerTokens.keys.toList()
        val locationTokens = locationListenerTokens.toList()
        val errorTokens = errorListenerTokens.toList()
        if (eventTokens.isNotEmpty() || locationTokens.isNotEmpty() || errorTokens.isNotEmpty()) {
            runCatching {
                val eventHub = controller.eventHub
                eventTokens.forEach(eventHub::removeEventListener)
                locationTokens.forEach(eventHub::removeLocationListener)
                errorTokens.forEach(eventHub::removeErrorListener)
            }
        }
        providerListenerTokens.clear()
        locationListenerTokens.clear()
        errorListenerTokens.clear()
        if (hostAttachmentRegistered) runCatching { controller.interruptPermissionPrompt() }
        runCatching {
            providerStatusWatcherDelegate.disposeIfInitialized(AndroidProviderStatusWatcher::dispose)
        }
        runCatching {
            locationSettingsDelegate.disposeIfInitialized(AndroidLocationSettings::dispose)
        }
    }

    override fun dispose() {
        close()
        super.dispose()
    }

    companion object : HybridBackgroundGeolocationSpec.Companion {
        override fun constructor() = HybridBackgroundGeolocation()
    }
}

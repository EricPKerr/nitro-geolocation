package com.margelo.nitro.geolocation.background

import com.margelo.nitro.geolocation.BackgroundEventEnvelope
import com.margelo.nitro.geolocation.BackgroundEventType
import com.margelo.nitro.geolocation.LocationProviderStatus
import java.util.UUID

internal fun createProviderChangeBackgroundEvent(
    status: LocationProviderStatus,
    id: String = UUID.randomUUID().toString(),
    timestamp: Double = System.currentTimeMillis().toDouble()
): BackgroundEventEnvelope = BackgroundEventEnvelope(
    notificationAction = null,
    location = null,
    geofence = null,
    activity = null,
    providerStatus = status,
    lifecycle = null,
    syncResult = null,
    error = null,
    id = id,
    type = BackgroundEventType.PROVIDERCHANGE,
    timestamp = timestamp,
    deliveredToJS = false
)

internal fun registerUnifiedEventListener(
    addEventListener: () -> String,
    removeEventListener: (String) -> Unit,
    addProviderListener: (String) -> String
): Pair<String, String> {
    val eventToken = addEventListener()
    return try {
        eventToken to addProviderListener(eventToken)
    } catch (error: Throwable) {
        removeEventListener(eventToken)
        throw error
    }
}

internal fun <T> Lazy<T>.disposeIfInitialized(dispose: (T) -> Unit): Boolean {
    return synchronized(this) {
        if (!isInitialized()) return@synchronized false
        dispose(value)
        true
    }
}

package com.margelo.nitro.geolocation.background

import com.margelo.nitro.geolocation.BackgroundEventEnvelope

/** Serializes the final generation check with reset without holding the lifecycle lock. */
internal class NitroBackgroundEventDispatcher(
    private val eventHub: NitroBackgroundEventHub,
    private val currentGeneration: () -> Long,
    private val currentServiceGeneration: () -> Long
) {
    private val dispatchLock = Any()

    fun dispatch(
        event: BackgroundEventEnvelope,
        callbackGeneration: Long,
        callbackServiceGeneration: Long? = null
    ) {
        synchronized(dispatchLock) {
            if (currentGeneration() != callbackGeneration) return
            if (callbackServiceGeneration != null &&
                currentServiceGeneration() != callbackServiceGeneration) return
            // NitroUI has no headless JavaScript runtime. An event with no live listener stays in the
            // native store, where getStoredBackgroundEvents() reads it once the app runs again.
            eventHub.emit(event)
        }
    }

    fun awaitIdle() {
        synchronized(dispatchLock) { /* Barrier for callbacks that started before reset. */ }
    }
}

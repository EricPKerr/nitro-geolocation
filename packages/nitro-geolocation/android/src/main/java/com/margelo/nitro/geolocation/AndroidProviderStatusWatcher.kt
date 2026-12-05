package com.margelo.nitro.geolocation

import android.app.Activity
import android.app.AppOpsManager
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.UUID

internal interface HostLifecycleListener {
    fun onHostResume()
}

internal interface AndroidProviderObservationContext {
    fun registerProviderReceiver(receiver: BroadcastReceiver, filter: IntentFilter)
    fun unregisterProviderReceiver(receiver: BroadcastReceiver)
    fun addLifecycleListener(listener: HostLifecycleListener)
    fun removeLifecycleListener(listener: HostLifecycleListener)
}

/** Observes provider broadcasts, permission app-ops and the host Activity through the application context. */
internal class AppProviderObservationContext(
    private val context: Context,
    private val hostActivity: () -> Activity?
) : AndroidProviderObservationContext {
    private var permissionListener: AppOpsManager.OnOpChangedListener? = null
    private var activityCallbacks: Application.ActivityLifecycleCallbacks? = null
    private val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    private val application: Application?
        get() = context.applicationContext as? Application

    override fun registerProviderReceiver(receiver: BroadcastReceiver, filter: IntentFilter) {
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun unregisterProviderReceiver(receiver: BroadcastReceiver) {
        context.unregisterReceiver(receiver)
    }

    override fun addLifecycleListener(listener: HostLifecycleListener) {
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            // Only the attached NitroUI Activity is the host; other Activities must not refresh watches.
            // Watches outlive the Activity with the JavaScript session and end when their owner closes.
            override fun onActivityResumed(activity: Activity) {
                if (activity === hostActivity()) listener.onHostResume()
            }
            override fun onActivityDestroyed(activity: Activity) = Unit
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        }
        application?.registerActivityLifecycleCallbacks(callbacks)
        activityCallbacks = callbacks
        val observer = AppOpsManager.OnOpChangedListener { _, packageName ->
            if (packageName == context.packageName) listener.onHostResume()
        }
        try {
            appOps.startWatchingMode(AppOpsManager.OPSTR_FINE_LOCATION, context.packageName, observer)
            appOps.startWatchingMode(AppOpsManager.OPSTR_COARSE_LOCATION, context.packageName, observer)
            permissionListener = observer
        } catch (error: Throwable) {
            appOps.stopWatchingMode(observer)
            removeActivityCallbacks()
            throw error
        }
    }

    override fun removeLifecycleListener(listener: HostLifecycleListener) {
        permissionListener?.let { appOps.stopWatchingMode(it) }
        permissionListener = null
        removeActivityCallbacks()
    }

    private fun removeActivityCallbacks() {
        activityCallbacks?.let { application?.unregisterActivityLifecycleCallbacks(it) }
        activityCallbacks = null
    }
}

internal class AndroidProviderStatusWatcher internal constructor(
    private val observationContext: AndroidProviderObservationContext,
    private val loadProviderStatus: ((LocationProviderStatus) -> Unit) -> Unit
) : HostLifecycleListener {
    constructor(
        context: Context,
        hostActivity: () -> Activity?,
        locationSettings: AndroidLocationSettings
    ) : this(
        observationContext = AppProviderObservationContext(context, hostActivity),
        loadProviderStatus = { success -> locationSettings.getProviderStatus(success = success) }
    )

    private val callbacks = mutableMapOf<String, (LocationProviderStatus) -> Unit>()
    private val lastStatuses = mutableMapOf<String, LocationProviderStatus>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var nextRefreshGeneration = 0L
    private var activeRefreshGeneration = 0L
    private var receiverRegistered = false
    private var lifecycleRegistered = false
    private val broadcastRefresh = Runnable { refresh() }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            mainHandler.removeCallbacks(broadcastRefresh)
            mainHandler.postDelayed(broadcastRefresh, BROADCAST_SETTLE_DELAY_MS)
        }
    }

    fun watch(success: (LocationProviderStatus) -> Unit): String {
        val token = UUID.randomUUID().toString()
        synchronized(this) {
            callbacks[token] = success
            try {
                if (!receiverRegistered) startObserving()
            } catch (error: Throwable) {
                callbacks.remove(token)
                lastStatuses.remove(token)
                invalidateRefreshes()
                runCatching { stopObservingSources() }
                throw error
            }
        }
        try {
            refresh()
        } catch (error: Throwable) {
            unwatch(token)
            throw error
        }
        return token
    }

    internal val activeWatchCount: Int
        get() = synchronized(this) { callbacks.size }

    fun unwatch(token: String) {
        synchronized(this) {
            callbacks.remove(token)
            lastStatuses.remove(token)
            if (callbacks.isEmpty()) {
                invalidateRefreshes()
                stopObservingSources()
            }
        }
    }

    fun stopObserving() {
        synchronized(this) {
            callbacks.clear()
            lastStatuses.clear()
            invalidateRefreshes()
            stopObservingSources()
        }
    }

    fun dispose() {
        stopObserving()
    }

    override fun onHostResume() {
        val hasCallbacks = synchronized(this) { callbacks.isNotEmpty() }
        if (hasCallbacks) refresh()
    }

    private fun refresh() {
        var generation = 0L
        var bufferedStatus: LocationProviderStatus? = null
        synchronized(this) {
            generation = ++nextRefreshGeneration
            var startSettled = false
            var accepted = false
            try {
                loadProviderStatus { status ->
                    val deliverNow = synchronized(this) {
                        if (startSettled) {
                            accepted
                        } else {
                            bufferedStatus = status
                            false
                        }
                    }
                    if (deliverNow) deliverProviderStatus(generation, status)
                }
                activeRefreshGeneration = generation
                accepted = true
                startSettled = true
            } catch (error: Throwable) {
                startSettled = true
                throw error
            }
        }
        bufferedStatus?.let { status -> deliverProviderStatus(generation, status) }
    }

    private fun deliverProviderStatus(generation: Long, status: LocationProviderStatus) {
        val tokens = synchronized(this) {
            if (generation != activeRefreshGeneration) return
            callbacks.keys.filter { token ->
                if (lastStatuses[token] == status) {
                    false
                } else {
                    lastStatuses[token] = status
                    true
                }
            }
        }
        tokens.forEach { token ->
            mainHandler.post {
                val callback = synchronized(this) { callbacks[token] }
                callback?.invoke(status)
            }
        }
    }

    private fun invalidateRefreshes() {
        activeRefreshGeneration = ++nextRefreshGeneration
    }

    private fun startObserving() {
        val filter = IntentFilter().apply {
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        observationContext.registerProviderReceiver(receiver, filter)
        receiverRegistered = true
        observationContext.addLifecycleListener(this)
        lifecycleRegistered = true
    }

    private fun stopObservingSources() {
        mainHandler.removeCallbacks(broadcastRefresh)
        if (lifecycleRegistered) {
            observationContext.removeLifecycleListener(this)
            lifecycleRegistered = false
        }
        if (receiverRegistered) {
            observationContext.unregisterProviderReceiver(receiver)
            receiverRegistered = false
        }
    }

    private companion object {
        const val BROADCAST_SETTLE_DELAY_MS = 250L
    }
}

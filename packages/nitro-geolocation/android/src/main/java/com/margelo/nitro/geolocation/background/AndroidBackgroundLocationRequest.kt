package com.margelo.nitro.geolocation.background

import com.google.android.gms.location.LocationRequest
import com.margelo.nitro.geolocation.AndroidGranularity
import com.margelo.nitro.geolocation.BackgroundLocationOptions
import com.margelo.nitro.geolocation.gmsGranularity

internal fun buildBackgroundLocationRequest(options: BackgroundLocationOptions): LocationRequest =
    LocationRequest.Builder(resolvePriority(options), options.interval?.toLong() ?: 10_000L)
        .setMinUpdateIntervalMillis(options.fastestInterval?.toLong() ?: 5_000L)
        .setMinUpdateDistanceMeters((options.distanceFilter ?: 0.0).toFloat())
        .setGranularity((options.granularity ?: AndroidGranularity.PERMISSION).gmsGranularity())
        .setWaitForAccurateLocation(options.waitForAccurateLocation == true)
        .setMaxUpdateDelayMillis(options.maxUpdateDelay?.toLong() ?: 0L)
        .build()

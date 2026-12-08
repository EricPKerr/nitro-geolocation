package com.margelo.nitro.geolocation

internal enum class AndroidProviderRoute {
    FUSED,
    PLATFORM
}

internal fun selectAndroidProviderRoute(
    locationProvider: NativeLocationProvider?,
    googlePlayServicesAvailable: Boolean
): AndroidProviderRoute {
    if (locationProvider == NativeLocationProvider.ANDROID_PLATFORM) {
        return AndroidProviderRoute.PLATFORM
    }

    return if (googlePlayServicesAvailable) {
        AndroidProviderRoute.FUSED
    } else {
        AndroidProviderRoute.PLATFORM
    }
}

internal fun selectAndroidFallbackRouteAfterFusedFailure(
    @Suppress("UNUSED_PARAMETER") locationProvider: NativeLocationProvider?
): AndroidProviderRoute {
    return AndroidProviderRoute.PLATFORM
}

private fun runAndroidProviderFallbackAfterFusedFailure(
    locationProvider: NativeLocationProvider?,
    runPlatformFallback: () -> Unit,
    failWithoutFallback: () -> Unit
) {
    when (selectAndroidFallbackRouteAfterFusedFailure(locationProvider)) {
        AndroidProviderRoute.PLATFORM -> runPlatformFallback()
        AndroidProviderRoute.FUSED -> failWithoutFallback()
    }
}

internal fun runAndroidCurrentPositionFallbackAfterFusedFailure(
    locationProvider: NativeLocationProvider?,
    runPlatformFallback: () -> Unit,
    failWithoutFallback: () -> Unit
) {
    runAndroidProviderFallbackAfterFusedFailure(
        locationProvider = locationProvider,
        runPlatformFallback = runPlatformFallback,
        failWithoutFallback = failWithoutFallback
    )
}

internal fun runAndroidLastKnownPositionFallbackAfterFusedFailure(
    locationProvider: NativeLocationProvider?,
    runPlatformFallback: () -> Unit,
    failWithoutFallback: () -> Unit
) {
    runAndroidProviderFallbackAfterFusedFailure(
        locationProvider = locationProvider,
        runPlatformFallback = runPlatformFallback,
        failWithoutFallback = failWithoutFallback
    )
}

internal fun runAndroidWatchPositionFallbackAfterFusedFailure(
    locationProvider: NativeLocationProvider?,
    runPlatformFallback: () -> Unit,
    failWithoutFallback: () -> Unit
) {
    runAndroidProviderFallbackAfterFusedFailure(
        locationProvider = locationProvider,
        runPlatformFallback = runPlatformFallback,
        failWithoutFallback = failWithoutFallback
    )
}

import { NativeGeolocation } from '../NativeGeolocation'
import type { GeolocationConfiguration, LocationProvider } from '../publicTypes'
import type { NativeGeolocationConfiguration } from '../types'

let configuredLocationProvider: LocationProvider | undefined

/** @internal Current provider preference for JS-level diagnosis. */
export function getConfiguredLocationProvider(): LocationProvider | undefined {
  return configuredLocationProvider
}

/**
 * Set global geolocation configuration.
 * Should be called once at app startup.
 *
 * @param config - Platform-specific configuration
 * @example
 * ```tsx
 * import { setConfiguration } from 'nitro-geolocation';
 *
 * setConfiguration({
 *   authorizationLevel: 'whenInUse',
 *   enableBackgroundLocationUpdates: false,
 *   locationProvider: 'auto'
 * });
 * ```
 */
export function setConfiguration(config: GeolocationConfiguration): void {
  const nativeConfig: NativeGeolocationConfiguration = {
    authorizationLevel: config.authorizationLevel,
    enableBackgroundLocationUpdates: config.enableBackgroundLocationUpdates,
    locationProvider:
      config.locationProvider === 'android' ? 'android_platform' : config.locationProvider,
  }

  NativeGeolocation.setConfiguration(nativeConfig)
  configuredLocationProvider = config.locationProvider
}

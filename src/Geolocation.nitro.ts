import { Android, iOS, type HybridObject } from 'nitro-core'
import type {
  AccuracyAuthorization,
  ActiveWatch,
  GeocodedLocation,
  GeocodingCoordinates,
  GeolocationResponse,
  Heading,
  HeadingOptions,
  LocationAvailability,
  LocationError,
  LocationProviderStatus,
  LocationRequestOptions,
  LocationSettingsOptions,
  LocationSettingsResult,
  NativeGeolocationConfiguration,
  PermissionSnapshot,
  PermissionStatus,
  ReverseGeocodedAddress,
} from './types'

export * from '#nitro/Geolocation'

/**
 * Native geolocation service backing the functional API exported by this package.
 *
 * This object is an implementation detail: app code calls `getCurrentPosition()`, `watchPosition()` and the
 * other functions from the package entry point. Operations that can fail report a structured
 * {@linkcode LocationError} through their `error` callback, because a rejected native Promise only carries a message.
 */
@iOS({ language: 'swift', implementation: { className: 'HybridGeolocation' } })
@Android({ language: 'kotlin', implementation: { className: 'HybridGeolocation' } })
export declare class Geolocation extends HybridObject {
  public constructor()

  /** Stores global configuration. Does not request permission. */
  setConfiguration(config: NativeGeolocationConfiguration): void

  /** Reads the current foreground permission status without prompting. */
  checkPermission(): Promise<PermissionStatus>

  /** Reads foreground and background permission, accuracy and prompt availability without prompting. */
  getPermissionSnapshot(): Promise<PermissionSnapshot>

  /** Shows the system permission prompt when the OS still allows one. */
  requestPermission(
    success: (status: PermissionStatus) => void,
    error?: (error: LocationError) => void,
  ): void

  /** Returns whether device-level location services are enabled. */
  hasServicesEnabled(): Promise<boolean>

  /** Returns native provider and settings state. */
  getProviderStatus(): Promise<LocationProviderStatus>

  /** Observes provider and settings state. Returns a token for {@linkcode Geolocation.unwatch}. */
  watchProviderStatus(success: (status: LocationProviderStatus) => void): string

  /** Returns whether the platform is likely to deliver location updates. */
  getLocationAvailability(): Promise<LocationAvailability>

  /** Android: checks device settings and shows the resolution dialog when one exists. iOS ignores `options`. */
  requestLocationSettings(
    success: (result: LocationSettingsResult) => void,
    options: LocationSettingsOptions,
    error?: (error: LocationError) => void,
  ): void

  /** Returns full or reduced accuracy authorization. */
  getAccuracyAuthorization(): Promise<AccuracyAuthorization>

  /** iOS: requests temporary full accuracy for an Info.plist purpose key. Android reports the current state. */
  requestTemporaryFullAccuracy(
    purposeKey: string,
    success: (authorization: AccuracyAuthorization) => void,
    error?: (error: LocationError) => void,
  ): void

  /** Starts a one-shot position request that {@linkcode Geolocation.cancelCurrentPositionRequest} can cancel. */
  getCurrentPosition(
    requestId: string,
    success: (position: GeolocationResponse) => void,
    options: LocationRequestOptions,
    error?: (error: LocationError) => void,
  ): void

  /** Cancels the matching {@linkcode Geolocation.getCurrentPosition} request. */
  cancelCurrentPositionRequest(requestId: string): void

  /** Returns the best cached location without starting a fresh request. */
  getLastKnownPosition(
    success: (position: GeolocationResponse) => void,
    options: LocationRequestOptions,
    error?: (error: LocationError) => void,
  ): void

  /** Converts an address into candidate coordinates with the platform geocoder. */
  geocode(
    address: string,
    success: (locations: GeocodedLocation[]) => void,
    error?: (error: LocationError) => void,
  ): void

  /** Converts coordinates into candidate addresses with the platform geocoder. */
  reverseGeocode(
    coords: GeocodingCoordinates,
    success: (addresses: ReverseGeocodedAddress[]) => void,
    error?: (error: LocationError) => void,
  ): void

  /** Reads one heading from the platform heading sensor. */
  getHeading(success: (heading: Heading) => void, error?: (error: LocationError) => void): void

  /** Starts heading updates. Returns a token for {@linkcode Geolocation.unwatch}. */
  watchHeading(
    success: (heading: Heading) => void,
    options: HeadingOptions,
    error?: (error: LocationError) => void,
  ): string

  /** Starts continuous location updates. Returns a token for {@linkcode Geolocation.unwatch}. */
  watchPosition(
    success: (position: GeolocationResponse) => void,
    options: LocationRequestOptions,
    error?: (error: LocationError) => void,
  ): string

  /** Stops one position, heading or provider-status watch. */
  unwatch(token: string): void

  /** Returns a snapshot of active position and heading watches. */
  getActiveWatches(): ActiveWatch[]

  /** Stops every watch. */
  stopObserving(): void
}

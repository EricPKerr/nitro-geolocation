import { Android, iOS, type HybridObject } from 'nitro-core'
import type {
  ActivityRecognitionOptions,
  BackgroundEventEnvelope,
  BackgroundHttpSyncResult,
  BackgroundLocation,
  BackgroundLocationOptions,
  BackgroundLocationStatus,
  BackgroundPermissionResult,
  GeofenceRegion,
  GeofencingOptions,
  GetStoredBackgroundEventsOptions,
  GetStoredBackgroundLocationsOptions,
  StoredBackgroundEventEnvelope,
  StoredBackgroundLocation,
} from './background/types'
import type { LocationError } from './types'

export * from '#nitro/BackgroundGeolocation'

/**
 * Native background location service backing the background functions exported by this package.
 *
 * It owns tracking that outlives the screen: the Android foreground service, iOS background updates,
 * geofences, activity recognition, the on-device store and HTTP sync. This object is an implementation
 * detail; app code calls `startBackgroundLocation()`, `onBackgroundEvent()` and the other functions.
 * Events are delivered as a {@linkcode BackgroundEventEnvelope}, which the package narrows to its public union.
 */
@iOS({ language: 'swift', implementation: { className: 'HybridBackgroundGeolocation' } })
@Android({ language: 'kotlin', implementation: { className: 'HybridBackgroundGeolocation' } })
export declare class BackgroundGeolocation extends HybridObject {
  public constructor()

  checkBackgroundPermission(): Promise<BackgroundPermissionResult>
  requestBackgroundPermission(): Promise<BackgroundPermissionResult>
  openAppLocationSettings(): Promise<void>
  configureBackgroundLocation(options: BackgroundLocationOptions): Promise<void>
  getBackgroundConfiguration(): Promise<BackgroundLocationOptions | undefined>
  startBackgroundLocation(options?: BackgroundLocationOptions): Promise<void>
  stopBackgroundLocation(): Promise<void>
  resetBackgroundLocation(): Promise<void>
  getBackgroundLocationStatus(): Promise<BackgroundLocationStatus>

  /** Adds a listener for every background event. Returns a token for {@linkcode BackgroundGeolocation.removeBackgroundEventListener}. */
  addBackgroundEventListener(listener: (event: BackgroundEventEnvelope) => void): string
  removeBackgroundEventListener(token: string): void
  /** Adds a listener for recorded locations. Returns a token for {@linkcode BackgroundGeolocation.removeBackgroundLocationListener}. */
  addBackgroundLocationListener(listener: (location: BackgroundLocation) => void): string
  removeBackgroundLocationListener(token: string): void
  /** Adds a listener for native failures. Returns a token for {@linkcode BackgroundGeolocation.removeBackgroundErrorListener}. */
  addBackgroundErrorListener(listener: (error: LocationError) => void): string
  removeBackgroundErrorListener(token: string): void

  getStoredBackgroundLocations(
    options?: GetStoredBackgroundLocationsOptions,
  ): Promise<StoredBackgroundLocation[]>
  clearStoredBackgroundLocations(ids?: string[]): Promise<void>
  markStoredBackgroundLocationsDelivered(ids: string[]): Promise<void>
  getStoredBackgroundEvents(
    options?: GetStoredBackgroundEventsOptions,
  ): Promise<StoredBackgroundEventEnvelope[]>
  clearStoredBackgroundEvents(ids?: string[]): Promise<void>
  markStoredBackgroundEventsDelivered(ids: string[]): Promise<void>

  addGeofences(regions: GeofenceRegion[], options?: GeofencingOptions): Promise<void>
  removeGeofences(identifiers?: string[]): Promise<void>
  getRegisteredGeofences(): Promise<GeofenceRegion[]>

  startActivityRecognition(options?: ActivityRecognitionOptions): Promise<void>
  stopActivityRecognition(): Promise<void>

  syncStoredLocations(): Promise<BackgroundHttpSyncResult>
}

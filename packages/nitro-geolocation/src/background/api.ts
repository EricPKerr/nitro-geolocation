import type { LocationError } from '../utils/errors'
import { getNativeBackgroundLocation } from './NativeBackgroundLocation'
import { createLocationLifecycleSubscription } from './locationLifecycle'
import { fromNativeBackgroundLocationOptions, toNativeBackgroundLocationOptions } from './options'
import type {
  BackgroundEvent,
  BackgroundHttpSyncResult,
  BackgroundLocation,
  BackgroundLocationDiagnosis,
  BackgroundLocationOptions,
  BackgroundLocationStatus,
  BackgroundPermissionResult,
  BackgroundSubscription,
  DetectedActivity,
  GeofenceEvent,
  GeofenceRegion,
  GeofencingOptions,
  GetStoredBackgroundEventsOptions,
  GetStoredBackgroundLocationsOptions,
  LocationLifecycleEvent,
  StartActivityRecognitionOptions,
  StoredBackgroundEvent,
  StoredBackgroundLocation,
} from './publicTypes'
import { toBackgroundEvent } from './toBackgroundEvent'

export function checkBackgroundPermission(): Promise<BackgroundPermissionResult> {
  return getNativeBackgroundLocation().checkBackgroundPermission()
}

export function requestBackgroundPermission(): Promise<BackgroundPermissionResult> {
  return getNativeBackgroundLocation().requestBackgroundPermission()
}

export function openAppLocationSettings(): Promise<void> {
  return getNativeBackgroundLocation().openAppLocationSettings()
}

export function configureBackgroundLocation(options: BackgroundLocationOptions): Promise<void> {
  return getNativeBackgroundLocation().configureBackgroundLocation(
    toNativeBackgroundLocationOptions(options),
  )
}

export async function getBackgroundConfiguration(): Promise<BackgroundLocationOptions | undefined> {
  const options = await getNativeBackgroundLocation().getBackgroundConfiguration()
  return fromNativeBackgroundLocationOptions(options)
}

export function startBackgroundLocation(options?: BackgroundLocationOptions): Promise<void> {
  return getNativeBackgroundLocation().startBackgroundLocation(
    options ? toNativeBackgroundLocationOptions(options) : undefined,
  )
}

export function stopBackgroundLocation(): Promise<void> {
  return getNativeBackgroundLocation().stopBackgroundLocation()
}

export function resetBackgroundLocation(): Promise<void> {
  return getNativeBackgroundLocation().resetBackgroundLocation()
}

export function getBackgroundLocationStatus(): Promise<BackgroundLocationStatus> {
  return getNativeBackgroundLocation().getBackgroundLocationStatus()
}

export function getStoredBackgroundLocations(
  options?: GetStoredBackgroundLocationsOptions,
): Promise<StoredBackgroundLocation[]> {
  return getNativeBackgroundLocation().getStoredBackgroundLocations(options)
}

export function clearStoredBackgroundLocations(ids?: string[]): Promise<void> {
  return getNativeBackgroundLocation().clearStoredBackgroundLocations(ids)
}

export function markStoredBackgroundLocationsDelivered(ids: string[]): Promise<void> {
  return getNativeBackgroundLocation().markStoredBackgroundLocationsDelivered(ids)
}

export async function getStoredBackgroundEvents(
  options?: GetStoredBackgroundEventsOptions,
): Promise<StoredBackgroundEvent[]> {
  const stored = await getNativeBackgroundLocation().getStoredBackgroundEvents(options)
  return stored.flatMap((entry) => {
    const event = toBackgroundEvent(entry.event)
    if (event === undefined) return []
    return [
      {
        id: entry.id,
        type: entry.type,
        timestamp: entry.timestamp,
        deliveredToJS: entry.deliveredToJS,
        createdAt: entry.createdAt,
        event: event,
      },
    ]
  })
}

export function clearStoredBackgroundEvents(ids?: string[]): Promise<void> {
  return getNativeBackgroundLocation().clearStoredBackgroundEvents(ids)
}

export function markStoredBackgroundEventsDelivered(ids: string[]): Promise<void> {
  return getNativeBackgroundLocation().markStoredBackgroundEventsDelivered(ids)
}

export function addGeofences(
  regions: GeofenceRegion[],
  options?: GeofencingOptions,
): Promise<void> {
  return getNativeBackgroundLocation().addGeofences(regions, options)
}

export function removeGeofences(identifiers?: string[]): Promise<void> {
  return getNativeBackgroundLocation().removeGeofences(identifiers)
}

export function getRegisteredGeofences(): Promise<GeofenceRegion[]> {
  return getNativeBackgroundLocation().getRegisteredGeofences()
}

export function startActivityRecognition(options?: StartActivityRecognitionOptions): Promise<void> {
  return getNativeBackgroundLocation().startActivityRecognition(options)
}

export function stopActivityRecognition(): Promise<void> {
  return getNativeBackgroundLocation().stopActivityRecognition()
}

export function syncStoredLocations(): Promise<BackgroundHttpSyncResult> {
  return getNativeBackgroundLocation().syncStoredLocations()
}

/**
 * Inspects the current background-location status and returns actionable reasons why location
 * delivery may not be working. Useful when the pipeline is silent: it surfaces the common causes
 * (a recorded native error, missing permissions, disabled location services, or a service that is
 * configured but not yet delivering) without the caller having to interpret the raw status object.
 */
export async function diagnoseBackgroundLocation(): Promise<BackgroundLocationDiagnosis> {
  const status = await getBackgroundLocationStatus()
  const issues: string[] = []

  if (status.lastError) {
    issues.push(`Last native error: ${status.lastError.message} (code ${status.lastError.code}).`)
  }
  if (status.foregroundPermission !== 'granted') {
    issues.push(
      `Foreground location permission is "${status.foregroundPermission}", not "granted".`,
    )
  }
  if (status.backgroundPermission !== 'granted') {
    issues.push(
      `Background location permission is "${status.backgroundPermission}", not "granted".`,
    )
  }
  if (!status.locationServicesEnabled) {
    issues.push('Device location services are turned off.')
  }
  if (status.isConfigured && !status.isRunning) {
    issues.push('Tracking is configured but not running — call startBackgroundLocation().')
  }
  if (status.isRunning && status.state !== 'running') {
    issues.push(`Service is started but not yet delivering (state: "${status.state}").`)
  }
  if (status.isRunning && status.state === 'running' && status.storedLocationCount === 0) {
    issues.push(
      'Running with no stored locations yet — the provider may have no fix, or distanceFilter/interval is filtering updates.',
    )
  }
  if (status.android) {
    if (status.isRunning && !status.android.isForegroundServiceRunning) {
      issues.push('Android foreground service is not running.')
    }
    if (
      status.android.notificationPermission &&
      status.android.notificationPermission !== 'granted'
    ) {
      issues.push(
        `Android notification permission is "${status.android.notificationPermission}" — the foreground-service notification may be suppressed.`,
      )
    }
  }

  return { healthy: issues.length === 0, status, issues }
}

export function onBackgroundEvent(
  listener: (event: BackgroundEvent) => void,
): BackgroundSubscription {
  const token = getNativeBackgroundLocation().addBackgroundEventListener((envelope) => {
    const event = toBackgroundEvent(envelope)
    if (event !== undefined) listener(event)
  })
  return {
    remove: () => getNativeBackgroundLocation().removeBackgroundEventListener(token),
  }
}

export function onBackgroundLocation(
  listener: (location: BackgroundLocation) => void,
): BackgroundSubscription {
  const token = getNativeBackgroundLocation().addBackgroundLocationListener(listener)
  return {
    remove: () => getNativeBackgroundLocation().removeBackgroundLocationListener(token),
  }
}

export function onBackgroundError(
  listener: (error: LocationError) => void,
): BackgroundSubscription {
  const token = getNativeBackgroundLocation().addBackgroundErrorListener(listener)
  return {
    remove: () => getNativeBackgroundLocation().removeBackgroundErrorListener(token),
  }
}

/**
 * Convenience filter for lifecycle events from the unified background stream.
 * After an automatic pause, the app must restart location updates before iOS
 * can report resume. Android keeps the subscription valid but emits no
 * Core Location lifecycle events.
 */
export function onLocationLifecycleChange(
  listener: (event: LocationLifecycleEvent) => void,
): BackgroundSubscription {
  return createLocationLifecycleSubscription(getNativeBackgroundLocation(), listener)
}

export function onGeofence(listener: (event: GeofenceEvent) => void): BackgroundSubscription {
  return onBackgroundEvent((event) => {
    if (event.type === 'geofence') {
      listener(event.geofence)
    }
  })
}

export function onActivityChange(
  listener: (activity: DetectedActivity) => void,
): BackgroundSubscription {
  return onBackgroundEvent((event) => {
    if (event.type === 'activity') {
      listener(event.activity)
    }
  })
}

export function onHttpSync(
  listener: (result: BackgroundHttpSyncResult) => void,
): BackgroundSubscription {
  return onBackgroundEvent((event) => {
    if (event.type === 'httpSync') {
      listener(event.result)
    }
  })
}

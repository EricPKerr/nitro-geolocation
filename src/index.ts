export { setConfiguration } from './api/setConfiguration'
export { checkPermission } from './api/checkPermission'
export { getPermissionDetails } from './api/getPermissionDetails'
export { requestPermission } from './api/requestPermission'
export { hasServicesEnabled } from './api/hasServicesEnabled'
export { getProviderStatus } from './api/getProviderStatus'
export { watchProviderStatus } from './api/watchProviderStatus'
export { getLocationAvailability } from './api/getLocationAvailability'
export { getLocationReadiness } from './api/getLocationReadiness'
export { requestLocationSettings } from './api/requestLocationSettings'
export { requestLocationSettingsDetailed } from './api/requestLocationSettingsDetailed'
export { getAccuracyAuthorization } from './api/getAccuracyAuthorization'
export { requestTemporaryFullAccuracy } from './api/requestTemporaryFullAccuracy'
export { getCurrentPosition } from './api/getCurrentPosition'
export { getLastKnownPosition, getLastKnownPositionAsync } from './api/getLastKnownPosition'
export { geocode } from './api/geocode'
export { reverseGeocode } from './api/reverseGeocode'
export { getHeading } from './api/getHeading'
export { watchHeading } from './api/watchHeading'
export { watchPosition } from './api/watchPosition'
export { getActiveWatches } from './api/getActiveWatches'
export { unwatch } from './api/unwatch'
export { stopObserving } from './api/stopObserving'
export type { CurrentPositionOptions } from './api/currentPositionOptions'

export { useWatchPosition } from './hooks/useWatchPosition'
export type { UseWatchPositionOptions, UseWatchPositionResult } from './hooks/types'

export type {
  AccuracyAuthorization,
  ActiveWatch,
  ActiveWatchKind,
  AndroidAccuracyPreset,
  AndroidGranularity,
  AuthorizationLevel,
  GeocodedLocation,
  GeocodingCoordinates,
  GeolocationConfiguration,
  GeolocationCoordinates,
  GeolocationResponse,
  Heading,
  HeadingOptions,
  IOSAccuracyPreset,
  IOSActivityType,
  LastKnownPositionOptions,
  LocationAccuracyOptions,
  LocationAuthorizationStatus,
  LocationAvailability,
  LocationAvailabilityReason,
  LocationCacheReadiness,
  LocationMetadata,
  LocationProvider,
  LocationProviderStatus,
  LocationProviderUsed,
  LocationQualityBand,
  LocationReadiness,
  LocationReadinessRemediation,
  LocationRequestOptions,
  LocationResponseSource,
  LocationSettingsOptions,
  LocationSettingsOutcome,
  LocationSettingsResult,
  LocationStaleReason,
  NullableDouble,
  PermissionDetails,
  PermissionScope,
  PermissionSettingsGuidance,
  PermissionStatus,
  ReverseGeocodedAddress,
} from './publicTypes'

export { isCachedLocationValid } from './utils/cache'
export {
  LocationErrorCodes,
  createLocationError,
  getLocationErrorCodeName,
  isLocationErrorCode,
  mapCLErrorCode,
  mapAndroidException,
} from './utils/errors'
export type { LocationError, LocationErrorCode } from './utils/errors'
export { isBetterLocation, type LocationQuality } from './utils/quality'
export { selectProvider, type Provider } from './utils/provider'
export {
  mergeConfigurations,
  type LocationRequest,
  type AccuracyLevel,
  type MergedConfiguration,
} from './utils/config'

export {
  checkBackgroundPermission,
  requestBackgroundPermission,
  openAppLocationSettings,
  configureBackgroundLocation,
  getBackgroundConfiguration,
  startBackgroundLocation,
  stopBackgroundLocation,
  resetBackgroundLocation,
  getBackgroundLocationStatus,
  getStoredBackgroundLocations,
  clearStoredBackgroundLocations,
  markStoredBackgroundLocationsDelivered,
  getStoredBackgroundEvents,
  clearStoredBackgroundEvents,
  markStoredBackgroundEventsDelivered,
  addGeofences,
  removeGeofences,
  getRegisteredGeofences,
  startActivityRecognition,
  stopActivityRecognition,
  syncStoredLocations,
  diagnoseBackgroundLocation,
  onBackgroundEvent,
  onBackgroundLocation,
  onBackgroundError,
  onLocationLifecycleChange,
  onGeofence,
  onActivityChange,
  onHttpSync,
} from './background/api'
export type {
  ActivityRecognitionOptions,
  AndroidBackgroundLocationOptions,
  AndroidBackgroundLocationStatus,
  AndroidBackgroundProvider,
  AndroidForegroundServiceOptions,
  AndroidNotificationAction,
  BackgroundActivityEvent,
  BackgroundErrorEvent,
  BackgroundEvent,
  BackgroundEventBase,
  BackgroundEventType,
  BackgroundGeofenceEvent,
  BackgroundHttpMethod,
  BackgroundHttpSyncEvent,
  BackgroundHttpSyncOptions,
  BackgroundHttpSyncResult,
  BackgroundLifecycleEvent,
  BackgroundLocation,
  BackgroundLocationDiagnosis,
  BackgroundLocationEvent,
  BackgroundLocationOptions,
  BackgroundLocationSource,
  BackgroundLocationState,
  BackgroundLocationStatus,
  BackgroundNotificationActionEvent,
  BackgroundPermissionResult,
  BackgroundPermissionStatus,
  BackgroundProviderChangeEvent,
  BackgroundSubscription,
  BackgroundTrackingMode,
  BatterySnapshot,
  DetectedActivity,
  DetectedActivityType,
  GeofenceEvent,
  GeofenceRegion,
  GeofenceTransition,
  GeofencingOptions,
  GetStoredBackgroundEventsOptions,
  GetStoredBackgroundLocationsOptions,
  IOSBackgroundActivityType,
  IOSBackgroundLocationOptions,
  IOSBackgroundLocationStatus,
  LocationLifecycleEvent,
  LocationLifecycleState,
  NotificationActionEvent,
  StartActivityRecognitionOptions,
  StoredBackgroundEvent,
  StoredBackgroundLocation,
} from './background/publicTypes'

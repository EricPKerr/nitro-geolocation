# nitro-geolocation

Native geolocation for [NitroUI](https://nitro-ui.com) apps, built with Nitro 1.0. It uses Core Location on iOS and
Google Play Services fused location on Android, with a fallback to the platform `LocationManager`. It covers
foreground location, heading and geocoding, plus background tracking, geofencing, activity recognition and HTTP sync.

This package is a port of [react-native-nitro-geolocation](https://github.com/jingjing2222/react-native-nitro-geolocation)
by jingjing2222. It keeps that library's modern functional API and native implementations, and replaces the parts
that depend on the React Native host.

## Install

```sh
bun add nitro-geolocation
```

Rebuild the native app after installation. The starter runs `nitro-ui prepare` during installation, which discovers the
module from `package.json`, links it into the generated `NitroUIApp` Swift package and adds its Kotlin sources and
Gradle dependencies to the Android runtime library.

### iOS

Add a usage description to the app's `ios/NitroUI/Info.plist`:

```xml
<key>NSLocationWhenInUseUsageDescription</key>
<string>Shows your position on the map.</string>
```

Add `NSLocationAlwaysAndWhenInUseUsageDescription` when you request `authorizationLevel: 'always'`, and
`NSLocationTemporaryUsageDescriptionDictionary` with your purpose keys when you call `requestTemporaryFullAccuracy()`.
Background updates also need `location` in `UIBackgroundModes`.

The package ships a privacy manifest for its own `UserDefaults` use. Location is collected data, which is the app's to
declare: add it to your app's privacy manifest and App Store privacy details.

### Android

NitroUI compiles module sources into the app's runtime library and does not merge a module manifest, so declare the
permissions in the app's `android/app/src/main/AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
```

The module reads the application context and current Activity from the renderer's `AndroidHost`, so it works with
`NitroActivity` without extra setup. Permission and location-settings prompts go through the Activity result registry.

## Usage

```tsx
import {
  getCurrentPosition,
  requestPermission,
  setConfiguration,
  useWatchPosition,
} from 'nitro-geolocation'
import { Text } from 'nitro-ui-renderer'

setConfiguration({ authorizationLevel: 'whenInUse', locationProvider: 'auto' })

async function locate() {
  const status = await requestPermission()
  if (status !== 'granted') return
  const position = await getCurrentPosition({
    accuracy: { android: 'high', ios: 'best' },
    timeout: 15000,
  })
  console.log(position.coords.latitude, position.coords.longitude)
}

function LiveTracking() {
  const { position, error } = useWatchPosition({
    enabled: true,
    accuracy: { android: 'high', ios: 'best' },
    distanceFilter: 10,
  })
  if (error !== null) return <Text>{error.message}</Text>
  if (position === null) return <Text>Waiting...</Text>
  return <Text>{position.coords.latitude}</Text>
}
```

Operations that fail reject with a `LocationError`: a plain object with a `code` (`permissionDenied`,
`positionUnavailable`, `timeout`, `settingsNotSatisfied`, `playServicesUnavailable` or `internalError`) and a `message`.

## API

| Area | Functions |
| --- | --- |
| Configuration | `setConfiguration` |
| Permission | `checkPermission`, `requestPermission`, `getPermissionDetails`, `getAccuracyAuthorization`, `requestTemporaryFullAccuracy` |
| Device state | `hasServicesEnabled`, `getProviderStatus`, `watchProviderStatus`, `getLocationAvailability`, `getLocationReadiness`, `requestLocationSettings`, `requestLocationSettingsDetailed` |
| Position | `getCurrentPosition`, `getLastKnownPosition`, `getLastKnownPositionAsync`, `watchPosition`, `useWatchPosition` |
| Heading | `getHeading`, `watchHeading` |
| Geocoding | `geocode`, `reverseGeocode` |
| Watches | `unwatch`, `getActiveWatches`, `stopObserving` |

`getCurrentPosition` accepts an `AbortSignal` in `options.signal` to cancel one request. `watchPosition`,
`watchHeading` and `watchProviderStatus` return a token for `unwatch(token)`.

## Background location

The background functions keep recording while the app is not on screen: an Android foreground service, iOS background
updates, geofences, activity recognition, an on-device store and optional HTTP sync.

```ts
import {
  getStoredBackgroundLocations,
  onBackgroundEvent,
  requestBackgroundPermission,
  startBackgroundLocation,
} from 'nitro-geolocation'

const subscription = onBackgroundEvent((event) => {
  if (event.type === 'location') console.log(event.location.coords)
  if (event.type === 'geofence') console.log(event.geofence.transition)
})

await requestBackgroundPermission()
await startBackgroundLocation({
  trackingMode: 'continuous',
  distanceFilter: 10,
  persist: true,
  android: {
    foregroundService: { notificationTitle: 'Tracking', notificationText: 'Recording your route' },
  },
})

const stored = await getStoredBackgroundLocations()
```

| Area | Functions |
| --- | --- |
| Permission | `checkBackgroundPermission`, `requestBackgroundPermission`, `openAppLocationSettings` |
| Tracking | `configureBackgroundLocation`, `getBackgroundConfiguration`, `startBackgroundLocation`, `stopBackgroundLocation`, `resetBackgroundLocation`, `getBackgroundLocationStatus`, `diagnoseBackgroundLocation` |
| Events | `onBackgroundEvent`, `onBackgroundLocation`, `onBackgroundError`, `onLocationLifecycleChange`, `onGeofence`, `onActivityChange`, `onHttpSync` |
| Store | `getStoredBackgroundLocations`, `clearStoredBackgroundLocations`, `markStoredBackgroundLocationsDelivered`, `getStoredBackgroundEvents`, `clearStoredBackgroundEvents`, `markStoredBackgroundEventsDelivered` |
| Geofencing | `addGeofences`, `removeGeofences`, `getRegisteredGeofences` |
| Activity | `startActivityRecognition`, `stopActivityRecognition` |
| Sync | `syncStoredLocations` |

The same functions are also exported from `nitro-geolocation/background`.

NitroUI has no headless JavaScript runtime, so JavaScript only receives events while the app is running. Events
recorded while it is not are kept in the native store when `persist` is on; read them with
`getStoredBackgroundLocations()` and `getStoredBackgroundEvents()` at the next launch. HTTP sync runs natively and does
not need JavaScript.

With `persist` off, an event that no listener receives is dropped. Provider-change events are only delivered to live
listeners and are never stored. On Android, errors are stored like other events, so `getStoredBackgroundEvents()` also
returns failures that happened while the app was not running.

On iOS, the object JavaScript creates owns the tracking session, as in the original library. Reloading the JavaScript
bundle (a development-time event) therefore stops tracking; stored locations and configuration are kept, and the app
starts tracking again with `startBackgroundLocation()`. On Android the session belongs to a process-wide controller and
keeps running across a reload.

On Android, a permission or location-settings prompt that is on screen when its Activity is recreated (a rotation, for
example) cannot report its result. `requestPermission()` then rejects with `internalError`,
`requestLocationSettings()` resolves with `activityMissing`, and `requestBackgroundPermission()` resolves with the
current state; call them again.

### iOS setup

Add these to `Info.plist`, alongside the when-in-use description:

```xml
<key>NSLocationAlwaysAndWhenInUseUsageDescription</key>
<string>Records your route while the app is in the background.</string>
<key>UIBackgroundModes</key>
<array>
  <string>location</string>
</array>
<!-- Only for activity recognition -->
<key>NSMotionUsageDescription</key>
<string>Detects walking and driving to save battery.</string>
```


### Android setup

Declare the permissions and components in the app's `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.ACCESS_BACKGROUND_LOCATION" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
<uses-permission android:name="android.permission.ACTIVITY_RECOGNITION" />
<uses-permission android:name="android.permission.WAKE_LOCK" />

<application>
  <service
    android:name="com.margelo.nitro.geolocation.background.NitroBackgroundLocationService"
    android:exported="false"
    android:foregroundServiceType="location" />
  <service
    android:name="com.margelo.nitro.geolocation.background.NitroBootRestoreJobService"
    android:exported="false"
    android:permission="android.permission.BIND_JOB_SERVICE" />
  <receiver
    android:name="com.margelo.nitro.geolocation.background.NitroLocationUpdateReceiver"
    android:exported="false" />
  <receiver
    android:name="com.margelo.nitro.geolocation.background.NitroGeofenceReceiver"
    android:exported="false" />
  <receiver
    android:name="com.margelo.nitro.geolocation.background.NitroActivityRecognitionReceiver"
    android:exported="false" />
  <receiver
    android:name="com.margelo.nitro.geolocation.background.NitroBootReceiver"
    android:enabled="true"
    android:exported="true"
    android:permission="android.permission.RECEIVE_BOOT_COMPLETED">
    <intent-filter>
      <action android:name="android.intent.action.BOOT_COMPLETED" />
      <action android:name="android.intent.action.LOCKED_BOOT_COMPLETED" />
    </intent-filter>
  </receiver>
</application>
```

`RECEIVE_BOOT_COMPLETED` and the boot receiver are only needed for `startOnBoot`, and `ACTIVITY_RECOGNITION` only for
activity recognition.

## Differences from react-native-nitro-geolocation

- The `/compat` entry point (the `navigator.geolocation`-style API) is not included.
- `registerBackgroundTask` is not included: it runs JavaScript through React Native's headless task service, which
  NitroUI does not have. Use the native store instead, as described above.
- The Web implementation, the Rozenite DevTools mock and the Expo config plugin are not included.
- `setConfiguration` no longer accepts the deprecated `autoRequestPermission` option.

## Development

The module is the repo root; the example app is in [`example`](example).

```sh
bun install
bun run specs       # regenerate nitrogen/generated after changing a src/*.nitro.ts spec
bun run typecheck
bun run test
```

The native API is declared in `src/Geolocation.nitro.ts` and `src/BackgroundGeolocation.nitro.ts`. The Swift
implementation lives in `ios/` and the Kotlin implementation in `android/src/main/java/`.

### Run the example

```sh
bun run example start
```

In a second terminal, pass a simulator UDID or an adb serial:

```sh
bun run example ios --device <UDID>
```

```sh
bun run example android --device <adb-serial>
```

The toolchain versions NitroUI needs (Xcode, JDK, Android SDK and NDK) are listed in the `nitro-ui-cli` README.

import { useCallback, useEffect, useState } from 'react'
import {
  geocode,
  getAccuracyAuthorization,
  getCurrentPosition,
  getHeading,
  getLastKnownPositionAsync,
  getLocationReadiness,
  getPermissionDetails,
  requestLocationSettings,
  requestPermission,
  reverseGeocode,
  setConfiguration,
  unwatch,
  useWatchPosition,
  watchHeading,
  watchProviderStatus,
  type GeolocationResponse,
  type Heading,
  type LocationProviderStatus,
  type PermissionDetails,
} from 'nitro-geolocation'
import {
  ScrollView,
  ScrollViewContent,
  Text,
  useColorScheme,
  useSafeAreaInsets,
} from 'nitro-ui-renderer'

import { BackgroundSection } from './BackgroundSection'
import { Button } from './Button'
import { describeError } from './describeError'
import { Row } from './Row'
import { Section } from './Section'

setConfiguration({ authorizationLevel: 'whenInUse', locationProvider: 'auto' })

const GEOCODE_ADDRESS = '1 Infinite Loop, Cupertino, CA'

function formatCoordinate(value: number): string {
  return value.toFixed(5)
}

function formatPosition(position: GeolocationResponse): string {
  const { latitude, longitude, accuracy } = position.coords
  return `${formatCoordinate(latitude)}, ${formatCoordinate(longitude)} (±${accuracy.toFixed(0)} m)`
}

export function App() {
  const insets = useSafeAreaInsets()
  const colorScheme = useColorScheme()
  const textColor = colorScheme === 'dark' ? 'white' : 'black'

  const [status, setStatus] = useState('Ready.')
  const [permission, setPermission] = useState<PermissionDetails | undefined>()
  const [position, setPosition] = useState<GeolocationResponse | undefined>()
  const [providerStatus, setProviderStatus] = useState<LocationProviderStatus | undefined>()
  const [watching, setWatching] = useState(false)
  const [headingToken, setHeadingToken] = useState<string | undefined>()
  const [heading, setHeading] = useState<Heading | undefined>()

  const watch = useWatchPosition({
    enabled: watching,
    accuracy: { android: 'high', ios: 'best' },
    distanceFilter: 5,
  })

  const run = useCallback((label: string, action: () => Promise<string>) => {
    setStatus(`${label}...`)
    action().then(setStatus, (error: unknown) => setStatus(describeError(error)))
  }, [])

  const refreshPermission = useCallback(async () => {
    const details = await getPermissionDetails()
    setPermission(details)
    return details
  }, [])

  useEffect(() => {
    refreshPermission().catch((error: unknown) => setStatus(describeError(error)))
    const token = watchProviderStatus(setProviderStatus)
    return () => unwatch(token)
  }, [refreshPermission])

  useEffect(() => {
    if (headingToken === undefined) return
    return () => unwatch(headingToken)
  }, [headingToken])

  const askPermission = useCallback(
    () =>
      run('Requesting permission', async () => {
        const result = await requestPermission()
        await refreshPermission()
        return `Permission ${result}.`
      }),
    [run, refreshPermission],
  )
  const checkReadiness = useCallback(
    () =>
      run('Checking readiness', async () => {
        const readiness = await getLocationReadiness()
        if (readiness.ready) return 'Ready to deliver a location.'
        return `Not ready: ${readiness.remediations.join(', ') || readiness.availability.reason}.`
      }),
    [run],
  )
  const checkSettings = useCallback(
    () =>
      run('Checking location settings', async () => {
        const settings = await requestLocationSettings({ accuracy: { android: 'high' } })
        const accuracy = await getAccuracyAuthorization()
        return `Location settings ${settings.outcome}, ${accuracy} accuracy.`
      }),
    [run],
  )
  const locate = useCallback(
    () =>
      run('Locating', async () => {
        const current = await getCurrentPosition({
          accuracy: { android: 'high', ios: 'best' },
          timeout: 15000,
          maximumAge: 5000,
        })
        setPosition(current)
        return `Located at ${formatPosition(current)}.`
      }),
    [run],
  )
  const readCache = useCallback(
    () =>
      run('Reading the platform cache', async () => {
        const cached = await getLastKnownPositionAsync()
        if (cached === undefined) return 'No cached position.'
        setPosition(cached)
        return `Cached position ${formatPosition(cached)}.`
      }),
    [run],
  )
  const lookUpAddress = useCallback(
    () =>
      run('Looking up the address', async () => {
        const target = watch.position ?? position
        if (target === undefined) return 'Get a position first.'
        const [address] = await reverseGeocode({
          latitude: target.coords.latitude,
          longitude: target.coords.longitude,
        })
        return address?.formattedAddress ?? 'No address found.'
      }),
    [run, watch.position, position],
  )
  const lookUpCoordinates = useCallback(
    () =>
      run(`Geocoding "${GEOCODE_ADDRESS}"`, async () => {
        const [location] = await geocode(GEOCODE_ADDRESS)
        if (location === undefined) return 'No coordinates found.'
        return `${formatCoordinate(location.latitude)}, ${formatCoordinate(location.longitude)}`
      }),
    [run],
  )
  const readHeading = useCallback(
    () =>
      run('Reading the compass', async () => {
        const current = await getHeading()
        setHeading(current)
        return `Heading ${current.magneticHeading.toFixed(0)}°.`
      }),
    [run],
  )
  const toggleHeading = useCallback(() => {
    if (headingToken !== undefined) {
      setHeadingToken(undefined)
      setStatus('Stopped the compass.')
      return
    }
    const token = watchHeading(setHeading, (error) => setStatus(describeError(error)), {
      headingFilter: 1,
    })
    setHeadingToken(token)
    setStatus('Watching the compass.')
  }, [headingToken])

  const shown = watch.position ?? position

  return (
    <ScrollView layout={{ flex: 1 }}>
      <ScrollViewContent
        layout={{
          paddingTop: insets.top + 24,
          paddingBottom: insets.bottom + 24,
          paddingHorizontal: 20,
        }}
      >
        <Text fontSize={28} fontWeight="bold" color={textColor}>
          Nitro Geolocation
        </Text>
        <Text color={0x666666ff} layout={{ marginTop: 8 }}>
          {watch.error === null ? status : describeError(watch.error)}
        </Text>

        <Section title="Permission" color={textColor}>
          <Row label="Status" value={permission?.status ?? '...'} color={textColor} />
          <Row label="Scope" value={permission?.scope ?? '...'} color={textColor} />
          <Row label="Accuracy" value={permission?.accuracy ?? '...'} color={textColor} />
          <Row
            label="Location services"
            value={
              providerStatus === undefined
                ? '...'
                : providerStatus.locationServicesEnabled
                  ? 'on'
                  : 'off'
            }
            color={textColor}
          />
          <Button title="Request permission" onPress={askPermission} />
          <Button title="Check readiness" onPress={checkReadiness} />
          <Button title="Check location settings" onPress={checkSettings} />
        </Section>

        <Section title="Position" color={textColor}>
          <Row
            label="Latitude"
            value={shown === undefined ? '...' : formatCoordinate(shown.coords.latitude)}
            color={textColor}
          />
          <Row
            label="Longitude"
            value={shown === undefined ? '...' : formatCoordinate(shown.coords.longitude)}
            color={textColor}
          />
          <Row
            label="Accuracy"
            value={shown === undefined ? '...' : `±${shown.coords.accuracy.toFixed(0)} m`}
            color={textColor}
          />
          <Row label="Source" value={shown?.metadata?.source ?? '...'} color={textColor} />
          <Button title="Get current position" onPress={locate} />
          <Button title="Read cached position" onPress={readCache} />
          <Button
            title={watching ? 'Stop watching' : 'Watch position'}
            onPress={() => setWatching((current) => !current)}
          />
        </Section>

        <BackgroundSection color={textColor} position={shown} onStatus={setStatus} />

        <Section title="Geocoding" color={textColor}>
          <Button title="Address of this position" onPress={lookUpAddress} />
          <Button title="Coordinates of an address" onPress={lookUpCoordinates} />
        </Section>

        <Section title="Compass" color={textColor}>
          <Row
            label="Magnetic heading"
            value={heading === undefined ? '...' : `${heading.magneticHeading.toFixed(0)}°`}
            color={textColor}
          />
          <Button title="Read heading" onPress={readHeading} />
          <Button
            title={headingToken === undefined ? 'Watch heading' : 'Stop watching heading'}
            onPress={toggleHeading}
          />
        </Section>
      </ScrollViewContent>
    </ScrollView>
  )
}

import { useCallback, useEffect, useState } from 'react'
import {
  addGeofences,
  diagnoseBackgroundLocation,
  getBackgroundLocationStatus,
  getStoredBackgroundLocations,
  onBackgroundEvent,
  removeGeofences,
  requestBackgroundPermission,
  startBackgroundLocation,
  stopBackgroundLocation,
  type BackgroundLocationOptions,
  type BackgroundLocationStatus,
  type GeolocationResponse,
} from 'nitro-geolocation'

import { Button } from './Button'
import { describeError } from './describeError'
import { Row } from './Row'
import { Section } from './Section'

const TRACKING_OPTIONS: BackgroundLocationOptions = {
  trackingMode: 'continuous',
  accuracy: { android: 'high', ios: 'best' },
  distanceFilter: 10,
  persist: true,
  android: {
    foregroundService: {
      notificationTitle: 'Nitro Geolocation',
      notificationText: 'Recording your position',
      stopActionTitle: 'Stop',
    },
  },
  ios: { showsBackgroundLocationIndicator: true },
}

const GEOFENCE_ID = 'example-here'

interface BackgroundSectionProps {
  color: string
  /** The position a geofence is placed around. */
  position: GeolocationResponse | undefined
  onStatus: (status: string) => void
}

/** Background tracking, the on-device store and a geofence around the current position. */
export function BackgroundSection({ color, position, onStatus }: BackgroundSectionProps) {
  const [status, setStatus] = useState<BackgroundLocationStatus | undefined>()
  const [lastEvent, setLastEvent] = useState('...')

  const refresh = useCallback(async () => {
    setStatus(await getBackgroundLocationStatus())
  }, [])

  const run = useCallback(
    (label: string, action: () => Promise<string>) => {
      onStatus(`${label}...`)
      action()
        .then(onStatus, (error: unknown) => onStatus(describeError(error)))
        .then(refresh)
        .catch((error: unknown) => onStatus(describeError(error)))
    },
    [onStatus, refresh],
  )

  useEffect(() => {
    refresh().catch((error: unknown) => onStatus(describeError(error)))
    const subscription = onBackgroundEvent((event) => {
      setLastEvent(event.type === 'geofence' ? `geofence ${event.geofence.transition}` : event.type)
      refresh().catch((error: unknown) => onStatus(describeError(error)))
    })
    return () => subscription.remove()
  }, [refresh, onStatus])

  const askPermission = useCallback(
    () =>
      run('Requesting background permission', async () => {
        const result = await requestBackgroundPermission()
        return `Foreground ${result.foreground}, background ${result.background}.`
      }),
    [run],
  )
  const toggleTracking = useCallback(
    () =>
      run(status?.isRunning === true ? 'Stopping tracking' : 'Starting tracking', async () => {
        if (status?.isRunning === true) {
          await stopBackgroundLocation()
          return 'Background tracking stopped.'
        }
        await startBackgroundLocation(TRACKING_OPTIONS)
        return 'Background tracking started.'
      }),
    [run, status?.isRunning],
  )
  const readStore = useCallback(
    () =>
      run('Reading stored locations', async () => {
        const stored = await getStoredBackgroundLocations({ limit: 1, includeDelivered: true })
        const [latest] = stored
        if (latest === undefined) return 'No stored locations yet.'
        const { latitude, longitude } = latest.coords
        return `Latest stored: ${latitude.toFixed(5)}, ${longitude.toFixed(5)} (${latest.source}).`
      }),
    [run],
  )
  const toggleGeofence = useCallback(
    () =>
      run('Updating the geofence', async () => {
        if (status !== undefined && status.geofenceCount > 0) {
          await removeGeofences([GEOFENCE_ID])
          return 'Geofence removed.'
        }
        if (position === undefined) return 'Get a position first.'
        await addGeofences([
          {
            identifier: GEOFENCE_ID,
            latitude: position.coords.latitude,
            longitude: position.coords.longitude,
            radius: 150,
            notifyOnEntry: true,
            notifyOnExit: true,
          },
        ])
        return 'Geofence added: 150 m around this position.'
      }),
    [run, status, position],
  )
  const diagnose = useCallback(
    () =>
      run('Diagnosing', async () => {
        const diagnosis = await diagnoseBackgroundLocation()
        return diagnosis.healthy ? 'Background location is healthy.' : diagnosis.issues.join(' ')
      }),
    [run],
  )

  return (
    <Section title="Background" color={color}>
      <Row label="State" value={status?.state ?? '...'} color={color} />
      <Row
        label="Background permission"
        value={status?.backgroundPermission ?? '...'}
        color={color}
      />
      <Row
        label="Stored locations"
        value={status === undefined ? '...' : String(status.storedLocationCount)}
        color={color}
      />
      <Row
        label="Geofences"
        value={status === undefined ? '...' : String(status.geofenceCount)}
        color={color}
      />
      <Row label="Last event" value={lastEvent} color={color} />
      <Button title="Request background permission" onPress={askPermission} />
      <Button
        title={
          status?.isRunning === true ? 'Stop background tracking' : 'Start background tracking'
        }
        onPress={toggleTracking}
      />
      <Button title="Read stored locations" onPress={readStore} />
      <Button
        title={
          status !== undefined && status.geofenceCount > 0 ? 'Remove geofence' : 'Add geofence here'
        }
        onPress={toggleGeofence}
      />
      <Button title="Diagnose" onPress={diagnose} />
    </Section>
  )
}

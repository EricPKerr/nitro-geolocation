import type { BackgroundEvent } from './publicTypes'
import type { BackgroundEventBase, BackgroundEventEnvelope } from './types'

/**
 * Narrows the flat envelope Nitro generates to the public discriminated union.
 * Returns `undefined` for an envelope whose payload does not match its `type`.
 */
export function toBackgroundEvent(envelope: BackgroundEventEnvelope): BackgroundEvent | undefined {
  const base: Omit<BackgroundEventBase, 'type'> = {
    id: envelope.id,
    timestamp: envelope.timestamp,
    deliveredToJS: envelope.deliveredToJS,
  }
  switch (envelope.type) {
    case 'location':
      if (envelope.location === undefined) return undefined
      return { ...base, type: 'location', location: envelope.location }
    case 'geofence':
      if (envelope.geofence === undefined) return undefined
      return { ...base, type: 'geofence', geofence: envelope.geofence }
    case 'activity':
      if (envelope.activity === undefined) return undefined
      return { ...base, type: 'activity', activity: envelope.activity }
    case 'providerChange':
      if (envelope.providerStatus === undefined) return undefined
      return { ...base, type: 'providerChange', providerStatus: envelope.providerStatus }
    case 'lifecycle':
      if (envelope.lifecycle === undefined) return undefined
      return { ...base, type: 'lifecycle', lifecycle: envelope.lifecycle }
    case 'httpSync':
      if (envelope.syncResult === undefined) return undefined
      return { ...base, type: 'httpSync', result: envelope.syncResult }
    case 'error':
      if (envelope.error === undefined) return undefined
      return { ...base, type: 'error', error: envelope.error }
    case 'notificationAction':
      if (envelope.notificationAction === undefined) return undefined
      return {
        ...base,
        type: 'notificationAction',
        notificationAction: envelope.notificationAction,
      }
  }
}

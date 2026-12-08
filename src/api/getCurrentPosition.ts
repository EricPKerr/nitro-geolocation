import { NativeGeolocation } from '../NativeGeolocation'
import type { GeolocationResponse } from '../publicTypes'
import {
  type CurrentPositionOptions,
  getAbortReason,
  getNativeCurrentPositionOptions,
} from './currentPositionOptions'
import { decoratePositionWithMetadata } from './locationMetadata'
import { rememberPosition } from './positionCache'

let nextCurrentPositionRequestId = 1

function createCurrentPositionRequestId(): string {
  const requestId = `current-position-${nextCurrentPositionRequestId}`
  nextCurrentPositionRequestId += 1
  return requestId
}

/**
 * Get current location (one-time request).
 *
 * Strategy:
 * 1. Check cached location (if maximumAge allows)
 * 2. Request fresh location from the configured native provider
 * 3. Timeout after specified duration
 *
 * @param options - Location request options
 * @returns Promise resolving to current position
 * @throws LocationError if permission denied, timeout, or unavailable
 * @example
 * ```tsx
 * import { getCurrentPosition } from 'nitro-geolocation';
 *
 * try {
 *   const position = await getCurrentPosition({
 *     accuracy: { android: "high", ios: "best" },
 *     timeout: 15000
 *   });
 *   console.log(position.coords.latitude, position.coords.longitude);
 * } catch (error) {
 *   console.error(error.message);
 * }
 * ```
 */
export function getCurrentPosition(options?: CurrentPositionOptions): Promise<GeolocationResponse> {
  const signal = options?.signal
  if (signal?.aborted) {
    return Promise.reject(getAbortReason(signal))
  }

  const requestedAt = Date.now()
  const rememberCurrentPosition = (position: GeolocationResponse) =>
    rememberPosition(
      decoratePositionWithMetadata(position, {
        source: 'currentPosition',
        maximumAge: options?.maximumAge ?? 0,
        requestedAt,
      }),
    )

  const nativeOptions = getNativeCurrentPositionOptions(options)
  const requestId = createCurrentPositionRequestId()
  if (!signal) {
    return new Promise((resolve, reject) => {
      NativeGeolocation.getCurrentPosition(
        requestId,
        (position) => resolve(rememberCurrentPosition(position)),
        nativeOptions,
        reject,
      )
    })
  }

  return new Promise((resolve, reject) => {
    let settled = false
    const finish = (callback: () => void) => {
      if (settled) return
      settled = true
      signal.removeEventListener('abort', handleAbort)
      callback()
    }
    const handleAbort = () => {
      finish(() => {
        try {
          NativeGeolocation.cancelCurrentPositionRequest(requestId)
        } catch {
          // Cancellation still settles with the caller's reason if native teardown fails.
        }
        reject(getAbortReason(signal))
      })
    }

    signal.addEventListener('abort', handleAbort, { once: true })
    try {
      NativeGeolocation.getCurrentPosition(
        requestId,
        (position) => finish(() => resolve(rememberCurrentPosition(position))),
        nativeOptions,
        (error) => finish(() => reject(error)),
      )
    } catch (error) {
      finish(() => reject(error))
    }
  })
}

import { NativeGeolocation } from '../NativeGeolocation'
import type { GeolocationResponse, LastKnownPositionOptions } from '../publicTypes'
import { LocationErrorCodes } from '../utils/errors'
import { decoratePositionWithMetadata } from './locationMetadata'
import { readLastKnownPosition, rememberPosition } from './positionCache'

/**
 * Return the latest position observed by this JavaScript module.
 *
 * This synchronous read never calls a native location source.
 * It returns `undefined` until `getCurrentPosition()`, `watchPosition()`, or
 * `getLastKnownPositionAsync()` observes a position.
 */
export function getLastKnownPosition(): GeolocationResponse | undefined {
  return readLastKnownPosition()
}

/**
 * Query cached platform/provider sources without starting a fresh location
 * request.
 *
 * iOS reads the Core Location cache and Android reads the fused or platform
 * provider cache.
 *
 * @param options - Cache filtering and provider selection options
 * @returns A cached position, or `undefined` when no cache satisfies options
 * @throws LocationError if permission is denied or the cache query fails
 */
export function getLastKnownPositionAsync(
  options?: LastKnownPositionOptions,
): Promise<GeolocationResponse | undefined> {
  const requestedAt = Date.now()
  const rememberPlatformCache = (position: GeolocationResponse) =>
    rememberPosition(
      decoratePositionWithMetadata(position, {
        source: 'platformCache',
        maximumAge: options?.maximumAge ?? Number.POSITIVE_INFINITY,
        requestedAt,
      }),
    )

  return new Promise<GeolocationResponse>((resolve, reject) => {
    NativeGeolocation.getLastKnownPosition(
      (position) => resolve(rememberPlatformCache(position)),
      options ?? {},
      reject,
    )
  }).catch((error: unknown) => {
    if (
      typeof error === 'object' &&
      error !== null &&
      'code' in error &&
      error.code === LocationErrorCodes.POSITION_UNAVAILABLE
    ) {
      return undefined
    }
    throw error
  })
}

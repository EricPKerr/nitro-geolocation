import { NativeGeolocation } from '../NativeGeolocation'
import type { PermissionStatus } from '../publicTypes'

/**
 * Request location permission from the user.
 * Shows system permission dialog if not yet determined.
 *
 * @returns Promise resolving to new permission status
 * @example
 * ```tsx
 * import { requestPermission } from 'nitro-geolocation';
 *
 * const status = await requestPermission();
 * if (status === 'granted') {
 *   // Get location
 * }
 * ```
 */
export function requestPermission(): Promise<PermissionStatus> {
  return new Promise((resolve, reject) => {
    NativeGeolocation.requestPermission(resolve, reject)
  })
}

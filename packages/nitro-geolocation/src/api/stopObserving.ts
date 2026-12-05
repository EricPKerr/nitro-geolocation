import { NativeGeolocation } from '../NativeGeolocation'

/**
 * Stop ALL watch subscriptions immediately.
 *
 * Use cases:
 * - Emergency cleanup
 * - App termination
 * - User logout
 *
 * Note: Individual subscriptions should use unwatch() instead.
 * @example
 * ```tsx
 * import { stopObserving } from 'nitro-geolocation';
 *
 * // Stop all location tracking
 * stopObserving();
 * ```
 */
export function stopObserving(): void {
  NativeGeolocation.stopObserving()
}

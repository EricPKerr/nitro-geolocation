import { NativeGeolocation } from '../NativeGeolocation'
import type { ActiveWatch } from '../publicTypes'

/**
 * Return a point-in-time snapshot of active position and heading watches.
 *
 * Pass a returned token to unwatch(), or call stopObserving() to remove every
 * active watch.
 */
export function getActiveWatches(): ActiveWatch[] {
  return NativeGeolocation.getActiveWatches().sort((first, second) =>
    first.token.localeCompare(second.token),
  )
}

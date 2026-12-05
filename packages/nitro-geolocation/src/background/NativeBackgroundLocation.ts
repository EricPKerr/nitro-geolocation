import { BackgroundGeolocation } from '../BackgroundGeolocation.nitro'

let native: BackgroundGeolocation | undefined

/**
 * @internal The native service every background function calls.
 *
 * Created on first use rather than at import: constructing it loads the persisted store, which an
 * app that only uses foreground location should not pay for.
 */
export function getNativeBackgroundLocation(): BackgroundGeolocation {
  if (native === undefined) {
    native = new BackgroundGeolocation()
  }
  return native
}

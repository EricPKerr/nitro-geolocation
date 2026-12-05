import { getLocationErrorCodeName } from 'nitro-geolocation'

/** Formats a rejection from the geolocation API, which carries a `code` and a `message`. */
export function describeError(error: unknown): string {
  if (typeof error === 'object' && error !== null && 'code' in error && 'message' in error) {
    return `${getLocationErrorCodeName(error.code)}: ${String(error.message)}`
  }
  return error instanceof Error ? error.message : String(error)
}

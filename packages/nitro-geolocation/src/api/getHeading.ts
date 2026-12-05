import { NativeGeolocation } from '../NativeGeolocation'
import type { Heading } from '../publicTypes'

/**
 * Get one platform heading reading.
 *
 * @returns Promise resolving to magnetic/true heading data.
 */
export function getHeading(): Promise<Heading> {
  return new Promise((resolve, reject) => {
    NativeGeolocation.getHeading(resolve, reject)
  })
}

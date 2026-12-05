import { Platform } from 'nitro-ui-core'
import { NativeGeolocation } from '../NativeGeolocation'
import type { PermissionDetails } from '../publicTypes'
import { buildPermissionDetails } from './permissionDetails'

/**
 * Read detailed foreground/background permission scope and accuracy.
 * This function never requests permission or opens settings.
 */
export async function getPermissionDetails(): Promise<PermissionDetails> {
  const permission = await NativeGeolocation.getPermissionSnapshot()

  return buildPermissionDetails({
    platform: Platform.OS,
    foreground: permission.foreground,
    background: permission.background,
    accuracy: permission.accuracy,
    canAskAgain: permission.canAskAgain,
  })
}

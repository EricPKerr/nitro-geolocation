import Foundation
import NitroModules

/// The generated listener entry points. Each adapts its Nitro callback to the Swift closure the
/// listener registry stores, then forwards to the closure-based overload.
extension HybridBackgroundGeolocation {
    func addBackgroundEventListener(
        listener: any Callback<BackgroundEventEnvelope, Void>
    ) throws -> String {
        return try addBackgroundEventListener(listener: { listener($0) })
    }

    func addBackgroundLocationListener(
        listener: any Callback<BackgroundLocation, Void>
    ) throws -> String {
        return try addBackgroundLocationListener(listener: { listener($0) })
    }

    func addBackgroundErrorListener(listener: any Callback<LocationError, Void>) throws -> String {
        return try addBackgroundErrorListener(listener: { listener($0) })
    }
}

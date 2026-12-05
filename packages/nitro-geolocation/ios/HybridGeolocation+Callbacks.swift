import CoreLocation
import Foundation
import NitroModules

/// The generated spec entry points. Each adapts its Nitro callbacks to the Swift closures the
/// Core Location implementation stores, then forwards to the closure-based overload.
extension HybridGeolocation {
    func requestPermission(
        success: any Callback<PermissionStatus, Void>,
        error: (any Callback<LocationError, Void>)?
    ) throws {
        try requestPermission(success: { success($0) }, error: closure(error))
    }

    func watchProviderStatus(success: any Callback<LocationProviderStatus, Void>) throws -> String {
        return watchProviderStatus(success: { success($0) })
    }

    func requestLocationSettings(
        success: any Callback<LocationSettingsResult, Void>,
        options: LocationSettingsOptions,
        error: (any Callback<LocationError, Void>)?
    ) throws {
        try requestLocationSettings(success: { success($0) }, options: options, error: closure(error))
    }

    func requestTemporaryFullAccuracy(
        purposeKey: String,
        success: any Callback<AccuracyAuthorization, Void>,
        error: (any Callback<LocationError, Void>)?
    ) throws {
        try requestTemporaryFullAccuracy(
            purposeKey: purposeKey,
            success: { success($0) },
            error: closure(error)
        )
    }

    func getCurrentPosition(
        requestId: String,
        success: any Callback<GeolocationResponse, Void>,
        options: LocationRequestOptions,
        error: (any Callback<LocationError, Void>)?
    ) throws {
        try getCurrentPosition(
            requestId: requestId,
            success: { success($0) },
            options: options,
            error: closure(error)
        )
    }

    func getLastKnownPosition(
        success: any Callback<GeolocationResponse, Void>,
        options: LocationRequestOptions,
        error: (any Callback<LocationError, Void>)?
    ) throws {
        try getLastKnownPosition(success: { success($0) }, options: options, error: closure(error))
    }

    func geocode(
        address: String,
        success: any Callback<[GeocodedLocation], Void>,
        error: (any Callback<LocationError, Void>)?
    ) throws {
        try geocode(address: address, success: { success($0) }, error: closure(error))
    }

    func reverseGeocode(
        coords: GeocodingCoordinates,
        success: any Callback<[ReverseGeocodedAddress], Void>,
        error: (any Callback<LocationError, Void>)?
    ) throws {
        try reverseGeocode(coords: coords, success: { success($0) }, error: closure(error))
    }

    func getHeading(
        success: any Callback<Heading, Void>,
        error: (any Callback<LocationError, Void>)?
    ) throws {
        try getHeading(success: { success($0) }, error: closure(error))
    }

    func watchHeading(
        success: any Callback<Heading, Void>,
        options: HeadingOptions,
        error: (any Callback<LocationError, Void>)?
    ) throws -> String {
        return try watchHeading(success: { success($0) }, options: options, error: closure(error))
    }

    func watchPosition(
        success: any Callback<GeolocationResponse, Void>,
        options: LocationRequestOptions,
        error: (any Callback<LocationError, Void>)?
    ) throws -> String {
        return watchPosition(success: { success($0) }, options: options, error: closure(error))
    }

    private func closure(_ error: (any Callback<LocationError, Void>)?) -> ((LocationError) -> Void)? {
        guard let error else { return nil }
        return { error($0) }
    }
}

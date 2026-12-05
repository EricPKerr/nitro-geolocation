package com.margelo.nitro.geolocation

import com.margelo.nitro.core.Callback
import com.margelo.nitro.core.callAndForget

/**
 * Adapts a Nitro callback to the Kotlin function type the location managers store.
 * The call does not wait for JavaScript, so it is safe from any thread.
 */
internal fun <T> Callback<(T) -> Unit>.toFunction(): (T) -> Unit = { value -> callAndForget(value) }

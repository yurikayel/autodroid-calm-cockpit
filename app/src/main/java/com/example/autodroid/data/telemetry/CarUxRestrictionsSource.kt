package com.example.autodroid.data.telemetry

import android.car.Car
import android.car.drivingstate.CarUxRestrictions
import android.car.drivingstate.CarUxRestrictionsManager
import android.content.Context
import com.example.autodroid.core.automotive.UxRestrictionsSnapshot
import com.example.autodroid.core.automotive.UxRestrictionsSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [UxRestrictionsSource] backed by `CarUxRestrictionsManager`.
 *
 * Every failure mode is reported as `null` ("no platform restrictions available") instead of
 * throwing: `android.car` missing at runtime (phone/emulator with `uses-library required=false`),
 * car service disconnected, permission denial, or unexpected runtime errors. All `android.car`
 * types live in [CarUxRestrictionsBridge], so loading this class never needs them.
 */
@Singleton
class CarUxRestrictionsSource internal constructor(
    private val subscribeFn: ((UxRestrictionsSnapshot?) -> Unit) -> (() -> Unit)?
) : UxRestrictionsSource {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        subscribeFn = { onChange -> CarUxRestrictionsBridge.subscribe(context, onChange) }
    )

    override fun observe(): Flow<UxRestrictionsSnapshot?> = callbackFlow {
        val unsubscribe: (() -> Unit)? = try {
            subscribeFn { snapshot -> trySend(snapshot) }
        } catch (_: LinkageError) {
            null // android.car is not on this device: fall back to speed policy.
        } catch (_: RuntimeException) {
            // SecurityException, IllegalStateException (car service gone), IllegalArgumentException.
            null
        }
        if (unsubscribe == null) trySend(null)
        awaitClose { runCatching { unsubscribe?.invoke() } }
    }
}

/** The only place that touches `CarUxRestrictions*` classes. Callers must catch [LinkageError]. */
private object CarUxRestrictionsBridge {
    private var car: Car? = null
    private var activeToken: Any? = null

    @Synchronized
    private fun manager(context: Context): CarUxRestrictionsManager? {
        val connected = car ?: Car.createCar(context)?.also { car = it } ?: return null
        return connected.getCarManager(Car.CAR_UX_RESTRICTION_SERVICE) as? CarUxRestrictionsManager
    }

    /** Registers a listener, emits the current snapshot, and returns a guarded unsubscribe hook. */
    fun subscribe(
        context: Context,
        onChange: (UxRestrictionsSnapshot?) -> Unit
    ): (() -> Unit)? {
        val manager = manager(context) ?: return null
        val token = Any()
        val listener = CarUxRestrictionsManager.OnUxRestrictionsChangedListener { restrictions ->
            onChange(restrictions?.toSnapshot())
        }
        register(manager, token, listener)
        try {
            // Read current state after registering so transitions between read and register are not lost.
            onChange(manager.currentCarUxRestrictions?.toSnapshot())
        } catch (error: RuntimeException) {
            unregister(manager, token)
            throw error
        } catch (error: LinkageError) {
            unregister(manager, token)
            throw error
        }
        return { unregister(manager, token) }
    }

    @Synchronized
    private fun register(
        manager: CarUxRestrictionsManager,
        token: Any,
        listener: CarUxRestrictionsManager.OnUxRestrictionsChangedListener
    ) {
        manager.registerListener(listener)
        activeToken = token
    }

    @Synchronized
    private fun unregister(manager: CarUxRestrictionsManager, token: Any) {
        if (activeToken !== token) return
        manager.unregisterListener()
        activeToken = null
    }

    private fun CarUxRestrictions.toSnapshot(): UxRestrictionsSnapshot = UxRestrictionsSnapshot(
        requiresDistractionOptimization = isRequiresDistractionOptimization,
        noKeyboard = (activeRestrictions and CarUxRestrictions.UX_RESTRICTIONS_NO_KEYBOARD) != 0,
        maxCumulativeContentItems = maxCumulativeContentItems
    )
}

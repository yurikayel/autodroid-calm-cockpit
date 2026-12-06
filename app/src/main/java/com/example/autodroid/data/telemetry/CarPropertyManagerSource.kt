package com.example.autodroid.data.telemetry

import android.car.Car
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyConfig
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [VehiclePropertySource] backed by CarPropertyManager.
 *
 * Every failure mode is reported as `null` ("no data") instead of throwing: the android.car library
 * missing at runtime (phone emulator, `uses-library required=false` in debug), car service not
 * connected, permission not granted, property unsupported, or a value whose status is not AVAILABLE.
 * All android.car types live in [CarPropertyBridge], so loading this class never needs them.
 */
@Singleton
class CarPropertyManagerSource @Inject constructor(
    @ApplicationContext private val context: Context
) : VehiclePropertySource {

    override fun observe(signal: VehicleSignal): Flow<Any?> = callbackFlow {
        val unsubscribe: (() -> Unit)? = if (!hasPermission(signal)) {
            null
        } else {
            try {
                CarPropertyBridge.subscribe(context, signal) { trySend(it) }
            } catch (_: LinkageError) {
                null // android.car is not on this device: an expected "no data", not a crash.
            } catch (_: RuntimeException) {
                // SecurityException, IllegalStateException (car service gone), IllegalArgumentException.
                null
            }
        }
        if (unsubscribe == null) trySend(null)
        awaitClose { runCatching { unsubscribe?.invoke() } }
    }

    private fun hasPermission(signal: VehicleSignal): Boolean =
        ContextCompat.checkSelfPermission(context, permissionFor(signal)) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** The read permission CarPropertyManager enforces for each signal. */
        fun permissionFor(signal: VehicleSignal): String = when (signal) {
            VehicleSignal.SPEED -> "android.car.permission.CAR_SPEED"
            VehicleSignal.ENGINE_RPM -> "android.car.permission.CAR_ENGINE_DETAILED"
            VehicleSignal.FUEL_LEVEL,
            VehicleSignal.EV_BATTERY_LEVEL -> "android.car.permission.CAR_ENERGY"
            VehicleSignal.FUEL_CAPACITY,
            VehicleSignal.EV_BATTERY_CAPACITY -> "android.car.permission.CAR_INFO"
            VehicleSignal.GEAR -> "android.car.permission.CAR_POWERTRAIN"
        }
    }
}

/** The only place that touches android.car classes. Callers must catch [LinkageError]. */
private object CarPropertyBridge {
    private const val GLOBAL_AREA = 0

    private var car: Car? = null

    @Synchronized
    private fun manager(context: Context): CarPropertyManager? {
        val connected = car ?: Car.createCar(context)?.also { car = it } ?: return null
        return connected.getCarManager(Car.PROPERTY_SERVICE) as? CarPropertyManager
    }

    private fun propertyId(signal: VehicleSignal): Int = when (signal) {
        VehicleSignal.SPEED -> VehiclePropertyIds.PERF_VEHICLE_SPEED
        VehicleSignal.ENGINE_RPM -> VehiclePropertyIds.ENGINE_RPM
        VehicleSignal.FUEL_LEVEL -> VehiclePropertyIds.FUEL_LEVEL
        VehicleSignal.FUEL_CAPACITY -> VehiclePropertyIds.INFO_FUEL_CAPACITY
        VehicleSignal.EV_BATTERY_LEVEL -> VehiclePropertyIds.EV_BATTERY_LEVEL
        VehicleSignal.EV_BATTERY_CAPACITY -> VehiclePropertyIds.INFO_EV_BATTERY_CAPACITY
        VehicleSignal.GEAR -> VehiclePropertyIds.GEAR_SELECTION
    }

    /** Returns an unsubscribe action, or `null` when the signal cannot be read at all. */
    fun subscribe(context: Context, signal: VehicleSignal, onValue: (Any?) -> Unit): (() -> Unit)? {
        val manager = manager(context) ?: return null
        val id = propertyId(signal)
        val config = manager.getCarPropertyConfig(id) ?: return null // unsupported on this car

        if (config.changeMode == CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC) {
            onValue(manager.getProperty<Any>(id, GLOBAL_AREA).availableValue())
            return {}
        }

        val callback = object : CarPropertyManager.CarPropertyEventCallback {
            override fun onChangeEvent(value: CarPropertyValue<*>) = onValue(value.availableValue())
            override fun onErrorEvent(propertyId: Int, areaId: Int) = onValue(null)
        }
        val rate = if (config.changeMode == CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS) {
            CarPropertyManager.SENSOR_RATE_UI.coerceIn(config.minSampleRate, config.maxSampleRate)
        } else {
            CarPropertyManager.SENSOR_RATE_ONCHANGE
        }
        @Suppress("DEPRECATION") // subscribePropertyEvents needs API 35; minSdk is 29.
        if (!manager.registerCallback(callback, id, rate)) return null
        return {
            @Suppress("DEPRECATION")
            manager.unregisterCallback(callback, id)
        }
    }

    private fun CarPropertyValue<*>.availableValue(): Any? =
        if (status == CarPropertyValue.STATUS_AVAILABLE) value else null
}

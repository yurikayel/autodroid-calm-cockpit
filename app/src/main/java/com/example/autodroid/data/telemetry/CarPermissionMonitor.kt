package com.example.autodroid.data.telemetry

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Car read permissions as flows. Android has no grant callback, so [refresh] re-checks them; the
 * Activity calls it on every resume, which is where the driver lands after granting in Settings.
 */
@Singleton
class CarPermissionMonitor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val checks = MutableStateFlow(0)

    fun refresh() = checks.update { it + 1 }

    fun granted(permission: String): Flow<Boolean> = checks
        .map { ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED }
        .distinctUntilChanged()
}

/**
 * Emits `null` (no data) while [granted] is false and switches to [read] as soon as it turns true,
 * so a permission granted after start takes effect without restarting the app.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun gatedByPermission(granted: Flow<Boolean>, read: () -> Flow<Any?>): Flow<Any?> =
    granted.flatMapLatest { ok -> if (ok) read() else flowOf(null) }

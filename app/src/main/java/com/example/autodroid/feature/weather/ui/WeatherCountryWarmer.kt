package com.example.autodroid.feature.weather.ui

import com.example.autodroid.feature.weather.domain.model.CountryPrefetchResult
import com.example.autodroid.feature.weather.domain.repository.WeatherRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Warms Room with catalog cities of one country, a few at a time, from a budget that GPS fixes
 * and city selections top up.
 *
 * Budget taken for a pass is always released: if the pass is cancelled or throws, the unspent
 * amount goes back to the pool (try/finally) unless the warmer has since switched country, in
 * which case it belongs to the old country and is dropped. A throwing pass ends the drain
 * without crashing the scope; the next top-up starts a new one.
 */
class WeatherCountryWarmer(
    private val repository: WeatherRepository,
    private val coroutineScope: CoroutineScope
) {
    private var countryWarmCode: String? = null
    private val countryWarmBudget = AtomicInteger(0)
    private var countryWarmJob: Job? = null

    /** Budget currently waiting to be spent; exposed for tests. */
    internal val pendingBudget: Int get() = countryWarmBudget.get()

    fun addCountryWarmBudget(countryCode: String, extra: Int) {
        val code = countryCode.trim().uppercase()
        if (code.isEmpty() || extra <= 0) return
        if (countryWarmCode != code) {
            countryWarmCode = code
            countryWarmJob?.cancel()
            countryWarmJob = null
            countryWarmBudget.set(0)
        }
        countryWarmBudget.addAndGet(extra)
        if (countryWarmJob?.isActive == true) return
        countryWarmJob = coroutineScope.launch { drainCountryWarm(code) }
    }

    private suspend fun drainCountryWarm(code: String) {
        while (drainCountryWarmSlice(code)) {
            // Leftover budget from a concurrent selection nudge.
        }
    }

    /** Spends the pooled budget on one prefetch pass; true when another pass should follow. */
    private suspend fun drainCountryWarmSlice(code: String): Boolean {
        val limit = countryWarmBudget.getAndSet(0)
        if (limit <= 0) return false
        var result: CountryPrefetchResult? = null
        try {
            result = repository.prefetchCountryCities(code, limit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Released in finally; stop this drain so a failing repository cannot spin.
            return false
        } finally {
            if (result == null && countryWarmCode == code) countryWarmBudget.addAndGet(limit)
        }
        val pass = result ?: return false
        val catalogDone = pass.remaining <= 0
        val concurrent = countryWarmBudget.get()
        if (!catalogDone) {
            val unused = (limit - pass.warmed).coerceAtLeast(0)
            if (unused > 0) countryWarmBudget.addAndGet(unused)
        }
        return !catalogDone && pass.warmed > 0 && concurrent > 0
    }
}

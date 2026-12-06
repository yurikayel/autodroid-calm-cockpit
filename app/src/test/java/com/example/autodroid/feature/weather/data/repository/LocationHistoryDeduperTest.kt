package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.fake.locationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationHistoryDeduperTest {

    private val springfieldIl = locationEntity(id = -1L, name = "Springfield", latitude = 39.7817, longitude = -89.6501, country = "United States")
    private val springfieldMo = locationEntity(id = -2L, name = "Springfield", latitude = 37.2090, longitude = -93.2923, country = "United States")

    @Test
    fun `same id is the same city`() {
        assertTrue(LocationHistoryDeduper.isSameCity(springfieldIl, springfieldIl.copy(name = "Other")))
    }

    @Test
    fun `nominatim pin within proximity box is the same city`() {
        val pin = springfieldIl.copy(id = -1_000_001L, name = "Springfield city", latitude = 39.80)
        assertTrue(LocationHistoryDeduper.isSameCity(springfieldIl, pin))
    }

    @Test
    fun `distinct curated seeds with different names never merge by proximity`() {
        val reykjavik = locationEntity(id = -200_100L, name = "Reykjavík", latitude = 64.1466, longitude = -21.9426, country = "Iceland")
        val kopavogur = locationEntity(id = -200_101L, name = "Kópavogur", latitude = 64.1123, longitude = -21.9123, country = "Iceland")
        val hubSameName = reykjavik.copy(id = -150L, name = "reykjavík ")
        assertFalse(LocationHistoryDeduper.isSameCity(reykjavik, kopavogur))
        assertTrue(LocationHistoryDeduper.isSameCity(reykjavik, hubSameName))
        assertEquals(listOf(reykjavik, kopavogur), LocationHistoryDeduper.collapse(listOf(reykjavik, kopavogur)))
    }

    @Test
    fun `homonyms far apart are different cities`() {
        assertFalse(LocationHistoryDeduper.isSameCity(springfieldIl, springfieldMo))
    }

    @Test
    fun `same name and country within 25 km is the same city`() {
        val shifted = springfieldIl.copy(id = -3L, latitude = springfieldIl.latitude + 0.15) // ≈ 17 km
        assertTrue(LocationHistoryDeduper.isSameCity(springfieldIl, shifted))
    }

    @Test
    fun `same name and country just beyond 25 km is a different city`() {
        val shifted = springfieldIl.copy(id = -3L, latitude = springfieldIl.latitude + 0.25) // ≈ 28 km
        assertFalse(LocationHistoryDeduper.isSameCity(springfieldIl, shifted))
    }

    @Test
    fun `distinct positive ids never merge even when adjacent`() {
        val a = locationEntity(id = 10L, latitude = 1.0, longitude = 1.0)
        val b = locationEntity(id = 11L, latitude = 1.001, longitude = 1.001)
        assertFalse(LocationHistoryDeduper.isSameCity(a, b))
    }

    @Test
    fun `collapse keeps newest of each group and both homonyms`() {
        val pinIl = springfieldIl.copy(id = -1_000_001L, latitude = 39.79)
        val collapsed = LocationHistoryDeduper.collapse(listOf(pinIl, springfieldMo, springfieldIl))
        assertEquals(listOf(pinIl.id, springfieldMo.id), collapsed.map { it.id })
    }

    @Test
    fun `nearestWithinProximity picks the closest candidate`() {
        val near = locationEntity(id = 1L, latitude = 10.001, longitude = 10.001)
        val nearer = locationEntity(id = 2L, latitude = 10.0001, longitude = 10.0)
        val outside = locationEntity(id = 3L, latitude = 10.2, longitude = 10.0)
        val pick = LocationHistoryDeduper.nearestWithinProximity(
            10.0, 10.0, listOf(near, outside, nearer), { it.latitude }, { it.longitude }
        )
        assertEquals(2L, pick?.id)
        assertNull(
            LocationHistoryDeduper.nearestWithinProximity(10.0, 10.0, listOf(outside), { it.latitude }, { it.longitude })
        )
    }

    @Test
    fun `distanceKm is roughly correct`() {
        // Lisbon → Porto ≈ 274 km.
        val km = LocationHistoryDeduper.distanceKm(38.7223, -9.1393, 41.1579, -8.6291)
        assertTrue("was $km", km in 270.0..280.0)
    }
}

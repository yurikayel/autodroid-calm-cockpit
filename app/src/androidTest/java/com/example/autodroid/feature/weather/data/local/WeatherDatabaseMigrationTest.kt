package com.example.autodroid.feature.weather.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies every migration path up to v9 against the exported `schemas/.../9.json`.
 *
 * Only the v9 schema was ever exported, so `MigrationTestHelper.createDatabase(name, 1)` is not
 * available. Instead each test writes the historical schema with raw SQL (reconstructed from the
 * migrations themselves), seeds a row, then lets [MigrationTestHelper.runMigrationsAndValidate]
 * migrate and validate the result against 9.json.
 */
@RunWith(AndroidJUnit4::class)
class WeatherDatabaseMigrationTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, WeatherDatabase::class.java)

    @After
    fun tearDown() {
        context.deleteDatabase(TEST_DB)
    }

    @Test
    fun migrate1To9_preservesRowsAndAppliesDefaults() {
        createLegacyDatabase(version = 1, V1_LOCATION, V1_FORECAST)
        rawExec(
            "INSERT INTO location_entity (id, name, latitude, longitude, country, admin1, lastUpdated) " +
                "VALUES (2267057, 'Lisbon', 38.72, -9.14, 'Portugal', 'Lisbon', 1000)",
            "INSERT INTO daily_forecast_entity (locationId, date, maxTemp, minTemp, precipitationSum, maxWindSpeed) " +
                "VALUES (2267057, '2026-12-06', 18.0, 11.0, 1.5, 20.0)"
        )

        helper.runMigrationsAndValidate(TEST_DB, 9, true, *ALL_MIGRATIONS).use { db ->
            db.query("SELECT name, hasSeaAccess, lastViewedAt, imageUrl, placeMetadataUpdatedAt, countryCode FROM location_entity").use { c ->
                c.moveToFirst()
                assertEquals("Lisbon", c.getString(0))
                assertEquals(0, c.getInt(1))
                assertEquals(0L, c.getLong(2))
                assertNull(c.getString(3))
                assertEquals(0L, c.getLong(4))
                assertNull(c.getString(5))
            }
            db.query("SELECT maxTemp, waveHeightMax FROM daily_forecast_entity").use { c ->
                c.moveToFirst()
                assertEquals(18.0, c.getDouble(0), 0.0)
                assertTrue(c.isNull(1))
            }
        }
    }

    @Test
    fun migrate4To9_dropsShortLivedWikipediaColumns() {
        createLegacyDatabase(version = 4, V4_LOCATION, V3_FORECAST)
        rawExec(
            "INSERT INTO location_entity (id, name, latitude, longitude, country, admin1, lastUpdated, " +
                "elevation, population, featureCode, hasSeaAccess, lastViewedAt) " +
                "VALUES (1, 'Porto', 41.15, -8.63, 'Portugal', NULL, 5, 104.0, 237591, 'PPLA', 1, 77)"
        )

        helper.runMigrationsAndValidate(TEST_DB, 9, true, *ALL_MIGRATIONS).use { db ->
            db.query("SELECT lastViewedAt, hasSeaAccess FROM location_entity WHERE id = 1").use { c ->
                c.moveToFirst()
                assertEquals(77L, c.getLong(0))
                assertEquals(1, c.getInt(1))
            }
        }
    }

    @Test
    fun migrate8To9_addsNullableCountryCode() {
        createLegacyDatabase(version = 8, V8_LOCATION, V3_FORECAST)
        rawExec(
            "INSERT INTO location_entity (id, name, latitude, longitude, country, admin1, lastUpdated, " +
                "elevation, population, featureCode, hasSeaAccess, lastViewedAt, imageUrl, placeMetadataUpdatedAt) " +
                "VALUES (1, 'Faro', 37.02, -7.93, 'Portugal', NULL, 5, NULL, NULL, NULL, 0, 0, NULL, 0)"
        )

        helper.runMigrationsAndValidate(TEST_DB, 9, true, *ALL_MIGRATIONS).use { db ->
            db.query("SELECT countryCode FROM location_entity WHERE id = 1").use { c ->
                c.moveToFirst()
                assertNull(c.getString(0))
            }
        }
    }

    @Test
    fun migratedDatabaseOpensWithRoom() = runTest {
        createLegacyDatabase(version = 1, V1_LOCATION, V1_FORECAST)
        val db = Room.databaseBuilder(context, WeatherDatabase::class.java, TEST_DB)
            .addMigrations(*ALL_MIGRATIONS)
            .build()
        try {
            assertEquals(0, db.weatherDao().getLocationCount())
        } finally {
            db.close()
        }
    }

    private fun createLegacyDatabase(version: Int, vararg createStatements: String) {
        context.deleteDatabase(TEST_DB)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(TEST_DB), null).use { db ->
            createStatements.forEach(db::execSQL)
            db.version = version
        }
    }

    private fun rawExec(vararg statements: String) {
        SQLiteDatabase.openDatabase(context.getDatabasePath(TEST_DB).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            statements.forEach(db::execSQL)
        }
    }

    private companion object {
        const val TEST_DB = "weather-migration-test"

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            WeatherDatabase.MIGRATION_1_2,
            WeatherDatabase.MIGRATION_2_3,
            WeatherDatabase.MIGRATION_3_4,
            WeatherDatabase.MIGRATION_4_5,
            WeatherDatabase.MIGRATION_5_6,
            WeatherDatabase.MIGRATION_6_7,
            WeatherDatabase.MIGRATION_7_8,
            WeatherDatabase.MIGRATION_8_9
        )

        const val V1_LOCATION = "CREATE TABLE location_entity (id INTEGER NOT NULL, name TEXT NOT NULL, " +
            "latitude REAL NOT NULL, longitude REAL NOT NULL, country TEXT NOT NULL, admin1 TEXT, " +
            "lastUpdated INTEGER NOT NULL, PRIMARY KEY(id))"

        const val V1_FORECAST = "CREATE TABLE daily_forecast_entity (locationId INTEGER NOT NULL, " +
            "date TEXT NOT NULL, maxTemp REAL NOT NULL, minTemp REAL NOT NULL, " +
            "precipitationSum REAL NOT NULL, maxWindSpeed REAL NOT NULL, PRIMARY KEY(locationId, date))"

        const val V3_FORECAST = "CREATE TABLE daily_forecast_entity (locationId INTEGER NOT NULL, " +
            "date TEXT NOT NULL, maxTemp REAL NOT NULL, minTemp REAL NOT NULL, " +
            "precipitationSum REAL NOT NULL, maxWindSpeed REAL NOT NULL, " +
            "weatherCode INTEGER NOT NULL DEFAULT 0, snowfallSum REAL NOT NULL DEFAULT 0.0, " +
            "waveHeightMax REAL, PRIMARY KEY(locationId, date))"

        const val V4_LOCATION = "CREATE TABLE location_entity (id INTEGER NOT NULL, name TEXT NOT NULL, " +
            "latitude REAL NOT NULL, longitude REAL NOT NULL, country TEXT NOT NULL, admin1 TEXT, " +
            "lastUpdated INTEGER NOT NULL, elevation REAL, population INTEGER, featureCode TEXT, " +
            "hasSeaAccess INTEGER NOT NULL DEFAULT 0, lastViewedAt INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(id))"

        const val V8_LOCATION = "CREATE TABLE location_entity (id INTEGER NOT NULL, name TEXT NOT NULL, " +
            "latitude REAL NOT NULL, longitude REAL NOT NULL, country TEXT NOT NULL, admin1 TEXT, " +
            "lastUpdated INTEGER NOT NULL, elevation REAL, population INTEGER, featureCode TEXT, " +
            "hasSeaAccess INTEGER NOT NULL, lastViewedAt INTEGER NOT NULL, imageUrl TEXT, " +
            "placeMetadataUpdatedAt INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(id))"
    }
}

package com.example.autodroid.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * JVM security contract for `AndroidManifest.xml` and backup/data-extraction XML rules.
 *
 * Ensures the automotive fail-closed backup policy remains allowlist-only (excluding
 * `weather_database` and any future prefs/tokens) and every component declares an
 * explicit `android:exported` attribute.
 */
class ManifestSecurityContractTest {

    @Test
    fun `application wires fullBackupContent and dataExtractionRules`() {
        val manifest = parseXml(mainFile("AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element

        assertEquals(
            "@xml/backup_rules",
            application.androidAttr("fullBackupContent")
        )
        assertEquals(
            "@xml/data_extraction_rules",
            application.androidAttr("dataExtractionRules")
        )
        assertTrue(mainFile("res/xml/backup_rules.xml").isFile)
        assertTrue(mainFile("res/xml/data_extraction_rules.xml").isFile)
    }

    @Test
    fun `application wires networkSecurityConfig and disables cleartext traffic`() {
        val manifest = parseXml(mainFile("AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element

        assertEquals(
            "@xml/network_security_config",
            application.androidAttr("networkSecurityConfig")
        )
        assertFalse(
            "application must not enable usesCleartextTraffic",
            application.androidAttr("usesCleartextTraffic") == "true"
        )

        val config = parseXml(mainFile("res/xml/network_security_config.xml")).documentElement
        assertEquals("network-security-config", config.tagName)
        val baseConfigs = config.childElements().filter { it.tagName == "base-config" }
        assertEquals("expected exactly one <base-config>", 1, baseConfigs.size)
        assertEquals("false", baseConfigs.single().getAttribute("cleartextTrafficPermitted"))
        val cleartextDomains = config.childElements()
            .filter { it.tagName == "domain-config" }
            .filter { it.getAttribute("cleartextTrafficPermitted") == "true" }
        assertTrue(
            "unexpected cleartext <domain-config> entries: ${cleartextDomains.size}",
            cleartextDomains.isEmpty()
        )
    }

    @Test
    fun `backup_rules uses allowlist-only policy excluding weather_database`() {
        val doc = parseXml(mainFile("res/xml/backup_rules.xml"))
        val root = doc.documentElement

        assertEquals("full-backup-content", root.tagName)
        assertAllowlistOnly(root, "backup_rules.xml")
    }

    @Test
    fun `data_extraction_rules uses allowlist-only policy excluding weather_database`() {
        val doc = parseXml(mainFile("res/xml/data_extraction_rules.xml"))
        val root = doc.documentElement
        assertEquals("data-extraction-rules", root.tagName)

        val sections = root.childElements().associateBy { it.tagName }
        assertEquals(setOf("cloud-backup", "device-transfer"), sections.keys)
        sections.forEach { (name, element) ->
            assertAllowlistOnly(element, "data_extraction_rules.xml <$name>")
        }
    }

    @Test
    fun `every manifest component declares explicit android exported attribute`() {
        val manifest = parseXml(mainFile("AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        val components = application.childElements().filter { it.tagName in COMPONENT_TAGS }

        assertTrue("expected manifest components in <application>", components.isNotEmpty())
        val violations = components.mapNotNull { component ->
            val name = component.androidAttr("name")
            val exported = component.androidAttr("exported")
            if (exported !in VALID_EXPORTED_VALUES) {
                "<${component.tagName} android:name=\"$name\"> has android:exported=\"$exported\""
            } else {
                null
            }
        }
        assertTrue(
            "Components missing explicit android:exported:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `RadioPlaybackService is the only exported service and exposes strictly media session actions`() {
        val manifest = parseXml(mainFile("AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        val exportedServices = application.childElements()
            .filter { it.tagName == "service" && it.androidAttr("exported") == "true" }

        assertEquals("expected exactly one exported <service>", 1, exportedServices.size)
        val radioService = exportedServices.single()
        assertEquals(".core.media.RadioPlaybackService", radioService.androidAttr("name"))
        assertEquals("mediaPlayback", radioService.androidAttr("foregroundServiceType"))
        assertEquals("ExportedService", radioService.getAttributeNS(TOOLS_NS, "ignore"))

        val filters = radioService.childElements().filter { it.tagName == "intent-filter" }
        assertEquals("expected exactly one <intent-filter> on RadioPlaybackService", 1, filters.size)
        val actions = filters.single().childElements()
            .filter { it.tagName == "action" }
            .map { it.androidAttr("name") }
            .toSet()
        assertEquals(EXPECTED_MEDIA_SERVICE_ACTIONS, actions)
        val extraChildren = filters.single().childElements().filter { it.tagName != "action" }
        assertTrue(
            "RadioPlaybackService intent-filter must only declare media actions, found: ${extraChildren.map { it.tagName }}",
            extraChildren.isEmpty()
        )
    }

    private fun assertAllowlistOnly(section: Element, label: String) {
        val rules = section.childElements()
        assertTrue("$label must declare at least one <include> rule", rules.isNotEmpty())

        val nonInclude = rules.filter { it.tagName != "include" }.map { it.tagName }
        assertTrue(
            "$label must be allowlist-only (<include> tags only), found: $nonInclude",
            nonInclude.isEmpty()
        )

        val entries = rules.map { rule ->
            val domain = rule.getAttribute("domain")
            val path = rule.getAttribute("path")
            assertFalse("$label must not allowlist database domain", domain == "database")
            assertFalse("$label must not allowlist root domain", domain == "root")
            assertFalse(
                "$label must not reference $WEATHER_DB_NAME",
                path.contains(WEATHER_DB_NAME, ignoreCase = true)
            )
            assertTrue("$label include path must be explicit (not blank or '.')", path.isNotBlank() && path != ".")
            BackupInclude(domain = domain, path = path)
        }
        assertEquals("$label allowlist changed; update security review if intentional", EXPECTED_ALLOWLIST, entries)
    }

    private fun mainFile(relativePath: String): File {
        val file = listOf("src/main", "app/src/main")
            .map { File(it, relativePath) }
            .firstOrNull { it.exists() }
        return checkNotNull(file) { "$relativePath not found under src/main" }
    }

    private fun parseXml(file: File): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        return factory.newDocumentBuilder().parse(file)
    }

    private fun Element.androidAttr(localName: String): String =
        getAttributeNS(ANDROID_NS, localName)

    private fun Element.childElements(): List<Element> = buildList {
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node.nodeType == Node.ELEMENT_NODE) {
                add(node as Element)
            }
        }
    }

    private data class BackupInclude(val domain: String, val path: String)

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        const val TOOLS_NS = "http://schemas.android.com/tools"
        const val WEATHER_DB_NAME = "weather_database"
        val VALID_EXPORTED_VALUES = setOf("true", "false")
        val COMPONENT_TAGS = setOf("activity", "activity-alias", "service", "receiver", "provider")
        val EXPECTED_MEDIA_SERVICE_ACTIONS = setOf(
            "androidx.media3.session.MediaLibraryService",
            "androidx.media3.session.MediaSessionService",
            "android.media.browse.MediaBrowserService"
        )
        val EXPECTED_ALLOWLIST = listOf(
            BackupInclude(domain = "file", path = "datastore/theme_preferences.preferences_pb")
        )
    }
}

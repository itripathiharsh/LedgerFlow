package com.ledgerflow.app.guards

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Manifest exposure rules and Room schema/migration rules. Both are pure file checks (no Android, no Room
 * runtime), so they run in milliseconds and also in the CI "schema" job.
 */
class ManifestAndSchemaGuardTest {
    private val android = "http://schemas.android.com/apk/res/android"

    // ===== manifest ======================================================================================

    /** Components another app may start. Anything else exported must carry a permission. */
    private val allowedExported = mapOf(
        ".MainActivity" to "launcher + text/plain share target; reads only validated extras (NAV-02)",
    )

    fun manifestProblems(xml: String): List<String> {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
        val problems = mutableListOf<String>()
        val app = doc.getElementsByTagName("application").item(0) as Element
        if (app.getAttributeNS(android, "allowBackup") != "false") problems += "application must set allowBackup=\"false\" (the vault must not leave the phone)"
        if (app.getAttributeNS(android, "usesCleartextTraffic") == "true") problems += "usesCleartextTraffic=true"
        for (tag in listOf("activity", "activity-alias", "service", "receiver", "provider")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as Element
                val name = el.getAttributeNS(android, "name")
                val exportedAttr = el.getAttributeNS(android, "exported")
                val filters = el.getElementsByTagName("intent-filter")
                val actions = (0 until el.getElementsByTagName("action").length)
                    .map { (el.getElementsByTagName("action").item(it) as Element).getAttributeNS(android, "name") }
                if (filters.length > 0 && exportedAttr.isEmpty()) problems += "$tag $name has an intent-filter but no explicit android:exported"
                if (exportedAttr != "true") continue
                val permission = el.getAttributeNS(android, "permission")
                val widgetProvider = tag == "receiver" && actions.isNotEmpty() &&
                    actions.all { it == "android.appwidget.action.APPWIDGET_UPDATE" }
                if (permission.isEmpty() && name !in allowedExported && !widgetProvider) {
                    problems += "$tag $name is exported without android:permission and is not on the allow-list"
                }
                if (tag == "provider" && permission.isEmpty()) problems += "provider $name is exported without a permission"
            }
        }
        val queries = doc.getElementsByTagName("queries")
        val queryActions = (0 until doc.getElementsByTagName("action").length)
            .map { doc.getElementsByTagName("action").item(it) as Element }
            .filter { it.parentNode?.parentNode?.nodeName == "queries" }
            .map { it.getAttributeNS(android, "name") }
        if (queries.length == 0 || "android.speech.RecognitionService" !in queryActions) {
            problems += "<queries> must list android.speech.RecognitionService or voice input silently disappears on Android 11+ (SV-01)"
        }
        return problems
    }

    @Test
    fun manifestExposesNothingUnreviewed() {
        val problems = manifestProblems(SourceGuards.manifest.readText())
        assertTrue("Manifest guard:\n" + problems.joinToString("\n") { "  $it" }, problems.isEmpty())
    }

    @Test
    fun manifestRuleCatchesPlantedViolations() {
        val planted = """
            <manifest xmlns:android="$android"><application android:allowBackup="true">
              <receiver android:name=".evil.OpenReceiver" android:exported="true"/>
              <service android:name=".evil.Svc"><intent-filter><action android:name="x.Y"/></intent-filter></service>
              <provider android:name=".evil.P" android:exported="true"/>
              <receiver android:name=".ok.Widget" android:exported="true"><intent-filter><action android:name="android.appwidget.action.APPWIDGET_UPDATE"/></intent-filter></receiver>
              <service android:name=".ok.Listener" android:exported="true" android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"/>
            </application></manifest>
        """.trimIndent()
        val p = manifestProblems(planted)
        assertTrue(p.toString(), p.any { "allowBackup" in it })
        assertTrue(p.toString(), p.any { ".evil.OpenReceiver" in it })
        assertTrue(p.toString(), p.any { ".evil.Svc" in it && "explicit android:exported" in it })
        assertTrue(p.toString(), p.any { "provider .evil.P" in it })
        assertTrue(p.toString(), p.any { "RecognitionService" in it })
        assertTrue(p.toString(), p.none { ".ok." in it })
    }

    // ===== Room schema and migrations ===================================================================

    private val dbDir get() = File(SourceGuards.schemasRoot, "com.ledgerflow.app.data.local.LedgerDatabase")
    private val dbSource get() = File(SourceGuards.mainKotlinRoot, "com/ledgerflow/app/data/local/LedgerDatabase.kt").readText()
    private val chainTest get() = File(SourceGuards.testRoot, "com/ledgerflow/app/MigrationChainTest.kt").readText()

    private fun schemaVersionIn(source: String): Int =
        Regex("""@Database\([^)]*?version\s*=\s*(\d+)""", RegexOption.DOT_MATCHES_ALL).find(source)?.groupValues?.get(1)?.toInt()
            ?: error("no @Database(version = ...) found")

    fun schemaProblems(
        source: String,
        schemaVersions: Map<Int, Int>,
        chainTestSource: String,
    ): List<String> {
        val version = schemaVersionIn(source)
        val problems = mutableListOf<String>()
        if (!Regex("""exportSchema\s*=\s*true""").containsMatchIn(source)) problems += "@Database must keep exportSchema = true"
        if ("fallbackToDestructiveMigration" in source) problems += "fallbackToDestructiveMigration would erase the user's books on a missing migration"
        for (v in 1..version) {
            val declared = schemaVersions[v]
            if (declared == null) problems += "schemas/.../$v.json is missing: bumping the version needs the exported schema committed"
            else if (declared != v) problems += "schemas/.../$v.json says version $declared"
        }
        val addCall = Regex("""addMigrations\((.*?)\)""", RegexOption.DOT_MATCHES_ALL).find(source)?.groupValues?.get(1).orEmpty()
        for (v in 1 until version) {
            if (!Regex("""val\s+MIGRATION_${v}_${v + 1}\s*=\s*object\s*:\s*Migration\($v,\s*${v + 1}\)""").containsMatchIn(source)) {
                problems += "no Migration($v, ${v + 1}): schema is at version $version, every step needs a migration"
            }
            if ("MIGRATION_${v}_${v + 1}" !in addCall) problems += "MIGRATION_${v}_${v + 1} is not passed to addMigrations(...)"
        }
        if (version > 1) {
            val from = version - 1
            if ("MIGRATION_${from}_$version" !in chainTestSource || !Regex("""migrateFrom\($from\)""").containsMatchIn(chainTestSource)) {
                problems += "MigrationChainTest has no test for $from -> $version (add MIGRATION_${from}_$version to openThroughChain and a migrateFrom($from) test)"
            }
        }
        return problems
    }

    private fun committedSchemaVersions(): Map<Int, Int> = dbDir.listFiles { f -> f.extension == "json" }.orEmpty()
        .associate { f ->
            val n = f.nameWithoutExtension.toInt()
            n to Json.parseToJsonElement(f.readText()).jsonObject.getValue("database").jsonObject.getValue("version").jsonPrimitive.int
        }

    @Test
    fun everySchemaVersionHasASchemaFileAMigrationAndAMigrationTest() {
        val problems = schemaProblems(dbSource, committedSchemaVersions(), chainTest)
        assertTrue("Room schema guard:\n" + problems.joinToString("\n") { "  $it" }, problems.isEmpty())
    }

    @Test
    fun theExportedSchemaListsEveryEntity() {
        val version = schemaVersionIn(dbSource)
        val entitiesBlock = Regex("""entities\s*=\s*\[(.*?)]""", RegexOption.DOT_MATCHES_ALL).find(dbSource)!!.groupValues[1]
        val declared = Regex("""(\w+)::class""").findAll(entitiesBlock).count()
        val exported = Json.parseToJsonElement(File(dbDir, "$version.json").readText())
            .jsonObject.getValue("database").jsonObject.getValue("entities").jsonArray.size
        assertEquals("schemas/.../$version.json is stale: rebuild (kspDirectDebugKotlin) and commit it", declared, exported)
    }

    @Test
    fun schemaRuleCatchesPlantedVersionBumpWithoutMigration() {
        val real = dbSource
        val v = schemaVersionIn(real)
        val bumped = real.replaceFirst(Regex("""(@Database\([^)]*?version\s*=\s*)$v"""), "${'$'}1${v + 1}")
        val problems = schemaProblems(bumped, committedSchemaVersions(), chainTest)
        assertTrue(problems.toString(), problems.any { "schemas/.../${v + 1}.json is missing" in it })
        assertTrue(problems.toString(), problems.any { "no Migration($v, ${v + 1})" in it })
        assertTrue(problems.toString(), problems.any { "MigrationChainTest has no test for $v -> ${v + 1}" in it })
        val destructive = real.replace(".addMigrations(", ".fallbackToDestructiveMigration().addMigrations(")
        assertTrue(schemaProblems(destructive, committedSchemaVersions(), chainTest).any { "fallbackToDestructiveMigration" in it })
    }
}

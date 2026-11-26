package app.dsi_app.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * Checks the hand-written migration SQL against the exported schemas in `app/schemas` (what Room itself would validate on a device),
 * without a database: each migration is run against a recorder and its statements compared with the schema of the next version.
 */
class MigrationsTest {
    private class Schema(val tables: Map<String, String>, val indices: Map<String, String>)

    private val dir = File("schemas/app.dsi_app.data.DsiDatabase")

    private fun norm(s: String) = s.replace(Regex("\\s+"), " ").trim()

    private fun load(version: Int): Schema {
        val entities = JSONObject(File(dir, "$version.json").readText()).getJSONObject("database").getJSONArray("entities")
        val tables = HashMap<String, String>()
        val indices = HashMap<String, String>()
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            tables[table] = norm(e.getString("createSql").replace("\${TABLE_NAME}", table))
            val idx = e.optJSONArray("indices") ?: continue
            for (j in 0 until idx.length()) {
                val o = idx.getJSONObject(j)
                indices[o.getString("name")] = norm(o.getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        return Schema(tables, indices)
    }

    private fun latestVersion() = dir.listFiles { f -> f.name.endsWith(".json") }!!.maxOf { it.name.removeSuffix(".json").toInt() }

    private fun statements(m: Migration): List<String> {
        val sql = ArrayList<String>()
        val db = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java)) { _, method, args ->
            check(method.name == "execSQL") { "Unexpected call ${method.name}" }
            sql.add(args[0] as String)
            null
        } as SupportSQLiteDatabase
        m.migrate(db)
        return sql.map(::norm)
    }

    @Test
    fun migrationsFormAnUnbrokenChainToTheLatestExportedSchema() {
        val steps = Migrations.ALL.sortedBy { it.startVersion }
        assertEquals(1, steps.first().startVersion)
        steps.zipWithNext { a, b -> assertEquals(a.endVersion, b.startVersion) }
        assertEquals("DsiDatabase.version changed without a Migration to it", latestVersion(), steps.last().endVersion)
    }

    @Test
    fun everyMigrationProducesExactlyTheNextExportedSchema() {
        for (m in Migrations.ALL) {
            val from = load(m.startVersion)
            val to = load(m.endVersion)
            val sql = statements(m)
            val label = "${m.startVersion}->${m.endVersion}"

            val newTables = to.tables.keys - from.tables.keys
            val created = sql.filter { it.startsWith("CREATE TABLE") }
            assertEquals("CREATE TABLE statements of $label", newTables.map { to.tables.getValue(it) }.toSet(), created.toSet())

            val newIndices = to.indices.keys - from.indices.keys
            val createdIndices = sql.filter { it.startsWith("CREATE UNIQUE INDEX") || it.startsWith("CREATE INDEX") }
            assertEquals("indices of $label", newIndices.map { to.indices.getValue(it) }.toSet(), createdIndices.toSet())

            // Existing tables that changed must be explained by ALTER TABLE ... ADD COLUMN statements.
            val altered = sql.filter { it.startsWith("ALTER TABLE") }.map { stmt ->
                val r = Regex("ALTER TABLE `(\\w+)` ADD COLUMN (.+)").matchEntire(stmt) ?: error("Unsupported statement in $label: $stmt")
                val (table, column) = r.destructured
                assertTrue("column `$column` of $table is not in the $label schema", to.tables.getValue(table).contains(column))
                table
            }.toSet()
            val changed = (from.tables.keys intersect to.tables.keys).filter { from.tables[it] != to.tables[it] }.toSet()
            assertEquals("tables altered by $label", changed, altered)
        }
    }
}

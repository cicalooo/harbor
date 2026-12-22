package com.harbor.tv.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager

private val schemaDir = File("schemas/com.harbor.tv.data.db.HarborDatabase")

internal fun schema(version: Int): JsonObject =
    Json.parseToJsonElement(File(schemaDir, "$version.json").readText()).jsonObject["database"]!!.jsonObject

internal fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

/** An empty in-memory database with the exported schema of [version]. */
internal fun createAt(version: Int): Connection {
    val conn = DriverManager.getConnection("jdbc:sqlite::memory:")
    conn.createStatement().use { st ->
        for (entity in schema(version).getValue("entities").jsonArray.map { it.jsonObject }) {
            val table = entity.text("tableName")
            st.execute(entity.text("createSql").replace("\${TABLE_NAME}", table))
            entity["indices"]?.jsonArray?.forEach {
                st.execute(it.jsonObject.text("createSql").replace("\${TABLE_NAME}", table))
            }
            entity["contentSyncTriggers"]?.jsonArray?.forEach { st.execute(it.jsonPrimitive.content) }
        }
    }
    return conn
}

/**
 * Upgrades from every exported schema version must end at exactly the current schema.
 * Room's own MigrationTestHelper needs a device; this replays the same SQL on desktop SQLite.
 */
class HarborMigrationTest {

    private fun asRoomDb(conn: Connection): SupportSQLiteDatabase = Proxy.newProxyInstance(
        SupportSQLiteDatabase::class.java.classLoader,
        arrayOf(SupportSQLiteDatabase::class.java),
    ) { _, method, args ->
        check(method.name == "execSQL" && args.size == 1) { "Migration called ${method.name}; teach this fake about it" }
        conn.createStatement().use { it.execute(args[0] as String) }
        null
    } as SupportSQLiteDatabase

    /** Tables, indices and triggers with their columns: what Room validates when it opens the database. */
    private fun describe(conn: Connection): List<String> {
        val objects = conn.createStatement().use { st ->
            st.executeQuery(
                "SELECT type, name, tbl_name FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' " +
                    "AND name != 'room_master_table' ORDER BY type, name",
            ).use { rs -> buildList { while (rs.next()) add(Triple(rs.getString(1), rs.getString(2), rs.getString(3))) } }
        }
        return objects.flatMap { (type, name, table) ->
            val header = "$type $name on $table"
            val detail = when (type) {
                "table" -> conn.createStatement().use { st ->
                    st.executeQuery("PRAGMA table_info(`$name`)").use { rs ->
                        buildList {
                            while (rs.next()) {
                                add("  ${rs.getString("name")} ${rs.getString("type")} notNull=${rs.getInt("notnull")} pk=${rs.getInt("pk")}")
                            }
                        }.sorted()
                    }
                }
                "index" -> conn.createStatement().use { st ->
                    st.executeQuery("PRAGMA index_info(`$name`)").use { rs ->
                        buildList { while (rs.next()) add("  ${rs.getInt("seqno")}:${rs.getString("name")}") }
                    }
                }
                else -> emptyList()
            }
            listOf(header) + detail
        }
    }

    @Test
    fun everyOldVersionMigratesToTheCurrentSchema() {
        val current = HarborDatabase.SCHEMA_VERSION
        val expected = createAt(current).use { describe(it) }
        for (start in 1 until current) {
            createAt(start).use { conn ->
                val db = asRoomDb(conn)
                var version = start
                while (version < current) {
                    val step = HarborDatabase.ALL_MIGRATIONS.single { it.startVersion == version }
                    step.migrate(db)
                    version = step.endVersion
                }
                assertEquals("Migrating from v$start", expected.joinToString("\n"), describe(conn).joinToString("\n"))
            }
        }
    }
}

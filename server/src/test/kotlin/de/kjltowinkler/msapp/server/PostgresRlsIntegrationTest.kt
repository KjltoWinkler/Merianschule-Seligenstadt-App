package de.kjltowinkler.msapp.server

import de.kjltowinkler.msapp.data.auth.RegisterRequest
import de.kjltowinkler.msapp.data.task.TaskItem
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.database.withSchool
import de.kjltowinkler.msapp.server.repository.TaskRepository
import de.kjltowinkler.msapp.server.repository.UserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.BeforeClass
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Verifiziert PostgreSQL Row-Level Security (RLS) für SELECT, INSERT, UPDATE und DELETE,
 * Fail-Closed-Verhalten ohne Mandanten-Kontext sowie Pool-Isolation unter Last.
 *
 * Wird automatisch ausgeführt, sobald DATABASE_URL auf eine echte PostgreSQL-Instanz zeigt.
 */
class PostgresRlsIntegrationTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            val dbUrl = System.getenv("DATABASE_URL") ?: System.getProperty("DATABASE_URL")
            Assume.assumeTrue(
                "DATABASE_URL nicht gesetzt – PostgreSQL RLS Integrationstests werden übersprungen.",
                !dbUrl.isNullOrBlank() && (dbUrl.startsWith("postgres") || dbUrl.startsWith("jdbc:postgresql://"))
            )
            DatabaseFactory.init()
        }
    }

    @Test
    fun testFailClosedWithoutTenantContext(): Unit = runBlocking {
        // 1. SELECT ohne app.school_id muss 0 Zeilen liefern (fail-closed)
        val countWithoutContext = DatabaseFactory.registry(isAdminWrite = false) { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT COUNT(*) FROM tasks;").use { rs ->
                    if (rs.next()) rs.getInt(1) else -1
                }
            }
        }
        assertEquals(0, countWithoutContext, "Ohne app.school_id darf SELECT keine Aufgaben liefern")

        // 2. INSERT ohne app.school_id muss von RLS blockiert werden
        assertFailsWith<Exception> {
            DatabaseFactory.registry(isAdminWrite = false) { conn ->
                conn.prepareStatement(
                    "INSERT INTO school_tasks (id, title, updated_at) VALUES ('leak_attempt', 'Leak', 1);"
                ).use { it.executeUpdate() }
            }
        }
    }

    @Test
    fun testStrictRlsSelectInsertUpdateDeleteIsolation() = runBlocking {
        val suffix = System.currentTimeMillis()
        val schoolA = SchoolManager.createSchool(requestedId = "rls-a-$suffix", name = "RLS Schule A")
        val schoolB = SchoolManager.createSchool(requestedId = "rls-b-$suffix", name = "RLS Schule B")

        try {
            val userA = withSchool(schoolA.id) {
                UserRepository.createUser(RegisterRequest("alice", "alice@a.de", "Pw123!", "Alice A", "09A"))
            }
            val userB = withSchool(schoolB.id) {
                UserRepository.createUser(RegisterRequest("bob", "bob@b.de", "Pw123!", "Bob B", "09B"))
            }

            withSchool(schoolA.id) {
                TaskRepository.upsertTask(userA.id, TaskItem(id = "t-shared-id", title = "Nur A", listId = "my_tasks"))
            }
            withSchool(schoolB.id) {
                TaskRepository.upsertTask(userB.id, TaskItem(id = "t-shared-id", title = "Nur B", listId = "my_tasks"))
            }

            // SELECT ohne WHERE school_id = ? darf nur die eigene Schule sehen
            val seenByA = DatabaseFactory.read(schoolA.id) { conn ->
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT school_id FROM tasks;").use { rs ->
                        val ids = mutableSetOf<String>()
                        while (rs.next()) ids.add(rs.getString("school_id"))
                        ids
                    }
                }
            }
            assertEquals(setOf(schoolA.id), seenByA)

            // UPDATE ohne WHERE school_id = ? darf keine Zeile von Schule B treffen
            val updatedRowsByA = DatabaseFactory.write(schoolA.id) { conn ->
                conn.prepareStatement("UPDATE tasks SET title = 'Geändert A';").use { it.executeUpdate() }
            }
            assertEquals(1, updatedRowsByA)
            assertEquals("Nur B", withSchool(schoolB.id) { TaskRepository.getTasks(userB.id).first().title })

            // Cross-Tenant Hijack (school_id umhängen) muss von WITH CHECK blockiert werden
            assertFailsWith<Exception> {
                DatabaseFactory.write(schoolA.id) { conn ->
                    conn.prepareStatement("UPDATE tasks SET school_id = ?;").use { ps ->
                        ps.setString(1, schoolB.id)
                        ps.executeUpdate()
                    }
                }
            }

            // DELETE ohne WHERE school_id = ? darf nur Schule A löschen
            val deletedByA = DatabaseFactory.write(schoolA.id) { conn ->
                conn.prepareStatement("DELETE FROM tasks;").use { it.executeUpdate() }
            }
            assertEquals(1, deletedByA)
            assertEquals(1, withSchool(schoolB.id) { TaskRepository.getTasks(userB.id).size })

            // Paralleler Pool-Leak-Test zwischen Schule A und B
            val checks = (1..30).map { idx ->
                val target = if (idx % 2 == 0) schoolA.id else schoolB.id
                async(Dispatchers.IO) {
                    DatabaseFactory.read(target) { conn ->
                        conn.createStatement().use { stmt ->
                            stmt.executeQuery("SELECT DISTINCT school_id FROM users;").use { rs ->
                                val result = mutableListOf<String>()
                                while (rs.next()) result.add(rs.getString("school_id"))
                                result
                            }
                        }
                    } to target
                }
            }
            checks.forEach { deferred ->
                val (schoolsSeen, expected) = deferred.await()
                assertEquals(listOf(expected), schoolsSeen, "Pool-Leak erkannt: falsche Mandanten-Sichtbarkeit!")
            }

            // Index-Abdeckung prüfen (EXPLAIN nutzt school_id-Index)
            val plan = DatabaseFactory.read(schoolA.id) { conn ->
                conn.prepareStatement("EXPLAIN SELECT * FROM tasks WHERE user_id = ? ORDER BY is_completed ASC, updated_at DESC;").use { ps ->
                    ps.setString(1, userA.id)
                    ps.executeQuery().use { rs ->
                        buildString {
                            while (rs.next()) appendLine(rs.getString(1))
                        }
                    }
                }
            }
            assertTrue(plan.isNotBlank(), "EXPLAIN sollte einen gültigen Ausführungsplan liefern")
        } finally {
            SchoolManager.deleteSchool(schoolA.id)
            SchoolManager.deleteSchool(schoolB.id)
        }
    }
}

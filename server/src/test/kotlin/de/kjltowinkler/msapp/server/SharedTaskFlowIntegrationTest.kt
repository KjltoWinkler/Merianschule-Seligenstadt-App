package de.kjltowinkler.msapp.server

import de.kjltowinkler.msapp.data.auth.RegisterRequest
import de.kjltowinkler.msapp.data.sync.SyncTasksRequest
import de.kjltowinkler.msapp.data.task.SharedListMemberUpdate
import de.kjltowinkler.msapp.data.task.TaskItem
import de.kjltowinkler.msapp.data.task.TaskList
import de.kjltowinkler.msapp.data.task.TaskMemberRole
import de.kjltowinkler.msapp.data.task.TaskPrivacyMode
import de.kjltowinkler.msapp.data.task.UpdateShareSettingsRequest
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.database.withSchool
import de.kjltowinkler.msapp.server.repository.TaskRepository
import de.kjltowinkler.msapp.server.repository.UserRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.BeforeClass
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Testet den vollständigen Ende-zu-Ende-Flow für geteilte Aufgabenlisten:
 * Freigabe-Info -> Einladung (Vorschau/Ablehnen/Annehmen) -> VIEWER-Schutz ->
 * Hochstufen auf EDITOR (Erstellen/Bearbeiten/Löschen/Sync) -> Link-Beitritt ->
 * Verlassen -> Löschen durch Eigentümer -> Schul-Isolation.
 */
class SharedTaskFlowIntegrationTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            val dbUrl = System.getenv("DATABASE_URL") ?: System.getProperty("DATABASE_URL")
            Assume.assumeTrue(
                "DATABASE_URL nicht gesetzt – Shared-Task-Integrationstest wird übersprungen.",
                !dbUrl.isNullOrBlank() && (dbUrl.startsWith("postgres") || dbUrl.startsWith("jdbc:postgresql://"))
            )
            DatabaseFactory.init()
        }
    }

    @Test
    fun testCompleteSharedTaskListFlow(): Unit = runBlocking {
        val suffix = System.currentTimeMillis()
        val school = SchoolManager.createSchool(
            requestedId = "share-flow-$suffix",
            name = "Shared Flow Schule $suffix"
        )
        val otherSchool = SchoolManager.createSchool(
            requestedId = "share-other-$suffix",
            name = "Andere Schule $suffix"
        )

        try {
            withSchool(school.id) {
                val owner = UserRepository.createUser(RegisterRequest("owner", "owner@s.de", "Pw123!", "Owner", "09A"))
                val alice = UserRepository.createUser(RegisterRequest("alice", "alice@s.de", "Pw123!", "Alice", "09A"))
                val bob = UserRepository.createUser(RegisterRequest("bob", "bob@s.de", "Pw123!", "Bob", "09A"))
                val charlie = UserRepository.createUser(RegisterRequest("charlie", "charlie@s.de", "Pw123!", "Charlie", "09B"))

                val listId = "proj_list_$suffix"
                val taskId = "proj_task_1_$suffix"

                // 1. Eigentümer legt Liste & Aufgabe an und ruft Share-Info ab
                TaskRepository.upsertList(owner.id, TaskList(id = listId, title = "Bio Referat"))
                TaskRepository.upsertTask(owner.id, TaskItem(id = taskId, title = "Gliederung", listId = listId, subject = "Biologie"))
                val shareInfo = TaskRepository.getShareInfo(owner.id, listId)
                assertNotNull(shareInfo)
                assertEquals(TaskMemberRole.OWNER, shareInfo.currentUserRole)
                assertTrue(shareInfo.shareToken.isNotBlank())

                // 2. Owner lädt Alice (VIEWER) und Bob (VIEWER) ein
                val invited = TaskRepository.updateShareSettings(
                    owner.id,
                    listId,
                    UpdateShareSettingsRequest(
                        privacyMode = TaskPrivacyMode.RESTRICTED,
                        linkRole = TaskMemberRole.VIEWER,
                        members = listOf(
                            SharedListMemberUpdate(alice.id, TaskMemberRole.VIEWER, "PENDING"),
                            SharedListMemberUpdate(bob.id, TaskMemberRole.VIEWER, "PENDING")
                        )
                    )
                )
                assertNotNull(invited)
                assertEquals(setOf(alice.id, bob.id), invited.invitedUserIds.toSet())

                // 3. Einladungs-Vorschau enthält die entschlüsselte Aufgabe
                val alicePending = TaskRepository.getPendingInvitations(alice.id)
                assertEquals(1, alicePending.size)
                assertEquals(listId, alicePending.first().listId)
                assertEquals("Bio Referat", alicePending.first().title)
                assertTrue(alicePending.first().previewTasks.any { it.id == taskId && it.title == "Gliederung" })

                // 4. Bob lehnt ab -> verschwindet aus Einladungen & hat keinen Zugriff
                assertTrue(TaskRepository.declineInvitation(bob.id, listId))
                assertTrue(TaskRepository.getPendingInvitations(bob.id).isEmpty())
                assertNull(TaskRepository.getSharedListByToken(shareInfo.shareToken, bob.id))
                assertFalse(TaskRepository.joinSharedList(shareInfo.shareToken, bob.id).success)

                // 5. Alice nimmt an -> sieht Liste & Aufgabe als VIEWER
                assertTrue(TaskRepository.acceptInvitation(alice.id, listId))
                assertTrue(TaskRepository.getLists(alice.id).any { it.id == listId && it.role == TaskMemberRole.VIEWER })
                assertTrue(TaskRepository.getTasks(alice.id).any { it.id == taskId && it.title == "Gliederung" })

                // 6. VIEWER (Alice) darf weder per upsertTask noch deleteTask noch sync ändern/löschen
                assertFailsWith<IllegalStateException> {
                    TaskRepository.upsertTask(alice.id, TaskItem(id = taskId, title = "Hack", listId = listId))
                }
                assertFalse(TaskRepository.deleteTask(alice.id, taskId))
                TaskRepository.sync(
                    alice.id,
                    SyncTasksRequest(
                        tasks = listOf(TaskItem(id = taskId, title = "Sync-Hack", listId = listId, updatedAt = System.currentTimeMillis() + 5000)),
                        deletedTaskIds = listOf(taskId)
                    )
                )
                assertEquals("Gliederung", TaskRepository.getTasks(owner.id).first { it.id == taskId }.title)

                // 7. Owner stuft Alice auf EDITOR hoch und öffnet Link für SCHOOL_USERS
                val promoted = TaskRepository.updateShareSettings(
                    owner.id,
                    listId,
                    UpdateShareSettingsRequest(
                        privacyMode = TaskPrivacyMode.SCHOOL_USERS,
                        linkRole = TaskMemberRole.VIEWER,
                        members = listOf(SharedListMemberUpdate(alice.id, TaskMemberRole.EDITOR, "ACCEPTED"))
                    )
                )
                assertNotNull(promoted)

                // 8. EDITOR (Alice) erstellt, bearbeitet und synchronisiert Aufgaben -> Owner sieht alles
                val aliceTaskId = "proj_task_alice_$suffix"
                TaskRepository.upsertTask(alice.id, TaskItem(id = aliceTaskId, title = "Folien bauen", listId = listId))
                TaskRepository.upsertTask(alice.id, TaskItem(id = taskId, title = "Gliederung final", listId = listId, isCompleted = true, updatedAt = System.currentTimeMillis() + 2000))
                val ownerTasks = TaskRepository.getTasks(owner.id)
                assertTrue(ownerTasks.any { it.id == aliceTaskId && it.title == "Folien bauen" })
                assertTrue(ownerTasks.any { it.id == taskId && it.title == "Gliederung final" && it.isCompleted })

                // 9. Charlie tritt per Link bei (SCHOOL_USERS) -> klappt; Owner kann Liste nicht verlassen
                val joinRes = TaskRepository.joinSharedList(shareInfo.shareToken, charlie.id)
                assertTrue(joinRes.success)
                assertEquals(TaskMemberRole.VIEWER, joinRes.list?.role)
                assertFalse(TaskRepository.leaveSharedList(owner.id, listId))

                // 10. Andere Schule sieht den Share-Token NICHT (RLS-Schutz!)
                withSchool(otherSchool.id) {
                    val foreignUser = UserRepository.createUser(RegisterRequest("eve", "eve@other.de", "Pw123!", "Eve", "10A"))
                    assertNull(TaskRepository.getSharedListByToken(shareInfo.shareToken, foreignUser.id))
                    assertFalse(TaskRepository.joinSharedList(shareInfo.shareToken, foreignUser.id).success)
                }

                // 11. Charlie verlässt die Liste; Alice löscht ihre Aufgabe; Owner löscht die Liste komplett
                assertTrue(TaskRepository.leaveSharedList(charlie.id, listId))
                assertFalse(TaskRepository.getLists(charlie.id).any { it.id == listId })
                assertTrue(TaskRepository.deleteTask(alice.id, aliceTaskId))
                assertTrue(TaskRepository.deleteList(owner.id, listId))
                assertFalse(TaskRepository.getLists(alice.id).any { it.id == listId })
                assertFalse(TaskRepository.getTasks(owner.id).any { it.id == taskId })
            }
        } finally {
            SchoolManager.deleteSchool(school.id)
            SchoolManager.deleteSchool(otherSchool.id)
        }
    }
}

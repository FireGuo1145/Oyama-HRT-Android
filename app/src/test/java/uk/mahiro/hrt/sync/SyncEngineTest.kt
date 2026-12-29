package uk.mahiro.hrt.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.mahiro.hrt.data.BackupCodec
import uk.mahiro.hrt.data.HrtAppData
import uk.mahiro.hrt.data.ModeData
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.domain.Ester
import uk.mahiro.hrt.domain.Route

class SyncEngineTest {

    private class MemoryTransport(var remoteContent: String?) : RemoteBackupTransport {
        override suspend fun testConnection(target: BackupTarget) = Result.success("OK")
        override suspend fun download(target: BackupTarget) = Result.success(remoteContent)
        override suspend fun upload(target: BackupTarget, content: String): Result<Unit> {
            remoteContent = content
            return Result.success(Unit)
        }
    }

    @Test
    fun bidirectionalSyncMergesAndPropagatesDeletions() = runBlocking {
        val evA = DoseEvent("a", Route.INJECTION, 490000.0, 4.0, Ester.EV, updatedAt = 1000L)
        val evB = DoseEvent("b", Route.ORAL, 490010.0, 12.5, Ester.CPA, updatedAt = 2000L)
        val evDeleted = DoseEvent("del", Route.ORAL, 490005.0, 2.0, Ester.E2, updatedAt = 1000L)

        val local = HrtAppData(
            transfem = ModeData(events = listOf(evA, evDeleted)),
            backupTargets = listOf(
                BackupTarget("t1", "NAS", BackupTargetType.WEBDAV, direction = SyncDirection.BIDIRECTIONAL, conflictPolicy = ConflictPolicy.ASK_USER),
            ),
        )
        val remoteState = HrtAppData(
            transfem = ModeData(events = listOf(evA, evB), deletedIds = mapOf("del" to 3000L)),
        )
        val transport = MemoryTransport(BackupCodec.exportCompleteBackupJson(remoteState))

        val outcome = SyncEngine.syncTarget(local, local.backupTargets.first(), transport)
        assertEquals("OK", outcome.status)
        assertTrue(outcome.uploaded)
        val mergedIds = outcome.updatedData.transfem.events.map { it.id }.toSet()
        assertEquals(setOf("a", "b"), mergedIds)
    }

    @Test
    fun bidirectionalSyncDetectsAndResolvesConflict() = runBlocking {
        val localEv = DoseEvent("shared", Route.INJECTION, 490000.0, 4.0, Ester.EV, updatedAt = 1000L)
        val remoteEv = DoseEvent("shared", Route.INJECTION, 490000.0, 5.0, Ester.EV, updatedAt = 2000L)

        val target = BackupTarget("t1", "WebDAV", BackupTargetType.WEBDAV, direction = SyncDirection.BIDIRECTIONAL, conflictPolicy = ConflictPolicy.ASK_USER)
        val local = HrtAppData(
            transfem = ModeData(events = listOf(localEv)),
            backupTargets = listOf(target),
        )
        val remoteState = HrtAppData(transfem = ModeData(events = listOf(remoteEv)))
        val transport = MemoryTransport(BackupCodec.exportCompleteBackupJson(remoteState))

        val outcome = SyncEngine.syncTarget(local, target, transport)
        assertEquals("CONFLICT", outcome.status)
        assertEquals(1, outcome.updatedData.pendingConflicts.size)
        assertEquals(false, outcome.uploaded)

        // Resolve choosing remote (5.0 mg)
        val resolved = SyncEngine.resolveConflict(outcome.updatedData, outcome.updatedData.pendingConflicts.first(), useRemote = true)
        assertTrue(resolved.pendingConflicts.isEmpty())
        assertEquals(5.0, resolved.transfem.events.first().doseMG, 1e-6)
    }

    @Test
    fun keepNewerPolicyAutoResolvesConflict() = runBlocking {
        val localEv = DoseEvent("shared", Route.ORAL, 490000.0, 12.5, Ester.CPA, updatedAt = 1000L)
        val remoteEv = DoseEvent("shared", Route.ORAL, 490000.0, 6.25, Ester.CPA, updatedAt = 5000L)

        val target = BackupTarget("t1", "SFTP", BackupTargetType.SFTP, direction = SyncDirection.BIDIRECTIONAL, conflictPolicy = ConflictPolicy.KEEP_NEWER)
        val local = HrtAppData(transfem = ModeData(events = listOf(localEv)), backupTargets = listOf(target))
        val remoteState = HrtAppData(transfem = ModeData(events = listOf(remoteEv)))
        val transport = MemoryTransport(BackupCodec.exportCompleteBackupJson(remoteState))

        val outcome = SyncEngine.syncTarget(local, target, transport)
        assertEquals("OK", outcome.status)
        assertTrue(outcome.updatedData.pendingConflicts.isEmpty())
        assertEquals(6.25, outcome.updatedData.transfem.events.first().doseMG, 1e-6)
    }

    @Test
    fun decodesLegacyV100LocalStateJsonCleanly() {
        val v100Json = """
            {
              "mode": "transfem",
              "transfem": {
                "events": [
                  {
                    "id": "ev1",
                    "route": "injection",
                    "timeH": 490000.0,
                    "doseMG": 4.0,
                    "ester": "EV"
                  }
                ],
                "labResults": [],
                "doseTemplates": [],
                "plan": [],
                "supplies": []
              },
              "transmasc": {},
              "weightKg": 58.0,
              "liquidGlass": false,
              "lang": "ZH"
            }
        """.trimIndent()
        val decoded = BackupCodec.json.decodeFromString(HrtAppData.serializer(), v100Json)
        assertEquals(1, decoded.transfem.events.size)
        assertEquals(58.0, decoded.weightKg, 1e-6)
        assertEquals(false, decoded.liquidGlass)
        assertEquals(0, decoded.backupTargets.size)
    }
}

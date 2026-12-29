package uk.mahiro.hrt.sync

import kotlinx.serialization.encodeToString
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.BackupCodec
import uk.mahiro.hrt.data.HrtAppData
import uk.mahiro.hrt.data.ModeData
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.domain.DoseTemplate
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.LabResult
import uk.mahiro.hrt.domain.PlanItem
import uk.mahiro.hrt.domain.SupplyItem
import uk.mahiro.hrt.ui.Formatters
import java.security.MessageDigest
import java.util.UUID

/**
 * Bidirectional sync, deletion tombstone propagation, and conflict detection/resolution engine.
 */
object SyncEngine {

    data class SyncOutcome(
        val updatedData: HrtAppData,
        val status: String, // "OK", "CONFLICT", "ERROR"
        val message: String,
        val addedFromRemote: Int = 0,
        val updatedFromRemote: Int = 0,
        val newConflicts: Int = 0,
        val uploaded: Boolean = false,
    )

    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun syncTarget(
        localData: HrtAppData,
        target: BackupTarget,
        transport: RemoteBackupTransport = RemoteTransports,
    ): SyncOutcome {
        val now = System.currentTimeMillis()
        val isZh = localData.lang == AppLang.ZH

        fun stampTarget(base: HrtAppData, status: String, msg: String, hash: String? = target.lastSyncedHash): HrtAppData {
            val nextTargets = base.backupTargets.map { t ->
                if (t.id == target.id) {
                    t.copy(lastSyncAt = now, lastStatus = status, lastMessage = msg, lastSyncedHash = hash)
                } else t
            }
            return base.copy(backupTargets = nextTargets)
        }

        // 1. UPLOAD_ONLY
        if (target.direction == SyncDirection.UPLOAD_ONLY) {
            val payload = BackupCodec.exportCompleteBackupJson(localData)
            val up = transport.upload(target, payload)
            return up.fold(
                onSuccess = {
                    val msg = if (isZh) "已上传最新备份" else "Backup uploaded"
                    SyncOutcome(stampTarget(localData, "OK", msg, sha256Hex(payload)), "OK", msg, uploaded = true)
                },
                onFailure = { e ->
                    val msg = e.message ?: (if (isZh) "上传失败" else "Upload failed")
                    SyncOutcome(stampTarget(localData, "ERROR", msg), "ERROR", msg)
                },
            )
        }

        // 2. DOWNLOAD_ONLY or BIDIRECTIONAL -> Download remote first
        val dlResult = transport.download(target)
        val remoteText = dlResult.getOrElse { e ->
            val msg = e.message ?: (if (isZh) "下载失败" else "Download failed")
            return SyncOutcome(stampTarget(localData, "ERROR", msg), "ERROR", msg)
        }

        // Remote doesn't exist yet
        if (remoteText.isNullOrBlank()) {
            if (target.direction == SyncDirection.DOWNLOAD_ONLY) {
                val msg = if (isZh) "远端尚无备份文件" else "No remote backup file found"
                return SyncOutcome(stampTarget(localData, "OK", msg), "OK", msg)
            }
            val payload = BackupCodec.exportCompleteBackupJson(localData)
            val up = transport.upload(target, payload)
            return up.fold(
                onSuccess = {
                    val msg = if (isZh) "远端为空，已初始化上传" else "Initialized remote backup"
                    SyncOutcome(stampTarget(localData, "OK", msg, sha256Hex(payload)), "OK", msg, uploaded = true)
                },
                onFailure = { e ->
                    val msg = e.message ?: (if (isZh) "初始化上传失败" else "Initial upload failed")
                    SyncOutcome(stampTarget(localData, "ERROR", msg), "ERROR", msg)
                },
            )
        }

        val preview = BackupCodec.parseImportJson(remoteText)
        if (!preview.ok) {
            val msg = preview.error ?: (if (isZh) "远端备份格式无效" else "Invalid remote backup JSON")
            return SyncOutcome(stampTarget(localData, "ERROR", msg), "ERROR", msg)
        }

        // 3. Merge & Detect Conflicts
        val conflicts = mutableListOf<SyncConflict>()
        var addedCount = 0
        var updatedCount = 0

        val tfRes = mergeMode(
            local = localData.transfem,
            remote = preview.transfem,
            mode = HRTMode.TRANSFEM,
            target = target,
            lang = localData.lang,
            conflictsOut = conflicts,
        )
        addedCount += tfRes.added
        updatedCount += tfRes.updated

        val tmRes = mergeMode(
            local = localData.transmasc,
            remote = preview.transmasc,
            mode = HRTMode.TRANSMASC,
            target = target,
            lang = localData.lang,
            conflictsOut = conflicts,
        )
        addedCount += tmRes.added
        updatedCount += tmRes.updated

        // Merge weight
        var mergedWeight = localData.weightKg
        var mergedWeightAt = localData.weightUpdatedAt
        val rWeight = preview.weightKg
        if (rWeight != null && kotlin.math.abs(rWeight - localData.weightKg) > 1e-4) {
            when (target.conflictPolicy) {
                ConflictPolicy.KEEP_LOCAL -> Unit
                ConflictPolicy.KEEP_REMOTE -> {
                    mergedWeight = rWeight
                    mergedWeightAt = maxOf(now, preview.weightUpdatedAt ?: now)
                    updatedCount++
                }
                ConflictPolicy.KEEP_NEWER -> {
                    val rAt = preview.weightUpdatedAt ?: 0L
                    if (rAt > localData.weightUpdatedAt) {
                        mergedWeight = rWeight
                        mergedWeightAt = rAt
                        updatedCount++
                    }
                }
                ConflictPolicy.ASK_USER -> {
                    conflicts.add(
                        SyncConflict(
                            id = UUID.randomUUID().toString(),
                            targetId = target.id,
                            targetName = target.name,
                            mode = localData.mode,
                            kind = ConflictKind.WEIGHT,
                            recordId = "profile_weight",
                            title = if (isZh) "个人体重" else "Body weight",
                            localSummary = "${Formatters.trimZero(localData.weightKg)} kg",
                            remoteSummary = "${Formatters.trimZero(rWeight)} kg",
                            localJson = localData.weightKg.toString(),
                            remoteJson = rWeight.toString(),
                        ),
                    )
                }
            }
        }

        // Replace stale conflicts for this same target with freshly detected ones
        val retainedConflicts = localData.pendingConflicts.filterNot { it.targetId == target.id } + conflicts
        var mergedData = localData.copy(
            transfem = tfRes.merged,
            transmasc = tmRes.merged,
            weightKg = mergedWeight,
            weightUpdatedAt = mergedWeightAt,
            pendingConflicts = retainedConflicts,
        )

        // If unresolved conflicts exist under ASK_USER, pause upload until user resolves them
        if (conflicts.isNotEmpty()) {
            val msg = if (isZh) "发现 ${conflicts.size} 项冲突，请在冲突管理中解决" else "${conflicts.size} conflicts require resolution"
            mergedData = stampTarget(mergedData, "CONFLICT", msg)
            return SyncOutcome(mergedData, "CONFLICT", msg, addedCount, updatedCount, conflicts.size, uploaded = false)
        }

        // 4. Upload merged state back if BIDIRECTIONAL
        if (target.direction == SyncDirection.BIDIRECTIONAL) {
            val mergedPayload = BackupCodec.exportCompleteBackupJson(mergedData)
            val up = transport.upload(target, mergedPayload)
            return up.fold(
                onSuccess = {
                    val msg = if (isZh) "双向同步完成（拉取 +$addedCount / 更新 $updatedCount）"
                    else "Synced (+$addedCount / ~$updatedCount)"
                    SyncOutcome(
                        updatedData = stampTarget(mergedData, "OK", msg, sha256Hex(mergedPayload)),
                        status = "OK",
                        message = msg,
                        addedFromRemote = addedCount,
                        updatedFromRemote = updatedCount,
                        uploaded = true,
                    )
                },
                onFailure = { e ->
                    val msg = e.message ?: (if (isZh) "合并成功但回传失败" else "Merged locally, upload failed")
                    SyncOutcome(stampTarget(mergedData, "ERROR", msg), "ERROR", msg, addedCount, updatedCount)
                },
            )
        }

        val msg = if (isZh) "拉取合并完成（新增 $addedCount / 更新 $updatedCount）" else "Downloaded (+$addedCount / ~$updatedCount)"
        return SyncOutcome(
            updatedData = stampTarget(mergedData, "OK", msg, sha256Hex(remoteText)),
            status = "OK",
            message = msg,
            addedFromRemote = addedCount,
            updatedFromRemote = updatedCount,
            uploaded = false,
        )
    }

    private data class ModeMergeResult(val merged: ModeData, val added: Int, val updated: Int)

    private fun mergeMode(
        local: ModeData,
        remote: ModeData,
        mode: HRTMode,
        target: BackupTarget,
        lang: AppLang,
        conflictsOut: MutableList<SyncConflict>,
    ): ModeMergeResult {
        var added = 0
        var updated = 0
        val mergedDeleted = (local.deletedIds.keys + remote.deletedIds.keys).associateWith { id ->
            maxOf(local.deletedIds[id] ?: 0L, remote.deletedIds[id] ?: 0L)
        }.toMutableMap()

        // Helper for generic id-keyed records
        fun <T> mergeCollection(
            localList: List<T>,
            remoteList: List<T>,
            idOf: (T) -> String,
            updatedAtOf: (T) -> Long,
            sameContent: (T, T) -> Boolean,
            kind: ConflictKind,
            titleOf: (T) -> String,
            summaryOf: (T) -> String,
            encode: (T) -> String,
        ): List<T> {
            val lMap = localList.associateBy(idOf)
            val rMap = remoteList.associateBy(idOf)
            val allIds = (lMap.keys + rMap.keys).distinct()
            val out = mutableListOf<T>()

            for (id in allIds) {
                val l = lMap[id]
                val r = rMap[id]
                val lDel = local.deletedIds[id] ?: 0L
                val rDel = remote.deletedIds[id] ?: 0L

                when {
                    l != null && r == null -> {
                        val lAt = updatedAtOf(l)
                        if (rDel > lAt && rDel > 0L) {
                            // Propagate deletion from remote
                            updated++
                        } else {
                            mergedDeleted.remove(id)
                            out.add(l)
                        }
                    }
                    l == null && r != null -> {
                        val rAt = updatedAtOf(r)
                        if (lDel > rAt && lDel > 0L) {
                            // Local deleted more recently; keep deleted
                        } else {
                            mergedDeleted.remove(id)
                            out.add(r)
                            added++
                        }
                    }
                    l != null && r != null -> {
                        mergedDeleted.remove(id)
                        if (sameContent(l, r)) {
                            out.add(if (updatedAtOf(r) > updatedAtOf(l)) r else l)
                        } else {
                            when (target.conflictPolicy) {
                                ConflictPolicy.KEEP_LOCAL -> out.add(l)
                                ConflictPolicy.KEEP_REMOTE -> { out.add(r); updated++ }
                                ConflictPolicy.KEEP_NEWER -> {
                                    if (updatedAtOf(r) > updatedAtOf(l)) { out.add(r); updated++ }
                                    else out.add(l)
                                }
                                ConflictPolicy.ASK_USER -> {
                                    out.add(l)
                                    conflictsOut.add(
                                        SyncConflict(
                                            id = UUID.randomUUID().toString(),
                                            targetId = target.id,
                                            targetName = target.name,
                                            mode = mode,
                                            kind = kind,
                                            recordId = id,
                                            title = titleOf(l),
                                            localSummary = summaryOf(l),
                                            remoteSummary = summaryOf(r),
                                            localJson = encode(l),
                                            remoteJson = encode(r),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            return out
        }

        val mergedEvents = mergeCollection(
            localList = local.events,
            remoteList = remote.events,
            idOf = { it.id },
            updatedAtOf = { it.updatedAt ?: 0L },
            sameContent = { a, b ->
                a.route == b.route && a.ester == b.ester && a.timeH == b.timeH &&
                    a.doseMG == b.doseMG && a.extras == b.extras && a.customName == b.customName
            },
            kind = ConflictKind.DOSE_EVENT,
            titleOf = { "${Formatters.esterLabel(it.ester, it.customName, lang)} · ${Formatters.formatDateTime(it.timeH, lang)}" },
            summaryOf = { "${Formatters.routeLabel(it.route, lang)} · ${Formatters.formatDoseAmount(it, lang)}" },
            encode = { BackupCodec.json.encodeToString(DoseEvent.serializer(), it) },
        ).sortedByDescending { it.timeH }

        val mergedLabs = mergeCollection(
            localList = local.labResults,
            remoteList = remote.labResults,
            idOf = { it.id },
            updatedAtOf = { it.updatedAt ?: 0L },
            sameContent = { a, b ->
                a.timeH == b.timeH && a.concValue == b.concValue && a.unit == b.unit && a.assay == b.assay
            },
            kind = ConflictKind.LAB_RESULT,
            titleOf = { (if (lang == AppLang.ZH) "血检 " else "Lab ") + Formatters.formatDateTime(it.timeH, lang) },
            summaryOf = { "${Formatters.trimZero(it.concValue)} ${it.unit} (${Formatters.assayLabel(it.assay, lang)})" },
            encode = { BackupCodec.json.encodeToString(LabResult.serializer(), it) },
        ).sortedByDescending { it.timeH }

        val mergedPlans = mergeCollection(
            localList = local.plan,
            remoteList = remote.plan,
            idOf = { it.id },
            updatedAtOf = { 1L },
            sameContent = { a, b ->
                a.route == b.route && a.ester == b.ester && a.doseMG == b.doseMG &&
                    a.everyDays == b.everyDays && a.timesPerDay == b.timesPerDay && a.extras == b.extras
            },
            kind = ConflictKind.PLAN_ITEM,
            titleOf = { (if (lang == AppLang.ZH) "计划 · " else "Plan · ") + Formatters.esterLabel(it.ester, it.customName, lang) },
            summaryOf = { "${Formatters.routeLabel(it.route, lang)} ${Formatters.trimZero(it.doseMG)} mg · ${Formatters.formatFreq(it, lang)}" },
            encode = { BackupCodec.json.encodeToString(PlanItem.serializer(), it) },
        )

        val mergedSupplies = mergeCollection(
            localList = local.supplies,
            remoteList = remote.supplies,
            idOf = { it.id },
            updatedAtOf = { it.updatedAt ?: 0L },
            sameContent = { a, b ->
                a.name == b.name && a.remaining == b.remaining && a.unit == b.unit && a.unitDoseMG == b.unitDoseMG
            },
            kind = ConflictKind.SUPPLY_ITEM,
            titleOf = { (if (lang == AppLang.ZH) "库存 · " else "Supply · ") + it.name },
            summaryOf = { "${Formatters.trimZero(it.remaining)} ${it.unit}" },
            encode = { BackupCodec.json.encodeToString(SupplyItem.serializer(), it) },
        )

        val mergedTemplates = mergeCollection(
            localList = local.doseTemplates,
            remoteList = remote.doseTemplates,
            idOf = { it.id },
            updatedAtOf = { it.createdAt },
            sameContent = { a, b ->
                a.name == b.name && a.route == b.route && a.ester == b.ester && a.doseMG == b.doseMG && a.extras == b.extras
            },
            kind = ConflictKind.DOSE_TEMPLATE,
            titleOf = { (if (lang == AppLang.ZH) "模板 · " else "Template · ") + it.name },
            summaryOf = { "${Formatters.esterLabel(it.ester, it.customName, lang)} ${Formatters.trimZero(it.doseMG)} mg" },
            encode = { BackupCodec.json.encodeToString(DoseTemplate.serializer(), it) },
        )

        return ModeMergeResult(
            merged = ModeData(
                events = mergedEvents,
                labResults = mergedLabs,
                doseTemplates = mergedTemplates,
                plan = mergedPlans,
                supplies = mergedSupplies,
                deletedIds = mergedDeleted,
            ),
            added = added,
            updated = updated,
        )
    }

    fun resolveConflict(data: HrtAppData, conflict: SyncConflict, useRemote: Boolean): HrtAppData {
        val now = System.currentTimeMillis()
        fun updateMode(m: HRTMode, transform: (ModeData) -> ModeData): HrtAppData =
            if (m == HRTMode.TRANSMASC) data.copy(transmasc = transform(data.transmasc))
            else data.copy(transfem = transform(data.transfem))

        var next = when (conflict.kind) {
            ConflictKind.WEIGHT -> {
                val chosen = if (useRemote) conflict.remoteJson?.toDoubleOrNull() else conflict.localJson?.toDoubleOrNull()
                if (chosen != null) data.copy(weightKg = chosen, weightUpdatedAt = now) else data
            }
            ConflictKind.DOSE_EVENT -> {
                val raw = if (useRemote) conflict.remoteJson else conflict.localJson
                val parsed = raw?.let { runCatching { BackupCodec.json.decodeFromString(DoseEvent.serializer(), it) }.getOrNull() }
                if (parsed != null) {
                    val stamped = parsed.copy(updatedAt = now)
                    updateMode(conflict.mode) { md ->
                        md.copy(events = (md.events.filterNot { it.id == stamped.id } + stamped).sortedByDescending { it.timeH })
                    }
                } else data
            }
            ConflictKind.LAB_RESULT -> {
                val raw = if (useRemote) conflict.remoteJson else conflict.localJson
                val parsed = raw?.let { runCatching { BackupCodec.json.decodeFromString(LabResult.serializer(), it) }.getOrNull() }
                if (parsed != null) {
                    val stamped = parsed.copy(updatedAt = now)
                    updateMode(conflict.mode) { md ->
                        md.copy(labResults = (md.labResults.filterNot { it.id == stamped.id } + stamped).sortedByDescending { it.timeH })
                    }
                } else data
            }
            ConflictKind.PLAN_ITEM -> {
                val raw = if (useRemote) conflict.remoteJson else conflict.localJson
                val parsed = raw?.let { runCatching { BackupCodec.json.decodeFromString(PlanItem.serializer(), it) }.getOrNull() }
                if (parsed != null) {
                    updateMode(conflict.mode) { md ->
                        md.copy(plan = md.plan.filterNot { it.id == parsed.id } + parsed)
                    }
                } else data
            }
            ConflictKind.SUPPLY_ITEM -> {
                val raw = if (useRemote) conflict.remoteJson else conflict.localJson
                val parsed = raw?.let { runCatching { BackupCodec.json.decodeFromString(SupplyItem.serializer(), it) }.getOrNull() }
                if (parsed != null) {
                    val stamped = parsed.copy(updatedAt = now)
                    updateMode(conflict.mode) { md ->
                        md.copy(supplies = md.supplies.filterNot { it.id == stamped.id } + stamped)
                    }
                } else data
            }
            ConflictKind.DOSE_TEMPLATE -> {
                val raw = if (useRemote) conflict.remoteJson else conflict.localJson
                val parsed = raw?.let { runCatching { BackupCodec.json.decodeFromString(DoseTemplate.serializer(), it) }.getOrNull() }
                if (parsed != null) {
                    val stamped = parsed.copy(createdAt = now)
                    updateMode(conflict.mode) { md ->
                        md.copy(doseTemplates = md.doseTemplates.filterNot { it.id == stamped.id } + stamped)
                    }
                } else data
            }
        }
        next = next.copy(pendingConflicts = next.pendingConflicts.filterNot { it.id == conflict.id })
        return next
    }
}

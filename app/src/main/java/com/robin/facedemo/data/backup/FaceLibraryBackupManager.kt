package com.robin.facedemo.data.backup

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.data.local.db.EmbeddingCodec
import com.robin.facedemo.data.local.db.FaceDao
import com.robin.facedemo.data.local.db.FaceSampleEntity
import com.robin.facedemo.data.local.db.PersonEntity
import com.robin.facedemo.domain.service.BackupCrypto
import com.robin.facedemo.domain.service.Scoring
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class RestoreMode(val label: String, val description: String) {
    MERGE("增量合并（推荐）", "保留现有人脸库，同名自动合并并跳过同人重复样本"),
    REPLACE("清空覆盖恢复", "清空当前本地人脸库并完全替换为备份内容")
}

data class BackupExportSummary(
    val personCount: Int,
    val sampleCount: Int
)

data class BackupRestoreSummary(
    val personCount: Int,
    val importedSamples: Int,
    val skippedDuplicates: Int
)

/**
 * 本地人脸库加密备份与换机迁移管理器：
 * 打包 manifest.json + persons.json + aligned PNG + 512D .vec 为 ZIP，再经 AES-256-GCM 加密写入 SAF Uri。
 */
class FaceLibraryBackupManager(
    private val appContext: Context,
    private val faceDao: FaceDao,
    private val storage: FaceStorage
) {

    companion object {
        const val FORMAT_VERSION = 1
        const val MODEL_ID = "w600k_mbf_fp16"
        private const val MERGE_DUPLICATE_DISTANCE = 0.05f
    }

    suspend fun exportEncryptedBackup(
        targetUri: Uri,
        password: String
    ): BackupExportSummary = withContext(Dispatchers.IO) {
        val persons = faceDao.getAllPersons()
        val allSamples = faceDao.getAllSamples()
        if (allSamples.isEmpty()) {
            throw IllegalStateException("人脸库为空，暂无可备份数据")
        }

        val samplesByPerson = allSamples.groupBy { it.personId }
        val zipOutStream = ByteArrayOutputStream()
        var exportedSampleCount = 0
        val personsJson = JSONArray()

        ZipOutputStream(zipOutStream).use { zos ->
            for (person in persons) {
                val pSamples = samplesByPerson[person.id].orEmpty()
                if (pSamples.isEmpty()) continue

                var coverKey: String? = null
                val samplesJson = JSONArray()

                for (sample in pSamples) {
                    val imgFile = File(sample.imagePath)
                    if (!imgFile.exists()) continue

                    val key = "p${person.id}_s${sample.sampleId}"
                    if (person.coverSampleId == sample.sampleId) {
                        coverKey = key
                    }

                    // Write aligned image bytes
                    zos.putNextEntry(ZipEntry("images/$key.png"))
                    zos.write(imgFile.readBytes())
                    zos.closeEntry()

                    // Write 512D embedding bytes if present
                    val embBytes = sample.embedding
                    if (embBytes != null && embBytes.isNotEmpty()) {
                        zos.putNextEntry(ZipEntry("vectors/$key.vec"))
                        zos.write(embBytes)
                        zos.closeEntry()
                    }

                    val sObj = JSONObject().apply {
                        put("key", key)
                        put("createdAt", sample.createdAt)
                        if (sample.qualityScore != null) {
                            put("qualityScore", sample.qualityScore.toDouble())
                        }
                        put("hasEmbedding", embBytes != null && embBytes.isNotEmpty())
                    }
                    samplesJson.put(sObj)
                    exportedSampleCount++
                }

                if (samplesJson.length() > 0) {
                    val pObj = JSONObject().apply {
                        put("name", person.name)
                        put("createdAt", person.createdAt)
                        if (coverKey != null) put("coverSampleKey", coverKey)
                        put("samples", samplesJson)
                    }
                    personsJson.put(pObj)
                }
            }

            val manifest = JSONObject().apply {
                put("formatVersion", FORMAT_VERSION)
                put("modelId", MODEL_ID)
                put("exportedAt", System.currentTimeMillis())
                put("personCount", personsJson.length())
                put("sampleCount", exportedSampleCount)
            }

            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("persons.json"))
            zos.write(personsJson.toString(2).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val encrypted = BackupCrypto.encrypt(zipOutStream.toByteArray(), password)
        appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
            out.write(encrypted)
            out.flush()
        } ?: throw IllegalStateException("无法打开导出文件输出流")

        BackupExportSummary(
            personCount = personsJson.length(),
            sampleCount = exportedSampleCount
        )
    }

    suspend fun importEncryptedBackup(
        sourceUri: Uri,
        password: String,
        mode: RestoreMode
    ): BackupRestoreSummary = withContext(Dispatchers.IO) {
        val encryptedBytes = appContext.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
            ?: throw IllegalStateException("无法读取备份文件")

        val zipBytes = BackupCrypto.decrypt(encryptedBytes, password)

        var manifestText: String? = null
        var personsText: String? = null
        val imageMap = HashMap<String, ByteArray>()
        val vectorMap = HashMap<String, ByteArray>()

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val data = zis.readBytes()
                    when {
                        entry.name == "manifest.json" -> manifestText = data.toString(Charsets.UTF_8)
                        entry.name == "persons.json" -> personsText = data.toString(Charsets.UTF_8)
                        entry.name.startsWith("images/") && entry.name.endsWith(".png") -> {
                            val key = entry.name.removePrefix("images/").removeSuffix(".png")
                            imageMap[key] = data
                        }
                        entry.name.startsWith("vectors/") && entry.name.endsWith(".vec") -> {
                            val key = entry.name.removePrefix("vectors/").removeSuffix(".vec")
                            vectorMap[key] = data
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val manifest = JSONObject(manifestText ?: throw IllegalArgumentException("备份缺少 manifest.json"))
        val modelId = manifest.optString("modelId", "")
        if (modelId != MODEL_ID) {
            throw IllegalArgumentException("备份模型版本不兼容（期望 $MODEL_ID，实际 $modelId）")
        }
        val personsArray = JSONArray(personsText ?: throw IllegalArgumentException("备份缺少 persons.json"))

        if (mode == RestoreMode.REPLACE) {
            val existingPaths = faceDao.getAllSamples().map { it.imagePath }
            faceDao.deleteAllPersons()
            storage.deleteByImagePaths(existingPaths)
        }

        var restoredPersons = 0
        var importedSamples = 0
        var skippedDuplicates = 0

        for (i in 0 until personsArray.length()) {
            val pObj = personsArray.getJSONObject(i)
            val name = pObj.optString("name", "").trim()
            if (name.isEmpty()) continue
            val coverKey = pObj.optString("coverSampleKey", "").takeIf { it.isNotEmpty() }
            val samplesArray = pObj.optJSONArray("samples") ?: continue
            if (samplesArray.length() == 0) continue

            val existingPerson = faceDao.findPersonByName(name)
            val personId = if (existingPerson != null) {
                existingPerson.id
            } else {
                val id = faceDao.insertPerson(
                    PersonEntity(
                        name = name,
                        createdAt = pObj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
                if (id > 0L) id else faceDao.findPersonByName(name)?.id ?: continue
            }

            val existingEmbeddings = if (mode == RestoreMode.MERGE) {
                faceDao.getSamplesByPersonId(personId)
                    .mapNotNull { EmbeddingCodec.decode(it.embedding) }
                    .toMutableList()
            } else {
                mutableListOf()
            }

            var personHadImport = false
            var newCoverSampleId: Long? = null

            for (j in 0 until samplesArray.length()) {
                val sObj = samplesArray.getJSONObject(j)
                val key = sObj.optString("key", "")
                val imgBytes = imageMap[key] ?: continue
                val vecBytes = vectorMap[key]
                val decodedVec = EmbeddingCodec.decode(vecBytes)

                if (mode == RestoreMode.MERGE && decodedVec != null) {
                    val isDup = existingEmbeddings.any { old ->
                        old.size == decodedVec.size &&
                            Scoring.cosineDistance(old, decodedVec) < MERGE_DUPLICATE_DISTANCE
                    }
                    if (isDup) {
                        skippedDuplicates++
                        continue
                    }
                }

                val bmp = BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size) ?: continue
                val savedFile = try {
                    storage.saveFaceBitmap(bmp, personId.toInt())
                } finally {
                    bmp.recycle()
                }

                val qualityScore = if (sObj.has("qualityScore") && !sObj.isNull("qualityScore")) {
                    sObj.optDouble("qualityScore").toFloat()
                } else null

                val sampleId = faceDao.insertSample(
                    FaceSampleEntity(
                        personId = personId,
                        imagePath = savedFile.absolutePath,
                        embedding = vecBytes,
                        createdAt = sObj.optLong("createdAt", System.currentTimeMillis()),
                        qualityScore = qualityScore
                    )
                )
                if (sampleId > 0L) {
                    importedSamples++
                    personHadImport = true
                    if (decodedVec != null) existingEmbeddings.add(decodedVec)
                    if (coverKey != null && key == coverKey) {
                        newCoverSampleId = sampleId
                    }
                }
            }

            if (newCoverSampleId != null && (existingPerson == null || existingPerson.coverSampleId == null)) {
                faceDao.updatePersonCoverSample(personId, newCoverSampleId)
            }
            if (personHadImport) {
                restoredPersons++
            }
        }

        BackupRestoreSummary(
            personCount = restoredPersons,
            importedSamples = importedSamples,
            skippedDuplicates = skippedDuplicates
        )
    }
}

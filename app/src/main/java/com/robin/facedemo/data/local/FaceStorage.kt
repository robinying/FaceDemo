package com.robin.facedemo.data.local

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/**
 * 负责本地人脸样本、512 维特征向量 (.vec) 与索引维护。
 *
 * 存储结构：
 * - files/faces/
 *   - index.csv         (label,personName)
 *   - 1_xxx.png         (112x112 对齐人脸缩略图)
 *   - 1_xxx.vec         (512 个 float32 小端二进制，2048 字节)
 */
open class FaceStorage(private val context: Context) {
    private val facesDir: File = File(context.filesDir, "faces")
    private val indexFile: File = File(facesDir, "index.csv")
    private val nextLabel = AtomicInteger(1)

    data class IndexEntry(val label: Int, val name: String)

    init {
        ensureDirs()
    }

    private fun ensureDirs() {
        if (!facesDir.exists()) facesDir.mkdirs()
        if (!indexFile.exists()) indexFile.writeText("")
        val max = readIndex().maxOfOrNull { it.label } ?: 0
        nextLabel.set(max + 1)
    }

    open fun readIndex(): List<IndexEntry> {
        if (!indexFile.exists()) return emptyList()
        val lines = indexFile.readLines()
        val result = ArrayList<IndexEntry>(lines.size)
        for (line in lines) {
            val parts = line.split(',')
            if (parts.size < 2) continue
            val label = parts[0].toIntOrNull() ?: continue
            val name = parts.subList(1, parts.size).joinToString(",")
            result.add(IndexEntry(label, name))
        }
        return result
    }

    open fun findLabelByName(personName: String): Int? {
        val name = personName.trim()
        if (name.isEmpty()) return null
        return readIndex().firstOrNull { it.name == name }?.label
    }

    open fun findNameByLabel(label: Int): String? {
        return readIndex().firstOrNull { it.label == label }?.name
    }

    open fun getNewLabel(): Int {
        return nextLabel.getAndIncrement()
    }

    open fun allocateLabelForName(personName: String): Int {
        val existing = findLabelByName(personName)
        if (existing != null) return existing
        val newLabel = getNewLabel()
        saveLabelMap(newLabel, personName)
        return newLabel
    }

    open fun saveLabelMap(label: Int, name: String) {
        indexFile.appendText("$label,${name.trim()}\n")
    }

    open fun saveFaceBitmap(bitmap: Bitmap, label: Int): File {
        val fileName = "${label}_${System.currentTimeMillis()}.png"
        val outFile = File(facesDir, fileName)
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return outFile
    }

    open fun vectorFileForImage(imageFile: File): File {
        val baseName = imageFile.nameWithoutExtension
        return File(imageFile.parentFile ?: facesDir, "$baseName.vec")
    }

    open fun saveEmbedding(imageFile: File, embedding: FloatArray): File {
        val vecFile = vectorFileForImage(imageFile)
        val byteBuffer = ByteBuffer.allocate(embedding.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (v in embedding) {
            byteBuffer.putFloat(v)
        }
        vecFile.writeBytes(byteBuffer.array())
        return vecFile
    }

    open fun loadEmbedding(imageFile: File): FloatArray? {
        val vecFile = vectorFileForImage(imageFile)
        if (!vecFile.exists() || vecFile.length() == 0L || vecFile.length() % Float.SIZE_BYTES != 0L) {
            return null
        }
        val bytes = vecFile.readBytes()
        val count = bytes.size / Float.SIZE_BYTES
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count) { buffer.float }
    }

    open fun listFaceImageFiles(): List<File> {
        if (!facesDir.exists()) return emptyList()
        return facesDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".png", ignoreCase = true) || f.name.endsWith(".jpg", ignoreCase = true))
        }?.toList() ?: emptyList()
    }

    open fun parseLabelFromFileName(file: File): Int? {
        val prefix = file.name.substringBefore('_', missingDelimiterValue = "")
        return prefix.toIntOrNull()
    }

    open fun deleteByImagePaths(paths: List<String>) {
        paths.forEach { path ->
            val file = File(path)
            if (file.exists() && file.parentFile == facesDir) {
                file.delete()
            }
            val vecFile = vectorFileForImage(file)
            if (vecFile.exists() && vecFile.parentFile == facesDir) {
                vecFile.delete()
            }
        }
    }
}

package com.robin.facedemo.data.local

import android.content.Context
import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgcodecs.Imgcodecs
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * 负责本地人脸样本的保存与索引维护。
 *
 * 存储结构：
 * - files/faces/
 *   - index.csv   (label,personName)
 *   - 1_xxx.png   (灰度 200x200)
 *   - 2_xxx.png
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
        // 计算下一个可用 label
        val max = readIndex().maxOfOrNull { it.label } ?: 0
        nextLabel.set(max + 1)
    }

    fun readIndex(): List<IndexEntry> {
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

    fun findLabelByName(personName: String): Int? {
        val name = personName.trim()
        if (name.isEmpty()) return null
        return readIndex().firstOrNull { it.name == name }?.label
    }

    fun findNameByLabel(label: Int): String? {
        return readIndex().firstOrNull { it.label == label }?.name
    }

    fun getNewLabel(): Int {
        return nextLabel.getAndIncrement()
    }

    fun allocateLabelForName(personName: String): Int {
        val existing = findLabelByName(personName)
        if (existing != null) return existing
        val newLabel = getNewLabel()
        saveLabelMap(newLabel, personName)
        return newLabel
    }

    fun saveLabelMap(label: Int, name: String) {
        indexFile.appendText("$label,${name.trim()}\n")
    }

    fun saveFaceMat(face200: Mat, label: Int): File {
        val fileName = "${label}_${System.currentTimeMillis()}.png"
        val outFile = File(facesDir, fileName)
        Imgcodecs.imwrite(outFile.absolutePath, face200)
        return outFile
    }

    fun saveFaceBitmap(bitmap: Bitmap, label: Int): File {
        val fileName = "${label}_${System.currentTimeMillis()}.png"
        val outFile = File(facesDir, fileName)
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return outFile
    }

    fun listFaceImageFiles(): List<File> {
        if (!facesDir.exists()) return emptyList()
        return facesDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".png", ignoreCase = true) || f.name.endsWith(".jpg", ignoreCase = true))
        }?.toList() ?: emptyList()
    }

    fun parseLabelFromFileName(file: File): Int? {
        // 约定：label_*.png
        val prefix = file.name.substringBefore('_', missingDelimiterValue = "")
        return prefix.toIntOrNull()
    }

    fun deleteByImagePaths(paths: List<String>) {
        paths.forEach { path ->
            val file = File(path)
            if (file.exists() && file.parentFile == facesDir) {
                file.delete()
            }
        }
    }
}

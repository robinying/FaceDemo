package com.robin.facedemo.utils

import android.content.Context
import org.opencv.objdetect.CascadeClassifier
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

object OpenCvCascadeUtil {

    /**
     * Copy raw resource to file and load CascadeClassifier (Generic)
     */
    fun loadCascade(context: Context, rawResId: Int, outFileName: String): CascadeClassifier? {
        return loadFaceCascade(context, rawResId, outFileName)
    }

    /**
     * Copy raw resource to file and load CascadeClassifier
     */
    fun loadFaceCascade(context: Context, rawResId: Int, outFileName: String): CascadeClassifier? {
        val cascadeDir = context.getDir("cascade", Context.MODE_PRIVATE)
        val outFile = File(cascadeDir, outFileName)

        try {
            // Check if file exists and has content
            if (!outFile.exists() || outFile.length() < 1024L) {
                val inputStream: InputStream = context.resources.openRawResource(rawResId)
                val outputStream = FileOutputStream(outFile)
                
                val buffer = ByteArray(4096)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                }
                inputStream.close()
                outputStream.close()
            }
            
            val classifier = CascadeClassifier(outFile.absolutePath)
            if (classifier.empty()) {
                return null
            }
            return classifier
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }
}

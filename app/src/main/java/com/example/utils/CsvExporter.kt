package com.example.utils

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.local.ExamResultEntity
import java.io.File
import java.io.FileWriter

object CsvExporter {
    fun exportAndShareResults(context: Context, results: List<ExamResultEntity>) {
        try {
            val file = File(context.cacheDir, "TestPlus_Sinav_Sonuclari.csv")
            val writer = FileWriter(file)

            // CSV Header
            writer.append("Sınav Başlığı,Sınav Tarihi,Öğrenci,Puan\n")

            for (result in results) {
                writer.append("\"${result.examTitle}\",")
                writer.append("\"${result.examDate}\",")
                writer.append("\"${result.studentIdentifier}\",")
                writer.append("${result.score}\n")
            }

            writer.flush()
            writer.close()

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Test Plus Sınav Raporu CSV")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val chooser = Intent.createChooser(intent, "Raporu Paylaş")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

package com.example.utils

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.example.data.Student
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.ZipInputStream

object StudentRosterImporter {

    fun importFromUri(context: Context, uri: Uri, defaultClassName: String = ""): Result<List<Student>> {
        return runCatching {
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
            val fileName = uri.lastPathSegment.orEmpty().lowercase(Locale.ROOT)
            val isXlsx = mime.contains("spreadsheetml") || fileName.endsWith(".xlsx")

            context.contentResolver.openInputStream(uri)?.use { stream ->
                val rows = if (isXlsx) {
                    readXlsxRows(stream)
                } else {
                    readDelimitedRows(stream)
                }
                mapRowsToStudents(rows, defaultClassName)
            } ?: emptyList()
        }
    }

    fun parsePastedText(rawText: String, defaultClassName: String = ""): List<Student> {
        val lines = rawText.lines().filter { it.isNotBlank() }
        val rows = lines.map { line -> splitCsvOrTsvLine(line) }
        return mapRowsToStudents(rows, defaultClassName)
    }

    fun mapRowsToStudents(rows: List<List<String>>, defaultClassName: String = ""): List<Student> {
        if (rows.isEmpty()) return emptyList()

        val firstRowLower = rows.first().map { it.lowercase(Locale("tr", "TR")) }
        val hasHeader = firstRowLower.any {
            it.contains("ad") || it.contains("isim") || it.contains("numara") || it.contains("no") || it.contains("öğrenci")
        }

        val dataRows = if (hasHeader) rows.drop(1) else rows
        var numColIdx = 0
        var nameColIdx = 1
        var classColIdx = 2

        if (hasHeader) {
            firstRowLower.forEachIndexed { idx, col ->
                when {
                    col.contains("no") || col.contains("numara") -> numColIdx = idx
                    col.contains("ad") || col.contains("isim") || col.contains("öğrenci") -> nameColIdx = idx
                    col.contains("sınıf") || col.contains("şube") -> classColIdx = idx
                }
            }
        }

        val result = mutableListOf<Student>()
        dataRows.forEach { cols ->
            val cleaned = cols.map { it.trim() }.filter { it.isNotEmpty() }
            if (cleaned.isEmpty()) return@forEach

            var studentNumber = cols.getOrNull(numColIdx)?.trim().orEmpty()
            var studentName = cols.getOrNull(nameColIdx)?.trim().orEmpty()
            var className = cols.getOrNull(classColIdx)?.trim().orEmpty()

            // Smart auto-detection when row has no standard header order
            if (!hasHeader && cols.size >= 2) {
                val c0 = cols[0].trim()
                val c1 = cols[1].trim()
                if (c0.all { it.isDigit() } && !c1.all { it.isDigit() }) {
                    studentNumber = c0
                    studentName = c1
                } else if (c1.all { it.isDigit() } && !c0.all { it.isDigit() }) {
                    studentName = c0
                    studentNumber = c1
                }
            }

            if (studentName.isBlank() && cleaned.size == 1) {
                studentName = cleaned.first()
            }
            if (studentNumber.isBlank()) {
                studentNumber = (1000 + result.size + 1).toString()
            }
            if (className.isBlank()) {
                className = defaultClassName.ifBlank { "-" }
            }

            if (studentName.isNotBlank()) {
                result.add(
                    Student(
                        name = studentName,
                        studentNumber = studentNumber,
                        className = className
                    )
                )
            }
        }
        return result
    }

    private fun readDelimitedRows(stream: InputStream): List<List<String>> {
        val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
        val rows = mutableListOf<List<String>>()
        reader.forEachLine { line ->
            val cleanLine = line.removePrefix("\uFEFF")
            if (cleanLine.isNotBlank()) {
                rows.add(splitCsvOrTsvLine(cleanLine))
            }
        }
        return rows
    }

    private fun splitCsvOrTsvLine(line: String): List<String> {
        val delimiter = when {
            line.contains(';') -> ';'
            line.contains('\t') -> '\t'
            else -> ','
        }
        return line.split(delimiter).map { it.trim().trim('"') }
    }

    private fun readXlsxRows(stream: InputStream): List<List<String>> {
        val sharedStrings = mutableListOf<String>()
        var sheetXmlBytes: ByteArray? = null

        ZipInputStream(stream).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (name == "xl/sharedStrings.xml") {
                    val bytes = zip.readBytes()
                    sharedStrings.addAll(parseSharedStrings(bytes))
                } else if (name == "xl/worksheets/sheet1.xml") {
                    sheetXmlBytes = zip.readBytes()
                }
                entry = zip.nextEntry
            }
        }

        val sheetBytes = sheetXmlBytes ?: return emptyList()
        return parseSheetXml(sheetBytes, sharedStrings)
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(xmlBytes.inputStream(), "UTF-8")
        var insideSi = false
        val sb = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "si") {
                        insideSi = true
                        sb.clear()
                    } else if (insideSi && parser.name == "t") {
                        sb.append(parser.nextText())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "si") {
                        list.add(sb.toString())
                        insideSi = false
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseSheetXml(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(xmlBytes.inputStream(), "UTF-8")

        var currentRow = mutableListOf<String>()
        var currentCellType: String? = null
        var currentCellRef: String? = null
        var insideRow = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> {
                            insideRow = true
                            currentRow = mutableListOf()
                        }
                        "c" -> {
                            currentCellType = parser.getAttributeValue(null, "t")
                            currentCellRef = parser.getAttributeValue(null, "r")
                        }
                        "v" -> {
                            if (insideRow) {
                                val rawVal = parser.nextText()
                                val cellValue = if (currentCellType == "s") {
                                    sharedStrings.getOrNull(rawVal.toIntOrNull() ?: -1) ?: rawVal
                                } else {
                                    rawVal
                                }
                                placeCellAtRef(currentRow, currentCellRef, cellValue)
                            }
                        }
                        "t" -> {
                            if (insideRow && currentCellType == "inlineStr") {
                                placeCellAtRef(currentRow, currentCellRef, parser.nextText())
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "row" && insideRow) {
                        if (currentRow.any { it.isNotBlank() }) {
                            rows.add(currentRow)
                        }
                        insideRow = false
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun placeCellAtRef(row: MutableList<String>, ref: String?, value: String) {
        if (ref.isNullOrBlank()) {
            row.add(value)
            return
        }
        val colLetters = ref.takeWhile { it.isLetter() }.uppercase(Locale.ROOT)
        var colIdx = 0
        for (ch in colLetters) {
            colIdx = colIdx * 26 + (ch - 'A' + 1)
        }
        val zeroBased = (colIdx - 1).coerceAtLeast(0)
        while (row.size <= zeroBased) {
            row.add("")
        }
        row[zeroBased] = value
    }
}

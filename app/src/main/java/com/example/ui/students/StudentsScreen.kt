package com.example.ui.students

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.Student
import com.example.data.TestRepository
import com.example.utils.StudentRosterImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentsScreen(
    userId: String,
    students: List<Student>,
    repository: TestRepository,
    onBack: (() -> Unit)? = null
) {
    if (onBack != null) {
        BackHandler { onBack() }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showAddDialog by remember { mutableStateOf(false) }
    var showBulkPasteDialog by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var studentNumber by remember { mutableStateOf("") }
    var className by remember { mutableStateOf("") }
    var bulkText by remember { mutableStateOf("") }
    var bulkDefaultClass by remember { mutableStateOf("10-A") }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    StudentRosterImporter.importFromUri(context, uri)
                }
                val parsed = res.getOrDefault(emptyList())
                if (parsed.isNotEmpty()) {
                    repository.addStudentsBatch(userId, parsed)
                    snackbarHostState.showSnackbar("${parsed.size} öğrenci dosyadan içe aktarıldı.")
                } else {
                    snackbarHostState.showSnackbar("Dosyadan öğrenci okunamadı. Örnek sütunlar: No, Ad Soyad, Sınıf")
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Öğrenci Listesi (${students.size})") },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Öğrenci Ekle")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Bulk Import Card (Excel / CSV / Paste)
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Toplu Öğrenci / Sınıf Listesi Aktarma",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "e-Okul Excel (.xlsx), CSV dosyasından yükleyin veya metin olarak yapıştırın.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    filePickerLauncher.launch(
                                        arrayOf(
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "text/plain",
                                            "*/*"
                                        )
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("import_students_file_button")
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Excel / CSV")
                            }
                            OutlinedButton(
                                onClick = { showBulkPasteDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("import_students_paste_button")
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Liste Yapıştır")
                            }
                        }
                    }
                }
            }

            if (students.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                            Text(
                                text = "Henüz öğrenci eklenmedi.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = { showAddDialog = true }) {
                                Text("Tek Öğrenci Ekle")
                            }
                        }
                    }
                }
            } else {
                items(students, key = { it.id }) { student ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = CardDefaults.outlinedCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = student.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "No: ${student.studentNumber} | Sınıf: ${student.className}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    repository.deleteStudent(userId, student.id)
                                }
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Öğrenciyi Sil",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showAddDialog) {
            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text("Yeni Öğrenci Ekle") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Öğrenci Adı Soyadı") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = studentNumber,
                            onValueChange = { studentNumber = it },
                            label = { Text("Öğrenci Numarası (örn. 1045)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = className,
                            onValueChange = { className = it },
                            label = { Text("Sınıf (örn. 10-A)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (name.isNotBlank() && studentNumber.isNotBlank()) {
                                scope.launch {
                                    val newStudent = Student(
                                        name = name.trim(),
                                        studentNumber = studentNumber.trim(),
                                        className = className.trim().ifBlank { "-" }
                                    )
                                    repository.addStudent(userId, newStudent)
                                    name = ""
                                    studentNumber = ""
                                    className = ""
                                    showAddDialog = false
                                }
                            }
                        }
                    ) {
                        Text("Öğrenciyi Kaydet")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddDialog = false }) {
                        Text("İptal")
                    }
                }
            )
        }

        if (showBulkPasteDialog) {
            AlertDialog(
                onDismissRequest = { showBulkPasteDialog = false },
                title = { Text("Toplu Öğrenci Listesi Yapıştır") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = bulkDefaultClass,
                            onValueChange = { bulkDefaultClass = it },
                            label = { Text("Varsayılan Sınıf") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = bulkText,
                            onValueChange = { bulkText = it },
                            label = { Text("Her satıra: Numara, Ad Soyad, Sınıf") },
                            placeholder = { Text("1041, Ahmet Yılmaz, 10-A\n1042, Zeynep Kaya, 10-A") },
                            minLines = 5,
                            maxLines = 8,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val parsed = StudentRosterImporter.parsePastedText(bulkText, bulkDefaultClass)
                            if (parsed.isNotEmpty()) {
                                scope.launch {
                                    repository.addStudentsBatch(userId, parsed)
                                    bulkText = ""
                                    showBulkPasteDialog = false
                                    snackbarHostState.showSnackbar("${parsed.size} öğrenci eklendi.")
                                }
                            }
                        }
                    ) {
                        Text("Listeyi İçe Aktar")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showBulkPasteDialog = false }) {
                        Text("İptal")
                    }
                }
            )
        }
    }
}

package com.crevatec.contactforge

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.crevatec.contactforge.data.backup.BackupManager
import com.crevatec.contactforge.data.contacts.ContactReader
import com.crevatec.contactforge.data.contacts.ContactWriter
import com.crevatec.contactforge.data.contacts.phoneKey
import com.crevatec.contactforge.data.models.Contact
import com.crevatec.contactforge.data.models.ContactSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { ContactListScreen() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactListScreen() {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED
        )
    }
    var contacts by remember { mutableStateOf<List<Contact>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<ContactSource?>(null) } // null = Editable

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted = it }

    LaunchedEffect(granted) {
        if (granted) contacts = ContactReader(context.contentResolver).readAll()
    }

    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    val stamp = remember { SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date()) }

    // ---- safety: delete/merge are blocked until a full backup is saved in this session ----
    var backedUp by remember { mutableStateOf(false) }

    suspend fun reload() {
        contacts = withContext(Dispatchers.IO) { ContactReader(context.contentResolver).readAll() }
    }

    val vcfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri ->
        if (uri != null) scope.launch {
            status = "Writing full backup..."
            status = try {
                val n = withContext(Dispatchers.IO) { BackupManager(context).writeVcf(uri) }
                backedUp = true
                "Full backup saved ($n contacts). Delete and Merge are now unlocked."
            } catch (e: Exception) { "Backup FAILED: ${e.message}" }
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) scope.launch {
            status = "Writing list..."
            status = try {
                val n = withContext(Dispatchers.IO) {
                    BackupManager(context).writeCsv(uri, contacts.filter { it.source != ContactSource.APP })
                }
                "CSV saved ($n contacts)"
            } catch (e: Exception) { "CSV FAILED: ${e.message}" }
        }
    }

    var writeGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS)
                == PackageManager.PERMISSION_GRANTED
        )
    }
    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { writeGranted = it }

    // rename
    var editing by remember { mutableStateOf<Contact?>(null) }
    var newName by remember { mutableStateOf("") }

    // selection / delete / merge
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showDelete by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }
    var mergeMaster by remember { mutableStateOf<Long?>(null) }
    var mergeName by remember { mutableStateOf("") }

    val counts = remember(contacts) { contacts.groupingBy { it.source }.eachCount() }
    val typeBreakdown = remember(contacts) {
        contacts.groupingBy { it.accountType ?: "(none / phone-local)" }
            .eachCount().toList().sortedByDescending { it.second }
    }

    val shown = remember(contacts, query, filter) {
        val q = query.trim()
        val qDigits = q.filter { it.isDigit() }
        contacts.filter { c ->
            (if (filter == null) c.source != ContactSource.APP else c.source == filter) &&
                (q.isEmpty() ||
                    c.name.contains(q, ignoreCase = true) ||
                    (qDigits.length >= 3 &&
                        c.phones.any { p -> p.filter { it.isDigit() }.contains(qDigits) }))
        }
    }
    val selectedContacts = remember(contacts, selected) { contacts.filter { it.rawId in selected } }

    // ---------------- RENAME DIALOG ----------------
    editing?.let { c ->
        val trimmed = newName.trim()
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Rename contact") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("New name") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Preview", style = MaterialTheme.typography.labelLarge)
                    Text("${c.name}  →  $trimmed")
                    Text(
                        c.phones.joinToString(", ").ifEmpty { "no number" },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = trimmed.isNotEmpty() && trimmed != c.name,
                    onClick = {
                        if (!writeGranted) {
                            writeLauncher.launch(Manifest.permission.WRITE_CONTACTS)
                        } else scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                ContactWriter(context.contentResolver).rename(c.rawId, trimmed)
                            }
                            if (ok) {
                                reload()
                                status = "Renamed: ${c.name} → $trimmed"
                            } else {
                                status = "Rename FAILED for ${c.name}"
                            }
                            editing = null
                        }
                    }
                ) { Text(if (writeGranted) "Confirm rename" else "Allow editing") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }

    // ---------------- DELETE DIALOG ----------------
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete ${selectedContacts.size} contacts?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    selectedContacts.take(10).forEach {
                        Text("• ${it.name}  (${it.source})", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (selectedContacts.size > 10) {
                        Text("…and ${selectedContacts.size - 10} more")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (backedUp) "Backup saved this session ✔"
                        else "Take a Full backup (.vcf) first. Delete is locked until you do.",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (backedUp) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = backedUp && selectedContacts.isNotEmpty(),
                    onClick = {
                        if (!writeGranted) {
                            writeLauncher.launch(Manifest.permission.WRITE_CONTACTS)
                        } else scope.launch {
                            val ids = selectedContacts.map { it.rawId }
                            val n = withContext(Dispatchers.IO) {
                                ContactWriter(context.contentResolver).delete(ids)
                            }
                            reload()
                            selected = emptySet()
                            showDelete = false
                            status = "Deleted $n of ${ids.size} contacts"
                        }
                    }
                ) { Text(if (writeGranted) "Delete" else "Allow editing") }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } }
        )
    }

    // ---------------- MERGE DIALOG ----------------
    if (showMerge) {
        val picked = selectedContacts
        val master = picked.firstOrNull { it.rawId == mergeMaster }
        val mergedPhones = picked
            .sortedByDescending { it.rawId == mergeMaster }
            .flatMap { it.phones }
            .distinctBy { phoneKey(it) }
        val finalName = mergeName.trim()
        AlertDialog(
            onDismissRequest = { showMerge = false },
            title = { Text("Merge ${picked.size} contacts") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("These are ONE person. Pick the contact to keep (Google only):",
                        style = MaterialTheme.typography.labelLarge)
                    picked.forEach { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = mergeMaster == c.rawId,
                                enabled = c.source == ContactSource.GOOGLE,
                                onClick = { mergeMaster = c.rawId }
                            )
                            Text(
                                "${c.name} (${c.source})",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = mergeName,
                        onValueChange = { mergeName = it },
                        label = { Text("Final name") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Result", style = MaterialTheme.typography.labelLarge)
                    Text(finalName.ifEmpty { "(enter a name)" })
                    mergedPhones.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Emails are copied too. The other ${picked.size - 1} contacts are deleted.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (backedUp) "Backup saved this session ✔"
                        else "Take a Full backup (.vcf) first. Merge is locked until you do.",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (backedUp) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = backedUp && master != null && finalName.isNotEmpty() && picked.size >= 2,
                    onClick = {
                        if (!writeGranted) {
                            writeLauncher.launch(Manifest.permission.WRITE_CONTACTS)
                        } else if (master != null) scope.launch {
                            val others = picked.filter { it.rawId != master.rawId }.map { it.rawId }
                            val ok = withContext(Dispatchers.IO) {
                                ContactWriter(context.contentResolver)
                                    .merge(master.rawId, others, finalName)
                            }
                            if (ok) {
                                reload()
                                status = "Merged ${picked.size} contacts into: $finalName"
                                selected = emptySet()
                            } else {
                                status = "Merge FAILED - nothing was changed"
                            }
                            showMerge = false
                        }
                    }
                ) { Text(if (writeGranted) "Confirm merge" else "Allow editing") }
            },
            dismissButton = { TextButton(onClick = { showMerge = false }) { Text("Cancel") } }
        )
    }

    // ---------------- MAIN SCREEN ----------------
    Scaffold { padding ->
        Column(Modifier.padding(padding).padding(16.dp)) {
            if (!granted) {
                Button(onClick = { launcher.launch(Manifest.permission.READ_CONTACTS) }) {
                    Text("Allow contact access")
                }
            } else {
                Text(
                    "${contacts.size - (counts[ContactSource.APP] ?: 0)} editable contacts " +
                        "(${contacts.size} records incl. app copies)",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    "Google ${counts[ContactSource.GOOGLE] ?: 0} · " +
                        "Phone ${counts[ContactSource.DEVICE] ?: 0} · " +
                        "SIM ${counts[ContactSource.SIM] ?: 0} · " +
                        "Apps ${counts[ContactSource.APP] ?: 0} (hidden) · " +
                        "Other ${counts[ContactSource.OTHER] ?: 0}",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(4.dp))
                Text("Account types:", style = MaterialTheme.typography.labelLarge)
                typeBreakdown.forEach { (t, n) ->
                    Text("$t : $n", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vcfLauncher.launch("contacts_backup_$stamp.vcf") }) {
                        Text("Full backup (.vcf)")
                    }
                    OutlinedButton(onClick = { csvLauncher.launch("contacts_list_$stamp.csv") }) {
                        Text("List (.csv)")
                    }
                }
                if (status.isNotEmpty()) {
                    Text(status, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.height(8.dp))

                if (selected.isNotEmpty()) {
                    Text("${selected.size} selected", style = MaterialTheme.typography.titleSmall)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showDelete = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) { Text("Delete (${selected.size})") }
                        Button(
                            enabled = selected.size >= 2,
                            onClick = {
                                val firstGoogle = selectedContacts
                                    .firstOrNull { it.source == ContactSource.GOOGLE }
                                if (firstGoogle == null) {
                                    status = "Select at least one Google contact to merge into"
                                } else {
                                    mergeMaster = firstGoogle.rawId
                                    mergeName = firstGoogle.name
                                    showMerge = true
                                }
                            }
                        ) { Text("Merge (${selected.size})") }
                        OutlinedButton(onClick = { selected = emptySet() }) { Text("Clear") }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search name or number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filter == null,
                        onClick = { filter = null },
                        label = { Text("Editable") }
                    )
                    listOf(
                        ContactSource.GOOGLE to "Google",
                        ContactSource.DEVICE to "Phone",
                        ContactSource.SIM to "SIM",
                        ContactSource.APP to "Apps",
                        ContactSource.OTHER to "Other"
                    ).forEach { (src, label) ->
                        FilterChip(
                            selected = filter == src,
                            onClick = { filter = if (filter == src) null else src },
                            label = { Text(label) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("Showing ${shown.size}", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Tick the box to select. Tap a name to rename (Google only).",
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(Modifier.height(4.dp))

                LazyColumn {
                    items(shown, key = { it.rawId }) { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (c.source != ContactSource.APP) {
                                Checkbox(
                                    checked = c.rawId in selected,
                                    onCheckedChange = { on ->
                                        selected = if (on) selected + c.rawId else selected - c.rawId
                                    }
                                )
                            }
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (c.source == ContactSource.GOOGLE) {
                                            editing = c
                                            newName = c.name
                                        } else {
                                            status = "Only Google contacts can be renamed for now"
                                        }
                                    }
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(c.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    c.phones.joinToString(", ").ifEmpty { "no number" },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    "${c.source} · ${c.accountType ?: "none"} · ${c.accountName ?: "-"}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

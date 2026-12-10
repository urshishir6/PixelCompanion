package com.pixel.companion.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pixel.companion.ui.viewmodel.PixelViewModel
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryAndTasksScreen(
    viewModel: PixelViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val memories by viewModel.memories.collectAsState()
    val messages by viewModel.recentMessages.collectAsState()
    val reminders by viewModel.reminders.collectAsState()
    val notesTodos by viewModel.notesAndTodos.collectAsState()
    val customCommands by viewModel.customCommands.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Memories", "Tasks & Notes", "Reminders", "Commands")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Memory & Productivity") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                val json = viewModel.exportMemoriesJson()
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_SUBJECT, "Pixel Companion Memory Export")
                                    putExtra(Intent.EXTRA_TEXT, json)
                                }
                                context.startActivity(Intent.createChooser(share, "Export Pixel Memory"))
                            }
                        }
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Export Memory JSON")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(label) }
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.clearConversationHistory() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Clear Chat History (${messages.size})")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.clearAllMemories() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Wipe All Memories")
                                }
                            }
                        }
                        if (memories.isEmpty()) {
                            item {
                                Text(
                                    "No saved long-term memories yet. Tell Pixel things like \"Remember that I prefer tea in the morning.\"",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(memories, key = { it.id }) { mem ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                mem.category.uppercase(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(mem.content, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        IconButton(onClick = { viewModel.deleteMemory(mem.id) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete memory")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    var newText by remember { mutableStateOf("") }
                    var isTodo by remember { mutableStateOf(true) }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = newText,
                                    onValueChange = { newText = it },
                                    label = { Text(if (isTodo) "New To-Do" else "New Note") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                Button(onClick = { isTodo = !isTodo }) {
                                    Text(if (isTodo) "To-Do" else "Note")
                                }
                                IconButton(
                                    onClick = {
                                        viewModel.addNoteOrTodo(isTodo, newText)
                                        newText = ""
                                    }
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Add")
                                }
                            }
                        }
                        items(notesTodos, key = { it.id }) { item ->
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (item.isTodo) {
                                        Checkbox(
                                            checked = item.isDone,
                                            onCheckedChange = { viewModel.toggleTodo(item.id, it) }
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            if (item.isTodo) "TO-DO" else "NOTE",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Text(item.content, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    IconButton(onClick = { viewModel.deleteNoteOrTodo(item) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    val fmt = remember { DateTimeFormatter.ofPattern("MMM d, h:mm a") }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (reminders.isEmpty()) {
                            item {
                                Text(
                                    "No reminders scheduled. Say \"Hey Pixel, remind me to study at 8 PM.\"",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(reminders, key = { it.id }) { rem ->
                                val timeText = Instant.ofEpochMilli(rem.triggerAtMillis)
                                    .atZone(ZoneId.systemDefault())
                                    .format(fmt)
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(rem.title, style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                "$timeText • ${if (rem.isCompleted) "Done" else "Scheduled"}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { viewModel.deleteReminder(rem.id) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Cancel reminder")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    var phrase by remember { mutableStateOf("") }
                    var payload by remember { mutableStateOf("spotify") }
                    var reply by remember { mutableStateOf("Opening Spotify!") }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Add Custom Voice Shortcut", style = MaterialTheme.typography.titleMedium)
                                    OutlinedTextField(
                                        value = phrase,
                                        onValueChange = { phrase = it },
                                        label = { Text("When I say (e.g. \"study mode\")") },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = payload,
                                        onValueChange = { payload = it },
                                        label = { Text("App to open (e.g. spotify, youtube, chrome)") },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = reply,
                                        onValueChange = { reply = it },
                                        label = { Text("Pixel says") },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true
                                    )
                                    Button(
                                        onClick = {
                                            viewModel.addCustomCommand(phrase, "OPEN_APP", payload, reply)
                                            phrase = ""
                                        }
                                    ) {
                                        Text("Save Custom Command")
                                    }
                                }
                            }
                        }
                        items(customCommands, key = { it.id }) { cmd ->
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("\"${cmd.triggerPhrase}\"", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "${cmd.actionType}: ${cmd.actionPayload} → \"${cmd.spokenResponse}\"",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    IconButton(onClick = { viewModel.deleteCustomCommand(cmd.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete command")
                                    }
                                }
                            }
                        }
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }
}

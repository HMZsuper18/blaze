package com.hamzah.blaze.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.hamzah.blaze.R
import com.hamzah.blaze.data.CollectionKind
import com.hamzah.blaze.data.CollectionsStore
import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaCollection
import com.hamzah.blaze.data.MediaType

@Composable
fun CollectionsScreen(
    collections: List<MediaCollection>,
    downloaded: List<DownloadedMedia>,
    assignments: Map<String, String>,
    onChanged: () -> Unit,
    onOpenCollection: (String) -> Unit
) {
    val context = LocalContext.current
    var showAdd by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<MediaCollection?>(null) }
    var deleteTarget by remember { mutableStateOf<MediaCollection?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 72.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Organize your media",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = { showAdd = true },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New")
                }
            }
        }

        items(collections, key = { it.id }) { collection ->
            val count = if (collection.kind == CollectionKind.UNCOMPLETED) {
                downloaded.count {
                    it.mediaType == MediaType.VIDEO && it.progress?.isResumable == true
                }
            } else {
                downloaded.count {
                    CollectionsStore.collectionFor(it, collections, assignments) == collection.id
                }
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenCollection(collection.id) },
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                shape = MaterialTheme.shapes.large
            ) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(collection.name, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            buildString {
                                append(
                                    when (collection.kind) {
                                        CollectionKind.SNAPTUBE -> "Default for Snaptube"
                                        CollectionKind.VIDEOS -> "Default for videos"
                                        CollectionKind.MUSIC -> "Default for audio"
                                        CollectionKind.CUSTOM -> "Custom collection"
                                        CollectionKind.UNCOMPLETED -> "Continue watching"
                                    }
                                )
                                append(" • ")
                                append(count)
                                append(if (count == 1) " item" else " items")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (collection.kind != CollectionKind.UNCOMPLETED) {
                        IconButton(onClick = { renameTarget = collection }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_edit),
                                contentDescription = "Rename",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { deleteTarget = collection }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Long-press a media card to select it, then move selected items to a collection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }

    if (showAdd) {
        NameDialog(
            title = "New collection",
            initial = "",
            confirm = "Create",
            onDismiss = { showAdd = false },
            onConfirm = { name ->
                val created = CollectionsStore.create(context, name, collections)
                if (created == null) {
                    false
                } else {
                    showAdd = false
                    onChanged()
                    true
                }
            }
        )
    }

    val rename = renameTarget
    if (rename != null) {
        NameDialog(
            title = "Rename collection",
            initial = rename.name,
            confirm = "Save",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                val updated = CollectionsStore.rename(context, rename.id, name, collections)
                if (updated == null) {
                    false
                } else {
                    renameTarget = null
                    onChanged()
                    true
                }
            }
        )
    }

    val delete = deleteTarget
    if (delete != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete “${delete.name}”?") },
            text = {
                Text(
                    "The collection is removed. Its media stays in Blaze and moves to its default collection or All."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        CollectionsStore.delete(context, delete.id)
                        deleteTarget = null
                        onChanged()
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Boolean
) {
    var name by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    singleLine = true,
                    label = { Text("Name") }
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (!onConfirm(name)) {
                        error = "That name is already used."
                    }
                }
            ) {
                Text(confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

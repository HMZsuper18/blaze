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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.hamzah.blaze.i18n.collectionName
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tr
import com.hamzah.blaze.i18n.trf
import com.hamzah.blaze.i18n.trItems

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
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    tr("Organize your media"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(onClick = { showAdd = true }) {
                    Text(tr("New"))
                }
            }
        }

        items(collections, key = { it.id }) { collection ->
            val count = CollectionsStore.itemCount(collection, downloaded, collections, assignments)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateItem()
                    .clickable { onOpenCollection(collection.id) },
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                shape = MaterialTheme.shapes.large
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        collectionName(collection.name, collection.kind.name),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        buildString {
                            append(
                                tr(
                                    when (collection.kind) {
                                        CollectionKind.SNAPTUBE -> "Default for Snaptube"
                                        CollectionKind.VIDEOS -> "Default for videos"
                                        CollectionKind.PHOTOS -> "Default for photos"
                                        CollectionKind.MUSIC -> "Default for audio"
                                        CollectionKind.CUSTOM -> "Custom collection"
                                        CollectionKind.UNCOMPLETED -> "Continue watching"
                                        CollectionKind.UNWATCHED -> "Not watched yet"
                                    }
                                )
                            )
                            append(" • ")
                            append(trItems(count))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (collection.kind != CollectionKind.UNCOMPLETED &&
                        collection.kind != CollectionKind.UNWATCHED
                    ) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { renameTarget = collection }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_edit),
                                    contentDescription = tr("Rename"),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(onClick = { deleteTarget = collection }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = tr("Delete"),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                tr("Long-press a media card to select it, then move selected items to a collection."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )
        }
    }

    if (showAdd) {
        NameDialog(
            title = tr("New collection"),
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
            title = tr("Rename collection"),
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
        val deleteName = collectionName(delete.name, delete.kind.name)
        BlazeAlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(trf("Delete “%s”?", deleteName)) },
            text = {
                Text(
                    tr("The collection is removed. Its media stays in Blaze and moves to its default collection or All.")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        CollectionsStore.delete(context, delete.id)
                        deleteTarget = null
                        onChanged()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(tr("Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(tr("Cancel"))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Boolean
) {
    val context = LocalContext.current
    val name = rememberTextFieldState(initial)
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(name.text) {
        if (error != null) error = null
    }

    BlazeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },

        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OutlinedTextField(
                    state = name,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = MaterialTheme.shapes.large,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    labelPosition = TextFieldLabelPosition.Cutout(
                        minimizedAlignment = Alignment.CenterHorizontally,
                        expandedAlignment = Alignment.CenterHorizontally
                    ),
                    label = { Text(tr("Name")) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (!onConfirm(name.text.toString())) {
                        error = t(context, "That name is already used.")
                    }
                }
            ) {
                Text(tr(confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Cancel"))
            }
        }
    )
}

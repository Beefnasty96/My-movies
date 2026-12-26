package com.marquee.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.marquee.app.app
import com.marquee.app.data.Links
import kotlinx.coroutines.launch

@Composable
fun AddDialog(text: String, onText: (String) -> Unit, say: (String) -> Unit, onClose: () -> Unit) {
    val app = LocalContext.current.app
    val url = remember(text) { Links.find(text) }

    // These outlive the dialog, which closes as soon as something is picked.
    fun import(work: suspend () -> Int) {
        app.scope.launch {
            val count = runCatching { work() }.getOrDefault(0)
            say(if (count == 0) "No new videos found" else "Added $count ${if (count == 1) "video" else "videos"}")
        }
        onClose()
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) import { app.repository.addFiles(uris) }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) import { app.repository.addFolder(tree) }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add a video") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    text, onText, Modifier.fillMaxWidth(),
                    label = { Text("YouTube or video file link") },
                    isError = text.isNotBlank() && url == null,
                    maxLines = 3,
                )
                Text(
                    if (url != null && Links.isYouTube(url)) {
                        "Saves as MP4. YouTube's terms only allow this for your own videos or ones you have permission to save."
                    } else {
                        "Use links to videos you have the right to download."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Already on this device", style = MaterialTheme.typography.titleSmall)
                OutlinedButton({ pickFolder.launch(null) }, Modifier.fillMaxWidth()) { Text("Choose a folder") }
                OutlinedButton({ pickFiles.launch(arrayOf("video/*")) }, Modifier.fillMaxWidth()) { Text("Choose files") }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val name = app.repository.addLink(url!!)
                    say("Downloading $name")
                    onClose()
                },
                enabled = url != null,
            ) { Text("Download") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

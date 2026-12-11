// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.core.FolderEntry
import io.github.amruthwo.slackr.core.Folders
import io.github.amruthwo.slackr.core.LibVideo
import io.github.amruthwo.slackr.party.Library
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * This phone's videos, kept between parties: add folders (their subfolders stay as folders) or single videos once,
 * then browse or search and tap to add to Up next. Nothing is copied or shared until it's added.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryTab(adder: QueueAdder, suggest: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lib by Library.state.collectAsState()
    var path by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var scanning by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var forgetting by remember { mutableStateOf<Pair<String, String>?>(null) } // (label, folder name or uri)
    val added = remember { mutableStateListOf<String>() }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            scanning = 0
            val n = runCatching { Library.addFolder(context, tree) { c -> scanning = c } }.getOrNull()
            scanning = null
            note = when (n) { null -> "Couldn't read that folder."; 0 -> "Nothing new there."; 1 -> "Added 1 file."; else -> "Added $n files." }
        }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { Library.addVideos(context, uris) }
    }
    fun queue(videos: List<LibVideo>) {
        adder.take(videos.map { Uri.parse(it.uri) })
        added += videos.map { it.uri }
        val verb = if (suggest) "Suggesting" else "Adding"
        note = if (videos.size == 1) "$verb ${videos[0].title}…" else "$verb ${videos.size} files…"
    }

    var pasting by remember { mutableStateOf(false) }
    val downloads by remember { io.github.amruthwo.slackr.share.Downloads.running(context) }.collectAsState(emptyList())
    if (pasting) PasteLinkDialog(onDismiss = { pasting = false }) { url ->
        pasting = false
        context.startActivity(io.github.amruthwo.slackr.share.ShareActivity.forLink(context, url))
    }

    BackHandler(enabled = path.isNotEmpty() && query.isBlank()) { path = Folders.parent(path) }

    val searching = query.isNotBlank()
    val (folders, videos) = remember(lib, path, query) {
        if (searching) emptyList<FolderEntry>() to Folders.search(lib.videos, query) else Folders.list(lib.videos, path)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { pickFolder.launch(null) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) {
                    Icon(Glyphs.Folder, null); Spacer(Modifier.width(6.dp)); FitText("Add a folder")
                }
                OutlinedButton(onClick = { pickFiles.launch(arrayOf("video/*", "audio/*")) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) {
                    Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); FitText("Add files")
                }
                if (lib.roots.isNotEmpty()) IconButton(onClick = {
                    scope.launch {
                        scanning = 0
                        val n = Library.refresh(context) { c -> scanning = c }
                        scanning = null
                        note = if (n == 0) "Up to date." else "Found $n new file${if (n == 1) "" else "s"}."
                    }
                }, enabled = scanning == null) { Icon(Icons.Rounded.Refresh, "Look for new files") }
            }
        }
        // Full build: a link from YouTube, Reddit and the rest, downloaded in the background.
        if (io.github.amruthwo.slackr.BuildConfig.LINK_DOWNLOADS) item {
            OutlinedButton(onClick = { pasting = true }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Icon(Glyphs.Download, null); Spacer(Modifier.width(6.dp)); FitText("Download from a link")
            }
        }
        items(downloads, key = { "dl:" + it.id }) { d -> DownloadRow(d) }
        if (lib.videos.isNotEmpty()) item {
            OutlinedTextField(
                query, { query = it }, singleLine = true, placeholder = { Text("Search your library") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        scanning?.let { n -> item { Text(if (n == 0) "Looking for videos and music…" else "Found $n so far…", color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        note?.let { n -> item { Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }

        if (!searching && path.isNotEmpty()) item {
            val all = remember(lib, path) { Folders.allIn(lib.videos, path) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { path = Folders.parent(path) }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Up a folder") }
                Text(path.replace("/", " › "), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                if (all.isNotEmpty()) TextButton(onClick = { queue(all) }) { Text("Add all ${all.size}") }
            }
        }

        if (lib.videos.isEmpty() && scanning == null) item {
            Text("Add a folder of videos or music (its subfolders stay as folders) or single files. They stay here for every party, " +
                "and nothing is shared until you add one to Up next.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
        }
        if (searching && videos.isEmpty()) item {
            Text("Nothing matches \"$query\".", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
        }

        items(folders, key = { "f:" + it.path }) { f ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(
                    onClick = { path = f.path },
                    onLongClick = { if (path.isEmpty()) forgetting = f.name to f.name },
                ).padding(vertical = 10.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Glyphs.Folder, null, tint = BrandColors.Yellow)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(io.github.amruthwo.slackr.core.countWords(f.videoCount, f.audioCount), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        items(videos, key = { "v:" + it.uri }) { v ->
            VideoRow(v, showFolder = searching, added = v.uri in added,
                onAdd = { queue(listOf(v)) },
                onLongPress = { if (v.folder.isEmpty()) forgetting = v.title to v.uri })
        }
    }

    forgetting?.let { (label, key) ->
        AlertDialog(
            onDismissRequest = { forgetting = null },
            title = { Text("Remove $label from the library?") },
            text = { Text("It stays on this phone; the library just stops listing it. Videos already in a party's queue keep playing.") },
            confirmButton = {
                TextButton(onClick = {
                    if (key.contains("://")) Library.removeVideo(key) else Library.removeFolder(context, key)
                    forgetting = null
                }) { Text("Remove", color = LocalSemantic.current.mod) }
            },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text("Keep") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoRow(v: LibVideo, showFolder: Boolean, added: Boolean, onAdd: () -> Unit, onLongPress: () -> Unit) {
    val context = LocalContext.current
    val thumb by produceState<android.graphics.Bitmap?>(null, v.uri) {
        value = withContext(Dispatchers.IO) { Library.thumbnail(context, v.uri) }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onAdd, onLongClick = onLongPress)
            .padding(vertical = 6.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(96.dp).height(54.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(v.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(
                v.folder.takeIf { showFolder && it.isNotEmpty() }?.replace("/", " › "),
                v.size.takeIf { it > 0 }?.let { android.text.format.Formatter.formatShortFileSize(context, it) },
            ).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        IconButton(onClick = onAdd) {
            if (added) Icon(Icons.Rounded.Check, "Added to Up next", tint = LocalSemantic.current.live)
            else Icon(Icons.Rounded.Add, "Add to Up next")
        }
    }
}

/** A link to download: whatever's on the clipboard, if it's a link, to start with. */
@Composable
private fun PasteLinkDialog(onDismiss: () -> Unit, onGo: (String) -> Unit) {
    val context = LocalContext.current
    var text by remember {
        val clip = (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
        mutableStateOf(io.github.amruthwo.slackr.share.LinkResolver.firstUrl(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()) ?: "")
    }
    val url = io.github.amruthwo.slackr.share.LinkResolver.firstUrl(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Download from a link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("YouTube, Reddit, Instagram, X, Vimeo and many more. It's saved to this phone and added to Up next.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text("https://…") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { url?.let(onGo) }, enabled = url != null) { Text("Next") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

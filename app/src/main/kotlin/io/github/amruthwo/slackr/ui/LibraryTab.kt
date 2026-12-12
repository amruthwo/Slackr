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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.LaunchedEffect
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
internal fun LibraryTab(adder: QueueAdder, suggest: Boolean = false, startSection: Int? = null) {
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

    // Sections, from the bar at the bottom: videos, music, podcasts (and audiobooks), and saved playlists.
    val counts = remember(lib) { IntArray(3).also { n -> lib.videos.forEach { n[section(it)]++ } } }
    var section by rememberSaveable { mutableStateOf(startSection ?: (0..2).firstOrNull { counts[it] > 0 } ?: 0) }
    val shown = remember(lib, section) { if (section == PLAYLISTS) emptyList() else lib.videos.filter { section(it) == section } }
    // Music: by album, artist or song (from the songs' tags), or by folder. Podcasts: shows found online, or a show's episodes.
    var musicMode by rememberSaveable { mutableStateOf(0) }
    var musicPick by rememberSaveable { mutableStateOf("") }
    var podcast by rememberSaveable { mutableStateOf("") }
    val shelf = section == MUSIC && musicMode != FOLDER_MODE && shown.isNotEmpty()
    BackHandler(enabled = musicPick.isNotEmpty()) { musicPick = "" }
    BackHandler(enabled = podcast.isNotEmpty()) { podcast = "" }
    val searching = query.isNotBlank()
    val (folders, videos) = remember(shown, path, query) {
        if (searching) emptyList<FolderEntry>() to Folders.search(shown, query) else Folders.list(shown, path)
    }

    Column(Modifier.fillMaxSize()) {
    if (section == PLAYLISTS) {
        SavedPlaylists(Modifier.weight(1f)) { entries -> adder.take(entries.map { Uri.parse(it.uri) }) }
    } else if (section == PODCASTS && podcast.isNotEmpty()) {
        PodcastPane(podcast, Modifier.weight(1f), onOpen = { podcast = it }, onBack = { podcast = "" }, onAdd = { uri -> adder.take(listOf(Uri.parse(uri))) })
    } else {
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        if (shown.isNotEmpty()) item {
            OutlinedTextField(
                query, { query = it }, singleLine = true, placeholder = { Text(when (section) { MUSIC -> "Search your music"; PODCASTS -> "Search podcasts and books"; else -> "Search your videos" }) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        scanning?.let { n -> item { Text(if (n == 0) "Looking for videos and music…" else "Found $n so far…", color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        note?.let { n -> item { Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }

        if (section == MUSIC && shown.isNotEmpty()) item {
            MusicModes(musicMode) { musicMode = it; musicPick = ""; path = "" }
            val tagging by io.github.amruthwo.slackr.party.MusicTags.progress.collectAsState()
            tagging?.let { (n, of) -> Text("Reading song info… $n of $of", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
        }
        if (shelf) musicItems(shown, musicMode, query, musicPick, { musicPick = it }, added) { queue(it) }
        if (section == PODCASTS && path.isEmpty() && !searching) podcastShows(shown.isNotEmpty()) { podcast = it }

        if (!shelf && !searching && path.isNotEmpty()) item {
            val all = remember(lib, path) { Folders.allIn(lib.videos, path) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { path = Folders.parent(path) }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Up a folder") }
                Text(path.replace("/", " › "), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                if (all.isNotEmpty()) TextButton(onClick = { queue(all) }) { Text("Add all ${all.size}") }
            }
        }

        if (lib.videos.isEmpty() && scanning == null && section != PODCASTS) item {
            Text("Add a folder of videos or music (its subfolders stay as folders) or single files. They stay here for every party, " +
                "and nothing is shared until you add one to Up next.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
        } else if (shown.isEmpty() && scanning == null) item {
            Text(when (section) {
                MUSIC -> "No music yet. Add a folder of songs, or files."
                PODCASTS -> "Episodes you download show here, and so does anything in a folder named Podcasts or Audiobooks."
                else -> "No videos yet. Add a folder of videos, or files."
            },
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
        }
        if (!shelf && searching && videos.isEmpty()) item {
            Text("Nothing matches \"$query\".", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
        }

        if (!shelf) items(folders, key = { "f:" + it.path }) { f ->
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
        if (!shelf) items(videos, key = { "v:" + it.uri }) { v ->
            VideoRow(v, showFolder = searching, added = v.uri in added,
                onAdd = { queue(listOf(v)) },
                onLongPress = { if (v.folder.isEmpty()) forgetting = v.title to v.uri })
        }
    }

    }
    TabGroup(
        listOf(
            TabEntry(Glyphs.Movie, "Videos", BrandColors.Blue),
            TabEntry(Glyphs.Music, "Music", BrandColors.Green),
            TabEntry(Glyphs.Mic, "Podcasts", BrandColors.Red),
            TabEntry(Glyphs.Playlist, "Playlists", BrandColors.Yellow),
        ),
        selected = section, onSelect = { section = it; path = ""; query = ""; musicPick = ""; podcast = "" },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    )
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

private const val FOLDER_MODE = 3
private const val MUSIC = 1
private const val PODCASTS = 2
private const val PLAYLISTS = 3

/** Which section of the Library a file goes in: videos, music, or podcasts (and audiobooks, by their folder's name). */
private fun section(v: LibVideo): Int {
    if (!v.audio) return 0
    val where = (v.folder + " " + Uri.decode(v.uri)).lowercase()
    return if ("podcast" in where || "audiobook" in where || "audio book" in where) PODCASTS else MUSIC
}

/** Playlists saved from Up next: tap Add for the lot; hold one to delete it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedPlaylists(modifier: Modifier, onAdd: (List<io.github.amruthwo.slackr.party.Playlists.Entry>) -> Unit) {
    val all by io.github.amruthwo.slackr.party.Playlists.all.collectAsState()
    var deleting by remember { mutableStateOf<io.github.amruthwo.slackr.party.Playlists.Saved?>(null) }
    val added = remember { mutableStateListOf<String>() }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (all.isEmpty()) item {
            Text("No playlists yet. In Up next, the save button next to Loop and Shuffle keeps the night's playlist here for another party.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
        }
        items(all, key = { it.id }) { p ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = {}, onLongClick = { deleting = p })
                    .padding(vertical = 8.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Glyphs.Playlist, null, tint = BrandColors.Yellow)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(io.github.amruthwo.slackr.core.countWords(p.entries.size, p.entries.count { it.audio }), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val done = p.id in added
                IconButton(onClick = { added += p.id; onAdd(p.entries) }, enabled = !done) {
                    Icon(if (done) Icons.Rounded.Check else Icons.Rounded.Add, if (done) "Added" else "Add ${p.name} to Up next")
                }
            }
        }
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${p.name}?") },
            text = { Text("Only the playlist goes; the files stay on this phone.") },
            confirmButton = { TextButton(onClick = { io.github.amruthwo.slackr.party.Playlists.delete(p.id); deleting = null }) { Text("Delete", color = LocalSemantic.current.mod) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
        )
    }
}

// ------------------------------------------------------------------ music: albums, artists, songs

@Composable
private fun MusicModes(mode: Int, onMode: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        listOf("Albums", "Artists", "Songs", "Folders").forEachIndexed { i, label ->
            androidx.compose.material3.FilterChip(selected = i == mode, onClick = { onMode(i) }, label = { Text(label, maxLines = 1) },
                modifier = Modifier.weight(1f))
        }
    }
}

/** Albums as a grid, artists, or songs; [pick] opens one album ("a:<key>") or artist ("r:<name>"). */
private fun androidx.compose.foundation.lazy.LazyListScope.musicItems(
    songs: List<LibVideo>, mode: Int, query: String, pick: String, onPick: (String) -> Unit, added: List<String>, queue: (List<LibVideo>) -> Unit,
) {
    val shelf = io.github.amruthwo.slackr.core.MusicShelf
    if (query.isNotBlank()) {
        val found = shelf.search(songs, query)
        if (found.isEmpty()) item { Text("Nothing matches \"$query\".", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
        items(found, key = { "s:" + it.uri }) { v -> SongRow(v, v.uri in added, showAlbum = true) { queue(listOf(v)) } }
        return
    }
    when {
        pick.startsWith("a:") -> {
            val album = shelf.albums(songs).firstOrNull { it.key == pick.removePrefix("a:") } ?: return
            item { PickHeader(album.title, album.artist, album.songs.first(), onBack = { onPick("") }) { queue(album.songs) } }
            items(album.songs, key = { "s:" + it.uri }) { v -> SongRow(v, v.uri in added, showAlbum = false, number = v.track) { queue(listOf(v)) } }
        }
        pick.startsWith("r:") -> {
            val artist = shelf.artists(songs).firstOrNull { it.name.lowercase() == pick.removePrefix("r:") } ?: return
            item { PickHeader(artist.name, io.github.amruthwo.slackr.core.countWords(artist.songs.size, artist.songs.size), artist.songs.first(),
                onBack = { onPick("") }) { queue(artist.albums.flatMap { it.songs } + artist.songs.filter { it.albumKey.isEmpty() }) } }
            albumGrid(artist.albums, onPick)
            val loose = artist.songs.filter { it.albumKey.isEmpty() }
            if (loose.isNotEmpty()) item { Text("Songs", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
            items(loose, key = { "s:" + it.uri }) { v -> SongRow(v, v.uri in added, showAlbum = false) { queue(listOf(v)) } }
        }
        mode == 0 -> {
            val albums = shelf.albums(songs)
            albumGrid(albums, onPick)
            val loose = songs.filter { it.albumKey.isEmpty() }.sortedWith(compareBy(io.github.amruthwo.slackr.core.NaturalOrder) { it.title })
            if (loose.isNotEmpty()) item { Text(if (albums.isEmpty()) "Songs" else "Not on an album", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
            items(loose, key = { "s:" + it.uri }) { v -> SongRow(v, v.uri in added, showAlbum = false) { queue(listOf(v)) } }
        }
        mode == 1 -> items(shelf.artists(songs), key = { "r:" + it.name.lowercase() }) { a -> ArtistRow(a) { onPick("r:" + a.name.lowercase()) } }
        else -> items(songs.sortedWith(compareBy(io.github.amruthwo.slackr.core.NaturalOrder) { it.title }), key = { "s:" + it.uri }) { v ->
            SongRow(v, v.uri in added, showAlbum = true) { queue(listOf(v)) }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.albumGrid(albums: List<io.github.amruthwo.slackr.core.MusicShelf.Album>, onPick: (String) -> Unit) {
    albums.chunked(3).forEachIndexed { r, row ->
        item(key = "ar:$r:" + row.first().key) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { a -> AlbumTile(a, Modifier.weight(1f)) { onPick("a:" + a.key) } }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun songArt(v: LibVideo): android.graphics.Bitmap? {
    val context = LocalContext.current
    val key = v.albumKey.ifEmpty { "song|" + v.uri }
    val b by produceState(io.github.amruthwo.slackr.party.MusicTags.cached(key), key, v.tagged) {
        if (value == null) value = io.github.amruthwo.slackr.party.MusicTags.art(context, key)
    }
    return b
}

@Composable
private fun AlbumTile(a: io.github.amruthwo.slackr.core.MusicShelf.Album, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).combinedClickableCompat(onClick).padding(bottom = 6.dp)) {
        ArtTile(songArt(a.songs.first()), RoundedCornerShape(12.dp), Modifier.fillMaxWidth().aspectRatio(1f), Glyphs.Music, BrandColors.Green)
        Text(a.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Text(a.artist, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtistRow(a: io.github.amruthwo.slackr.core.MusicShelf.Artist, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickableCompat(onClick).padding(vertical = 6.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ArtTile(songArt(a.albums.firstOrNull()?.songs?.first() ?: a.songs.first()), androidx.compose.foundation.shape.CircleShape, Modifier.size(48.dp), Glyphs.Music, BrandColors.Green)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(a.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val n = a.albums.size
            Text((if (n > 0) "$n album${if (n == 1) "" else "s"} · " else "") + io.github.amruthwo.slackr.core.countWords(a.songs.size, a.songs.size),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SongRow(v: LibVideo, added: Boolean, showAlbum: Boolean, number: Int = 0, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (number > 0 && !showAlbum) Text("$number", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.width(32.dp))
        else ArtTile(songArt(v), RoundedCornerShape(8.dp), Modifier.size(44.dp), Glyphs.Music, BrandColors.Green)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(v.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(v.artist.ifBlank { v.albumArtist }, if (showAlbum) v.album else "", duration(v.durationMs)).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onAdd, enabled = !added) { Icon(if (added) Icons.Rounded.Check else Icons.Rounded.Add, if (added) "Added" else "Add ${v.title} to Up next") }
    }
}

@Composable
private fun PickHeader(title: String, sub: String, artOf: LibVideo, onBack: () -> Unit, onAddAll: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        ArtTile(songArt(artOf), RoundedCornerShape(12.dp), Modifier.size(72.dp), Glyphs.Music, BrandColors.Green)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        TextButton(onClick = onAddAll) { Text("Add all") }
    }
}

private fun duration(ms: Long): String = if (ms <= 0) "" else (ms / 1000).let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

// ------------------------------------------------------------------ podcasts

/** In the Podcasts section's list: Find podcasts, and the shows subscribed to. */
private fun androidx.compose.foundation.lazy.LazyListScope.podcastShows(haveFiles: Boolean, onOpen: (String) -> Unit) {
    item {
        val online by io.github.amruthwo.slackr.Prefs.online.collectAsState()
        OutlinedButton(onClick = { onOpen(SEARCH) }, enabled = online, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Rounded.Search, null); Spacer(Modifier.width(6.dp)); FitText("Find podcasts")
        }
        if (!online) Text("Online features are off (Settings, Online), so podcasts can't be found or downloaded.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    item {
        val shows by io.github.amruthwo.slackr.share.Podcasts.shows.collectAsState()
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (shows.isNotEmpty()) Text("Your shows", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
            shows.forEach { s -> ShowRow(s) { onOpen(s.feedUrl) } }
            if (shows.isNotEmpty() && haveFiles) Text("On this phone", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

private const val SEARCH = "?"

@Composable
private fun ShowRow(s: io.github.amruthwo.slackr.core.PodcastShow, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickableCompat(onClick).padding(vertical = 6.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        WebArt(s.artwork, RoundedCornerShape(10.dp), Modifier.size(52.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (s.author.isNotEmpty()) Text(s.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** Searching for podcasts ([at] is SEARCH), or one show's episodes ([at] is its feed). */
@Composable
private fun PodcastPane(at: String, modifier: Modifier, onOpen: (String) -> Unit, onBack: () -> Unit, onAdd: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pods = io.github.amruthwo.slackr.share.Podcasts
    val subs by pods.shows.collectAsState()
    val downloaded by pods.downloaded.collectAsState()
    var note by remember(at) { mutableStateOf<String?>(null) }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (at == SEARCH) {
            item {
                var term by rememberSaveable { mutableStateOf("") }
                var busy by remember { mutableStateOf(false) }
                fun go() {
                    if (term.isBlank() || busy) return
                    busy = true; note = null
                    scope.launch {
                        runCatching { pods.search(context, term) }.fold(
                            { pods.lastFound = it; if (it.isEmpty()) note = "No podcasts found for \"$term\"." },
                            { note = it.message ?: "Couldn't search right now." })
                        busy = false
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    OutlinedTextField(term, { term = it }, singleLine = true, placeholder = { Text("Search podcasts") }, shape = RoundedCornerShape(24.dp),
                        leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.weight(1f),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { go() }))
                }
                if (busy) Text("Searching…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
                Text("Search by Apple Podcasts; episodes come from each show's own feed.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            }
            items(pods.lastFound, key = { "p:" + it.feedUrl }) { s ->
                val on = subs.any { it.feedUrl == s.feedUrl }
                ShowRow(s, trailing = {
                    TextButton(onClick = { if (on) pods.unsubscribe(s.feedUrl) else pods.subscribe(s) }) { Text(if (on) "Subscribed" else "Subscribe") }
                }) { onOpen(s.feedUrl) }
            }
            return@LazyColumn
        }
        val show = subs.firstOrNull { it.feedUrl == at } ?: pods.lastFound.firstOrNull { it.feedUrl == at }
        if (show == null) { item { TextButton(onClick = onBack) { Text("Back") } }; return@LazyColumn }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                WebArt(show.artwork, RoundedCornerShape(12.dp), Modifier.size(72.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(show.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (show.author.isNotEmpty()) Text(show.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            val on = subs.any { it.feedUrl == show.feedUrl }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                if (on) OutlinedButton(onClick = { pods.unsubscribe(show.feedUrl) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(44.dp)) { FitText("Unsubscribe") }
                else Button(onClick = { pods.subscribe(show) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(44.dp)) { FitText("Subscribe") }
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
        }
        item(key = "eps") {
            var eps by remember(at) { mutableStateOf(pods.cached(at)) }
            LaunchedEffect(at) {
                runCatching { pods.refresh(context, show) }.fold({ eps = it; note = if (it.isEmpty()) "No episodes in this feed." else null },
                    { if (eps.isEmpty()) note = it.message ?: "Couldn't read this show's feed." })
            }
            val getting = remember { mutableStateListOf<String>() }
            val inParty = io.github.amruthwo.slackr.party.Parties.party.collectAsState().value != null
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                eps.take(60).forEach { e ->
                    val have = downloaded[e.guid]
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(e.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val date = if (e.publishedMs > 0) java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(e.publishedMs)) else ""
                            Text(listOf(date, duration(e.durationMs)).filter { it.isNotEmpty() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        when {
                            have != null -> TextButton(onClick = { onAdd(have) }, enabled = inParty) { Text(if (inParty) "Add" else "Saved") }
                            e.guid in getting -> Text("Getting…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp))
                            else -> IconButton(onClick = {
                                val why = io.github.amruthwo.slackr.share.Net.blocked(context)
                                if (why != null && !io.github.amruthwo.slackr.Prefs.online.value) { note = why; return@IconButton }
                                if (why != null) note = why // queued: waits for Wi-Fi
                                getting += e.guid
                                pods.download(context, show, e, toParty = inParty)
                            }) { Icon(Glyphs.Download, "Download ${e.title}") }
                        }
                    }
                }
            }
        }
    }
}

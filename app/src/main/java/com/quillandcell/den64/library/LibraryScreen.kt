package com.quillandcell.den64.library

import android.net.Uri
import android.text.format.DateUtils
import com.quillandcell.den64.ui.launchSafely
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.den64.R
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.data.GameWithSettings

/**
 * The library: an adaptive grid (2 columns on a phone held upright, 4-8 on tablets,
 * foldables and landscape) of the player's own games. Tap = play, long-press or ⋮ = details.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(vm: LibraryViewModel, onPlay: (Long) -> Unit, onSettings: () -> Unit, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val listView by vm.listView.collectAsStateWithLifecycle()
    val askAboutCovers by vm.askAboutCovers.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var detailsFor by rememberSaveable { mutableStateOf<Long?>(null) }
    val snackbar = remember { SnackbarHostState() }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let { vm.addFolder(it) }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.openSingleFile(it, onPlay) }
    }

    LaunchedEffect(state.status.message) {
        state.status.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }
    BackHandler(enabled = searching) { searching = false; vm.setQuery("") }
    BackHandler(enabled = !searching && detailsFor == null, onBack = onBack)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Home")
                    }
                },
                title = {
                    if (searching) {
                        TextField(
                            value = state.filters.query,
                            onValueChange = vm::setQuery,
                            placeholder = { Text("Search your games") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("My library", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (searching) vm.setQuery("")
                        searching = !searching
                    }) {
                        Icon(painterResource(if (searching) R.drawable.ic_close else R.drawable.ic_search),
                            contentDescription = if (searching) "Close search" else "Search")
                    }
                    IconButton(onClick = { vm.setListView(!listView) }) {
                        Icon(
                            painterResource(if (listView) R.drawable.ic_grid_view else R.drawable.ic_view_list),
                            contentDescription = if (listView) "Show as grid" else "Show as list",
                        )
                    }
                    Box {
                        IconButton(onClick = { sortOpen = true }) {
                            Icon(painterResource(R.drawable.ic_sort), contentDescription = "Sort")
                        }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            SortOrder.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text((if (s == state.filters.sort) "✓ " else "    ") + s.label) },
                                    onClick = { vm.setSort(s); sortOpen = false },
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Add a ROM folder…") }, onClick = { menuOpen = false; folderPicker.launchSafely(null, context) })
                            DropdownMenuItem(text = { Text("Open a single file…") }, onClick = { menuOpen = false; filePicker.launchSafely(arrayOf("*/*"), context) })
                            DropdownMenuItem(
                                text = { Text((if (state.filters.favoritesOnly) "✓ " else "") + "Favourites only") },
                                onClick = { menuOpen = false; vm.toggleFavoritesOnly() },
                            )
                            DropdownMenuItem(text = { Text("Rescan folders") }, onClick = { menuOpen = false; vm.rescanAll() })
                            DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; onSettings() })
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            state.status.scanning?.let { p ->
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    "Scanning ${p.folder}… ${p.gamesFound} game${if (p.gamesFound == 1) "" else "s"} found",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (state.loaded && state.totalGames > 0 && !searching) RateCard(state.games)
            when {
                !state.loaded -> Unit
                state.totalGames == 0 -> EmptyLibrary(
                    hasFolders = state.folders.isNotEmpty(),
                    onAddFolder = { folderPicker.launchSafely(null, context) },
                    onOpenFile = { filePicker.launchSafely(arrayOf("*/*"), context) },
                )
                listView -> GameList(
                    games = state.games,
                    onPlay = { onPlay(it.id) },
                    onDetails = { detailsFor = it.id },
                    onFavorite = vm::toggleFavorite,
                    emptyMessage = if (state.filters.favoritesOnly) "No favourites yet: tap ☆ on a game" else "No games match",
                )
                else -> GameGrid(
                    games = state.games,
                    recent = if (state.filters.query.isBlank() && !state.filters.favoritesOnly) state.recent else emptyList(),
                    onPlay = { onPlay(it.id) },
                    onDetails = { detailsFor = it.id },
                    onFavorite = vm::toggleFavorite,
                    emptyMessage = if (state.filters.favoritesOnly) "No favourites yet: tap ☆ on a game" else "No games match",
                )
            }
        }
    }

    detailsFor?.let { id ->
        val item = state.games.firstOrNull { it.game.id == id } ?: state.recent.firstOrNull { it.game.id == id }
        if (item != null) {
            GameDetailSheet(item, vm, onPlay = { detailsFor = null; onPlay(id) }, onDismiss = { detailsFor = null })
        } else {
            LaunchedEffect(id) { detailsFor = null } // game vanished (folder removed)
        }
    }

    // One-time question, asked once there are games to show covers for. Default = Yes.
    if (askAboutCovers && state.loaded && state.totalGames > 0) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Download cover art?") },
            text = {
                Text("Download cover art for your games? Only game names are sent, to fetch images. " +
                    "No accounts or tracking. You can change this any time in Settings.")
            },
            confirmButton = { Button(onClick = { vm.answerCoverPrompt(true) }) { Text("Yes, download covers") } },
            dismissButton = { TextButton(onClick = { vm.answerCoverPrompt(false) }) { Text("No thanks") } },
        )
    }
}

/** List view: small cover, title, format and when it was last played. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameList(
    games: List<GameWithSettings>,
    onPlay: (Game) -> Unit,
    onDetails: (Game) -> Unit,
    onFavorite: (Game) -> Unit,
    emptyMessage: String,
) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (games.isEmpty()) {
            item { Text(emptyMessage, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp)) }
        }
        items(games, key = { it.game.id }) { g ->
            var focused by remember { mutableStateOf(false) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .controllerFriendly(onDetails = { onDetails(g.game) }) { focused = it }
                    .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier)
                    .combinedClickable(onClick = { onPlay(g.game) }, onLongClick = { onDetails(g.game) })
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GameCover(g.game, titleSize = 9, showBadge = false, modifier = Modifier.width(88.dp).aspectRatio(4f / 3f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(g.game.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall)
                    Text(listSubtitle(g.game), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onFavorite(g.game) }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painterResource(if (g.game.isFavorite) R.drawable.ic_star else R.drawable.ic_star_border),
                        contentDescription = if (g.game.isFavorite) "Unfavourite" else "Favourite",
                        tint = if (g.game.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onDetails(g.game) }, modifier = Modifier.size(36.dp)) {
                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Details")
                }
            }
        }
    }
}

/** "N64 · Z64 · Played 2 days ago" */
private fun listSubtitle(game: Game): String {
    val ext = game.fileName.substringAfterLast('.', "").uppercase().ifBlank { "ROM" }
    val format = if (game.zipEntry.isNotEmpty()) "${game.zipEntry.substringAfterLast('.', "").uppercase()} in ZIP" else ext
    val played = game.lastPlayedAt?.let {
        "Played " + DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
            .toString().replaceFirstChar { c -> c.lowercase() }
    } ?: "Not played yet"
    return "N64 · $format\n$played"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameGrid(
    games: List<GameWithSettings>,
    recent: List<GameWithSettings>,
    onPlay: (Game) -> Unit,
    onDetails: (Game) -> Unit,
    onFavorite: (Game) -> Unit,
    emptyMessage: String,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (recent.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Continue playing", style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recent, key = { "r" + it.game.id }) { g ->
                            var focused by remember { mutableStateOf(false) }
                            GameCover(
                                g.game, titleSize = 13,
                                modifier = Modifier.width(132.dp).aspectRatio(4f / 3f)
                                    .controllerFriendly(onDetails = { onDetails(g.game) }) { focused = it }
                                    .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier)
                                    .combinedClickable(onClick = { onPlay(g.game) }, onLongClick = { onDetails(g.game) }),
                            )
                        }
                    }
                    Text("All games", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        if (games.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(emptyMessage, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
            }
        }
        items(games, key = { it.game.id }) { g ->
            var focused by remember { mutableStateOf(false) }
            Column(
                Modifier
                    .controllerFriendly(onDetails = { onDetails(g.game) }) { focused = it }
                    .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else Modifier)
                    .combinedClickable(onClick = { onPlay(g.game) }, onLongClick = { onDetails(g.game) })
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                GameCover(g.game, modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        g.game.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onFavorite(g.game) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            painterResource(if (g.game.isFavorite) R.drawable.ic_star else R.drawable.ic_star_border),
                            contentDescription = if (g.game.isFavorite) "Unfavourite" else "Favourite",
                            tint = if (g.game.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDetails(g.game) }, modifier = Modifier.size(36.dp)) {
                        Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Details")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(hasFolders: Boolean, onAddFolder: () -> Unit, onOpenFile: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary)
            Text(
                if (hasFolders) "No games found in your folders yet" else "Add your games",
                style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
            )
            Text(
                "Point Den64 at the folder where you keep your own cartridge backups " +
                    "(.z64, .v64, .n64 or .zip). Den64 doesn't include or download any games, " +
                    "and your games and saves never leave your device.",
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onAddFolder, modifier = Modifier.fillMaxWidth()) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                Text("  Choose ROM folder")
            }
            OutlinedButton(onClick = onOpenFile, modifier = Modifier.fillMaxWidth()) { Text("Open a single file") }
        }
    }
}

/**
 * Handheld / gamepad friendliness for a game card: tracks focus (so a highlight can be
 * drawn) and opens the details sheet with Y, X or the Menu key, the controller equivalent
 * of a long-press. A selects and B goes back via Android's built-in gamepad fallbacks.
 */
private fun Modifier.controllerFriendly(onDetails: () -> Unit, onFocus: (Boolean) -> Unit): Modifier =
    this
        .onFocusChanged { onFocus(it.isFocused) }
        .onPreviewKeyEvent { e ->
            val detailsKey = e.key == Key.ButtonY || e.key == Key.ButtonX || e.key == Key.Menu
            if (detailsKey && e.type == KeyEventType.KeyUp) onDetails()
            detailsKey
        }


/**
 * "Enjoying Den64?": one gentle card in the library, never during play, after 30 minutes of
 * play in total. Rating or "No thanks" hides it for good; "Later" waits 3 more hours of play.
 * It only opens the Play Store page (no Google libraries: Den64 stays fully open source).
 */
@Composable
private fun RateCard(games: List<com.quillandcell.den64.data.GameWithSettings>) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { com.quillandcell.den64.data.AppSettings(context) }
    val played = games.sumOf { it.game.playTimeSeconds }
    var done by remember { mutableStateOf(settings.rateCardDone) }
    var after by remember { mutableStateOf(settings.rateCardAfterSeconds) }
    if (done || played < after) return
    androidx.compose.material3.Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            Text("Enjoying Den64?", style = MaterialTheme.typography.titleMedium)
            Text(
                "A quick rating on Google Play helps other players find it. Den64 won't ask again once you rate it or tap No thanks.",
                style = MaterialTheme.typography.bodyMedium,
            )
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                androidx.compose.material3.Button(onClick = {
                    settings.rateCardDone = true; done = true
                    openPlayPage(context)
                }) { Text("Rate on Google Play") }
                androidx.compose.material3.TextButton(onClick = {
                    val next = played + com.quillandcell.den64.data.AppSettings.RATE_LATER_SECONDS
                    settings.rateCardAfterSeconds = next; after = next
                }) { Text("Later") }
                androidx.compose.material3.TextButton(onClick = { settings.rateCardDone = true; done = true }) { Text("No thanks") }
            }
        }
    }
}

private fun openPlayPage(context: android.content.Context) {
    val id = "com.quillandcell.den64" // the Play version, also from the debug build
    val market = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("market://details?id=$id"))
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(market)
    } catch (e: android.content.ActivityNotFoundException) {
        runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=$id")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

package cloud.wafflecommons.pixelbrainreader.ui.main

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material3.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.ui.theme.NavBarClearance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import cloud.wafflecommons.pixelbrainreader.data.remote.model.GithubFileDto
import cloud.wafflecommons.pixelbrainreader.data.utils.parseJohnnyDecimal
import cloud.wafflecommons.pixelbrainreader.ui.components.ExpressiveBadge
import cloud.wafflecommons.pixelbrainreader.ui.components.Tone
import cloud.wafflecommons.pixelbrainreader.ui.components.segmentShape
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Description
import androidx.compose.foundation.lazy.itemsIndexed
import kotlinx.coroutines.launch

private enum class FileListState { Loading, Error, Empty, Content }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileListPane(
    files: List<GithubFileDto>,
    isLoading: Boolean,
    isRefreshing: Boolean,
    statusText: String? = null,
    searchQuery: String = "", // Added for Search Feedback
    error: String?,
    currentPath: String,
    showMenuIcon: Boolean,
    onFileClick: (GithubFileDto) -> Unit,
    onFolderClick: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onMenuClick: () -> Unit,
    onRefresh: () -> Unit,
    onCreateFile: () -> Unit,
    onRenameFile: (String, GithubFileDto) -> Unit,
    onDeleteFile: (GithubFileDto) -> Unit,
    onAnalyzeFolder: () -> Unit,
    onMoveFile: (GithubFileDto) -> Unit = {},
    /** "Ask this folder" in a folder's long-press menu (K2, 12.20); null where Chat can't be asked. */
    onAskFolder: ((String) -> Unit)? = null,
    /** The notes the last sync brought or changed, marked here with their folders (K3, D4). */
    changedBySync: Set<String> = emptySet()
) {
    val haptic = LocalHapticFeedback.current
    
    // Dialog States
    var showRenameDialog by remember { mutableStateOf<GithubFileDto?>(null) }
    // Rename Dialog
    if (showRenameDialog != null) {
        val file = showRenameDialog!!
        var newName by remember { mutableStateOf(file.name.removeSuffix(".md")) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = null },
            title = { Text("Rename or Move") },
            shape = MaterialTheme.shapes.extraLarge,
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = {
                            showRenameDialog = null
                            onMoveFile(file)
                        }, shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Move to another folder…")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        onRenameFile(newName, file)
                        showRenameDialog = null
                    }
                }, shapes = ButtonDefaults.shapes()) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = null }, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
            }
        )
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        // Content
        val listState = when {
            (isLoading || isRefreshing) && files.isEmpty() -> FileListState.Loading
            error != null && files.isEmpty() -> FileListState.Error
            files.isEmpty() -> FileListState.Empty
            else -> FileListState.Content
        }
        Crossfade(
            targetState = listState,
            label = "file_list_state",
            modifier = Modifier.fillMaxSize()
        ) { state ->
            when (state) {
                FileListState.Loading -> {
                    // Skeleton State
                    cloud.wafflecommons.pixelbrainreader.ui.components.SkeletonFileList()
                }
                FileListState.Error -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
             Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Error: $error",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onRefresh()
                }, shapes = ButtonDefaults.shapes(shape = CircleShape)) {
                    Text("Retry")
                }
            }
                    }
                }
                FileListState.Empty -> {
             if (searchQuery.isNotEmpty()) {
                 // NO RESULTS STATE
                 Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SearchOff, // "no results" reads clearer than a plain magnifier
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "No results found",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "No files match \"$searchQuery\".\nTry a different keyword.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
             } else {
                 // "Ready to Work" Empty State (Default)
                 Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Description, 
                        contentDescription = null, 
                        modifier = Modifier.size(80.dp),
                        tint = MaterialTheme.colorScheme.primaryContainer
                    )
                    Spacer(Modifier.height(24.dp))
                    Text(
                        "Ready to work",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Select a file from the list or create a new one to get started.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(32.dp))
                    Button(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onCreateFile()
                    }, shapes = ButtonDefaults.shapes(shape = CircleShape)) {
                        Icon(Icons.Default.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Create new file")
                    }
                }
             }
                }
                FileListState.Content -> {
            cloud.wafflecommons.pixelbrainreader.ui.components.PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    onRefresh()
                },
                statusText = statusText,
                modifier = Modifier.fillMaxSize()
            ) {
                val filteredFiles = remember(files, currentPath) { 
                    files.filter { it.name != "." && it.path != currentPath }
                }

                // 13.2: the Android 16 list, one segmented group (2 dp between the rows).
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = NavBarClearance),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Header: Analyze Folder (no AI on a read-only device)
                    if (!VaultWriteGate.readOnly) item(key = "analyze_btn") {
                        FilledTonalButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onAnalyzeFolder()
                            },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            ),
                            shapes = ButtonDefaults.shapes(shape = CircleShape)
                        ) {
                             Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(18.dp))
                             Spacer(Modifier.width(8.dp))
                             Text("Analyze Folder")
                        }
                    }

                    itemsIndexed(filteredFiles, key = { _, it -> it.path }) { index, file ->
                        val dismissState = rememberSwipeToDismissBoxState()
                        val swipeScope = rememberCoroutineScope()
                        val currentFile by rememberUpdatedState(file)
                        val currentOnDelete by rememberUpdatedState(onDeleteFile)
                        // One stable callback: SwipeToDismissBox restarts its effect when the lambda changes, which
                        // would rename or delete twice (13.6, SM2). The row slides back; the dialogs decide.
                        val onDismiss = remember(dismissState) {
                            { direction: SwipeToDismissBoxValue ->
                                when (direction) {
                                    // Rename (or move)
                                    SwipeToDismissBoxValue.StartToEnd -> showRenameDialog = currentFile
                                    // Delete: MainScreen asks first
                                    SwipeToDismissBoxValue.EndToStart -> currentOnDelete(currentFile)
                                    SwipeToDismissBoxValue.Settled -> Unit
                                }
                                swipeScope.launch { dismissState.reset() }
                                Unit
                            }
                        }

                        SwipeToDismissBox(
                            state = dismissState,
                            modifier = Modifier.animateItem(),
                            // A read-only device renames and deletes nothing; a second device only what it may write.
                            enableDismissFromStartToEnd = VaultWriteGate.allowsNote(file.path),
                            enableDismissFromEndToStart = VaultWriteGate.allowsNote(file.path),
                            onDismiss = onDismiss,
                            backgroundContent = {
                                // Key the affordance off the LIVE swipe direction, not targetValue.
                                // targetValue stays Settled until the (deliberately deep) trigger
                                // threshold is crossed, so it used to show the wrong (Edit) icon,
                                // left-aligned, during a delete swipe until you passed the trigger.
                                // dismissDirection reflects the drag sign immediately, so the right
                                // icon/colour/side appear from the first pixel — before the trigger.
                                val direction = dismissState.dismissDirection
                                val color by animateColorAsState(
                                    when (direction) {
                                        SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.primaryContainer
                                        SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.errorContainer
                                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                    label = "swipeBackground"
                                )
                                val icon = when (direction) {
                                    SwipeToDismissBoxValue.StartToEnd -> Icons.Default.Edit
                                    SwipeToDismissBoxValue.EndToStart -> Icons.Default.Delete
                                    else -> null
                                }
                                val alignment = when (direction) {
                                    SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                                    SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
                                    else -> Alignment.CenterStart
                                }
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .clip(MaterialTheme.shapes.large)
                                        .background(color)
                                        .padding(horizontal = 24.dp),
                                    contentAlignment = alignment
                                ) {
                                    if (icon != null) {
                                        Icon(
                                            icon,
                                            contentDescription = if (direction == SwipeToDismissBoxValue.EndToStart) "Delete" else "Rename",
                                            tint = if (direction == SwipeToDismissBoxValue.EndToStart) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        ) {
                            // A folder Chat may answer from has a long-press menu (K2, D5).
                            val askable = onAskFolder != null && file.type == "dir" &&
                                cloud.wafflecommons.pixelbrainreader.data.ai.ChatScope.allows(file.path, isFolder = true)
                            var folderMenu by remember { mutableStateOf(false) }
                            val synced = remember(changedBySync, file.path, file.type) {
                                file.path in changedBySync ||
                                    (file.type == "dir" && changedBySync.any { it.startsWith(file.path + "/") })
                            }
                            Box {
                                FileItemCard(
                                    file = file,
                                    changedBySync = synced,
                                    shape = segmentShape(index, filteredFiles.size),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (file.type == "dir") onFolderClick(file.path) else onFileClick(file)
                                    },
                                    onLongClick = if (askable) {
                                        {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            folderMenu = true
                                        }
                                    } else null
                                )
                                DropdownMenu(expanded = folderMenu, onDismissRequest = { folderMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Ask this folder") },
                                        leadingIcon = { Icon(Icons.Rounded.QuestionAnswer, contentDescription = null) },
                                        onClick = {
                                            folderMenu = false
                                            onAskFolder?.invoke(file.path)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
                }
            }
        }


    }
}

@Composable
fun FileItemCard(
    file: GithubFileDto,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    /** The last sync brought or changed it (K3): a dot after its name. */
    changedBySync: Boolean = false,
    /** Its segment's shape in the list (13.2, the Android 16 list). */
    shape: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.large
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 13.2: a folder wears an expressive shape in its own tone; a note a quieter one.
            if (file.type == "dir") {
                ExpressiveBadge(icon = Icons.Rounded.Folder, key = file.name, size = 44.dp)
            } else {
                ExpressiveBadge(
                    icon = Icons.Rounded.Description,
                    key = file.name,
                    size = 44.dp,
                    tone = Tone(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                val jdCategory = remember(file.name) { parseJohnnyDecimal(file.name)?.takeIf { it.isWorthABadge } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (jdCategory != null) {
                        Surface(
                            color = if (jdCategory.isPrivate) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            shape = CircleShape,
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
                            Text(
                                text = jdCategory.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (jdCategory.isPrivate) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (changedBySync) {
                        Box(
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .size(8.dp)
                                .background(MaterialTheme.colorScheme.tertiary, CircleShape)
                                .semantics { contentDescription = "Changed by the last sync" }
                        )
                    }
                }
                if (file.lastModified != null) {
                    val dateFormatted = remember(file.lastModified) {
                        java.text.SimpleDateFormat("MMM dd, yyyy", java.util.Locale.getDefault())
                            .format(java.util.Date(file.lastModified))
                    }
                    Text(
                        text = dateFormatted,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}



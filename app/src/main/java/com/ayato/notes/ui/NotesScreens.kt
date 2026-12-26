package com.ayato.notes.ui

import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ayato.notes.data.Note
import com.ayato.notes.data.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

internal enum class AppScreen { NOTES, SEARCH, EDITOR }

internal fun editorBackTarget(origin: AppScreen): AppScreen =
    if (origin == AppScreen.SEARCH) AppScreen.SEARCH else AppScreen.NOTES

internal fun editorBackLabel(origin: AppScreen): String =
    if (origin == AppScreen.SEARCH) "返回搜索结果" else "返回笔记列表"

internal fun noteOverflowLabel(title: String): String =
    "${title.ifBlank { "无标题笔记" }} 的笔记操作"

internal fun fabExpandedForScroll(
    previousIndex: Int,
    previousOffset: Int,
    currentIndex: Int,
    currentOffset: Int,
    currentlyExpanded: Boolean
): Boolean = when {
    currentIndex > previousIndex -> false
    currentIndex < previousIndex -> true
    currentOffset > previousOffset -> false
    currentOffset < previousOffset -> true
    else -> currentlyExpanded
}

@Composable
fun NotesRoot(repository: NotesRepository) {
    val notesViewModel: NotesViewModel = viewModel(factory = NotesViewModelFactory(repository))
    var currentScreen by rememberSaveable { mutableStateOf(AppScreen.NOTES) }
    var selectedNoteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editorOrigin by rememberSaveable { mutableStateOf(AppScreen.NOTES) }
    var editorSession by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val motionEnabled = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }.getOrDefault(true)
    }

    suspend fun showDeleteUndoSnackbar(deleted: Note) {
        val result = snackbarHostState.showSnackbar(
            message = "笔记已删除",
            actionLabel = "撤销",
            withDismissAction = true
        )
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
            notesViewModel.undoDelete(deleted) {
                scope.launch {
                    val retry = snackbarHostState.showSnackbar("撤销失败", actionLabel = "重试")
                    if (retry == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                        notesViewModel.undoDelete(deleted) {}
                    }
                }
            }
        }
    }

    val onDeleteFromList: (Note) -> Unit = { note ->
        scope.launch {
            try {
                showDeleteUndoSnackbar(notesViewModel.delete(note))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("删除失败，请重试")
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Crossfade(
            targetState = currentScreen,
            animationSpec = tween(durationMillis = if (motionEnabled) 160 else 0),
            label = "Ayato Notes page transition"
        ) { screen ->
            when (screen) {
                AppScreen.NOTES -> NotesListScreen(
                    viewModel = notesViewModel,
                    motionEnabled = motionEnabled,
                    onSearch = { currentScreen = AppScreen.SEARCH },
                    onCreate = {
                        editorOrigin = AppScreen.NOTES
                        selectedNoteId = null
                        editorSession += 1
                        currentScreen = AppScreen.EDITOR
                    },
                    onOpenNote = { id ->
                        editorOrigin = AppScreen.NOTES
                        selectedNoteId = id
                        editorSession += 1
                        currentScreen = AppScreen.EDITOR
                    },
                    onDeleteNote = onDeleteFromList
                )

                AppScreen.SEARCH -> SearchScreen(
                    viewModel = notesViewModel,
                    onDeleteNote = onDeleteFromList,
                    onBack = { currentScreen = AppScreen.NOTES },
                    onOpenNote = { id ->
                        editorOrigin = AppScreen.SEARCH
                        selectedNoteId = id
                        editorSession += 1
                        currentScreen = AppScreen.EDITOR
                    }
                )

                AppScreen.EDITOR -> {
                    val editorKey = "editor-$editorSession"
                    val editorViewModel: EditorViewModel = viewModel(
                        key = editorKey,
                        factory = EditorViewModelFactory(repository, selectedNoteId)
                    )
                    EditorScreen(
                        viewModel = editorViewModel,
                        backLabel = editorBackLabel(editorOrigin),
                        onNoteIdAvailable = { id -> selectedNoteId = id },
                        onBack = {
                            scope.launch {
                                if (editorViewModel.flush()) currentScreen = editorBackTarget(editorOrigin)
                            }
                        },
                        onDeleted = { deleted ->
                            currentScreen = AppScreen.NOTES
                            scope.launch { showDeleteUndoSnackbar(deleted) }
                        },
                        onDeleteFailed = {
                            scope.launch { snackbarHostState.showSnackbar("删除失败，请重试") }
                        }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
        )
    }

}

@Composable
private fun NotesListScreen(
    viewModel: NotesViewModel,
    motionEnabled: Boolean,
    onSearch: () -> Unit,
    onCreate: () -> Unit,
    onOpenNote: (Long) -> Unit,
    onDeleteNote: (Note) -> Unit
) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var fabExpanded by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var previousIndex = listState.firstVisibleItemIndex
        var previousOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                fabExpanded = fabExpandedForScroll(
                    previousIndex = previousIndex,
                    previousOffset = previousOffset,
                    currentIndex = index,
                    currentOffset = offset,
                    currentlyExpanded = fabExpanded
                )
                previousIndex = index
                previousOffset = offset
            }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("笔记", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(
                        onClick = onSearch,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "搜索笔记" }
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null)
                    }
                    Spacer(Modifier.width(8.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                expanded = true,
                onClick = onCreate,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = {
                    AnimatedVisibility(
                        visible = fabExpanded,
                        enter = if (motionEnabled) {
                            expandHorizontally(animationSpec = tween(180)) + fadeIn(animationSpec = tween(120))
                        } else EnterTransition.None,
                        exit = if (motionEnabled) {
                            shrinkHorizontally(animationSpec = tween(180)) + fadeOut(animationSpec = tween(90))
                        } else ExitTransition.None
                    ) { Text("新建笔记") }
                },
                modifier = Modifier
                    .animateContentSize(animationSpec = if (motionEnabled) tween(180) else androidx.compose.animation.core.snap())
                    .padding(end = 4.dp, bottom = 6.dp)
                    .semantics { contentDescription = "新建笔记" }
            )
        }
    ) { innerPadding ->
        if (notes.isEmpty()) {
            EmptyNotesState(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                onCreate = onCreate
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(notes, key = { it.id ?: 0L }) { note ->
                    NoteCard(
                        note = note,
                        onClick = { note.id?.let(onOpenNote) },
                        onDelete = { onDeleteNote(note) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyNotesState(modifier: Modifier = Modifier, onCreate: () -> Unit) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(92.dp).background(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.extraLarge
            ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Edit,
                contentDescription = null,
                modifier = Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
        Spacer(Modifier.height(24.dp))
        Text("从一条想法开始", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "把灵感、清单或随手记留在这里。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        FilledTonalButton(
            onClick = onCreate,
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("写一条笔记")
        }
    }
}

@Composable
private fun NoteCard(note: Note, onClick: () -> Unit, onDelete: () -> Unit) {
    var menuExpanded by remember(note.id) { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                Text(
                    text = note.title.ifBlank { "无标题笔记" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                val preview = note.body.replace('\n', ' ').trim()
                if (preview.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = DateUtils.getRelativeTimeSpanString(
                        note.updatedAt,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS
                    ).toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = noteOverflowLabel(note.title) }
                ) { Icon(Icons.Default.MoreVert, contentDescription = null) }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("删除") },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(
    viewModel: NotesViewModel,
    onBack: () -> Unit,
    onOpenNote: (Long) -> Unit,
    onDeleteNote: (Note) -> Unit
) {
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val results by viewModel.searchResults.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    BackHandler(onBack = onBack)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("搜索笔记", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 22.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onSearchQueryChanged,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    .semantics { contentDescription = "搜索标题或正文" },
                placeholder = { Text("搜索标题或内容") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { viewModel.clearSearch(); focusManager.clearFocus() },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "清除搜索" }
                        ) { Icon(Icons.Default.Close, contentDescription = null) }
                    }
                } else null,
                singleLine = true
            )

            when {
                query.isBlank() -> SearchHint(
                    title = "搜索你的笔记",
                    subtitle = "输入关键词，按标题或正文查找。",
                    modifier = Modifier.weight(1f)
                )
                results.isEmpty() -> Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("没有找到相关笔记", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text("试试其他关键词，或清除搜索。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = viewModel::clearSearch) { Text("清除搜索") }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(results, key = { it.id ?: 0L }) { note ->
                        NoteCard(
                            note = note,
                            onClick = { note.id?.let(onOpenNote) },
                            onDelete = { onDeleteNote(note) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHint(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EditorScreen(
    viewModel: EditorViewModel,
    backLabel: String,
    onNoteIdAvailable: (Long) -> Unit,
    onBack: () -> Unit,
    onDeleted: (Note) -> Unit,
    onDeleteFailed: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var menuExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(state.noteId) {
        state.noteId?.let(onNoteIdAvailable)
    }
    BackHandler(onBack = onBack)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = backLabel }
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                },
                title = { Text("笔记", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    SaveStatusLabel(status = state.saveStatus, isLoading = state.isLoading, onRetry = viewModel::retrySave)
                    if (state.noteId != null) {
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "更多选项" }
                            ) { Icon(Icons.Default.MoreVert, contentDescription = null) }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("删除笔记") },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        scope.launch {
                                            try {
                                                viewModel.deleteCurrent()?.let(onDeleted)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                onDeleteFailed()
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        if (state.loadFailed) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("无法打开这条笔记", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = onBack) { Text("返回") }
            }
        } else {
            val focusManager = LocalFocusManager.current
            Column(
                modifier = Modifier.fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp)
                    .padding(top = 8.dp, bottom = 28.dp)
            ) {
                TextField(
                    value = state.title,
                    onValueChange = viewModel::onTitleChanged,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 58.dp)
                        .semantics { contentDescription = "笔记标题" },
                    enabled = !state.isLoading,
                    placeholder = { Text("标题", style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp)) },
                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                    colors = editorTextFieldColors()
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Spacer(Modifier.height(8.dp))
                TextField(
                    value = state.body,
                    onValueChange = viewModel::onBodyChanged,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp)
                        .semantics { contentDescription = "笔记正文" },
                    enabled = !state.isLoading,
                    placeholder = { Text("写下你的想法…", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 16.sp,
                        lineHeight = 24.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    colors = editorTextFieldColors()
                )
            }
        }
    }
}

@Composable
private fun SaveStatusLabel(status: SaveStatus, isLoading: Boolean, onRetry: () -> Unit) {
    when {
        isLoading -> Text("正在打开…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        status == SaveStatus.SAVING -> Row(
            modifier = Modifier.padding(horizontal = 6.dp).semantics { contentDescription = "正在保存" },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(5.dp))
            Text("正在保存…", style = MaterialTheme.typography.labelMedium)
        }
        status == SaveStatus.FAILED -> TextButton(
            onClick = onRetry,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "保存失败，点击重试" }
        ) { Text("保存失败 · 重试", style = MaterialTheme.typography.labelMedium) }
        else -> Row(
            modifier = Modifier.padding(horizontal = 6.dp).semantics { contentDescription = "已保存" },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(5.dp))
            Text("已保存", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun editorTextFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    disabledTextColor = MaterialTheme.colorScheme.onSurface
)

package com.ayato.notes.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.ayato.notes.data.Note
import com.ayato.notes.data.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class NotesViewModel(private val repository: NotesRepository) : ViewModel() {
    val notes: StateFlow<List<Note>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _searchResults = MutableStateFlow<List<Note>>(emptyList())
    val searchResults: StateFlow<List<Note>> = _searchResults.asStateFlow()
    private var searchJob: Job? = null

    fun onSearchQueryChanged(value: String) {
        _searchQuery.value = value
        searchJob?.cancel()
        if (value.isBlank()) {
            _searchResults.value = emptyList()
            return
        }
        searchJob = viewModelScope.launchSafely {
            repository.search(value).collect { results ->
                if (_searchQuery.value == value) _searchResults.value = results
            }
        }
    }

    fun clearSearch() = onSearchQueryChanged("")

    suspend fun delete(note: Note): Note {
        val id = checkNotNull(note.id) { "Cannot delete a note without a persisted ID" }
        repository.deleteById(id)
        return note
    }

    fun undoDelete(note: Note, onFailure: () -> Unit) {
        viewModelScope.launchSafely {
            try {
                repository.upsert(note)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onFailure()
            }
        }
    }
}

enum class SaveStatus { SAVING, SAVED, FAILED }

data class EditorUiState(
    val noteId: Long? = null,
    val title: String = "",
    val body: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis(),
    val version: Long = 0,
    val savedVersion: Long = 0,
    val isLoading: Boolean = false,
    val loadFailed: Boolean = false,
    val saveStatus: SaveStatus = SaveStatus.SAVED
)

object EditorSavePolicy {
    fun shouldPersist(noteId: Long?, title: String, body: String): Boolean =
        noteId != null || title.isNotBlank() || body.isNotBlank()
}

class EditorViewModel(
    private val repository: NotesRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {
    internal companion object {
        const val NOTE_ID_STATE_KEY = "editor_note_id"
    }

    private val initialNoteId: Long? = savedStateHandle.get(NOTE_ID_STATE_KEY)
    private val _uiState = MutableStateFlow(
        EditorUiState(noteId = initialNoteId, isLoading = initialNoteId != null)
    )
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val saveMutex = Mutex()
    private var debounceJob: Job? = null

    init {
        if (initialNoteId != null) {
            viewModelScope.launchSafely {
                try {
                    val note = repository.getById(initialNoteId)
                    if (note == null) {
                        _uiState.value = _uiState.value.copy(isLoading = false, loadFailed = true)
                    } else {
                        _uiState.value = EditorUiState(
                            noteId = note.id,
                            title = note.title,
                            body = note.body,
                            updatedAt = note.updatedAt,
                            createdAt = note.createdAt,
                            isLoading = false,
                            saveStatus = SaveStatus.SAVED
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    _uiState.value = _uiState.value.copy(isLoading = false, loadFailed = true)
                }
            }
        }
    }

    fun onTitleChanged(value: String) {
        if (_uiState.value.isLoading || _uiState.value.loadFailed) return
        val current = _uiState.value
        _uiState.value = current.copy(title = value, version = current.version + 1, saveStatus = SaveStatus.SAVING)
        scheduleSave()
    }

    fun onBodyChanged(value: String) {
        if (_uiState.value.isLoading || _uiState.value.loadFailed) return
        val current = _uiState.value
        _uiState.value = current.copy(body = value, version = current.version + 1, saveStatus = SaveStatus.SAVING)
        scheduleSave()
    }

    private fun scheduleSave(delayMillis: Long = 400) {
        debounceJob?.cancel()
        debounceJob = viewModelScope.launchSafely {
            delay(delayMillis)
            saveCurrent()
        }
    }

    fun retrySave() {
        scheduleSave(delayMillis = 0)
    }

    suspend fun flush(): Boolean {
        debounceJob?.cancel()
        debounceJob?.join()
        return saveCurrent()
    }

    private suspend fun saveCurrent(): Boolean = saveMutex.withLock {
        val snapshot = _uiState.value
        if (snapshot.isLoading || snapshot.loadFailed) return@withLock false
        if (snapshot.version <= snapshot.savedVersion) return@withLock true

        if (!EditorSavePolicy.shouldPersist(snapshot.noteId, snapshot.title, snapshot.body)) {
            _uiState.value = snapshot.copy(savedVersion = snapshot.version, saveStatus = SaveStatus.SAVED)
            return@withLock true
        }

        _uiState.value = snapshot.copy(saveStatus = SaveStatus.SAVING)
        try {
            withContext(NonCancellable) {
                val now = System.currentTimeMillis()
                val saved = repository.upsert(
                    Note(
                        id = snapshot.noteId,
                        title = snapshot.title,
                        body = snapshot.body,
                        updatedAt = now,
                        createdAt = snapshot.createdAt
                    )
                )
                val savedId = checkNotNull(saved.id) { "Repository upsert must return a note ID" }
                savedStateHandle[NOTE_ID_STATE_KEY] = savedId
                _uiState.value = _uiState.value.copy(
                    noteId = savedId,
                    updatedAt = saved.updatedAt,
                    createdAt = saved.createdAt,
                    savedVersion = maxOf(_uiState.value.savedVersion, snapshot.version),
                    saveStatus = if (_uiState.value.version == snapshot.version) SaveStatus.SAVED else SaveStatus.SAVING
                )
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _uiState.value = _uiState.value.copy(saveStatus = SaveStatus.FAILED)
            false
        }
    }

    suspend fun deleteCurrent(): Note? {
        check(flush()) { "Pending changes could not be saved before deletion" }
        return saveMutex.withLock {
            val current = _uiState.value
            val id = current.noteId ?: return@withLock null
            val deleted = Note(
                id = id,
                title = current.title,
                body = current.body,
                updatedAt = current.updatedAt,
                createdAt = current.createdAt
            )
            withContext(NonCancellable) { repository.deleteById(id) }
            deleted
        }
    }
}

class NotesViewModelFactory(private val repository: NotesRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(NotesViewModel::class.java)) error("Unknown ViewModel: ${modelClass.name}")
        return NotesViewModel(repository) as T
    }
}

class EditorViewModelFactory(
    private val repository: NotesRepository,
    private val noteId: Long?
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val savedStateHandle = SavedStateHandle()
        noteId?.let { savedStateHandle[EditorViewModel.NOTE_ID_STATE_KEY] = it }
        return createEditor(modelClass, savedStateHandle)
    }

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val savedStateHandle = extras.createSavedStateHandle()
        if (savedStateHandle.get<Long>(EditorViewModel.NOTE_ID_STATE_KEY) == null && noteId != null) {
            savedStateHandle[EditorViewModel.NOTE_ID_STATE_KEY] = noteId
        }
        return createEditor(modelClass, savedStateHandle)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : ViewModel> createEditor(modelClass: Class<T>, savedStateHandle: SavedStateHandle): T {
        if (!modelClass.isAssignableFrom(EditorViewModel::class.java)) error("Unknown ViewModel: ${modelClass.name}")
        return EditorViewModel(repository, savedStateHandle) as T
    }
}

private fun CoroutineScope.launchSafely(block: suspend CoroutineScope.() -> Unit): Job =
    launch(context = Dispatchers.Main.immediate, block = block)

package com.ayato.notes.ui

import androidx.lifecycle.SavedStateHandle
import com.ayato.notes.data.Note
import com.ayato.notes.data.NotesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeNotesRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeNotesRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun firstInputIsDebouncedAndCreatesANote() = runTest(dispatcher) {
        val savedStateHandle = SavedStateHandle()
        val viewModel = EditorViewModel(repository, savedStateHandle)
        viewModel.onBodyChanged("First thought")

        advanceTimeBy(399)
        runCurrent()
        assertEquals(0, repository.writeCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, repository.writeCount)
        assertEquals("First thought", repository.notes.value.single().body)
        assertNotNull(viewModel.uiState.value.noteId)
        assertEquals(repository.notes.value.single().id, viewModel.uiState.value.noteId)
        assertEquals(repository.notes.value.single().id, savedStateHandle.get<Long>(EditorViewModel.NOTE_ID_STATE_KEY))
        assertEquals(SaveStatus.SAVED, viewModel.uiState.value.saveStatus)
    }

    @Test
    fun savedNewNoteIdRestoresTheExistingNote() = runTest(dispatcher) {
        val savedStateHandle = SavedStateHandle()
        val editor = EditorViewModel(repository, savedStateHandle)
        editor.onBodyChanged("Restored content")
        advanceTimeBy(400)
        runCurrent()

        val noteId = requireNotNull(savedStateHandle.get<Long>(EditorViewModel.NOTE_ID_STATE_KEY))
        val restoredEditor = EditorViewModel(
            repository,
            SavedStateHandle(mapOf(EditorViewModel.NOTE_ID_STATE_KEY to noteId))
        )
        advanceUntilIdle()

        assertEquals(noteId, restoredEditor.uiState.value.noteId)
        assertEquals("Restored content", restoredEditor.uiState.value.body)
    }

    @Test
    fun flushPersistsPendingEditImmediately() = runTest(dispatcher) {
        val viewModel = newEditor()
        viewModel.onTitleChanged("On the way out")

        assertTrue(viewModel.flush())
        assertEquals("On the way out", repository.notes.value.single().title)
        assertEquals(SaveStatus.SAVED, viewModel.uiState.value.saveStatus)
    }

    @Test
    fun failedSaveCanBeRetried() = runTest(dispatcher) {
        val viewModel = newEditor()
        repository.failWrites = 1
        viewModel.onBodyChanged("Retry me")
        advanceTimeBy(400)
        runCurrent()

        assertEquals(SaveStatus.FAILED, viewModel.uiState.value.saveStatus)
        assertEquals(0, repository.notes.value.size)

        viewModel.retrySave()
        advanceUntilIdle()
        assertEquals(1, repository.notes.value.size)
        assertEquals(SaveStatus.SAVED, viewModel.uiState.value.saveStatus)
    }

    @Test
    fun untouchedBlankDraftFlushesWithoutWriting() = runTest(dispatcher) {
        val viewModel = newEditor()

        assertTrue(viewModel.flush())
        assertEquals(0, repository.writeCount)
        assertFalse(EditorSavePolicy.shouldPersist(null, "", "  \n"))
    }

    @Test
    fun deletingAndUndoingRestoresTheEditedNote() = runTest(dispatcher) {
        val original = Note(id = 7L, title = "Draft", body = "Before", updatedAt = 10L, createdAt = 1L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 7L)
        advanceUntilIdle()

        editor.onBodyChanged("After")
        val deleted = editor.deleteCurrent() ?: error("Expected the note to be deleted")
        assertEquals(editor.uiState.value.updatedAt, deleted.updatedAt)
        assertTrue(repository.notes.value.isEmpty())

        val notesViewModel = NotesViewModel(repository)
        notesViewModel.undoDelete(deleted) { error("Undo should succeed") }
        advanceUntilIdle()
        assertEquals("After", repository.notes.value.single().body)
        assertEquals(deleted.updatedAt, repository.notes.value.single().updatedAt)
    }

    @Test
    fun deletingAndUndoingUneditedNotePreservesOriginalUpdatedAt() = runTest(dispatcher) {
        val original = Note(id = 7L, title = "Old note", body = "Unchanged", updatedAt = 10L, createdAt = 1L)
        repository.notes.value = listOf(original)
        val editor = newEditor(initialNoteId = 7L)
        advanceUntilIdle()

        val deleted = editor.deleteCurrent() ?: error("Expected the note to be deleted")
        assertEquals(original.updatedAt, deleted.updatedAt)

        val notesViewModel = NotesViewModel(repository)
        notesViewModel.undoDelete(deleted) { error("Undo should succeed") }
        advanceUntilIdle()
        assertEquals(original.updatedAt, repository.notes.value.single().updatedAt)
    }

    @Test
    fun deletingFromListReturnsSnapshotThatCanBeUndone() = runTest(dispatcher) {
        val original = Note(id = 9L, title = "List note", body = "Keep this", updatedAt = 50L, createdAt = 2L)
        repository.notes.value = listOf(original)
        val notesViewModel = NotesViewModel(repository)

        val deleted = notesViewModel.delete(original)

        assertEquals(original, deleted)
        assertTrue(repository.notes.value.isEmpty())
        notesViewModel.undoDelete(deleted) { error("Undo should succeed") }
        advanceUntilIdle()
        assertEquals(listOf(original), repository.notes.value)
    }

    private fun newEditor(initialNoteId: Long? = null): EditorViewModel {
        val handle = SavedStateHandle()
        initialNoteId?.let { handle[EditorViewModel.NOTE_ID_STATE_KEY] = it }
        return EditorViewModel(repository, handle)
    }

    private class FakeNotesRepository : NotesRepository {
        val notes = MutableStateFlow<List<Note>>(emptyList())
        var writeCount: Int = 0
        var failWrites: Int = 0
        private var nextId = 1L

        override fun observeAll(): Flow<List<Note>> = notes

        override fun search(term: String): Flow<List<Note>> = notes.map { rows ->
            rows.filter { it.title.contains(term, ignoreCase = true) || it.body.contains(term, ignoreCase = true) }
        }

        override suspend fun getById(id: Long): Note? = notes.value.firstOrNull { it.id == id }

        override suspend fun upsert(note: Note): Note {
            writeCount += 1
            if (failWrites > 0) {
                failWrites -= 1
                error("Simulated local database failure")
            }
            val saved = note.copy(id = note.id ?: nextId++)
            notes.value = notes.value.filterNot { it.id == saved.id } + saved
            return saved
        }

        override suspend fun deleteById(id: Long) {
            notes.value = notes.value.filterNot { it.id == id }
        }
    }
}

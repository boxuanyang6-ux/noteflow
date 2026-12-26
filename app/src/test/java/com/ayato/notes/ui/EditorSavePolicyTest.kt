package com.ayato.notes.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSavePolicyTest {
    @Test
    fun emptyNewDraftDoesNotNeedPersistence() {
        assertFalse(EditorSavePolicy.shouldPersist(noteId = null, title = "", body = "  \n"))
    }

    @Test
    fun firstNonWhitespaceInputCreatesDraft() {
        assertTrue(EditorSavePolicy.shouldPersist(noteId = null, title = "  ", body = "hello"))
        assertTrue(EditorSavePolicy.shouldPersist(noteId = null, title = "Idea", body = ""))
    }

    @Test
    fun existingNoteCanPersistAnEmptyEdit() {
        assertTrue(EditorSavePolicy.shouldPersist(noteId = 4L, title = "", body = ""))
    }
}

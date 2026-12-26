package com.ayato.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesListBehaviorTest {
    @Test
    fun overflowButtonLabelNamesItsNoteAndFallsBackForBlankTitle() {
        assertEquals("旅行 的笔记操作", noteOverflowLabel("旅行"))
        assertEquals("购物 的笔记操作", noteOverflowLabel("购物"))
        assertEquals("无标题笔记 的笔记操作", noteOverflowLabel(""))
        assertEquals("无标题笔记 的笔记操作", noteOverflowLabel("   "))
    }

    @Test
    fun scrollingDownCollapsesTheNewNoteFab() {
        assertFalse(
            fabExpandedForScroll(
                previousIndex = 0,
                previousOffset = 0,
                currentIndex = 0,
                currentOffset = 24,
                currentlyExpanded = true
            )
        )
    }

    @Test
    fun scrollingUpExpandsTheNewNoteFab() {
        assertTrue(
            fabExpandedForScroll(
                previousIndex = 2,
                previousOffset = 24,
                currentIndex = 1,
                currentOffset = 12,
                currentlyExpanded = false
            )
        )
    }
}

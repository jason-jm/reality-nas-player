package com.therealityteam.videoplayer

import com.therealityteam.videoplayer.ui.library.FolderTree
import com.therealityteam.videoplayer.ui.library.LibraryNavState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryNavStateTest {
    private val path = FolderTree.Path("smb", listOf("Movies", "Travel", "Season-01"))

    @Test fun `only the same folder and search can restore the saved row and pixel offset`() {
        val nav = LibraryNavState()
        nav.saveFolderScroll(path, "", 18, 37)
        assertEquals(LibraryNavState.FolderScroll(path, "", 18, 37), nav.folderScrollFor(path.copy(), ""))
        assertNull(nav.folderScrollFor(path.copy(sourceId = "webdav"), ""))
        assertNull(nav.folderScrollFor(path.parent, ""))
        assertNull(nav.folderScrollFor(path.parent!!.child("Season-02"), ""))
        assertNull(nav.folderScrollFor(path, "Valley"))
        nav.saveFolderScroll(path, "Valley", 4, 11)
        assertNull(nav.folderScrollFor(path, ""))
        assertEquals(11, nav.folderScrollFor(path, "Valley")?.offset)
    }

    @Test fun `a restored path goes up one level at a time to the source list`() {
        val nav = LibraryNavState().apply { foldersOpen = true; folderPath = path }
        val parents = generateSequence(nav.folderPath) { it.parent }.toList()
        assertEquals(listOf("Season-01", "Travel", "Movies", null), parents.map { it.segments.lastOrNull() })
        assertEquals(FolderTree.Path("smb"), parents.last())
        assertNull(parents.last().parent)
    }

    @Test fun `folder navigation is confined to one library session`() {
        val previous = LibraryNavState()
        previous.foldersOpen = true
        previous.folderPath = path
        previous.saveFolderScroll(path, "", 12, 45)
        val fresh = LibraryNavState()
        assertFalse(fresh.foldersOpen)
        assertNull(fresh.folderPath)
        assertNull(fresh.folderScrollFor(path, ""))
    }
}

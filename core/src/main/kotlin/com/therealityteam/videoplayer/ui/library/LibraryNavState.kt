package com.therealityteam.videoplayer.ui.library

/**
 * Library navigation + scroll state that must outlive the library window being closed and
 * reopened (e.g. when a video plays in its own window). Held in the long-lived session scope,
 * not in composition, so returning from the player restores the detail page the user was on and
 * both the poster-wall and detail-list scroll positions — instead of snapping back to the top.
 */
class LibraryNavState {
    var view: LibSection = LibSection.ALL
    var query: String = ""
    var sort: LibSort = LibSort.RECENT
    var filter: WallFilter = WallFilter()
    var selectedKey: String? = null

    // The library window is destroyed during playback. Keep the folder tab and the full
    // source-relative path in this session, just like the selected card on the wall.
    var foldersOpen: Boolean = false
    var folderPath: FolderTree.Path? = null

    // A search has a different ordering from the directory behind it.
    data class FolderScroll(val path: FolderTree.Path?, val query: String, val index: Int, val offset: Int)
    private var folderScroll: FolderScroll? = null

    fun folderScrollFor(path: FolderTree.Path?, query: String): FolderScroll? =
        folderScroll?.takeIf { it.path == path && it.query == query }

    fun saveFolderScroll(path: FolderTree.Path?, query: String, index: Int, offset: Int) {
        folderScroll = FolderScroll(path, query, index, offset)
    }

    // Null until the first window chooses a landing page. Direct catalogues stay on All.
    var featuredOpen: Boolean? = null
    var featuredKey: String? = null
    var featuredSettings: FeaturedSettings? = null
    var featuredIndex: Int = 0
    var featuredOffset: Int = 0

    // Poster-wall scroll.
    var gridIndex: Int = 0
    var gridOffset: Int = 0

    // Detail episode/file-list scroll, tied to the group it belongs to so a *different* title
    // opens at the top while the one we played from is restored.
    var detailKey: String? = null
    var detailIndex: Int = 0
    var detailOffset: Int = 0
}

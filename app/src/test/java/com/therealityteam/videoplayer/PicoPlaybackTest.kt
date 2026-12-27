package com.therealityteam.videoplayer

import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.data.repository.AppSettings
import com.therealityteam.videoplayer.platform.PicoStreamService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PicoPlaybackTest {
    private fun supports(path: String, type: SourceType? = null): Boolean {
        val media = MediaItem("id", "test", path, path.substringAfterLast('/'), title = "Film")
        val source = type?.let { MediaSourceConfig("test", it, "Test", path) }
        return PicoStreamService.supports(media, source)
    }

    @Test fun handoffIsOptInAndLeavesTheEnginePreferenceAlone() {
        val prefs = AppSettings()
        assertFalse(prefs.preferPicoPlayer)
        assertTrue(prefs.copy(preferPicoPlayer = true).useExoEngine == prefs.useExoEngine)
    }

    @Test fun fileAndShareVideosCanUseThePlayer() {
        assertTrue(supports("/Movies/clip.mp4"))
        assertTrue(supports("content://media/video/4"))
        assertTrue(supports("smb://nas/demo/movie.mkv", SourceType.SMB))
        assertTrue(supports("https://nas.invalid/film.mp4", SourceType.WEBDAV))
    }

    @Test fun keepDiscsPlaylistsAndServerLibrariesInApp() {
        assertFalse(supports("smb://nas/videos/disc.ISO", SourceType.SMB))
        assertFalse(supports("smb://nas/videos/disc.iso#/clip.mov", SourceType.SMB))
        assertFalse(supports("/Movies/Film/BDMV/STREAM/00001.m2ts"))
        assertFalse(supports("/Movies/Film/VIDEO_TS/VTS_01_1.VOB"))
        assertFalse(supports("https://nas.invalid/film.m3u8?x=1", SourceType.WEBDAV))
        assertFalse(supports("smb://nas/segment.mpd", SourceType.SMB))
        assertFalse(supports("https://nas.invalid/play.mp4", SourceType.JELLYFIN))
        assertFalse(supports("smb://nas/film.mkv", SourceType.EMBY))
        assertFalse(supports("https://nas.invalid/play.mp4", SourceType.PLEX))
    }
}

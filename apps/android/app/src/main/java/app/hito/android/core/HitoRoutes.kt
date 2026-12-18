package app.hito.android.core

import app.hito.kit.api.Page
import app.hito.kit.catalog.ArtistGroup
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.ReleaseGroup
import app.hito.kit.library.Album
import app.hito.kit.library.Artist
import app.hito.kit.library.Genre
import app.hito.kit.library.Library
import app.hito.kit.library.Track
import app.hito.kit.media.Podcasts
import app.hito.kit.playback.PlayerRoute
import app.hito.kit.plugins.PluginConnection

enum class HitoTab(val label: String, val icon: String) {
    Home("Home", "home"),
    Search("Search", "search"),
    Discover("Discover", "discover"),
    Library("Library", "library"),
    Plugins("Plugins", "plugins")
}

enum class SettingsPage(val title: String) {
    Root("Settings"),
    Profile("Profile"),
    Privacy("Privacy & lock"),
    Music("Music"),
    Playback("Playback"),
    Accounts("Accounts"),
    About("About")
}

sealed interface TrackList {
    data object Liked : TrackList
    data class ArtistTracks(val artist: Artist) : TrackList

    val title: String
        get() = when (this) {
            Liked -> "Liked tracks"
            is ArtistTracks -> artist.name
        }

    val empty: String
        get() = when (this) {
            Liked -> "Tracks you like show up here."
            is ArtistTracks -> "No tracks by this artist in your library."
        }

    suspend fun page(library: Library, offset: Int): Page<Track> = when (this) {
        Liked -> library.tracks(offset = offset, liked = true)
        is ArtistTracks -> library.tracks(offset = offset, artist = artist.id)
    }
}

data class CatalogRelease(
    val group: ArtistGroup,
    val release: ReleaseGroup
)

data class PlaylistEditing(
    val playlist: Playlist
)

data class AudiobookRoute(
    val playlist: Playlist
)

sealed interface HitoRoute {
    data class AlbumDetail(val album: Album) : HitoRoute
    data class TrackListRoute(val list: TrackList) : HitoRoute
    data class TrackDetail(val track: Track) : HitoRoute
    data class ArtistDetail(val artist: Artist) : HitoRoute
    data class GenreDetail(val genre: Genre) : HitoRoute
    data class ArtistGroupDetail(val group: ArtistGroup) : HitoRoute
    data class CatalogAlbum(val route: CatalogRelease) : HitoRoute
    data class PlaylistDetail(val playlist: Playlist, val editing: Boolean = false) : HitoRoute
    data class PodcastDetail(val subscription: Podcasts.Subscription) : HitoRoute
    data class AudiobookDetail(val route: AudiobookRoute) : HitoRoute
    data class PluginDetail(val connection: PluginConnection) : HitoRoute
    data class Settings(val page: SettingsPage = SettingsPage.Root) : HitoRoute
}

fun PlayerRoute.toHitoRoute(): HitoRoute = when (this) {
    is PlayerRoute.ArtistRoute -> HitoRoute.ArtistDetail(artist)
    is PlayerRoute.ArtistGroupRoute -> HitoRoute.ArtistGroupDetail(group)
    is PlayerRoute.AlbumRoute -> HitoRoute.AlbumDetail(album)
    is PlayerRoute.PlaylistRoute -> HitoRoute.PlaylistDetail(playlist)
}

interface HitoNavigator {
    fun navigate(route: HitoRoute)
    fun pop()
    fun selectTab(tab: HitoTab)
    fun openNowPlaying()
    fun openQueue()
    fun dismissNowPlaying()
    fun dismissQueue()
    fun goTo(route: PlayerRoute) {
        navigate(route.toHitoRoute())
    }
}

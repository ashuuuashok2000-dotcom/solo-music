# Solo Music

A free, ad-free Android music player with on-device playlists and a customizable interface.

## Current foundation

- Media3 playback service for background playback and media-session controls.
- Playlist-specific queues, shuffle, repeat, and playlist JSON import/export.
- Midnight, Ocean, Forest, Sunset, and Light themes with accent colors.
- Open-license audio discovery through Openverse, Internet Archive, and Wikimedia Commons.
- Local-only profile with username, optional password gate, and profile photo. Profile data stays on the device; there is no online account or cloud sync.
- Extension manifest manager with enable/disable/remove controls. It stores declarative JSON manifests only and never executes downloaded code.
- Search relevance ranking with exact title/artist matches prioritized and a Tamil discovery boost.

## Music availability

The connected catalogs are open-license sources, not commercial music-label catalogs. Mainstream Tamil film songs and other copyrighted commercial recordings will not necessarily be available. Only play and distribute audio where the source license and provider terms permit it.

## Build

The GitHub Actions workflow builds a debug APK with Java 17 and Gradle 8.9. Open the Actions tab and download the `solo-music-debug-apk` artifact from a successful run.

## Extension system status

See [docs/EXTENSIONS.md](docs/EXTENSIONS.md) for the manifest format and current security boundary. Feature-specific extension APIs (for example, live catalog adapters, theme packs, lyrics and metadata providers) are not yet wired into the app.

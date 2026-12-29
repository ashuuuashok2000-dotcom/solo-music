# Solo Music

A free, ad-free Android music player with on-device profiles, playlists and a customizable interface.

## Current foundation

- Media3 playback service for background playback and media-session controls.
- Playlist-specific queues, shuffle, repeat, and playlist JSON import/export.
- Midnight, Ocean, Forest, Sunset, Light and importable extension themes.
- Local-only profile with username, optional password gate, and profile photo. Profile data stays on the device; no online account or cloud sync.
- Open-license music discovery through Openverse, Internet Archive and Wikimedia Commons.
- Concurrent catalog-provider searches and metadata-aware relevance ranking. Exact title/artist/album matches rank first; Tamil language metadata receives a discovery boost; unrelated results are filtered.
- Album, artist and language browsing for metadata returned by providers.
- Extension catalog APIs participate in search after explicit network permission approval.
- Extension theme packs can be imported and selected in the theme picker.
- Extension lyrics providers can return lyrics only when the response includes an accepted reusable license and license URL.
- No ad SDK, advertising, or ad tracking integration.

## Music availability

The built-in catalogs are open-license sources, not commercial music-label catalogs. Mainstream Tamil film songs and other copyrighted commercial recordings are not guaranteed to be available. Commercial catalog playback requires an authorized provider or direct rights permission. Do not scrape streams, bypass provider access controls, or remove platform advertising.

## Extensions

See [docs/EXTENSIONS.md](docs/EXTENSIONS.md) for catalog, theme and lyrics manifest formats, permission handling and security limits. A ready-to-import theme example is available at [examples/extensions/graphite-violet-theme.json](examples/extensions/graphite-violet-theme.json).

Extensions are declarative JSON. Downloaded executable code is never loaded. Metadata, language and player extension types are reserved for future runtime APIs.

## Build

The GitHub Actions workflow builds a debug APK with Java 17 and Gradle 8.9. Open the Actions tab and download the `solo-music-debug-apk` artifact from the latest successful run.

# Solo Music extension system

Solo Music extensions are declarative JSON packages. They add supported data and configuration to the app; the app never loads downloaded DEX, JAR, native libraries, scripts, or arbitrary executable code.

## Install and manage

1. Open **EXTENSIONS → CREATE JSON** to start from a catalog, theme or lyrics template, edit the manifest, and install it; or choose **IMPORT FILE** to load an existing JSON manifest.
2. Catalog and lyrics providers require an explicit **Approve network access** action. This sends the search text or track title/artist to that provider's HTTPS endpoint.
3. Enable or disable the extension in the extension manager.
4. Theme packs appear in **THEME** after import.
5. Use **Remove** to uninstall the manifest.

Only install extensions from sources you trust. The current network adapter blocks plain HTTP, local hostnames and IP-literal endpoints, disables redirects, caps response sizes, and accepts only HTTPS audio/landing/license links.

## Catalog provider manifest

The catalog endpoint must return JSON with a result array. The app reads the fields named in the manifest's `fields` object.

```json
{
  "manifestVersion": 1,
  "id": "org.example.open-catalog",
  "name": "Example Open Catalog",
  "version": "1.0.0",
  "type": "catalog",
  "description": "A catalog endpoint returning openly licensed recordings.",
  "license": "MIT",
  "permissions": ["network_provider"],
  "catalog": {
    "endpoint": "https://catalog.example.org/api/search",
    "queryParam": "q",
    "resultsKey": "results",
    "fields": {
      "id": "id",
      "title": "title",
      "creator": "artist",
      "audioUrl": "audio_url",
      "license": "license",
      "licenseUrl": "license_url",
      "landingUrl": "page_url"
    }
  }
}
```

Every returned track must include a stable ID, title, HTTPS audio URL, reusable license label, and HTTPS license URL. Supported reusable license labels include CC BY, CC BY-SA, CC0 and Public Domain. Do not mark copyrighted commercial tracks as open-license. Providers must have the right to offer direct audio URLs and must follow their API terms.

## Theme pack manifest

```json
{
  "manifestVersion": 1,
  "id": "org.example.deep-ocean",
  "name": "Deep Ocean",
  "version": "1.0.0",
  "type": "theme",
  "description": "A dark blue theme.",
  "license": "CC0-1.0",
  "permissions": [],
  "theme": {
    "background": "#071923",
    "surface": "#102B38",
    "text": "#EAFBFF",
    "muted": "#9BBBC6",
    "accent": "#35C8D0"
  }
}
```

Colors accept `#RRGGBB` or `#AARRGGBB`.

## Lyrics provider manifest

Lyrics providers use an HTTPS JSON endpoint with a query parameter containing the track title and artist. The returned JSON object must contain the lyrics text and a reusable license label plus an HTTPS license URL. The field names are configurable.

```json
{
  "manifestVersion": 1,
  "id": "org.example.open-lyrics",
  "name": "Open Lyrics Provider",
  "version": "1.0.0",
  "type": "lyrics",
  "description": "Returns lyrics that are explicitly licensed for reuse.",
  "license": "MIT",
  "permissions": ["network_provider"],
  "lyrics": {
    "endpoint": "https://lyrics.example.org/api/search",
    "queryParam": "q",
    "fields": {
      "lyrics": "lyrics",
      "license": "license",
      "licenseUrl": "license_url"
    }
  }
}
```

The app refuses lyrics responses without an accepted reuse license. This is not a general-purpose scraper for copyrighted song lyrics.

## Current extension capabilities

- Catalog: enabled providers participate in unified search after network permission is approved.
- Theme: imported color packs can be selected in the theme picker.
- Lyrics: approved providers can return licensed lyrics for a selected track.
- Metadata, language and player: manifest types are reserved; their runtime APIs are not wired yet.

## Music rights and availability

Open-license catalogs are not equivalent to commercial streaming catalogs. Mainstream Tamil film songs may be copyrighted and may not be available through open-license APIs. Adding those recordings requires an authorized provider or direct rights permission. Do not scrape streams, remove platform advertising, or bypass access controls.

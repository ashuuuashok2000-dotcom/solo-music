# Solo Music extension manifests

Solo Music currently accepts declarative JSON manifests. A manifest registers an extension in the on-device extension manager; it does **not** download or execute code. This is intentional: arbitrary JAR/DEX/native code from an extension could compromise the device.

## Example manifest

```json
{
  "manifestVersion": 1,
  "id": "community.tamil-language-pack",
  "name": "Tamil Language Pack",
  "version": "1.0.0",
  "type": "language",
  "description": "Tamil labels and discovery metadata pack.",
  "license": "CC0-1.0",
  "permissions": [],
  "enabled": true
}
```

Supported manifest types: `catalog`, `theme`, `lyrics`, `metadata`, `language`, and `player`.

Allowed declared permissions are deliberately limited to `network_provider` and `read_extension_manifest`. The current app only stores and manages these declarations; feature-specific extension APIs and provider execution are future implementation work. An installed manifest cannot access arbitrary files, contacts, accounts, or run downloaded code.

## Import

In Solo Music, open **EXTENSIONS → ADD / IMPORT** and select a JSON manifest. Installed entries can be enabled, disabled, inspected, or removed on the device.

## Safety and licensing

- Use only sources and assets that the extension author is allowed to distribute.
- Catalog providers must use documented, permitted APIs and must expose attribution and license information.
- Do not use extensions to scrape protected streams, bypass access controls, or remove provider advertising.
- Keep manifests small (64 KiB maximum) and use a semantic version in `major.minor.patch` form.

# Runtimes

Hex Coder downloads language runtimes after install, so the APK stays small and new
languages can be added without an app update. The list lives in `runtimes.json` at the
repository root (the app reads it from `raw.githubusercontent.com`).

## Manifest format

```json
{
  "runtimes": [
    {
      "id": "php",
      "name": "PHP",
      "version": "8.3.0",
      "abis": {
        "arm64-v8a": {
          "url": "https://github.com/ToxinAU/Hex-Coder/releases/download/runtimes/php-8.3-arm64.zip",
          "sha256": "<sha256 of the zip>",
          "entry": "bin/php"
        }
      }
    }
  ]
}
```

- `url` must be `https`. The app rejects the download if the sha256 does not match.
- `entry` is the executable inside the zip, relative to the runtime folder.
- Everything under `bin/` is marked executable after unpacking.
- Shared libraries go in `lib/`; the app sets `LD_LIBRARY_PATH` to it. `PHPRC` points to the
  runtime folder, so a `php.ini` can sit next to `bin/`.
- Generate the hash with `sha256sum php-8.3-arm64.zip`.

## Building a runtime

The binary must be built for Android (arm64) and must not depend on a hardcoded
`/data/data/com.termux/...` prefix. Termux package builds can be produced for this app's
package name (`com.hex.coder`) with the `termux-packages` build scripts, then zipped with
the layout above (`bin/`, `lib/`, `etc/`).

How a runtime is used:

- **PHP**: `php -S 127.0.0.1:<port> -t <project folder>`; the preview opens the page in the
  WebView and shows PHP's output in the console panel.

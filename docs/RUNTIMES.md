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

## Building runtimes automatically (PHP and Node.js)

`tools/build_runtime.py` downloads Termux's aarch64 package (`php`, `nodejs`) and the libraries it
needs, bundles them as `<id>-arm64.zip` (`bin/...`, `lib/*.so`, plus `php.ini` for PHP) and adds
the sha256 to `runtimes.json`. Termux binaries search `/data/data/com.termux/...` for libraries,
but Android's linker also honours `LD_LIBRARY_PATH`, which the app sets to the runtime's
`lib/` folder.

Run it from GitHub: Actions, "Build runtimes", Run workflow. It uploads the zips to the
`runtimes` release and commits the updated `runtimes.json`. The workflow lives in
`docs/build-runtimes.yml.example`; copy it to `.github/workflows/build-runtimes.yml`.

Status: built and checked. The zips contain aarch64 binaries and every shared library they
need (verified with readelf). Running them on a phone has not been tested yet. If a runtime
fails to start, the console shows the linker error.

Licenses: PHP and the bundled libraries keep their own licenses (PHP License, OpenSSL,
zlib, ...). Keep their notices if you redistribute the zip.

## How projects use runtimes

- **PHP**: if the project has `.php` files and PHP is installed, `php -S` serves the folder.
- **Node.js**: `server.js`, `app.js` or `index.js` (when there is no HTML/PHP entry, or when
  you tap Run on that file) is started with `node <file>`. The app sets `PORT` and `HOST`
  (127.0.0.1), so write `app.listen(process.env.PORT)`. No `npm install` yet, so use only
  Node's built-in modules for now.
- **Python**: `.py` files run with `python -u file.py` in a console screen (output streams
  live, Stop and Run again from the toolbar). The zip contains the standard library under
  `lib/python3.x/`; the app sets `PYTHONHOME` to the runtime folder. Keyboard input works through the
  box under the console. `pip` works for pure-Python packages: More, Python packages.

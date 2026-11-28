# Hex Coder: Plan

Open source (Apache 2.0), distributed through GitHub releases, not Play Store.
Language: Java. `targetSdk 28` is intentional: it lets the app execute runtimes
downloaded after install (PHP, Node, ...).

## Steps

1. **AI chat + API key** (done in v0.1): encrypted key storage, provider registry
   (Claude, OpenAI, Gemini, OpenRouter), streaming replies.
2. **Code editor + file manager**: project folders in app storage, syntax highlighting,
   "Apply to file" on code blocks from AI replies.
3. **HTML/CSS/JS preview**: WebView serving the project folder.
4. **Runtime downloader + PHP**: `runtimes.json` in GitHub Releases (version, URL, sha256),
   download to `filesDir/runtimes/`, verify sha256, `setExecutable`, run with `ProcessBuilder`,
   preview on `localhost`.
5. **More runtimes**: Node, Python, and others via the same manifest.
6. **Agent mode**: AI reads and edits project files itself, with a diff view.

## Notes

- API keys never leave the device except to the chosen provider.
- Runtime binaries must be built for this app's package path (many Termux builds hardcode
  `/data/data/com.termux`).
- Downloaded binaries must always be checked against a sha256 from the manifest.

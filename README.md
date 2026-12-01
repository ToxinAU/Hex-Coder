Hex Coder is a pocket-sized AI coding studio for Android. Bring your own API key (Claude, OpenAI, Gemini, OpenRouter and more), describe what you want to build, and Hex Coder writes the code, saves it to your project, and runs it right on your device.
Features
Chat with AI and get code in a built-in editor
Your API key stays encrypted on your phone, never sent to any server of ours
Live preview for HTML, CSS and JavaScript
Download runtimes on demand (PHP first, more languages later)
Project and file manager
Multiple AI providers, switch anytime
100% free and open source
Privacy: Hex Coder talks directly to the AI provider you choose. No account, no tracking.

## Build

Open the project in Android Studio and run, or add `docs/build.yml.example` as `.github/workflows/build.yml` and GitHub Actions will build a debug APK
(Actions tab, latest run, artifact `HexCoder-debug-apk`).

## Status

v2.3: Terminal screen and GitHub push/pull from the app.

v2.2: pip install for Python (Python packages screen, @pip for the agent), automatic file names and saving.

v2.1: AI bar inside the editor, model picker with automatic model lists, PHP/Node start fixes.

v2.0: autonomous agent loop (creates files, reads, searches, runs scripts, continues until done); stronger reconnect in the background.

v1.5: theme and editor text size settings, keyboard input for Python scripts.

v1.4: symbol bar, find and replace, auto-indent, file rename/duplicate, zip export/import, templates, regenerate.

v1.3: preview URL with copy / browser / Wi-Fi sharing, background server; the AI keeps working with the screen off.

v1.2: run Python scripts with a live console (needs the Python runtime).

v1.1: Agent mode, the AI edits your project files itself (with Undo).

v1.0: app icon, Node.js runtime support, clearer error messages.

v0.9: chats are saved automatically (More, History); cleaner header and layout on tablets.

v0.8: diff review before an AI-written file overwrites yours; PHP runtime build workflow.

v0.7: open any folder from your phone as a project; the AI can ask to read more files.

v0.6: the AI sees your project files; Save, Save all and Run buttons on replies.

v0.4: runtime downloader (Settings, Runtimes) and PHP preview support, once a runtime build is
published in runtimes.json.

v0.3: AI chat with your own API key, rendered code cards (Copy / Save), projects and files,
editor, and a live HTML/CSS/JS preview with console. See [docs/PLAN.md](docs/PLAN.md) for the roadmap.

## License

Apache License 2.0, see [LICENSE](LICENSE).

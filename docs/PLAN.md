# Hex Coder: Plan

Open source (Apache 2.0), distributed through GitHub releases, not Play Store.
Language: Java. `targetSdk 28` is intentional: it lets the app execute runtimes
downloaded after install (PHP, Node, ...).

## Steps

1. **AI chat + API key** (done, v0.1): encrypted key storage, provider registry
   (Claude, OpenAI, Gemini, OpenRouter), streaming replies.
2. **Code editor + file manager** (done, v0.2): projects and files in app storage, plain
   editor with autosave, "Save" button on code blocks from AI replies. Syntax highlighting
   and line numbers still to do.
3. **HTML/CSS/JS preview** (done, v0.3): local server on 127.0.0.1 serves the project folder
   to a WebView, with a console panel for JS errors and logs.
4. **Runtime downloader + PHP** (app side done, v0.4; PHP binary still to be built, see
   docs/RUNTIMES.md): `runtimes.json` in GitHub Releases (version, URL, sha256),
   download to `filesDir/runtimes/`, verify sha256, `setExecutable`, run with `ProcessBuilder`,
   preview on `localhost`.
5. **More runtimes**: Node, Python, and others via the same manifest.
6. **Project-aware AI** (done, v0.6): the AI sees the project files, answers with full files,
   and the chat offers Save, Save all and Run. Next: diff view before overwriting, and a real
   tool-calling agent loop.

## Notes

- API keys never leave the device except to the chosen provider.
- Runtime binaries must be built for this app's package path (many Termux builds hardcode
  `/data/data/com.termux`).
- Downloaded binaries must always be checked against a sha256 from the manifest.

## Device folders and file access (v0.7)

- Projects can be any folder on the phone: Files, Projects, "Open folder from phone".
  Uses a built-in folder picker and the storage permission (All files access on Android 11+).
- The AI gets the file list and the contents of text files (files named in your message first).
  For files that did not fit, it can answer with `@read path` lines and the app sends them
  automatically (up to 3 rounds per message).

## Terminal and GitHub (v2.3)

- **Terminal** (More menu): type commands, they run in the Android shell with the project as
  the working directory. `cd`, `clear`, `history`, `exit`, `help` are built in; `php`, `node`,
  `python` and `pip` work once the runtimes are installed (launcher scripts set the library
  path, config and package folder). While a program runs, your typing is sent to it as input;
  the stop button ends it. `pip install x` goes to the same package folder as the Packages screen.
- **GitHub** (Files, top-right menu): "GitHub settings" stores a token, `owner/name` and branch
  (encrypted). "Push to GitHub" makes one commit with the files that differ from the branch
  (a missing branch is created from the default branch; files only on GitHub are not deleted).
  "Pull from GitHub as new project" downloads the branch as a new project. Uses the REST API,
  so no git program is needed. The token needs Contents: read and write.

## pip and automatic saving (v2.2)

- **Python packages** (More menu): type package names or tap a suggestion (requests, flask,
  beautifulsoup4, rich, pyyaml, ...), Install, and remove with a long-press. pip itself is
  downloaded once from PyPI (checked with PyPI's sha256) and run from the zip, packages go to
  one folder that every Python run uses. A script that fails with "No module named x" offers
  to install it. The agent can install packages itself with `@pip`.
- Only pure-Python packages install. numpy, pandas, pillow and similar need a compiler (or a
  prebuilt Android bundle, a possible future runtime).
- Agent mode is on by default and saves files by itself: a code block without a path comment
  gets a file name from its language (main.py, index.html, style.css, script.js, server.js,
  index.php, ...), short snippets and shell blocks are not saved. The editor saves 1.5 s after
  you stop typing.

## Editor AI and model picker (v2.1)

- Open any file and use the bar under the editor: type what you want and the AI works on the
  project right there, step by step. The open file reloads as it changes, a status line shows
  what it is doing, and Undo reverts the whole run. Stop interrupts it. It keeps running with
  the screen off.
- Model button next to the input (chat and editor): pick a provider, then a model from a list
  fetched with your API key. For a custom provider enter name, URL and key and the models are
  loaded automatically. Settings has "Pick model from provider" too.
- Runtime fixes: PHP runs without opcache and with app-owned temp folders; Node and Python get
  an empty OpenSSL config, because the Termux paths they look for are not readable.

## Autonomous agent (v2.0)

Agent mode now works in a loop, like an editor agent. The AI can create, edit, move, delete
files and folders, look around (`@read`, `@list`, `@search`) and run scripts (`@run x.py`,
`.js`, `.php`, 30 s limit) and sees the results, then continues by itself for up to 25 steps
until it ends with `@done`. Each step shows a card with what it did and an Undo button. Stop
interrupts it. Failed edits are sent back with the current file so the AI can fix them.

Connection drops (for example "Software caused connection abort" when the screen is off) are
retried with a growing delay, waiting for the network first, up to 8 times. Settings has
"Allow background activity" (battery optimisation off), also offered when Agent is turned on.

## Settings and input (v1.5)

Theme (follow system, light, dark) and editor text size in Settings. Python scripts can read
input: type into the box under the console and tap send.

## Editing, files and projects (v1.4)

- Editor: symbol bar above the keyboard (Tab, brackets, quotes, Undo, Redo), auto-indent,
  find and replace.
- Files: file size and folder shown per row, long-press for Rename or move, Duplicate, Delete,
  Copy path. Projects menu: export a project as zip (share sheet), import a zip as a new
  project, delete a project.
- New projects can start from a template (HTML, PHP, Node.js, Python).
- Chat: Regenerate last reply, model name under the title, "Add your API key" button on the
  empty screen when no key is set.

## Preview server and background work (v1.3)

- The preview shows its address (copy, open in the phone's browser, stop). The server keeps
  running in the background with a notification until stopped, on a fixed port (Settings,
  default 8080, falls back to a free one). "Share the preview on my Wi-Fi" also lists a
  Wi-Fi address for other devices.
- While the AI is working a foreground service with wake and Wi-Fi locks keeps the request
  alive when the screen is off or the app is closed. Replies are checkpointed to the chat
  every few seconds. If the connection breaks, completed code blocks and edits are still saved
  (agent mode) and the app asks the AI to continue, up to 3 times. Rotating the phone no
  longer cancels a running reply.

## Agent mode (v1.1)

A chip above the input turns Agent on. The AI then creates, edits and deletes project files
by itself: full files (fenced block with the path in the first line), `@edit path` with a
SEARCH / REPLACE block for small changes, `@delete path`, and `@read path` to look at files.
Every reply gets a card listing what changed, with Undo and Run. If an edit cannot be applied
(text not found or not unique) the app tells the AI and lets it retry, up to 3 rounds.
Hidden files and paths outside the project are never touched.

## Chat history (v0.9)

Chats are saved automatically as JSON in the app's private storage. More, History reopens
or deletes them. The header now has New, Files and More (History, Settings, Runtimes).

## Diff review (v0.8)

Saving an AI-written file that already exists shows a colour diff (added and removed lines
with a little context) and asks before overwriting. Works for Save, Save all and Run.

## Node.js and polish (v1.0)

App icon, clearer API error messages, and Node.js as a second runtime (built from Termux
packages like PHP). Next ideas: npm support, Python runtime, auto-apply mode.

## Python scripts (v1.2)

`.py` files get a Run button that opens a console screen with live output, once the Python
runtime is installed (build it with the "Build runtimes" workflow, see docs/RUNTIMES.md).

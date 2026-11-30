package com.hex.coder;

import android.content.Context;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The agent's hands: parses actions out of an AI reply and carries them out in the project.
 *
 * Changes:  a fenced code block whose first line names the file (whole file), "@edit path" with a
 *           SEARCH / REPLACE block, "@delete path", "@move from to", "@mkdir path".
 * Looking:  "@read path", "@list [folder]", "@search text", "@run path" (py, js, php).
 * Finish:   a line containing only "@done".
 */
final class AgentEngine {

    private static final int MAX_OPS = 30;
    private static final int MAX_OBSERVATION_CHARS = 30000;

    private static final Pattern EDIT = Pattern.compile(
            "^@edit[ \\t]+(\\S+)[ \\t]*\\r?\\n<<<<<<<[ \\t]*SEARCH[ \\t]*\\r?\\n(.*?)\\r?\\n"
                    + "=======[ \\t]*\\r?\\n(.*?)\\r?\\n?>>>>>>>[ \\t]*REPLACE",
            Pattern.DOTALL | Pattern.MULTILINE);
    private static final Pattern DELETE =
            Pattern.compile("^@delete[ \\t]+(\\S+)[ \\t]*$", Pattern.MULTILINE);
    private static final Pattern FENCED = Pattern.compile("```.*?```", Pattern.DOTALL);
    private static final Pattern TOOL = Pattern.compile(
            "^@(read|list|search|run|pip|move|mkdir|done)\\b[ \\t]*(.*)$", Pattern.MULTILINE);
    private static final Pattern MOVE_ARGS = Pattern.compile("^(\\S+)\\s*(?:->|=>|to)?\\s*(\\S+)$");

    static final class Op {
        final String kind; // write, edit, delete, move, mkdir
        final String path;
        final String content; // write: file text, move: destination
        final String search;
        final String replace;

        Op(String kind, String path, String content, String search, String replace) {
            this.kind = kind;
            this.path = path;
            this.content = content;
            this.search = search;
            this.replace = replace;
        }
    }

    /** Things the agent only looks at, plus the finish marker. */
    static final class Tools {
        final List<String> reads = new ArrayList<>();
        final List<String> searches = new ArrayList<>();
        final List<String> runs = new ArrayList<>();
        final List<String> pips = new ArrayList<>();
        final List<String[]> moves = new ArrayList<>();
        final List<String> mkdirs = new ArrayList<>();
        String listPrefix; // null when @list was not used
        boolean done;

        boolean hasObservations() {
            return !reads.isEmpty() || !searches.isEmpty() || !runs.isEmpty() || !pips.isEmpty()
                    || listPrefix != null;
        }

        List<String> labels() {
            List<String> out = new ArrayList<>();
            for (String r : reads) out.add("read " + r);
            if (listPrefix != null) out.add("listed files");
            for (String s : searches) out.add("searched \"" + s + "\"");
            if (!pips.isEmpty()) out.add("pip install " + join(pips));
            for (String r : runs) out.add("ran " + r);
            return out;
        }
    }

    /** Remembers file contents from before the agent touched them, so they can be restored. */
    static final class UndoLog {
        private final LinkedHashMap<String, String> before = new LinkedHashMap<>();

        void remember(String path, String old) {
            if (!before.containsKey(path)) before.put(path, old);
        }

        boolean isEmpty() {
            return before.isEmpty();
        }

        void restore(ProjectStore store, String project) {
            List<String> paths = new ArrayList<>(before.keySet());
            Collections.reverse(paths);
            for (String path : paths) {
                try {
                    String old = before.get(path);
                    if (old == null) {
                        store.delete(project, path);
                    } else {
                        store.write(project, path, old);
                    }
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
    }

    static final class Result {
        final List<String> done = new ArrayList<>();
        final List<String> failed = new ArrayList<>();
        final List<String> failedPaths = new ArrayList<>();
        final List<String> touched = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        final UndoLog undo = new UndoLog();
    }

    private AgentEngine() {
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String item : items) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(item);
        }
        return sb.toString();
    }

    // ---------- parsing ----------

    static Tools parseTools(String reply) {
        Tools t = new Tools();
        String text = FENCED.matcher(reply).replaceAll("");
        Matcher m = TOOL.matcher(text);
        while (m.find()) {
            String cmd = m.group(1);
            String arg = m.group(2).trim();
            switch (cmd) {
                case "read":
                    for (String p : arg.split("\\s+")) {
                        if (!clean(p).isEmpty()) t.reads.add(clean(p));
                    }
                    break;
                case "list":
                    t.listPrefix = clean(arg);
                    break;
                case "search":
                    if (!arg.isEmpty()) t.searches.add(arg.replaceAll("^[\"'`]|[\"'`]$", ""));
                    break;
                case "run":
                    if (!clean(arg).isEmpty()) t.runs.add(clean(arg.split("\\s+")[0]));
                    break;
                case "pip":
                    for (String p : arg.split("[\\s,]+")) {
                        if (PipManager.validPackage(p) && t.pips.size() < 8) t.pips.add(p);
                    }
                    break;
                case "move": {
                    Matcher mm = MOVE_ARGS.matcher(arg);
                    if (mm.matches()) t.moves.add(new String[]{clean(mm.group(1)), clean(mm.group(2))});
                    break;
                }
                case "mkdir":
                    if (!clean(arg).isEmpty()) t.mkdirs.add(clean(arg));
                    break;
                default:
                    t.done = true;
                    break;
            }
        }
        return t;
    }

    /** All actions that change the project. */
    static List<Op> parse(String reply) {
        List<Op> ops = new ArrayList<>();
        List<CodeBlocks.Segment> segments = CodeBlocks.split(reply);
        Set<String> used = new HashSet<>();
        for (CodeBlocks.Segment s : segments) {
            if (s.isCode && s.name != null) used.add(s.name);
        }
        for (CodeBlocks.Segment s : segments) {
            if (!s.isCode || s.text.contains("<<<<<<< SEARCH")) continue;
            // A block without a file name still gets saved, under a name chosen from its language.
            String name = s.name != null ? s.name : inferName(s, used);
            if (name == null) continue;
            used.add(name);
            ops.add(new Op("write", name, s.text, null, null));
        }
        Matcher m = EDIT.matcher(reply);
        while (m.find()) {
            ops.add(new Op("edit", clean(m.group(1)), null, m.group(2), m.group(3)));
        }
        Tools tools = parseTools(reply);
        for (String dir : tools.mkdirs) ops.add(new Op("mkdir", dir, null, null, null));
        for (String[] mv : tools.moves) ops.add(new Op("move", mv[0], mv[1], null, null));
        Matcher d = DELETE.matcher(reply);
        while (d.find()) {
            ops.add(new Op("delete", clean(d.group(1)), null, null, null));
        }
        return ops.size() > MAX_OPS ? new ArrayList<>(ops.subList(0, MAX_OPS)) : ops;
    }

    /**
     * Picks a file name for a code block the AI forgot to name, from its language tag. Short
     * snippets and shell or output blocks are not files, so they return null.
     */
    private static String inferName(CodeBlocks.Segment s, Set<String> used) {
        int lines = 0;
        for (String l : s.text.split("\n")) {
            if (!l.trim().isEmpty()) lines++;
        }
        if (lines < 3) return null;
        String body = s.text;
        String lower = body.toLowerCase(Locale.ROOT);
        String base;
        switch (s.lang.toLowerCase(Locale.ROOT)) {
            case "html":
                if (!lower.contains("<html") && !lower.contains("<!doctype")) return null;
                base = "index.html";
                break;
            case "css":
                base = "style.css";
                break;
            case "js":
            case "javascript":
            case "mjs":
                base = body.contains("createServer") || body.contains(".listen(")
                        ? "server.js" : "script.js";
                break;
            case "php":
                base = "index.php";
                break;
            case "py":
            case "python":
                base = "main.py";
                break;
            case "java":
                base = "Main.java";
                break;
            case "c":
                base = "main.c";
                break;
            case "cpp":
            case "c++":
                base = "main.cpp";
                break;
            case "go":
                base = "main.go";
                break;
            case "rust":
            case "rs":
                base = "main.rs";
                break;
            case "ruby":
            case "rb":
                base = "main.rb";
                break;
            default:
                return null;
        }
        if (!used.contains(base)) return base;
        int dot = base.lastIndexOf('.');
        for (int n = 2; n < 100; n++) {
            String candidate = base.substring(0, dot) + "-" + n + base.substring(dot);
            if (!used.contains(candidate)) return candidate;
        }
        return null;
    }

    /** Replaces edit blocks and delete lines in prose with a short readable line. */
    static String stripEdits(String text) {
        text = replaceAll(EDIT, text, "Edit: ");
        return replaceAll(DELETE, text, "Delete: ");
    }

    private static String replaceAll(Pattern p, String text, String prefix) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(prefix + clean(m.group(1))));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String clean(String path) {
        String p = path.trim();
        while (!p.isEmpty() && "`'\":".indexOf(p.charAt(0)) >= 0) p = p.substring(1);
        while (!p.isEmpty() && "`'\":".indexOf(p.charAt(p.length() - 1)) >= 0) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
    }

    /** Valid project path, and no hidden files or folders. */
    private static boolean pathOk(String path) {
        if (!ProjectStore.validFileName(path)) return false;
        for (String part : path.split("/")) {
            if (part.startsWith(".")) return false;
        }
        return true;
    }

    // ---------- changing files ----------

    static Result apply(ProjectStore store, String project, List<Op> ops) {
        Result r = new Result();
        for (Op op : ops) {
            if (!pathOk(op.path)) {
                fail(r, op.path, "path not allowed");
                continue;
            }
            try {
                switch (op.kind) {
                    case "write":
                        write(store, project, op.path, op.content, r);
                        break;
                    case "edit":
                        edit(store, project, op, r);
                        break;
                    case "mkdir":
                        store.makeDir(project, op.path);
                        r.done.add(op.path + "/  folder created");
                        break;
                    case "move":
                        move(store, project, op.path, op.content, r);
                        break;
                    default:
                        delete(store, project, op.path, r);
                        break;
                }
            } catch (IOException e) {
                fail(r, op.path, String.valueOf(e.getMessage()));
            }
        }
        return r;
    }

    private static void write(ProjectStore store, String project, String path, String content,
                              Result r) throws IOException {
        String old = store.exists(project, path) ? store.read(project, path) : null;
        if (content.equals(old)) {
            r.done.add(path + "  (no change)");
            return;
        }
        r.undo.remember(path, old);
        store.write(project, path, content);
        r.done.add(path + (old == null ? "  created" : "  updated"));
        r.touched.add(path);
    }

    private static void edit(ProjectStore store, String project, Op op, Result r)
            throws IOException {
        if (!store.exists(project, op.path)) {
            if (op.search.trim().isEmpty()) {
                write(store, project, op.path, op.replace, r);
            } else {
                fail(r, op.path, "file not found");
            }
            return;
        }
        String old = store.read(project, op.path);
        String search = op.search;
        int at = old.indexOf(search);
        if (at < 0) {
            String trimmed = search.replaceAll("^\\n+|\\n+$", "");
            if (!trimmed.isEmpty()) {
                search = trimmed;
                at = old.indexOf(search);
            }
        }
        if (at < 0) {
            fail(r, op.path, "the text to replace was not found");
            return;
        }
        if (old.indexOf(search, at + 1) >= 0) {
            fail(r, op.path, "the text to replace appears more than once, needs more context");
            return;
        }
        String updated = old.substring(0, at) + op.replace + old.substring(at + search.length());
        r.undo.remember(op.path, old);
        store.write(project, op.path, updated);
        r.done.add(op.path + "  edited");
        if (!r.touched.contains(op.path)) r.touched.add(op.path);
    }

    private static void move(ProjectStore store, String project, String from, String to, Result r)
            throws IOException {
        if (!pathOk(to)) {
            fail(r, from, "target path not allowed");
            return;
        }
        if (!store.exists(project, from)) {
            fail(r, from, "file not found");
            return;
        }
        boolean text = ProjectStore.isTextFile(from);
        String old = text ? store.read(project, from) : null;
        if (!store.rename(project, from, to)) {
            fail(r, from, "the target already exists");
            return;
        }
        if (text) {
            r.undo.remember(from, old);
            r.undo.remember(to, null);
        }
        r.done.add(from + "  moved to " + to);
        r.touched.add(to);
    }

    private static void delete(ProjectStore store, String project, String path, Result r)
            throws IOException {
        if (!store.exists(project, path)) {
            fail(r, path, "file not found");
            return;
        }
        r.undo.remember(path, store.read(project, path));
        store.delete(project, path);
        r.done.add(path + "  deleted");
    }

    private static void fail(Result r, String path, String reason) {
        r.failed.add(path + ": " + reason);
        if (!r.failedPaths.contains(path)) r.failedPaths.add(path);
    }

    // ---------- looking around ----------

    /** Runs the read-only tools and returns their output as text for the AI. Blocks. */
    static String observe(Context context, ProjectStore store, String project, Tools t) {
        StringBuilder sb = new StringBuilder();
        for (String path : t.reads) {
            sb.append("\n[read ").append(path).append("]\n");
            try {
                String content = store.read(project, path);
                sb.append(content.length() > 20000 ? content.substring(0, 20000) + "\n(truncated)"
                        : content).append('\n');
            } catch (IOException e) {
                sb.append("(cannot read: ").append(e.getMessage()).append(")\n");
            }
        }
        if (t.listPrefix != null) {
            sb.append("\n[files]\n");
            String prefix = t.listPrefix.isEmpty() ? "" : t.listPrefix.replaceAll("/+$", "") + "/";
            int shown = 0;
            for (String f : store.listFiles(project)) {
                if (f.startsWith(prefix)) {
                    sb.append(f).append('\n');
                    shown++;
                }
            }
            if (shown == 0) sb.append("(no files)\n");
        }
        for (String query : t.searches) {
            sb.append("\n[search ").append(query).append("]\n").append(search(store, project, query));
        }
        if (!t.pips.isEmpty()) {
            sb.append("\n[pip install ").append(join(t.pips)).append("]\n")
                    .append(PipManager.install(context, t.pips)).append('\n');
        }
        for (String path : t.runs) {
            sb.append("\n[run ").append(path).append("]\n")
                    .append(ScriptRunner.run(context, store, project, path, 30)).append('\n');
        }
        if (sb.length() > MAX_OBSERVATION_CHARS) {
            sb.setLength(MAX_OBSERVATION_CHARS);
            sb.append("\n(output truncated)");
        }
        return sb.toString();
    }

    private static String search(ProjectStore store, String project, String query) {
        String q = query.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int matches = 0;
        for (String path : store.listFiles(project)) {
            if (!ProjectStore.isTextFile(path) || store.size(project, path) > 200000) continue;
            String content;
            try {
                content = store.read(project, path);
            } catch (IOException e) {
                continue;
            }
            String[] lines = content.split("\n", -1);
            for (int i = 0; i < lines.length && matches < 60; i++) {
                if (lines[i].toLowerCase(Locale.ROOT).contains(q)) {
                    String line = lines[i].trim();
                    sb.append(path).append(':').append(i + 1).append(": ")
                            .append(line.length() > 160 ? line.substring(0, 160) + "…" : line)
                            .append('\n');
                    matches++;
                }
            }
            if (matches >= 60) break;
        }
        return matches == 0 ? "(no matches)\n" : sb.toString();
    }

    // ---------- feedback to the AI ----------

    /** What the AI receives after a step: changes, failures and tool results. */
    static String stepReport(ProjectStore store, String project, Result r, String observed) {
        StringBuilder sb = new StringBuilder("Agent step results:\n");
        if (r.done.isEmpty()) {
            sb.append("No file changes.\n");
        } else {
            sb.append("Changes applied:\n");
            for (String d : r.done) sb.append("- ").append(d).append('\n');
        }
        if (!r.failed.isEmpty()) {
            sb.append("\nThese changes could not be applied:\n");
            for (String f : r.failed) sb.append("- ").append(f).append('\n');
            sb.append("\nCurrent content of the affected files:\n");
            for (String path : r.failedPaths) {
                sb.append("\n=== ").append(path).append(" ===\n");
                try {
                    String content = store.read(project, path);
                    sb.append(content.length() > 20000 ? content.substring(0, 20000) + "\n(truncated)"
                            : content).append('\n');
                } catch (IOException e) {
                    sb.append("(file does not exist)\n");
                }
            }
        }
        if (!observed.isEmpty()) sb.append("\nTool results:").append(observed);
        sb.append("\nContinue with the next step. When the whole task is complete, end your reply "
                + "with a line containing only @done.");
        return sb.toString();
    }
}

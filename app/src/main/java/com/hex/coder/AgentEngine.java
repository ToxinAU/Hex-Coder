package com.hex.coder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses file changes out of an AI reply and applies them to the project (agent mode).
 *
 * Supported forms:
 *  - a fenced code block whose first line names the file: the whole file is written
 *  - "@edit path" followed by a SEARCH / REPLACE block: one exact text replacement
 *  - "@delete path": the file is removed
 */
final class AgentEngine {

    private static final int MAX_OPS = 20;

    private static final Pattern EDIT = Pattern.compile(
            "^@edit[ \\t]+(\\S+)[ \\t]*\\r?\\n<<<<<<<[ \\t]*SEARCH[ \\t]*\\r?\\n(.*?)\\r?\\n"
                    + "=======[ \\t]*\\r?\\n(.*?)\\r?\\n?>>>>>>>[ \\t]*REPLACE",
            Pattern.DOTALL | Pattern.MULTILINE);
    private static final Pattern DELETE =
            Pattern.compile("^@delete[ \\t]+(\\S+)[ \\t]*$", Pattern.MULTILINE);

    static final class Op {
        final String kind; // "write", "edit" or "delete"
        final String path;
        final String content;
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
        final UndoLog undo = new UndoLog();
    }

    private AgentEngine() {
    }

    static List<Op> parse(String reply) {
        List<Op> ops = new ArrayList<>();
        for (CodeBlocks.Segment s : CodeBlocks.split(reply)) {
            if (s.isCode && s.name != null && !s.text.contains("<<<<<<< SEARCH")) {
                ops.add(new Op("write", s.name, s.text, null, null));
            }
        }
        Matcher m = EDIT.matcher(reply);
        while (m.find()) {
            ops.add(new Op("edit", clean(m.group(1)), null, m.group(2), m.group(3)));
        }
        Matcher d = DELETE.matcher(reply);
        while (d.find()) {
            ops.add(new Op("delete", clean(d.group(1)), null, null, null));
        }
        return ops.size() > MAX_OPS ? new ArrayList<>(ops.subList(0, MAX_OPS)) : ops;
    }

    /** Replaces edit blocks and delete lines in prose with a short readable line. */
    static String stripEdits(String text) {
        text = replaceAll(EDIT, text, 1, "Edit: ");
        return replaceAll(DELETE, text, 1, "Delete: ");
    }

    private static String replaceAll(Pattern p, String text, int group, String prefix) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(prefix + clean(m.group(group))));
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

    /** Message sent back to the AI when some changes could not be applied. */
    static String failureReport(ProjectStore store, String project, Result r) {
        StringBuilder sb = new StringBuilder("Some of your changes could not be applied:\n");
        for (String line : r.failed) sb.append("- ").append(line).append('\n');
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
        sb.append("\nPlease send the corrected changes.");
        return sb.toString();
    }
}

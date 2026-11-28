package com.hex.coder;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Splits an AI reply into prose and fenced code segments. */
public final class CodeBlocks {

    public static final class Segment {
        public final boolean isCode;
        /** Prose text, or the code itself. */
        public final String text;
        /** File name from a first-line comment such as "// index.html", or null. Code only. */
        public final String name;
        /** Language tag after the opening fence, may be empty. Code only. */
        public final String lang;

        Segment(boolean isCode, String text, String name, String lang) {
            this.isCode = isCode;
            this.text = text;
            this.name = name;
            this.lang = lang;
        }
    }

    private static final Pattern FENCE = Pattern.compile("```([^\\n]*)\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern NAME_LINE = Pattern.compile(
            "^\\s*(?://|#|<!--|/\\*|--)\\s*([A-Za-z0-9._/-]+\\.[A-Za-z0-9]+)\\s*(?:-->|\\*/)?\\s*$");

    private CodeBlocks() {
    }

    public static List<Segment> split(String reply) {
        List<Segment> out = new ArrayList<>();
        Matcher m = FENCE.matcher(reply);
        int last = 0;
        while (m.find()) {
            addProse(out, reply.substring(last, m.start()));
            last = m.end();

            String lang = m.group(1).trim();
            String body = m.group(2);
            String name = null;
            int nl = body.indexOf('\n');
            String first = nl < 0 ? body : body.substring(0, nl);
            Matcher nm = NAME_LINE.matcher(first);
            if (nm.matches() && ProjectStore.validFileName(nm.group(1))) {
                name = nm.group(1);
                body = nl < 0 ? "" : body.substring(nl + 1);
            }
            if (!body.trim().isEmpty()) out.add(new Segment(true, body, name, lang));
        }
        addProse(out, reply.substring(last));
        return out;
    }

    private static void addProse(List<Segment> out, String text) {
        String t = text.trim();
        if (!t.isEmpty()) out.add(new Segment(false, t, null, ""));
    }
}

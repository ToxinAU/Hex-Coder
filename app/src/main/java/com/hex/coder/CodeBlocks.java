package com.hex.coder;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts fenced code blocks from an AI reply and detects the file name from the first line. */
public final class CodeBlocks {

    public static final class Block {
        /** File name found in a first-line comment such as "// index.html", or null. */
        public final String name;
        public final String code;

        Block(String name, String code) {
            this.name = name;
            this.code = code;
        }
    }

    private static final Pattern FENCE = Pattern.compile("```[^\\n]*\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern NAME_LINE = Pattern.compile(
            "^\\s*(?://|#|<!--|/\\*|--)\\s*([A-Za-z0-9._/-]+\\.[A-Za-z0-9]+)\\s*(?:-->|\\*/)?\\s*$");

    private CodeBlocks() {
    }

    public static List<Block> parse(String reply) {
        List<Block> blocks = new ArrayList<>();
        Matcher m = FENCE.matcher(reply);
        while (m.find()) {
            String body = m.group(1);
            String name = null;
            int nl = body.indexOf('\n');
            String first = nl < 0 ? body : body.substring(0, nl);
            Matcher nm = NAME_LINE.matcher(first);
            if (nm.matches() && ProjectStore.validFileName(nm.group(1))) {
                name = nm.group(1);
                body = nl < 0 ? "" : body.substring(nl + 1);
            }
            if (!body.trim().isEmpty()) blocks.add(new Block(name, body));
        }
        return blocks;
    }
}

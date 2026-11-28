package com.hex.coder;

import android.content.Context;
import android.text.Editable;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lightweight regex based syntax colouring for the editor (no dependencies). */
final class SyntaxHighlighter {

    /** Marker subclass so only our own spans are removed on refresh. */
    private static final class HlSpan extends ForegroundColorSpan {
        HlSpan(int color) {
            super(color);
        }
    }

    private static final class Rule {
        final Pattern pattern;
        final int color;

        Rule(String regex, int flags, int color) {
            this.pattern = Pattern.compile(regex, flags);
            this.color = color;
        }
    }

    private static final int MAX_CHARS = 80000;

    private static final String NUMBER = "\\b\\d+(?:\\.\\d+)?\\b";
    private static final String DQ = "\"(?:\\\\.|[^\"\\\\\\n])*\"";
    private static final String SQ = "'(?:\\\\.|[^'\\\\\\n])*'";
    private static final String BLOCK_COMMENT = "/\\*[\\s\\S]*?\\*/";

    private static final String JS_KEYWORDS = "\\b(?:const|let|var|function|return|if|else|for|while|do|"
            + "switch|case|break|continue|new|class|extends|import|export|from|default|async|await|try|"
            + "catch|finally|throw|typeof|instanceof|in|of|this|null|undefined|true|false)\\b";
    private static final String PHP_KEYWORDS = "\\b(?:function|return|if|else|elseif|foreach|for|while|"
            + "echo|print|class|new|public|private|protected|static|use|namespace|require|require_once|"
            + "include|include_once|isset|empty|array|try|catch|throw|null|true|false|and|or|as|extends|"
            + "implements|const|switch|case|break|continue|default|match)\\b";
    private static final String PY_KEYWORDS = "\\b(?:def|class|return|if|elif|else|for|while|in|not|and|"
            + "or|import|from|as|with|try|except|finally|raise|pass|break|continue|lambda|None|True|False|"
            + "self|yield|async|await|global|is)\\b";

    private final Context context;
    private final List<Rule> rules = new ArrayList<>();

    SyntaxHighlighter(Context context, String fileName) {
        this.context = context;
        String name = fileName.toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1);
        build(ext);
    }

    private int color(int res) {
        return context.getColor(res);
    }

    private void add(String regex, int colorRes) {
        rules.add(new Rule(regex, 0, color(colorRes)));
    }

    private void build(String ext) {
        switch (ext) {
            case "html":
            case "htm":
            case "xml":
            case "svg":
                add("\\s[a-zA-Z_:][\\w:.-]*(?==)", R.color.syn_attr);
                add("</?[a-zA-Z][\\w:-]*|/?>", R.color.syn_tag);
                add("\"[^\"]*\"|'[^']*'", R.color.syn_string);
                add("<!--[\\s\\S]*?-->", R.color.syn_comment);
                break;
            case "css":
                add("[a-zA-Z-]+(?=\\s*:)", R.color.syn_attr);
                add("#[0-9a-fA-F]{3,8}\\b|-?\\d+(?:\\.\\d+)?(?:px|em|rem|%|vh|vw|s|ms|deg)?",
                        R.color.syn_number);
                add(DQ + "|" + SQ, R.color.syn_string);
                add(BLOCK_COMMENT, R.color.syn_comment);
                break;
            case "js":
            case "mjs":
            case "ts":
                add(NUMBER, R.color.syn_number);
                add(JS_KEYWORDS, R.color.syn_keyword);
                add(DQ + "|" + SQ + "|`(?:\\\\.|[^`\\\\])*`", R.color.syn_string);
                add("//[^\\n]*|" + BLOCK_COMMENT, R.color.syn_comment);
                break;
            case "json":
                add(NUMBER, R.color.syn_number);
                add("\\b(?:true|false|null)\\b", R.color.syn_keyword);
                add(DQ, R.color.syn_string);
                add("\"(?:\\\\.|[^\"\\\\\\n])*\"(?=\\s*:)", R.color.syn_attr);
                break;
            case "php":
                add(NUMBER, R.color.syn_number);
                add(PHP_KEYWORDS, R.color.syn_keyword);
                add("\\$\\w+", R.color.syn_attr);
                add("<\\?php|<\\?=|\\?>", R.color.syn_tag);
                add(DQ + "|" + SQ, R.color.syn_string);
                add("//[^\\n]*|#[^\\n]*|" + BLOCK_COMMENT, R.color.syn_comment);
                break;
            case "py":
                add(NUMBER, R.color.syn_number);
                add(PY_KEYWORDS, R.color.syn_keyword);
                add("\"\"\"[\\s\\S]*?\"\"\"|'''[\\s\\S]*?'''|" + DQ + "|" + SQ, R.color.syn_string);
                add("#[^\\n]*", R.color.syn_comment);
                break;
            default:
                add(NUMBER, R.color.syn_number);
                add(DQ + "|" + SQ, R.color.syn_string);
                break;
        }
    }

    /** Re-colours the whole text. Later rules win where matches overlap. */
    void apply(Editable text) {
        HlSpan[] old = text.getSpans(0, text.length(), HlSpan.class);
        for (HlSpan span : old) text.removeSpan(span);
        if (text.length() > MAX_CHARS) return;
        for (Rule rule : rules) {
            Matcher m = rule.pattern.matcher(text);
            while (m.find()) {
                if (m.end() > m.start()) {
                    text.setSpan(new HlSpan(rule.color), m.start(), m.end(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
    }
}

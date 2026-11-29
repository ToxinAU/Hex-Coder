package com.hex.coder.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/** Registry of supported AI providers. Add a new entry here to support another one. */
public final class Providers {

    public static final class Info {
        public final String id;
        public final String label;
        public final String defaultModel;
        /** True for providers the user added themselves. */
        public final boolean custom;
        private final Supplier<AiProvider> factory;

        Info(String id, String label, String defaultModel, boolean custom,
             Supplier<AiProvider> factory) {
            this.id = id;
            this.label = label;
            this.defaultModel = defaultModel;
            this.custom = custom;
            this.factory = factory;
        }

        public AiProvider create() {
            return factory.get();
        }
    }

    private static final List<Info> ALL = new ArrayList<>();

    static {
        ALL.add(new Info("anthropic", "Claude (Anthropic)", "claude-sonnet-5-5", false,
                AnthropicProvider::new));
        ALL.add(new Info("openai", "OpenAI", "gpt-4o", false,
                () -> new OpenAiCompatProvider("https://api.openai.com/v1/chat/completions")));
        ALL.add(new Info("gemini", "Google Gemini", "gemini-3.8-flash", false,
                () -> new OpenAiCompatProvider(
                        "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions")));
        ALL.add(new Info("openrouter", "OpenRouter", "openai/gpt-4o", false,
                () -> new OpenAiCompatProvider("https://openrouter.ai/api/v1/chat/completions")));
    }

    private Providers() {
    }

    /** Built-in providers followed by the user's custom ones ({id, label, url} each). */
    public static List<Info> all(List<String[]> customs) {
        List<Info> out = new ArrayList<>(ALL);
        for (String[] c : customs) {
            String url = normalizeUrl(c[2]);
            out.add(new Info(c[0], c[1], "", true, () -> new OpenAiCompatProvider(url)));
        }
        return Collections.unmodifiableList(out);
    }

    public static Info get(String id, List<String[]> customs) {
        for (Info info : all(customs)) {
            if (info.id.equals(id)) return info;
        }
        return ALL.get(0);
    }

    /** Accepts a base URL or the full endpoint and returns the chat completions URL. */
    public static String normalizeUrl(String url) {
        String u = url.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u.endsWith("/chat/completions") ? u : u + "/chat/completions";
    }
}

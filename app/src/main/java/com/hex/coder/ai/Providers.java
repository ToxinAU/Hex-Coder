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
        private final Supplier<AiProvider> factory;

        Info(String id, String label, String defaultModel, Supplier<AiProvider> factory) {
            this.id = id;
            this.label = label;
            this.defaultModel = defaultModel;
            this.factory = factory;
        }

        public AiProvider create() {
            return factory.get();
        }
    }

    private static final List<Info> ALL = new ArrayList<>();

    static {
        ALL.add(new Info("anthropic", "Claude (Anthropic)", "claude-sonnet-5-5",
                AnthropicProvider::new));
        ALL.add(new Info("openai", "OpenAI", "gpt-4o",
                () -> new OpenAiCompatProvider("https://api.openai.com/v1/chat/completions")));
        ALL.add(new Info("gemini", "Google Gemini", "gemini-2.0-flash",
                () -> new OpenAiCompatProvider(
                        "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions")));
        ALL.add(new Info("openrouter", "OpenRouter", "openai/gpt-4o",
                () -> new OpenAiCompatProvider("https://openrouter.ai/api/v1/chat/completions")));
    }

    private Providers() {
    }

    public static List<Info> all() {
        return Collections.unmodifiableList(ALL);
    }

    public static Info get(String id) {
        for (Info info : ALL) {
            if (info.id.equals(id)) return info;
        }
        return ALL.get(0);
    }
}

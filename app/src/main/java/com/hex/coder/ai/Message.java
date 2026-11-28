package com.hex.coder.ai;

/** One chat message. role is "user" or "assistant". */
public final class Message {
    public final String role;
    public final String content;

    public Message(String role, String content) {
        this.role = role;
        this.content = content;
    }
}

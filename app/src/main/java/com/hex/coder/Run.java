package com.hex.coder;

import android.content.Context;
import android.content.Intent;

/** Picks the right screen for running a project file. */
final class Run {

    private Run() {
    }

    static boolean isRunnable(String path) {
        String n = path.toLowerCase();
        String leaf = n.substring(n.lastIndexOf('/') + 1);
        return n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".php") || n.endsWith(".py")
                || leaf.equals("server.js") || leaf.equals("app.js") || leaf.equals("index.js");
    }

    static Intent intentFor(Context context, String path) {
        if (path.toLowerCase().endsWith(".py")) {
            return new Intent(context, ScriptRunActivity.class)
                    .putExtra(ScriptRunActivity.EXTRA_PATH, path);
        }
        return new Intent(context, PreviewActivity.class)
                .putExtra(PreviewActivity.EXTRA_PATH, path);
    }
}

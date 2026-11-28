package com.hex.coder;

import android.content.Context;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.appcompat.app.AlertDialog;

import java.util.function.Consumer;

final class Dialogs {

    private Dialogs() {
    }

    /** Shows a dialog with one text field; calls onOk with the trimmed, non-empty text. */
    static void prompt(Context context, String title, String hint, String initial,
                       Consumer<String> onOk) {
        EditText field = new EditText(context);
        field.setHint(hint);
        field.setText(initial);
        field.setSingleLine(true);
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        FrameLayout box = new FrameLayout(context);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(field, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("OK", (d, w) -> {
                    String value = field.getText().toString().trim();
                    if (!value.isEmpty()) onOk.accept(value);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

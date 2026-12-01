package com.hex.coder;

import android.content.Context;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class Dialogs {

    private Dialogs() {
    }

    /** Dialog with several text fields; secret fields are masked. Empty fields are allowed. */
    static void promptFields(Context context, String title, String[] hints, boolean[] secret,
                             Consumer<String[]> onOk) {
        String[] empty = new String[hints.length];
        java.util.Arrays.fill(empty, "");
        promptFields(context, title, hints, secret, empty, onOk);
    }

    /** Same, with starting text for each field. */
    static void promptFields(Context context, String title, String[] hints, boolean[] secret,
                             String[] initial, Consumer<String[]> onOk) {
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        EditText[] fields = new EditText[hints.length];
        for (int i = 0; i < hints.length; i++) {
            fields[i] = new EditText(context);
            fields[i].setHint(hints[i]);
            fields[i].setSingleLine(true);
            fields[i].setText(initial[i]);
            if (secret[i]) {
                fields[i].setInputType(android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            }
            box.addView(fields[i]);
        }
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("OK", (d, w) -> {
                    String[] values = new String[fields.length];
                    for (int i = 0; i < fields.length; i++) {
                        values[i] = fields[i].getText().toString().trim();
                    }
                    onOk.accept(values);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Shows a dialog with two text fields; both must be filled in. */
    static void prompt2(Context context, String title, String hint1, String hint2,
                        BiConsumer<String, String> onOk) {
        EditText first = new EditText(context);
        first.setHint(hint1);
        first.setSingleLine(true);
        EditText second = new EditText(context);
        second.setHint(hint2);
        second.setSingleLine(true);
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(first);
        box.addView(second);
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("Add", (d, w) -> {
                    String a = first.getText().toString().trim();
                    String b = second.getText().toString().trim();
                    if (!a.isEmpty() && !b.isEmpty()) onOk.accept(a, b);
                })
                .setNegativeButton("Cancel", null)
                .show();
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

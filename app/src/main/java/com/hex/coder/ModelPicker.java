package com.hex.coder;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.hex.coder.ai.Providers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Switching provider and model from the chat and the editor. Given an API key (and a URL for
 * custom providers) the model list is fetched from the provider, so nothing has to be typed.
 */
final class ModelPicker {

    private ModelPicker() {
    }

    /** Pick a provider, then one of its models. onChanged runs after the choice is saved. */
    static void show(Activity activity, SecureStore store, Runnable onChanged) {
        List<Providers.Info> providers = Providers.all(store.customProviders());
        List<String> labels = new ArrayList<>();
        for (Providers.Info p : providers) {
            labels.add((p.id.equals(store.getProvider()) ? "\u2713  " : "") + p.label);
        }
        labels.add("+ Add custom provider");
        new AlertDialog.Builder(activity)
                .setTitle("Provider")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    if (which == providers.size()) {
                        addCustom(activity, store, onChanged);
                    } else {
                        chooseModel(activity, store, providers.get(which), onChanged);
                    }
                })
                .show();
    }

    private static void addCustom(Activity activity, SecureStore store, Runnable onChanged) {
        Dialogs.promptFields(activity, "Custom provider (OpenAI-compatible)",
                new String[]{"Name, e.g. My server", "URL, e.g. https://api.example.com/v1",
                        "API key (optional)"},
                new boolean[]{false, false, true}, v -> {
                    if (v[0].isEmpty() || !(v[1].startsWith("http://") || v[1].startsWith("https://"))) {
                        Toast.makeText(activity, "Enter a name and a URL starting with http(s)://",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    String id = store.addCustom(v[0], v[1]);
                    if (id == null) return;
                    store.save(id, v[2], "");
                    chooseModel(activity, store, Providers.get(id, store.customProviders()), onChanged);
                });
    }

    private static void chooseModel(Activity activity, SecureStore store, Providers.Info info,
                                    Runnable onChanged) {
        String key = store.getKey(info.id);
        if (key.isEmpty() && !info.custom && !info.id.equals("openrouter")) {
            Dialogs.prompt(activity, "API key for " + info.label, "Paste your API key", "", k -> {
                store.save(info.id, k, store.getModel(info.id, info.defaultModel));
                chooseModel(activity, store, info, onChanged);
            });
            return;
        }
        pick(activity, info, key, customUrl(store, info.id), model -> {
            store.save(info.id, store.getKey(info.id), model);
            Toast.makeText(activity, "Using " + model, Toast.LENGTH_SHORT).show();
            if (onChanged != null) onChanged.run();
        });
    }

    static String customUrl(SecureStore store, String providerId) {
        for (String[] c : store.customProviders()) {
            if (c[0].equals(providerId)) return c[2];
        }
        return null;
    }

    /** Fetches the model list and lets the person pick one (with a search box). */
    static void pick(Activity activity, Providers.Info info, String key, String customUrl,
                     Consumer<String> onPicked) {
        Toast.makeText(activity, "Loading models\u2026", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                List<String> models = ModelCatalog.fetch(info.id, customUrl, key);
                activity.runOnUiThread(() -> showList(activity, info, models, onPicked));
            } catch (IOException e) {
                activity.runOnUiThread(() -> manual(activity, info, e.getMessage(), onPicked));
            }
        }, "hexcoder-models").start();
    }

    private static void showList(Activity activity, Providers.Info info, List<String> models,
                                 Consumer<String> onPicked) {
        if (models.isEmpty()) {
            manual(activity, info, "The provider returned no models", onPicked);
            return;
        }
        int pad = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        EditText filter = new EditText(activity);
        filter.setHint("Search " + models.size() + " models");
        filter.setSingleLine(true);
        ListView list = new ListView(activity);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                activity, android.R.layout.simple_list_item_1, new ArrayList<>(models));
        list.setAdapter(adapter);
        box.addView(filter);
        box.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Math.round(360 * activity.getResources().getDisplayMetrics().density)));
        filter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                adapter.getFilter().filter(s);
            }
        });
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(info.label + " models")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Type name", (d, w) -> manual(activity, info, null, onPicked))
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            String model = adapter.getItem(position);
            dialog.dismiss();
            if (model != null) onPicked.accept(model);
        });
        dialog.show();
    }

    private static void manual(Activity activity, Providers.Info info, String reason,
                               Consumer<String> onPicked) {
        String title = reason == null ? "Model name"
                : "Could not load models (" + reason + "). Type the model name";
        Dialogs.prompt(activity, title, info.defaultModel.isEmpty() ? "model name" : info.defaultModel,
                info.defaultModel, onPicked);
    }
}

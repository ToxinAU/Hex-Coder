package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Lists saved chats. Tap to open, long-press to delete. */
public class HistoryActivity extends AppCompatActivity {

    public static final String EXTRA_ID = "id";

    private ChatStore store;
    private ArrayAdapter<String> adapter;
    private final List<ChatStore.Meta> chats = new ArrayList<>();
    private final List<String> titles = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);
        Ui.bindBack(this);

        store = new ChatStore(this);
        ListView list = findViewById(R.id.historyList);
        adapter = new ArrayAdapter<>(this, R.layout.item_file, titles);
        list.setAdapter(adapter);
        list.setEmptyView(findViewById(R.id.historyEmpty));

        list.setOnItemClickListener((parent, view, position, id) -> {
            Intent result = new Intent();
            result.putExtra(EXTRA_ID, chats.get(position).id);
            setResult(RESULT_OK, result);
            finish();
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            ChatStore.Meta chat = chats.get(position);
            new AlertDialog.Builder(this)
                    .setTitle("Delete this chat?")
                    .setMessage(chat.title)
                    .setPositiveButton("Delete", (d, w) -> {
                        try {
                            store.delete(chat.id);
                        } catch (IOException e) {
                            Toast.makeText(this, String.valueOf(e.getMessage()),
                                    Toast.LENGTH_SHORT).show();
                        }
                        refresh();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return true;
        });
        refresh();
    }

    private void refresh() {
        chats.clear();
        chats.addAll(store.list());
        titles.clear();
        for (ChatStore.Meta c : chats) titles.add(c.title);
        adapter.notifyDataSetChanged();
    }
}

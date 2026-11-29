package com.hex.coder;

import android.content.Context;

import com.hex.coder.ai.Message;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Saves chats as small JSON files in the app's private storage. */
public final class ChatStore {

    public static final class Meta {
        public final String id;
        public final String title;
        public final long updated;

        Meta(String id, String title, long updated) {
            this.id = id;
            this.title = title;
            this.updated = updated;
        }
    }

    private static final int MAX_LISTED = 100;

    private final File dir;

    public ChatStore(Context context) {
        dir = new File(context.getFilesDir(), "chats");
        dir.mkdirs();
    }

    public List<Meta> list() {
        List<Meta> out = new ArrayList<>();
        File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) return out;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = 0; i < files.length && i < MAX_LISTED; i++) {
            String name = files[i].getName();
            String id = name.substring(0, name.length() - 5);
            try {
                JSONObject o = new JSONObject(readAll(files[i]));
                out.add(new Meta(id, o.optString("title", "Chat"), o.optLong("updated")));
            } catch (IOException | JSONException e) {
                // skip unreadable chat
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.updated, a.updated));
        return out;
    }

    public List<Message> load(String id) throws IOException, JSONException {
        JSONObject o = new JSONObject(readAll(fileFor(id)));
        JSONArray array = o.getJSONArray("messages");
        List<Message> out = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject m = array.getJSONObject(i);
            out.add(new Message(m.getString("role"), m.getString("content")));
        }
        return out;
    }

    public void save(String id, String title, List<Message> messages)
            throws IOException, JSONException {
        JSONArray array = new JSONArray();
        for (Message m : messages) {
            array.put(new JSONObject().put("role", m.role).put("content", m.content));
        }
        JSONObject o = new JSONObject()
                .put("title", title)
                .put("updated", System.currentTimeMillis())
                .put("messages", array);
        try (FileOutputStream out = new FileOutputStream(fileFor(id))) {
            out.write(o.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    public void delete(String id) throws IOException {
        fileFor(id).delete();
    }

    private File fileFor(String id) throws IOException {
        if (!id.matches("\\d{1,20}")) throw new IOException("Invalid chat id");
        return new File(dir, id + ".json");
    }

    private static String readAll(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}

package com.termux.app.ssh;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class SshBookmarkManager {

    private static final String PREFS_NAME = "termux_ssh_bookmarks";
    private static final String KEY_BOOKMARKS = "bookmarks";

    private final SharedPreferences mPrefs;

    public SshBookmarkManager(Context context) {
        mPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public List<SshBookmark> getAll() {
        List<SshBookmark> list = new ArrayList<>();
        String json = mPrefs.getString(KEY_BOOKMARKS, "[]");
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                list.add(fromJson(arr.getJSONObject(i)));
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    public void save(SshBookmark bookmark) {
        if (bookmark.id == null || bookmark.id.isEmpty()) {
            bookmark.id = UUID.randomUUID().toString();
        }
        List<SshBookmark> list = getAll();
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(bookmark.id)) {
                list.set(i, bookmark);
                found = true;
                break;
            }
        }
        if (!found) list.add(bookmark);
        persist(list);
    }

    public void delete(String id) {
        List<SshBookmark> list = getAll();
        list.removeIf(b -> b.id.equals(id));
        persist(list);
    }

    private void persist(List<SshBookmark> list) {
        JSONArray arr = new JSONArray();
        for (SshBookmark b : list) arr.put(toJson(b));
        mPrefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply();
    }

    private SshBookmark fromJson(JSONObject obj) throws JSONException {
        SshBookmark b = new SshBookmark();
        b.id = obj.getString("id");
        b.name = obj.optString("name", "");
        b.host = obj.optString("host", "");
        b.user = obj.optString("user", "");
        b.port = obj.optInt("port", 22);
        b.identityFile = obj.optString("identityFile", "");
        b.password = obj.optString("password", "");
        return b;
    }

    private JSONObject toJson(SshBookmark b) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("id", b.id);
            obj.put("name", b.name != null ? b.name : "");
            obj.put("host", b.host != null ? b.host : "");
            obj.put("user", b.user != null ? b.user : "");
            obj.put("port", b.port);
            obj.put("identityFile", b.identityFile != null ? b.identityFile : "");
            obj.put("password", b.password != null ? b.password : "");
        } catch (JSONException ignored) {
        }
        return obj;
    }
}

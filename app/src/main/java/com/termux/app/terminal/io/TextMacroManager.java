package com.termux.app.terminal.io;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class TextMacroManager {

    private static final String PREFS_NAME = "termux_text_macros";
    private static final String KEY_MACROS = "macros";
    private static final String KEY_INITIALIZED = "initialized_v2";

    private final SharedPreferences mPrefs;

    public TextMacroManager(Context context) {
        mPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!mPrefs.getBoolean(KEY_INITIALIZED, false)) {
            seedDefaults();
        }
    }

    /** Pre-populate with useful defaults on first run. */
    private void seedDefaults() {
        List<TextMacro> defaults = new ArrayList<>();
        defaults.add(new TextMacro(uuid(), "yes", "yes", true));
        defaults.add(new TextMacro(uuid(), "no", "no", true));
        defaults.add(new TextMacro(uuid(), "continue", "continue", true));
        persist(defaults);
        mPrefs.edit().putBoolean(KEY_INITIALIZED, true).apply();
    }

    public List<TextMacro> getAll() {
        List<TextMacro> list = new ArrayList<>();
        String json = mPrefs.getString(KEY_MACROS, "[]");
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                list.add(fromJson(arr.getJSONObject(i)));
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    public void save(TextMacro macro) {
        if (macro.id == null || macro.id.isEmpty()) {
            macro.id = uuid();
        }
        List<TextMacro> list = getAll();
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(macro.id)) {
                list.set(i, macro);
                found = true;
                break;
            }
        }
        if (!found) list.add(macro);
        persist(list);
    }

    public void delete(String id) {
        List<TextMacro> list = getAll();
        list.removeIf(m -> m.id.equals(id));
        persist(list);
    }

    private void persist(List<TextMacro> list) {
        JSONArray arr = new JSONArray();
        for (TextMacro m : list) arr.put(toJson(m));
        mPrefs.edit().putString(KEY_MACROS, arr.toString()).apply();
    }

    private TextMacro fromJson(JSONObject obj) throws JSONException {
        TextMacro m = new TextMacro();
        m.id = obj.getString("id");
        m.label = obj.optString("label", "");
        m.text = obj.optString("text", "");
        m.sendEnter = obj.optBoolean("sendEnter", false);
        return m;
    }

    private JSONObject toJson(TextMacro m) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("id", m.id);
            obj.put("label", m.label != null ? m.label : "");
            obj.put("text", m.text != null ? m.text : "");
            obj.put("sendEnter", m.sendEnter);
        } catch (JSONException ignored) {
        }
        return obj;
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }
}

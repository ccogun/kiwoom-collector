package com.ccogun.kiwoomcollector;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;

/** 폰 안 저장소(앱 전용 폴더): trades.json(체결), settings.json(설정·토큰), log.json(기록) */
public class Store {
    static final Object LOCK = new Object();

    static File file(Context c, String n) { return new File(c.getFilesDir(), n); }

    static String read(Context c, String n, String def) {
        synchronized (LOCK) {
            File x = file(c, n);
            if (!x.exists()) return def;
            try (FileInputStream in = new FileInputStream(x)) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
                return b.toString("UTF-8");
            } catch (IOException e) {
                return def;
            }
        }
    }

    static void write(Context c, String n, String s) {
        synchronized (LOCK) {
            File tmp = file(c, n + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                o.write(s.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                return;
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(file(c, n));
        }
    }

    static JSONArray trades(Context c) {
        try { return new JSONArray(read(c, "trades.json", "[]")); } catch (JSONException e) { return new JSONArray(); }
    }

    static JSONObject settings(Context c) {
        try { return new JSONObject(read(c, "settings.json", "{}")); } catch (JSONException e) { return new JSONObject(); }
    }

    static void saveSettings(Context c, JSONObject s) { write(c, "settings.json", s.toString()); }

    static void log(Context c, String msg) {
        synchronized (LOCK) {
            JSONArray a;
            try { a = new JSONArray(read(c, "log.json", "[]")); } catch (JSONException e) { a = new JSONArray(); }
            JSONObject o = new JSONObject();
            try { o.put("t", System.currentTimeMillis()); o.put("m", msg); } catch (JSONException ignored) { }
            a.put(o);
            JSONArray b = new JSONArray();
            for (int i = Math.max(0, a.length() - 300); i < a.length(); i++) b.put(a.opt(i));
            write(c, "log.json", b.toString());
        }
    }

    /** 자동 수집분 추가(알림 메시지 고유 번호로만 중복 확인). 추가된 수 */
    static int addLive(Context c, List<JSONObject> add) {
        synchronized (LOCK) {
            JSONArray a = trades(c);
            HashSet<String> ids = new HashSet<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject t = a.optJSONObject(i);
                if (t != null) ids.add(t.optString("id"));
            }
            int n = 0;
            for (JSONObject t : add) {
                if (ids.add(t.optString("id"))) { a.put(t); n++; }
            }
            if (n > 0) write(c, "trades.json", a.toString());
            return n;
        }
    }
}

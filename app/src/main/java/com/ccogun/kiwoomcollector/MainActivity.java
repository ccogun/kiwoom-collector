package com.ccogun.kiwoomcollector;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;

/** 화면은 assets/index.html(WebView). 데이터는 Store(폰 안)에 있고 Native 브리지로 주고받음 */
public class MainActivity extends Activity {
    static WeakReference<MainActivity> current = new WeakReference<>(null);
    static final int REQ_TXT = 11, REQ_BACKUP_IN = 12, REQ_BACKUP_OUT = 13;
    WebView web;
    String pendingExport;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("https".equals(u.getScheme()) || "http".equals(u.getScheme())) {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                    return true;
                }
                return false;
            }
        });
        // 확인창(confirm)·알림창을 띄우려면 필요 — 없으면 '업데이트'·'삭제' 확인이 조용히 취소됨
        web.setWebChromeClient(new android.webkit.WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "Native");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        current = new WeakReference<>(this);
        js("window.reload&&reload()");
    }

    @Override
    protected void onPause() {
        super.onPause();
        current = new WeakReference<>(null);
    }

    @Override
    public void onBackPressed() {
        if (web != null) web.evaluateJavascript("window.goBack?goBack():false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
        else super.onBackPressed();
    }

    static void refreshIfOpen() {
        MainActivity a = current.get();
        if (a != null) a.js("window.reload&&reload()");
    }

    void js(String code) { runOnUiThread(() -> { if (web != null) web.evaluateJavascript(code, null); }); }

    void callback(String fn, String text) { js("window." + fn + "&&" + fn + "(" + JSONObject.quote(text) + ")"); }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            if (req == REQ_TXT || req == REQ_BACKUP_IN) {
                String text;
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int r;
                    while (in != null && (r = in.read(buf)) > 0) b.write(buf, 0, r);
                    text = b.toString("UTF-8");
                }
                if (text.startsWith("﻿")) text = text.substring(1);
                callback(req == REQ_TXT ? "onTxt" : "onBackup", text);
            } else if (req == REQ_BACKUP_OUT && pendingExport != null) {
                try (OutputStream o = getContentResolver().openOutputStream(u)) {
                    if (o != null) o.write(pendingExport.getBytes(StandardCharsets.UTF_8));
                }
                pendingExport = null;
                callback("toast", "백업 파일을 저장했어요");
            }
        } catch (Exception e) {
            callback("toast", "파일 처리 실패: " + e.getMessage());
        }
    }

    class Bridge {
        @JavascriptInterface public String getTrades() { return Store.trades(MainActivity.this).toString(); }

        @JavascriptInterface public void saveTrades(String json) { Store.write(MainActivity.this, "trades.json", json); }

        @JavascriptInterface public String getSettings() {
            JSONObject s = Store.settings(MainActivity.this);
            try { s.put("hasToken", s.optString("token").length() > 0); s.remove("token"); } catch (Exception ignored) { }
            return s.toString();
        }

        @JavascriptInterface public void setSetting(String key, String json) {
            JSONObject s = Store.settings(MainActivity.this);
            try { s.put(key, new JSONObject("{\"v\":" + json + "}").get("v")); } catch (Exception ignored) { }
            Store.saveSettings(MainActivity.this, s);
        }

        @JavascriptInterface public void setToken(String t) {
            JSONObject s = Store.settings(MainActivity.this);
            try { s.put("token", t == null ? "" : t.trim()); } catch (Exception ignored) { }
            Store.saveSettings(MainActivity.this, s);
        }

        @JavascriptInterface public String getLog() { return Store.read(MainActivity.this, "log.json", "[]"); }

        @JavascriptInterface public void log(String m) { Store.log(MainActivity.this, m); }

        @JavascriptInterface public boolean notifEnabled() {
            String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return flat != null && flat.contains(new ComponentName(MainActivity.this, TradeListener.class).flattenToString());
        }

        @JavascriptInterface public void quotes(String namesJson) {
            new Thread(() -> callback("onQuotes", Quotes.fetch(getApplicationContext(), namesJson))).start();
        }

        @JavascriptInterface public void rebind() {
            try {
                android.service.notification.NotificationListenerService.requestRebind(new ComponentName(MainActivity.this, TradeListener.class));
                Store.log(MainActivity.this, "알림 읽기 다시 연결 요청");
            } catch (Throwable e) { Store.log(MainActivity.this, "다시 연결 실패: " + e); }
        }

        @JavascriptInterface public void openNotifSettings() {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }

        @JavascriptInterface public void pickTxt() {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(i, REQ_TXT);
        }

        @JavascriptInterface public void pickBackup() {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(i, REQ_BACKUP_IN);
        }

        @JavascriptInterface public void exportBackup(String json, String fname) {
            pendingExport = json;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE, fname);
            startActivityForResult(i, REQ_BACKUP_OUT);
        }

        @JavascriptInterface public void syncNow() {
            new Thread(() -> callback("onSync", Sync.run(getApplicationContext(), "직접 실행"))).start();
        }

        @JavascriptInterface public void openUrl(String url) {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        }

        /** 새 버전 APK를 받아 바로 설치 화면 띄우기(앱 안 업데이트) */
        @JavascriptInterface public void installUpdate(String url) {
            if (!getPackageManager().canRequestPackageInstalls()) {
                callback("onInstall", "업데이트하려면 '이 출처 허용'을 켜고 돌아와 다시 눌러 주세요");
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                return;
            }
            new Thread(() -> {
                String r = Updater.install(MainActivity.this, url);
                if (r != null) callback("onInstall", r);
            }).start();
        }

        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
        }
    }
}

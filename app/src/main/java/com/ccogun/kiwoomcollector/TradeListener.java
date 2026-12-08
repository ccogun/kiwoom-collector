package com.ccogun.kiwoomcollector;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 카카오톡 알림 중 '[키움]체결통보'만 읽어 체결 내역에 쌓는다(알림 접근 권한 필요). */
public class TradeListener extends NotificationListenerService {

    @Override
    public void onListenerConnected() {
        Store.log(this, "알림 읽기 연결됨");
        setDiag(this, "listenerAt", System.currentTimeMillis());
    }

    @Override
    public void onListenerDisconnected() {
        Store.log(this, "알림 읽기 연결 끊김 — 다시 연결 요청");
        try { requestRebind(new ComponentName(this, TradeListener.class)); } catch (Throwable ignored) { }
    }

    static void setDiag(Context c, String k, Object v) {
        synchronized (Store.LOCK) {
            JSONObject s = Store.settings(c);
            try { s.put(k, v); } catch (Exception ignored) { }
            Store.saveSettings(c, s);
        }
    }

    static String str(Bundle ex, String k) {
        CharSequence v = ex.getCharSequence(k);
        return v == null ? "" : v.toString();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!"com.kakao.talk".equals(sbn.getPackageName())) return;
            Bundle ex = sbn.getNotification().extras;
            if (ex == null) return;
            String title = str(ex, Notification.EXTRA_TITLE), conv = str(ex, Notification.EXTRA_CONVERSATION_TITLE);
            StringBuilder all = new StringBuilder(title).append(" | ").append(conv).append(" | ");
            List<JSONObject> got = new ArrayList<>();
            // ① 대화형 알림: 메시지마다 본문·시각(지난 메시지가 다시 실려 와도 같은 번호라 중복 안 됨)
            Parcelable[] ms = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (ms != null) {
                for (Parcelable p : ms) {
                    if (!(p instanceof Bundle)) continue;
                    Bundle b = (Bundle) p;
                    CharSequence tx = b.getCharSequence("text");
                    if (tx == null) continue;
                    String s = tx.toString();
                    all.append(s).append(" / ");
                    if (!s.contains("체결")) continue;
                    long tm = b.getLong("time", sbn.getPostTime());
                    got.addAll(Parser.parse(s, tm, "n:" + tm + ":" + s.hashCode()));
                }
            }
            // ② 일반 알림: 긴 본문 → 여러 줄 → 본문 순서로
            if (got.isEmpty()) {
                StringBuilder body = new StringBuilder(str(ex, Notification.EXTRA_BIG_TEXT));
                CharSequence[] lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
                if (lines != null) for (CharSequence l : lines) body.append("\n").append(l);
                if (body.length() == 0) body.append(str(ex, Notification.EXTRA_TEXT));
                String s = body.toString();
                all.append(s);
                if (s.contains("체결")) {
                    long tm = sbn.getPostTime();
                    got.addAll(Parser.parse(s, tm, "n:" + tm + ":" + s.hashCode()));
                }
            }
            String a = all.toString();
            boolean kiwoom = a.contains("키움") || a.contains("체결");
            if (!kiwoom) return;
            // 진단용: 마지막으로 본 키움 관련 카톡 알림(폰 안에만 저장)
            JSONObject d = new JSONObject();
            d.put("t", System.currentTimeMillis());
            d.put("title", title.isEmpty() ? conv : title);
            String sample = a.replace("\n", "⏎");
            d.put("sample", sample.length() > 160 ? sample.substring(0, 160) : sample);
            d.put("n", got.size());
            setDiag(this, "lastKakao", d);
            if (got.isEmpty()) {
                Store.log(this, "⚠ 키움 카톡 알림을 받았지만 체결 내용을 못 읽음: " + (sample.length() > 120 ? sample.substring(0, 120) : sample));
                MainActivity.refreshIfOpen();
                return;
            }
            int n = Store.addLive(this, got);
            if (n > 0) {
                StringBuilder sb = new StringBuilder();
                for (JSONObject t : got) {
                    sb.append(t.optString("name")).append(" ")
                            .append("buy".equals(t.optString("side")) ? "매수 " : "매도 ")
                            .append(t.optLong("qty")).append("주 ").append(t.optString("price")).append("원  ");
                }
                Store.log(this, "체결 수집: " + sb.toString().trim());
                MainActivity.refreshIfOpen();
                final Context app = getApplicationContext();
                new Thread(() -> Sync.run(app, "체결")).start();
            }
        } catch (Throwable e) {
            Store.log(this, "수집 오류: " + e);
        }
    }
}

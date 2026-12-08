package com.ccogun.kiwoomcollector;

import android.app.Notification;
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
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!"com.kakao.talk".equals(sbn.getPackageName())) return;
            Bundle ex = sbn.getNotification().extras;
            if (ex == null) return;
            List<JSONObject> got = new ArrayList<>();
            boolean seen = false;
            // 카톡은 대화형 알림 — 메시지마다 본문·시각이 따로 들어 있음(지난 메시지가 다시 실려 와도 같은 번호라 중복 안 됨)
            Parcelable[] ms = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (ms != null) {
                for (Parcelable p : ms) {
                    if (!(p instanceof Bundle)) continue;
                    Bundle b = (Bundle) p;
                    CharSequence tx = b.getCharSequence("text");
                    if (tx == null) continue;
                    String s = tx.toString();
                    if (!s.contains("체결통보")) continue;
                    seen = true;
                    long tm = b.getLong("time", sbn.getPostTime());
                    got.addAll(Parser.parse(s, tm, "n:" + tm + ":" + s.hashCode()));
                }
            }
            if (got.isEmpty()) {
                CharSequence big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
                CharSequence tx = big != null ? big : ex.getCharSequence(Notification.EXTRA_TEXT);
                if (tx != null && tx.toString().contains("체결통보")) {
                    seen = true;
                    String s = tx.toString();
                    long tm = sbn.getPostTime();
                    got.addAll(Parser.parse(s, tm, "n:" + tm + ":" + s.hashCode()));
                }
            }
            if (got.isEmpty()) {
                if (seen) Store.log(this, "⚠ 체결 알림을 읽었지만 형식을 해석하지 못함 — 카톡 txt 가져오기로 보완하세요");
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
                final android.content.Context app = getApplicationContext();
                new Thread(() -> Sync.run(app, "체결")).start();
            }
        } catch (Throwable e) {
            Store.log(this, "수집 오류: " + e);
        }
    }
}

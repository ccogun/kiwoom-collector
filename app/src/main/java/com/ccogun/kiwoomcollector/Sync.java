package com.ccogun.kiwoomcollector;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 체결 내역 → 주식 분석 앱(ccogun/stock-picks)의 docs/data/holdings.json 반영.
 * 올리는 것: 종목·평균 매수가·매수일·매도 완료 여부(수량·금액·손익은 폰 밖으로 안 나감).
 * - 감시 중 종목이 전량 매도되면 → 매도 완료 처리(서버 손절·익절 알림 중단)
 * - 감시 중 종목을 추가 매수하면 → 평균 매수가 갱신
 * - 최근 추천 종목을 새로 사면 → 감시 대상에 추가
 * - 매수 기록이 부족해 전량 매도인지 모르면 → 폰 알림으로 확인 요청
 */
public class Sync {
    static final String REPO = "ccogun/stock-picks", PATH = "docs/data/holdings.json";
    static final String API = "https://api.github.com/repos/" + REPO + "/contents/" + PATH;
    static final Object RUN = new Object();

    static String norm(String s) { return s == null ? "" : s.replaceAll("\\s+", "").toLowerCase(); }

    /** 종목별 현재 포지션(이동평균) */
    static class Pos {
        String name; long qty; double cost; boolean unknown;   // unknown: 매수 기록보다 많이 판 적 있음(가져오기 전 보유분)
        String openSince = "", lastDate = "", lastSide = "", lastSellDate = "", lastBuyDate = "";
        double lastSellPrice;
        double avg() { return qty > 0 ? cost / qty : 0; }
    }

    static Map<String, Pos> positions(JSONArray trades) {
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < trades.length(); i++) { JSONObject t = trades.optJSONObject(i); if (t != null) list.add(t); }
        list.sort((a, b) -> Long.compare(a.optLong("ts"), b.optLong("ts")));
        Map<String, Pos> P = new HashMap<>();
        for (JSONObject t : list) {
            String k = norm(t.optString("name"));
            Pos p = P.get(k);
            if (p == null) { p = new Pos(); p.name = t.optString("name"); P.put(k, p); }
            long q = t.optLong("qty");
            double pr = t.optDouble("price");
            String d = t.optString("date");
            if ("adjust".equals(t.optString("side"))) {   // 보유 수정(직접 맞춘 수량·평균가)
                if (p.qty == 0 && q > 0) p.openSince = d;
                p.qty = q; p.cost = q * pr; p.unknown = false; p.lastBuyDate = d;
                p.lastDate = d; p.lastSide = "buy";
                continue;
            }
            if ("buy".equals(t.optString("side"))) {
                if (p.qty == 0) { p.openSince = d; p.unknown = false; }
                p.qty += q; p.cost += q * pr; p.lastBuyDate = d;
            } else {
                long s = Math.min(q, p.qty);
                if (q > p.qty) p.unknown = true;
                if (p.qty > 0) p.cost -= p.avg() * s;
                p.qty -= s;
                if (p.qty == 0) p.cost = 0;
                p.lastSellDate = d; p.lastSellPrice = pr;
            }
            p.lastDate = d; p.lastSide = t.optString("side");
        }
        return P;
    }

    static String http(String method, String url, String token, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "kiwoom-collector");
        if (token != null && !token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String res = "";
        if (in != null) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            res = b.toString("UTF-8");
        }
        if (code >= 400) throw new HttpErr(code, res);
        return res;
    }

    static class HttpErr extends Exception {
        final int code;
        HttpErr(int code, String body) { super("HTTP " + code + " " + (body.length() > 120 ? body.substring(0, 120) : body)); this.code = code; }
    }

    /** @return 사람이 읽을 결과 한 줄 */
    static final String NTFY_TOPIC = "sp-c2a50f24aa22f3fd";   // 주식 분석 앱과 같은 알림 주제
    static final String APP_URL = "https://ccogun.github.io/stock-picks/";

    /** 주식 분석 앱에 반영(업로드) 완료되면 ntfy 알림. 공개 주제라 종목·매수/매도·평균가만(수량·금액 없음) */
    static void notifyApp(Context ctx, java.util.List<String> done) {
        new Thread(() -> {
            try {
                JSONObject n = new JSONObject();
                n.put("topic", NTFY_TOPIC);
                n.put("title", "[체결 반영] 주식 분석 앱 업데이트 완료");
                n.put("message", String.join("\n", done));
                n.put("tags", new org.json.JSONArray().put("white_check_mark"));
                n.put("priority", 3);
                n.put("click", APP_URL);
                HttpURLConnection c = (HttpURLConnection) new URL("https://ntfy.sh/").openConnection();
                c.setRequestMethod("POST"); c.setConnectTimeout(10000); c.setReadTimeout(10000); c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream o = c.getOutputStream()) { o.write(n.toString().getBytes(StandardCharsets.UTF_8)); }
                int code = c.getResponseCode();
                if (code >= 400) Store.log(ctx, "반영 완료 알림 실패: " + code);
            } catch (Exception e) {
                Store.log(ctx, "반영 완료 알림 실패: " + e);
            }
        }).start();
    }

    static String run(Context ctx, String why) {
        synchronized (RUN) {
            try {
                return doRun(ctx, why);
            } catch (Throwable e) {
                String m = "주식 앱 반영 실패: " + e.getMessage();
                Store.log(ctx, m);
                return m;
            }
        }
    }

    static String doRun(Context ctx, String why) throws Exception {
        JSONObject st = Store.settings(ctx);
        String token = st.optString("token", "");
        if (token.isEmpty()) return "GitHub 토큰이 없어 주식 앱에는 반영하지 않았어요(설정에서 입력).";
        Map<String, Pos> P = positions(Store.trades(ctx));
        JSONObject force = st.optJSONObject("forceSold");
        if (force == null) force = new JSONObject();
        JSONObject asked = st.optJSONObject("asked");
        if (asked == null) asked = new JSONObject();
        for (int attempt = 0; attempt < 3; attempt++) {
            JSONObject meta = new JSONObject(http("GET", API + "?ref=main", token, null));
            String sha = meta.optString("sha");
            String raw = new String(Base64.decode(meta.optString("content").replace("\n", ""), Base64.DEFAULT), StandardCharsets.UTF_8);
            JSONObject hj = new JSONObject(raw);
            JSONArray items = hj.optJSONArray("items");
            if (items == null) items = new JSONArray();
            JSONObject hist = hj.optJSONObject("history");
            if (hist == null) { hist = new JSONObject(); hj.put("history", hist); }
            long now = System.currentTimeMillis();
            List<String> done = new ArrayList<>();
            JSONArray keep = new JSONArray();
            java.util.HashSet<String> openNames = new java.util.HashSet<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) continue;
                String k = norm(it.optString("name")), at = it.optString("at"), id = it.optString("id");
                Pos p = P.get(k);
                String fd = force.optString(k, "");
                boolean forced = !fd.isEmpty() && fd.compareTo(at) >= 0;
                if (p != null || forced) {
                    boolean soldOut = p != null && p.qty == 0 && "sell".equals(p.lastSide) && p.lastSellDate.compareTo(at) >= 0;
                    if (soldOut && p.unknown && !forced) {
                        // 매수 기록이 부족해(가져오기 전 보유분) 전량 매도인지 확신 못 함 → 폰에 확인 요청
                        String key = k + "|" + p.lastSellDate;
                        if (!asked.has(key)) { ask(ctx, p.name, p.lastSellDate); asked.put(key, 1); }
                        soldOut = false;
                    }
                    if (soldOut || forced) {
                        JSONObject h = hist.optJSONObject(id);
                        if (h == null) { h = new JSONObject(); h.put("price", it.opt("price")); h.put("at", at); hist.put(id, h); }
                        JSONObject sold = new JSONObject();
                        sold.put("price", p != null && p.lastSellPrice > 0 ? p.lastSellPrice : it.optDouble("price"));
                        sold.put("at", p != null && !p.lastSellDate.isEmpty() ? p.lastSellDate : fd);
                        h.put("sold", sold);
                        h.put("u", now);
                        h.put("ticker", it.optString("ticker"));
                        h.put("name", it.optString("name"));
                        h.put("by", "체결 수집기");
                        done.add(it.optString("name") + " 매도 완료");
                        continue;   // items 에서 뺌 → 서버 감시·알림 중단
                    }
                    if (p != null && p.qty > 0 && !p.lastBuyDate.isEmpty() && p.lastBuyDate.compareTo(at) >= 0) {
                        double avg = Math.round(p.avg() * 100) / 100.0;
                        double old = it.optDouble("price");
                        if (old > 0 && Math.abs(avg / old - 1) > 0.003) {
                            it.put("price", avg);
                            JSONObject h = hist.optJSONObject(id);
                            if (h != null) { h.put("price", avg); h.put("u", now); }
                            done.add(it.optString("name") + " 평균가 " + Math.round(old) + "→" + Math.round(avg));
                        }
                    }
                }
                openNames.add(k);
                keep.put(it);
            }
            // 감시 목록에 없는 종목을 새로 샀으면 최근 추천과 맞춰 추가
            JSONArray picks = null;
            String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(new java.util.Date());
            for (Map.Entry<String, Pos> e : P.entrySet()) {
                Pos p = e.getValue();
                if (p.qty <= 0 || openNames.contains(e.getKey()) || p.lastBuyDate.isEmpty()) continue;
                if (daysBetween(p.lastBuyDate, today) > 3) continue;   // 오래된 가져오기 내역으로는 추가 안 함
                if (picks == null) picks = loadPicks();
                JSONObject best = null;
                for (int i = 0; i < picks.length(); i++) {
                    JSONObject pk = picks.optJSONObject(i);
                    if (pk == null || !norm(pk.optString("name")).equals(e.getKey())) continue;
                    String mk = pk.optString("market");
                    if (!(mk.equals("KOSPI") || mk.equals("KOSDAQ") || mk.equals("ETF_KR"))) continue;
                    if (pk.optString("recDate").compareTo(p.lastBuyDate) > 0) continue;
                    if (daysBetween(pk.optString("recDate"), p.lastBuyDate) > 30) continue;
                    if (best == null || pk.optString("recAt").compareTo(best.optString("recAt")) > 0) best = pk;
                }
                if (best == null) {
                    String key = e.getKey() + "|nopick|" + p.lastBuyDate;
                    if (!asked.has(key)) { Store.log(ctx, p.name + ": 최근 추천 목록에 없는 종목이라 서버 감시 대상에는 안 올림(기록만)"); asked.put(key, 1); }
                    continue;
                }
                String id = best.optString("id");
                JSONObject h0 = hist.optJSONObject(id);
                double avg = Math.round(p.avg() * 100) / 100.0;
                JSONArray prev = new JSONArray();
                if (h0 != null && h0.has("sold")) {
                    // 같은 추천으로 팔았다가 다시 산 경우: 지난 매매는 prev 에 간략히 남기고 새 매수가로 다시 시작
                    if (h0.optJSONArray("prev") != null) prev = h0.optJSONArray("prev");
                    JSONObject was = new JSONObject();
                    was.put("price", h0.opt("price")); was.put("at", h0.optString("at"));
                    was.put("sold", h0.optJSONObject("sold"));
                    if (h0.has("sells")) was.put("sells", h0.opt("sells"));
                    prev.put(was);
                }
                JSONObject it = new JSONObject();
                it.put("id", id); it.put("ticker", best.optString("ticker")); it.put("name", best.optString("name"));
                it.put("market", best.optString("market")); it.put("currency", best.optString("currency", "KRW"));
                it.put("price", avg); it.put("at", p.openSince.isEmpty() ? p.lastBuyDate : p.openSince);
                keep.put(it);
                JSONObject h = new JSONObject();
                h.put("price", avg); h.put("at", it.optString("at")); h.put("u", now);
                if (prev.length() > 0) h.put("prev", prev);
                h.put("ticker", best.optString("ticker")); h.put("name", best.optString("name")); h.put("by", "체결 수집기");
                hist.put(id, h);
                openNames.add(e.getKey());
                done.add(best.optString("name") + (prev.length() > 0 ? " 다시 매수 — 감시 재시작(평균가 " : " 감시 시작(평균가 ") + Math.round(avg) + ")");
            }
            st.put("asked", asked);
            Store.saveSettings(ctx, st);
            if (done.isEmpty()) {
                String m = "주식 앱 연결 확인 완료 — 바꿀 것 없음 (" + why + ")";
                st.put("lastSync", now); Store.saveSettings(ctx, st);
                if (!"체결".equals(why)) Store.log(ctx, m);
                return m;
            }
            hj.put("items", keep);
            hj.put("updated", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.KOREA).format(new java.util.Date()));
            JSONObject body = new JSONObject();
            body.put("message", "holdings: 체결 수집기 반영 — " + String.join(", ", done));
            body.put("content", Base64.encodeToString(hj.toString(1).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            body.put("sha", sha);
            body.put("branch", "main");
            try {
                http("PUT", API, token, body.toString());
            } catch (HttpErr e) {
                if (e.code == 409 || e.code == 422) continue;   // 그 사이 다른 기기가 고침 → 다시 받아서 적용
                throw e;
            }
            String m = "주식 앱 반영: " + String.join(", ", done);
            Store.log(ctx, m);
            notifyApp(ctx, done);
            st.put("lastSync", now);
            Store.saveSettings(ctx, st);
            return m;
        }
        return "주식 앱 반영 실패: 충돌이 계속돼요. 잠시 후 다시 시도하세요.";
    }

    static JSONArray loadPicks() {
        try {
            JSONObject j = new JSONObject(http("GET", "https://raw.githubusercontent.com/" + REPO + "/main/docs/data/picks.json", null, null));
            JSONArray a = j.optJSONArray("picks");
            return a == null ? new JSONArray() : a;
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static long daysBetween(String a, String b) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA);
            return Math.abs(f.parse(b).getTime() - f.parse(a).getTime()) / 86400000L;
        } catch (Exception e) {
            return 9999;
        }
    }

    // ── 폰 알림: 전량 매도인지 확인 요청 ──
    static final String CH = "ask";

    static void channel(Context ctx) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "확인 요청", NotificationManager.IMPORTANCE_HIGH));
    }

    static void ask(Context ctx, String name, String date) {
        try {
            channel(ctx);
            int nid = (name + date).hashCode();
            Intent yes = new Intent(ctx, ActionReceiver.class).setAction("SOLD")
                    .putExtra("name", name).putExtra("date", date).putExtra("nid", nid);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, nid, yes, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent open = new Intent(ctx, MainActivity.class);
            PendingIntent po = PendingIntent.getActivity(ctx, 1, open, PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(ctx, CH)
                    .setSmallIcon(android.R.drawable.stat_notify_more)
                    .setContentTitle(name + " 매도 — 전량 매도했나요?")
                    .setContentText("가져오기 전 매수분이 있어 남은 수량을 몰라요. 다 팔았으면 눌러 주세요.")
                    .setStyle(new Notification.BigTextStyle().bigText(
                            "가져오기 전 매수분이 있어 남은 수량을 몰라요. 다 팔았으면 '전량 매도'를 누르면 주식 앱의 손절·익절 알림이 멈춰요."))
                    .addAction(new Notification.Action.Builder(null, "전량 매도", pi).build())
                    .setContentIntent(po)
                    .setAutoCancel(true)
                    .build();
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(nid, n);
            Store.log(ctx, name + ": 전량 매도인지 확인 요청 알림 보냄");
        } catch (Throwable e) {
            Store.log(ctx, "확인 알림 실패: " + e);
        }
    }

    static void markForceSold(Context ctx, String name, String date) {
        JSONObject st = Store.settings(ctx);
        try {
            JSONObject f = st.optJSONObject("forceSold");
            if (f == null) f = new JSONObject();
            f.put(norm(name), date);
            st.put("forceSold", f);
            Store.saveSettings(ctx, st);
        } catch (Exception ignored) { }
    }
}

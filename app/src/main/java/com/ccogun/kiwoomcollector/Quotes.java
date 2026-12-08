package com.ccogun.kiwoomcollector;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** 보유 종목 현재가(네이버 증권) — 미실현(평가) 손익 계산용. 종목명 → 종목코드는 한 번 찾으면 폰에 저장 */
public class Quotes {
    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
        c.setRequestProperty("Referer", "https://m.stock.naver.com/");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            return b.toString("UTF-8");
        }
    }

    static double num(Object v) {
        try { return Double.parseDouble(String.valueOf(v).replace(",", "")); } catch (Exception e) { return Double.NaN; }
    }

    static String code(Context ctx, JSONObject codes, String name) {
        String c = codes.optString(name, "");
        if (!c.isEmpty()) return c;
        try {
            JSONObject j = new JSONObject(get("https://ac.stock.naver.com/ac?target=stock&q=" + URLEncoder.encode(name, "UTF-8")));
            JSONArray items = j.optJSONArray("items");
            String want = Sync.norm(name), first = "";
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null || !"KOR".equals(it.optString("nationCode"))) continue;
                String cd = it.optString("code");
                if (first.isEmpty()) first = cd;
                if (Sync.norm(it.optString("name")).equals(want)) { c = cd; break; }
            }
            if (c.isEmpty()) c = first;
            if (!c.isEmpty()) codes.put(name, c);
        } catch (Exception ignored) { }
        return c;
    }

    /** names: ["TIGER 인버스", ...] → {"TIGER 인버스": {"code","p","prev","at"}} */
    static String fetch(Context ctx, String namesJson) {
        JSONObject out = new JSONObject();
        try {
            JSONArray names = new JSONArray(namesJson);
            JSONObject st = Store.settings(ctx);
            JSONObject codes = st.optJSONObject("codes");
            if (codes == null) codes = new JSONObject();
            int before = codes.length();
            for (int i = 0; i < names.length(); i++) {
                String n = names.optString(i);
                String cd = code(ctx, codes, n);
                if (cd.isEmpty()) continue;
                try {
                    JSONObject d = new JSONObject(get("https://polling.finance.naver.com/api/realtime/domestic/stock/" + cd))
                            .getJSONArray("datas").getJSONObject(0);
                    double p = num(d.has("closePriceRaw") ? d.opt("closePriceRaw") : d.opt("closePrice"));
                    double ch = num(d.has("compareToPreviousClosePriceRaw") ? d.opt("compareToPreviousClosePriceRaw") : d.opt("compareToPreviousClosePrice"));
                    JSONObject om = d.optJSONObject("overMarketPriceInfo");
                    // 정규장이 닫혀 있고 넥스트레이드(시간외)가 열려 있으면 그 가격
                    if (!"OPEN".equals(d.optString("marketStatus")) && om != null && "OPEN".equals(om.optString("overMarketStatus"))) {
                        double op = num(om.has("overPriceRaw") ? om.opt("overPriceRaw") : om.opt("overPrice"));
                        if (!Double.isNaN(op) && op > 0) p = op;
                    }
                    if (Double.isNaN(p)) continue;
                    JSONObject q = new JSONObject();
                    q.put("code", cd);
                    q.put("p", p);
                    if (!Double.isNaN(ch)) q.put("prev", p - ch);
                    q.put("at", System.currentTimeMillis());
                    out.put(n, q);
                } catch (Exception ignored) { }
            }
            if (codes.length() != before) {
                synchronized (Store.LOCK) {
                    JSONObject s2 = Store.settings(ctx);
                    s2.put("codes", codes);
                    Store.saveSettings(ctx, s2);
                }
            }
        } catch (Exception ignored) { }
        return out.toString();
    }
}

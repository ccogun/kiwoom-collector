package com.ccogun.kiwoomcollector;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 키움 카톡 체결 알림 해석 — 화면 쪽 logic.js 의 parseBody 와 같은 규칙 */
public class Parser {
    static final Pattern BODY = Pattern.compile(
            "\\[키움\\]\\s*체결통보\\s*[\\r\\n]+\\s*([^\\r\\n]+?)\\s*[\\r\\n]+\\s*(매수|매도)\\s*([\\d,]+)\\s*주\\s*[\\r\\n]+\\s*평균단가\\s*([\\d,]+(?:\\.\\d+)?)\\s*원");

    static List<JSONObject> parse(String text, long time, String idBase) {
        List<JSONObject> out = new ArrayList<>();
        Matcher m = BODY.matcher(text == null ? "" : text);
        SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA);
        SimpleDateFormat h = new SimpleDateFormat("HH:mm", Locale.KOREA);
        TimeZone tz = TimeZone.getTimeZone("Asia/Seoul");
        d.setTimeZone(tz);
        h.setTimeZone(tz);
        int i = 0;
        while (m.find()) {
            try {
                JSONObject t = new JSONObject();
                t.put("id", idBase + ":" + (i++));
                t.put("ts", time);
                t.put("date", d.format(new Date(time)));
                t.put("time", h.format(new Date(time)));
                t.put("name", m.group(1).trim());
                t.put("side", "매수".equals(m.group(2)) ? "buy" : "sell");
                t.put("qty", Long.parseLong(m.group(3).replace(",", "")));
                double p = Double.parseDouble(m.group(4).replace(",", ""));
                if (p == Math.rint(p)) t.put("price", (long) p); else t.put("price", p);
                t.put("src", "live");
                out.add(t);
            } catch (JSONException | NumberFormatException ignored) { }
        }
        return out;
    }
}

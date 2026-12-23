// 체결 알림 해석·카톡 txt 가져오기·보유/손익 계산 (화면과 테스트가 같이 씀)
// 체결 1건 = {id, ts(밀리초), date "YYYY-MM-DD", time "HH:mm", name, side "buy"|"sell", qty, price, src "live"|"txt"}
(function (root) {
  "use strict";
  var BODY = /\[키움\]\s*체결통보\s*([\s\S]+?)\s*(매수|매도)\s*([\d,]+)\s*주\s*평균단가\s*([\d,]+(?:\.\d+)?)\s*원/g;   // 줄바꿈이 없어도 읽힘

  function num(s) { return +String(s).replace(/,/g, ""); }
  function pad(n) { return (n < 10 ? "0" : "") + n; }

  // 메시지 본문 하나에서 체결들 뽑기(한 메시지에 여러 건이 붙어 와도 처리)
  function parseBody(text) {
    var out = [], m;
    BODY.lastIndex = 0;
    while ((m = BODY.exec(String(text || "")))) {
      out.push({ name: m[1].replace(/\s+/g, " ").trim(), side: m[2] === "매수" ? "buy" : "sell", qty: num(m[3]), price: num(m[4]) });
    }
    return out;
  }

  function to24(ampm, h, mi) {
    h = +h; mi = +mi;
    if (ampm === "오후" && h < 12) h += 12;
    if (ampm === "오전" && h === 12) h = 0;
    return [h, mi];
  }

  // 카톡 '대화 내용 내보내기' txt → 체결 목록. 모바일(안드로이드·아이폰)·PC 형식 모두 처리
  function parseKakaoTxt(txt) {
    var lines = String(txt || "").replace(/\r\n?/g, "\n").split("\n");
    var msgs = [], cur = null, curDate = null;
    // 모바일: "2026년 12월 8일 오전 10:16, 키움증권 체결알림 : [키움]체결통보"
    var reMob = /^(\d{4})[년.]\s*(\d{1,2})[월.]\s*(\d{1,2})일?\.?\s*(오전|오후)\s*(\d{1,2}):(\d{2})\s*,\s*(.+?)\s*:\s?(.*)$/;
    // 아이폰 등: "2026. 12. 8. 오전 10:16, 키움증권 체결알림 : ..." (위 정규식이 처리) / 날짜만 있는 줄
    var reDate = /^-*\s*(\d{4})년\s*(\d{1,2})월\s*(\d{1,2})일.*?-*\s*$/;
    // PC: "[키움증권 체결알림] [오전 10:16] [키움]체결통보"
    var rePc = /^\[(.+?)\]\s*\[(오전|오후)\s*(\d{1,2}):(\d{2})\]\s?(.*)$/;
    function push() { if (cur) msgs.push(cur); cur = null; }
    for (var i = 0; i < lines.length; i++) {
      var L = lines[i], m;
      if ((m = reMob.exec(L))) {
        push();
        var hm = to24(m[4], m[5], m[6]);
        cur = { y: +m[1], mo: +m[2], d: +m[3], h: hm[0], mi: hm[1], who: m[7], text: m[8] };
        continue;
      }
      if ((m = rePc.exec(L)) && curDate) {
        push();
        var hm2 = to24(m[2], m[3], m[4]);
        cur = { y: curDate[0], mo: curDate[1], d: curDate[2], h: hm2[0], mi: hm2[1], who: m[1], text: m[5] };
        continue;
      }
      if ((m = reDate.exec(L)) && !/,/.test(L)) {
        push();
        curDate = [+m[1], +m[2], +m[3]];
        continue;
      }
      if (cur) cur.text += "\n" + L;
    }
    push();
    var out = [], seq = {};
    msgs.forEach(function (x) {
      if (x.text.indexOf("체결통보") < 0) return;
      parseBody(x.text).forEach(function (t) {
        var date = x.y + "-" + pad(x.mo) + "-" + pad(x.d), time = pad(x.h) + ":" + pad(x.mi);
        var k = date + " " + time + "|" + t.name + "|" + t.side + "|" + t.qty + "|" + t.price;
        seq[k] = (seq[k] || 0) + 1;     // 같은 분에 똑같은 체결이 여러 번 와도 각각 1건
        t.date = date; t.time = time; t.ts = new Date(x.y, x.mo - 1, x.d, x.h, x.mi).getTime();
        t.key = k + "|" + seq[k]; t.id = "t:" + t.key; t.src = "txt";
        out.push(t);
      });
    });
    return out;
  }

  // 같은 분 안 순번까지 붙인 비교 키(자동 수집분과 txt 가져오기 중복 합치기용)
  function withKeys(trades) {
    var seq = {};
    return trades.slice().sort(function (a, b) { return a.ts - b.ts || (a.id < b.id ? -1 : 1); }).map(function (t) {
      var k = t.date + " " + t.time + "|" + t.name + "|" + t.side + "|" + t.qty + "|" + t.price;
      seq[k] = (seq[k] || 0) + 1;
      t.key = k + "|" + seq[k];
      return t;
    });
  }

  // 기존 목록에 새 체결 합치기 → {list, added, dup}
  function merge(old, add) {
    var list = withKeys(old.slice()), ids = {}, keys = {};
    list.forEach(function (t) { ids[t.id] = 1; keys[t.key] = 1; });
    var added = 0, dup = 0;
    withKeys(add.slice()).forEach(function (t) {
      if (ids[t.id] || keys[t.key]) { dup++; return; }
      ids[t.id] = 1; keys[t.key] = 1; list.push(t); added++;
    });
    list.sort(function (a, b) { return a.ts - b.ts; });
    return { list: list, added: added, dup: dup };
  }

  // ETF·ETN은 국내 증권거래세 없음
  var ETF = /^(KODEX|TIGER|RISE|KBSTAR|ARIRANG|HANARO|KOSEF|ACE|SOL|PLUS|TIMEFOLIO|KIWOOM|KoAct|1Q|WON|BNK|UNICORN|마이티|에셋플러스|TRUSTON|VITA|FOCUS|TREX|KCGI|히어로즈|파워|마이다스|DAISHIN343|SMART|TRUE|QV|N2|신한|삼성|미래에셋|메리츠|대신|하나|KB|키움|한투|IBK|NH)\s|ETN|\bETF\b/i;   // 상품 브랜드 뒤에 띄어쓰기(예: "TIGER 인버스") — "KB금융" 같은 주식은 해당 없음
  function isEtf(name) { return ETF.test(String(name || "").trim()); }

  // 종목별 보유·평균가(이동평균)·실현손익. cfg = {fee: 0.00015, tax: 0.002}
  function positions(trades, cfg) {
    cfg = cfg || {};
    var fee = cfg.fee != null ? +cfg.fee : 0.00015, tax = cfg.tax != null ? +cfg.tax : 0.002;
    var P = {}, rows = [];
    trades.slice().sort(function (a, b) { return a.ts - b.ts; }).forEach(function (t) {
      var p = P[t.name] || (P[t.name] = { name: t.name, qty: 0, cost: 0, bfee: 0, realized: 0, fees: 0, taxes: 0,
        bought: 0, sold: 0, first: t.date, last: t.date, unknown: 0, trades: 0, etf: isEtf(t.name) });
      var amt = t.qty * t.price, f = Math.floor(amt * fee / 10) * 10, r = { t: t, amt: amt, fee: f, tax: 0, pnl: null };
      p.trades++; p.last = t.date; p.fees += f;
      if (t.side === "adjust") {   // 보유 수정: 수량·평균가를 이 값으로 맞춤(손익 영향 없음)
        r.fee = 0; p.fees -= f; amt = t.qty * t.price; r.amt = amt;
        p.qty = t.qty; p.cost = t.qty * t.price; p.bfee = 0; p.unknown = false;
        r.qtyAfter = p.qty; r.avgAfter = p.qty ? p.cost / p.qty : 0; rows.push(r); return;
      }
      if (t.side === "buy") {
        p.qty += t.qty; p.cost += amt; p.bfee += f; p.bought += amt;
      } else {
        var tx = p.etf ? 0 : Math.floor(amt * tax);
        r.tax = tx; p.taxes += tx; p.sold += amt;
        var q = Math.min(t.qty, p.qty);
        if (q > 0) {
          var avg = p.cost / p.qty, bf = p.bfee * q / p.qty, part = q / t.qty;
          r.pnl = Math.round((t.price - avg) * q - bf - (f + tx) * part);
          r.avg = avg;
          r.basis = avg * q + bf;   // 판 주식의 매수 원가(수수료 포함) — 실현 손익률 = pnl / basis
          p.realized += r.pnl; p.rbasis = (p.rbasis || 0) + r.basis;
          p.cost -= avg * q; p.bfee -= bf; p.qty -= q;
        }
        if (t.qty > q) { p.unknown += t.qty - q; }   // 매수 기록이 없는 매도(가져오기 전 매수분)
        if (p.qty === 0) { p.cost = 0; p.bfee = 0; }
      }
      r.qtyAfter = p.qty;
      r.avgAfter = p.qty ? p.cost / p.qty : 0;
      rows.push(r);
    });
    Object.keys(P).forEach(function (k) { var p = P[k]; p.avg = p.qty ? p.cost / p.qty : 0; });
    return { pos: P, rows: rows };
  }

  var api = { parseBody: parseBody, parseKakaoTxt: parseKakaoTxt, merge: merge, positions: positions, isEtf: isEtf, withKeys: withKeys };
  if (typeof module !== "undefined" && module.exports) module.exports = api; else root.KC = api;
})(this);

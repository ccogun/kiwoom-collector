const K=require("../app/src/main/assets/logic.js");
const txt=`키움증권 체결알림 님과 카카오톡 대화
저장한 날짜 : 2026-12-08 10:30:00

--------------- 2026년 12월 8일 화요일 ---------------
2026년 12월 8일 오전 9:05, 키움증권 체결알림 : 알림톡 도착
[키움]체결통보
TIGER 인버스
매수500주
평균단가1,400원
2026년 12월 8일 오전 10:12, 키움증권 체결알림 : [키움]체결통보
TIGER 인버스
매도100주
평균단가1,415원
2026년 12월 8일 오전 10:16, 키움증권 체결알림 : [키움]체결통보
TIGER 인버스
매도100주
평균단가1,416원
2026년 12월 8일 오전 10:16, 키움증권 체결알림 : [키움]체결통보
TIGER 인버스
매도100주
평균단가1,416원
2026년 12월 8일 오후 1:38, 키움증권 체결알림 : [키움]체결통보
일진전기
매수49주
평균단가64,332원
2026년 12월 8일 오후 2:01, 키움증권 체결알림 : [키움]체결통보
일진전기
매도49주
평균단가62,800원
2026년 12월 8일 오후 2:05, 키움증권 체결알림 : 광고 메시지입니다`;
const a=K.parseKakaoTxt(txt); console.log(a.length, a.map(t=>t.time+" "+t.name+" "+t.side+t.qty+"@"+t.price).join(" | "));
const pc=`--------------- 2026년 12월 8일 화요일 ---------------
[키움증권 체결알림] [오전 10:12] [키움]체결통보
TIGER 인버스
매도100주
평균단가1,415원`;
console.log("PC", JSON.stringify(K.parseKakaoTxt(pc).map(t=>[t.date,t.time,t.name,t.qty])));
const ios=`2026. 12. 8. 오전 10:12, 키움증권 체결알림 : [키움]체결통보
TIGER 인버스
매도100주
평균단가1,415원`;
console.log("iOS", JSON.stringify(K.parseKakaoTxt(ios).map(t=>[t.date,t.time,t.name,t.qty])));
const m1=K.merge([],a); const m2=K.merge(m1.list,K.parseKakaoTxt(txt)); console.log("merge",m1.added,m2.added,m2.dup);
const live=[{id:"n:1",ts:new Date(2026,11,8,10,16,30).getTime(),date:"2026-12-08",time:"10:16",name:"TIGER 인버스",side:"sell",qty:100,price:1416,src:"live"}];
const m3=K.merge(m2.list,live); console.log("live dup",m3.added,m3.dup);
const P=K.positions(m3.list,{fee:0.00015,tax:0.002});
for(const p of Object.values(P.pos)) console.log(p.name,"etf",p.etf,"qty",p.qty,"avg",p.avg.toFixed(1),"realized",p.realized,"fees",p.fees,"tax",p.taxes);
console.log(["TIGER 인버스","KB금융","KODEX 200","삼성전자","HK이노엔","신한 SOL","삼성 KODEX"].map(n=>n+":"+K.isEtf(n)).join(", "));
const assert=require("assert");
assert.strictEqual(a.length,6); assert.strictEqual(m2.added,0);
assert.strictEqual(P.pos["TIGER 인버스"].qty,200); assert.strictEqual(P.pos["일진전기"].qty,0);
assert.ok(!K.isEtf("KB금융")&&K.isEtf("TIGER 인버스"));
console.log("OK");
const one=K.parseBody("알림톡 도착 [키움]체결통보 TIGER 인버스 매도200주 평균단가1,397원");
assert.strictEqual(one.length,1); assert.strictEqual(one[0].name,"TIGER 인버스"); assert.strictEqual(one[0].qty,200);
const two=K.parseBody("[키움]체결통보\n세아베스틸지주\n매수5주\n평균단가38,000원\n[키움]체결통보\nTIGER 인버스\n매도200주\n평균단가1,398원");
assert.strictEqual(two.length,2); assert.strictEqual(two[0].name,"세아베스틸지주");
console.log("OK2");
const adj=K.positions([{id:"x1",ts:1,date:"2026-12-01",time:"09:00",name:"옵티코어",side:"buy",qty:100,price:8000},
  {id:"x2",ts:2,date:"2026-12-08",time:"12:00",name:"옵티코어",side:"adjust",qty:470,price:7839},
  {id:"x3",ts:3,date:"2026-12-08",time:"13:00",name:"옵티코어",side:"sell",qty:70,price:8450}],{fee:0.00015,tax:0.002}).pos["옵티코어"];
assert.strictEqual(adj.qty,400); assert.ok(Math.abs(adj.avg-7839)<0.01); console.log("OK3", adj.realized);

# 체결 수집기 (kiwoom-collector)

키움증권 카카오톡 체결 알림(`[키움]체결통보`)을 모아 거래 내역·보유 수량·평균 매수가·실현 손익을 정리하는 개인용 안드로이드 앱.

- **거래 데이터는 폰 안에만** 저장(앱 전용 폴더). 백업 파일 내보내기/불러오기 지원.
- 알림 접근 권한으로 카카오톡의 키움 체결 알림만 읽음. 지난 내역은 카톡 '대화 내용 내보내기' txt로 가져오기.
- 주식 분석 앱([ccogun/stock-picks](https://github.com/ccogun/stock-picks))의 `docs/data/holdings.json`에 **종목·평균 매수가·보유 여부만** 반영
  → 전량 매도 즉시 손절·익절 알림 중단. GitHub 토큰은 앱 안(폰)에만 저장.
- 수수료·세금: 키움 온라인 0.015%, 매도 거래세 0.20%(국내 ETF·ETN 면제), 설정에서 변경.
- 미국 주식은 대상 아님.

## 설치·업데이트
[Releases](https://github.com/ccogun/kiwoom-collector/releases/latest)에서 `kiwoom-collector.apk`를 받아 설치. 앱 설정 → '새 버전 확인'.

## 구조
- `app/src/main/assets/logic.js` — 체결 해석·txt 가져오기·손익 계산(테스트: `node test/t.js`)
- `app/src/main/assets/index.html` — 화면(WebView)
- `TradeListener.java` — 카톡 알림 읽기 · `Sync.java` — 주식 앱 반영 · `Store.java` — 폰 안 저장
- 서명 키(`release.keystore`)는 업데이트 설치를 위해 저장소에 둠(개인 배포용, 비밀 정보 아님).

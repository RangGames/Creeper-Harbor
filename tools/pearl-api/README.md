# 홈페이지 후원 → 게임 진주 자동 지급

CreeperHarbor 웹 소스 `e9e03a1d12ba`의 지급 대기열을 그대로 사용합니다. 별도 웹 결제 서비스나 추가 웹 라우트는 필요하지 않습니다. 기존 페이앱 결제와 계좌 입금 승인에 적용합니다. 정기 결제는 신청하지 않습니다.

## 설정

1. 지급 담당 서버는 **Play 한 곳**입니다. 다른 서버는 같은 DB를 사용하고 지급 대기열 조회를 끈 상태로 둡니다. Flyway shop V7 이상이 필요합니다.
2. 웹의 기존 `GRANT_API_TOKEN`과 같은 값을 Play 서버 프로세스의 환경 변수로 주입하거나, 토큰 한 줄만 담은 접근 제한 파일의 절대 경로를 `site_grants.token_file`에 지정합니다. 지정한 파일을 읽지 못하면 연동을 중단합니다. 공백 없는 24자 이상이어야 합니다. 결제사 키와 은행 알림용 비밀값은 게임에 넣지 않습니다. 토큰을 로그, 채팅, 저장소에 남기지 마세요.
3. 공개 전 관리자 시험 주문과 과거 미지급 건을 대조합니다. 켜는 즉시 대기 중인 실제 주문도 처리합니다. Play의 `plugins/Harbor-Shop/config.yml`에 아래 설정을 반영하고 Play를 재시작합니다.

```yaml
site_grants:
  enabled: true
web_pearls:
  enabled: false
```

4. 기동 로그에서 ‘웹 후원 지급 대기열 연동 시작’을 확인합니다. 첫 조회는 5초 후, 다음 조회는 직전 처리가 끝나고 30초 후입니다. 웹 측 일반 회원 공개 설정은 따로 관리합니다.
5. 유료 주문을 열기 전에 관리자 시험 주문 한 건으로 웹 주문 ID, 게임 계정, 적립 수량, 후원 내역의 지급 완료를 대조합니다. 연결을 중단할 때는 site_grants.enabled를 false로 변경하고 재시작합니다. 기존 주문이나 지급 영수증을 삭제하지 않습니다.

`web_pearls`는 별도 관리 시스템을 위한 선택적 루프백 API입니다. 사이트 대기열 연동에는 필요하지 않으며 동시에 두 지급 경로를 사용하지 마세요.

## 처리와 복구

- 웹이 결제 승인과 계좌 입금을 검증합니다. 게임은 Bearer 인증으로 `GET https://www.creeper.wiki/api/grants`를 호출합니다. UUID로 지급하므로 접속하지 않은 계정도 지갑에 반영됩니다. 주문별 지급 수량은 1~100,000개를 허용합니다. 원화 금액은 지급 수량에 10을 곱해 기록합니다.
- 원주문 ID `od_…`는 고정 UUID로 변환하고 지급 ID `gr_…`는 대소문자를 구분해 저장합니다. 두 ID는 각각 유일합니다. 게임 DB의 영수증·결제·원장·묶음·알림·완료 보고 대기를 같은 트랜잭션으로 저장합니다. 기존 미회수 채무가 있으면 종전 상점 정책이 적용됩니다.
- 저장 성공 후에만 `POST /api/grants/{id}/ack`를 보냅니다. 응답이 유실되거나 서버가 재시작해도 ACK_PENDING 기록으로 보고만 다시 시도합니다. 응답의 주문·계정·수량·지급 ID를 확인합니다. delivered면 DELIVERED로 기록합니다.
- 완료 보고 시 canceled가 나오면 RECOVERY_REQUIRED로 표시하고 운영자에게 알립니다. 전량 미사용이면 일반 차감도 잠급니다. 이미 사용한 건은 자동 회수하지 않습니다. 완료 보고 이후 별도 환불이 발생하면 기존 홈페이지 관리자 화면에서 회수 여부를 대조합니다. 현금 환불, 예외 처리, 5년 유효기간 만료 처리는 자동화하지 않습니다.
- 홈페이지의 주문 번호로 대조할 때 아래 조회의 물음표에 주문 ID를 바인딩합니다. 지급 후 7일은 차감 순서에만 쓰고 실제 철회 가능 여부는 [후원약관](https://www.creeper.wiki/terms/donation)에 따라 별도로 검토합니다.

```sql
SELECT p.detail, r.payment, p.uuid, p.pearls, l.remaining, m.spent, m.refund_hold, p.state
FROM web_pearl_receipt r
JOIN purchases p ON p.tx_id=CONCAT('web:',r.order_id)
JOIN pearl_lot l ON l.uuid=p.uuid AND l.source_ref=p.tx_id
JOIN pearl_payment m ON m.uuid=l.uuid AND m.payment_ref=l.payment_ref
WHERE BINARY SUBSTRING_INDEX(p.detail,' ',-1)=BINARY ?;
```

## 재검증

Node.js 22, JDK 25, Docker와 별도 제공된 웹 소스가 필요합니다. 실제 운영 환경변수나 운영 데이터 없이 실행합니다. 모의 페이앱 통보와 계좌이체 승인으로 주문을 만들고, 로컬 HTTP와 MariaDB에서 실제 지급 및 완료 보고를 확인합니다.

```sh
(cd "$PEARL_NODE_SITE" && node --test test/payapp.test.js)
PEARL_NODE_SITE="$PEARL_NODE_SITE" ./gradlew :harbor-shop:test --rerun --tests '*pearl.*' --tests '*webhook.*'
```

PEARL_NODE_SITE는 웹 프로젝트 루트 절대 경로입니다. 값이 없으면 웹 원본을 호출하는 테스트는 생략됩니다.

# 크리퍼 랜드 진주 결제 연동

웹 백엔드에서 로그인한 Java 계정의 UUID를 확인하고 결제 주문을 생성합니다. 페이앱 결제 통보는 웹 서비스가 확인합니다. 승인된 주문은 별도 작업 프로세스가 게임의 Harbor-Shop에 전달합니다. 10원당 진주 1개로 계산하며 정기 결제를 만들지 않습니다.

[후원약관](https://www.creeper.wiki/terms/donation) · [페이앱 개발자센터](https://www.payapp.kr/dev_center/dev_center01.html)

## 실제 서비스 연결 전

- 기존 사이트의 로그인·주문 소스 및 운영 페이앱 설정은 이 패키지에 없습니다. 기존 주문 서비스가 있으면 그 주문 ID와 승인 원장을 재사용하고 결제창을 중복 생성하지 마세요. 주문 ID가 UUID가 아니면 기존 주문별 고정 UUID를 저장해 연결합니다.
- 사이트 백엔드에서 로그인 세션, CSRF, 본인 계정, 미성년자 동의, 구매 전 고지 및 약관 동의를 검증하고 관련 기록을 보관합니다. 브라우저에서 넘어온 UUID나 승인 여부를 그대로 전달하지 않습니다. 수량과 금액, 대상 계정, 결제 수단을 사용자에게 먼저 보여 줍니다.
- 게임 서버 한 곳에서만 Harbor-Shop의 web_pearls.enabled를 켭니다. 기본값은 false이고 수신 주소는 127.0.0.1:8766입니다. 운영에 연결하기 전 모든 구매 서버가 V7 환불 보류를 반영하는 버전인지 확인합니다. 기존 설정에는 web_pearls 항목을 추가해야 합니다.
- 웹과 게임이 서로 다른 호스트라면 인증된 사설 터널로 게임 포트를 웹 서비스의 루프백에 연결합니다. 게임 API와 내부 주문 API, 운영자 경로를 인터넷에 노출하지 않습니다. 외부로 열 경로는 HTTPS POST /api/payments/webhook 하나입니다. 프록시에서 크기와 요청 빈도, 시간 제한을 적용하고 요청 본문 및 인증 헤더는 로깅하지 않습니다.
- 운영자 승인과 입금 확인은 기존 운영 도구가 담당합니다. 페이앱 실가맹점의 통보 필드, 취소 응답, 결제창 HTTPS 주소와 계좌 확인 경로를 검증한 후에만 결제를 엽니다. 고객 서면 발급, 5년 유효기간 만료 처리, 법정 예외와 실제 현금 반환은 이 모듈의 자동화 범위에 포함되지 않습니다.

## 환경과 실행

Python 3.12 표준 라이브러리를 사용합니다. 웹 서비스와 worker는 같은 호스트의 같은 SQLite 파일을 사용합니다. 로컬 영속 디스크와 접근 권한을 제한한 전용 디렉터리를 사용하고 백업합니다. 다음 값은 서버의 비밀 설정으로 주입하고 저장소와 브라우저에 넣지 않습니다.

| 변수 | 설정 |
|---|---|
| SITE_TOKEN, OPS_TOKEN, HARBOR_PEARL_TOKEN | 용도별로 독립적인 32바이트 이상의 난수로 만든 패딩 없는 URL-safe 토큰. 게임 프로세스에는 마지막 값만 설정 |
| PAYAPP_USER, PAYAPP_KEY, PAYAPP_VALUE, PAYAPP_REQUEST_KEY | 페이앱 판매자 ID, 연동 KEY, 연동 VALUE, 요청 해시용 키 |
| ORDER_DB | 주문 DB 절대 경로 |
| TERMS_VERSION | 실제 동의 화면의 약관 버전 |
| SITE_ORIGIN | 예를 들어 https://www.creeper.wiki 처럼 경로 없이 지정 |
| PEARL_AMOUNTS | 운영 승인 금액을 원 단위로 쉼표로 구분. 1,000원 이상 10원 단위 |
| HARBOR_LOCAL_PORT | 게임 포트 또는 로컬 터널 포트. 기본 8766 |
| CHECKOUT_ENABLED, BANK_ENABLED | 기본 해제. 각각 yes일 때 주문 생성, 계좌 신청 허용 |

로컬에서는 이 디렉터리에서 별도 프로세스로 실행합니다.

```sh
python3 -B -m unittest -v
python3 payments.py local
python3 payments.py worker
```

local은 127.0.0.1:8767에서 동작하는 개발용 서버입니다. 운영은 WSGI 서버에서 payments:Payments(os.environ) 인스턴스를 로드하고 worker를 별도 서비스로 관리합니다. 웹과 게임 간 통합 검증은 저장소 루트에서 Docker와 JDK 25를 사용합니다.

```sh
PEARL_PYTHON=/usr/bin/python3 ./gradlew :harbor-shop:test --rerun --tests '*WebPearlsIT'
```

## 웹 백엔드 요청

모든 내부 요청은 POST JSON입니다. Authorization 헤더에 Bearer와 공백 뒤에 SITE_TOKEN 값을 붙입니다. /ops/ 경로는 별도 OPS_TOKEN만 허용합니다. 요청 한도는 32 KiB입니다.

| 경로 | 본문과 동작 |
|---|---|
| /api/pearls/products | 빈 객체로 승인된 충전 금액과 약관 버전 조회 |
| /api/pearls/balance | player로 전체·유료 잔액, 미회수 수량 조회. 환불 보류분도 전체 잔액에는 포함 |
| /api/payments/orders | 아래 예시. method는 card, phone, naverpay, applepay, bank 중 하나 |
| /api/payments/status | player, order로 본인 주문 상태 확인. 결제창 복귀 시에도 이 경로로 확인 |
| /api/payments/history | player, offset으로 최근 주문부터 25건씩 조회 |
| /api/payments/cancel | player, order로 승인 전 요청만 취소 |
| /api/payments/refundable | player, offset으로 해당 주문 페이지 중 미사용 후보 조회. 실제 기한과 예외는 별도 판단 |
| /api/payments/refund | player, order로 검토할 미사용 결제의 진주 차감 잠금 |
| /ops/deposit | player, order, won, deposit, matched. 거래 ID는 영문 소문자·숫자·밑줄·붙임표 1~48자. 입금자명과 금액을 확인한 운영 시스템만 matched를 true로 전송 |
| /ops/review | offset으로 보류·검토·반복 실패 주문 조회 |
| /ops/release | 환불 기각 시 player, order로 잠금 해제 |
| /ops/refunded | 실제 전액 반환이 확인된 보류 건에만 player, order, refundConfirmed true로 원결제 진주 회수. 이 호출은 PG 환불을 실행하지 않음 |

가상 주문 예시입니다. 주문 UUID는 최초 요청 전에 생성해 저장하고 재시도에도 동일한 값을 사용합니다. 휴대폰 번호는 페이앱 요청에만 전달합니다. 계좌 주문은 phone을 생략하며 입금자명은 사이트에서 별도로 관리합니다.

```json
{
  "player": "00000000-0000-4000-8000-000000000001",
  "order": "00000000-0000-4000-8000-000000000002",
  "won": 5000,
  "method": "card",
  "phone": "01000000000",
  "terms": "2026-12-30",
  "accountConfirmed": true,
  "consentConfirmed": true
}
```

정상 응답은 HTTP 200입니다. 409는 거부 또는 상태 충돌, 503은 연결 장애 등으로 처리가 불확실한 상태입니다. 응답이 유실되면 같은 주문을 조회하고 새 주문을 자동 생성하지 마세요. 결제창에서 돌아왔다는 사실만으로 지급하지 않습니다.

## 상태 및 대조

- CREATING → PENDING → PAID → GRANTED 순서로 진행합니다. payurl은 미결제 1시간 안에만 반환합니다. 페이앱 통보는 form POST로 받고 판매자 정보·해시·주문·결제번호·금액·수단을 대조해 승인 상태를 저장한 후 SUCCESS를 반환합니다.
- worker가 대기 주문을 처리합니다. 게임 응답이 유실되면 동일 주문으로 다시 전송하고, 게임 DB에서 주문 UUID와 결제 참조가 각각 유일하도록 검사합니다. 원장 기록, 진주 묶음, 알림, 지급 영수증을 한 트랜잭션에 저장합니다.
- 1시간이 지나면 결제창을 숨기고 미결제 요청만 취소합니다. 늦은 승인, 부분 취소, 예상 밖의 승인 취소, 결과 미확인 주문은 REVIEW로 분리합니다. 운영자가 페이앱과 원장 양쪽을 대조합니다. 지급과 승인 취소가 동시에 일어난 경우도 검토 대상입니다.
- HELD는 단순 변심 환불 검토를 위해 해당 묶음의 일반 차감을 막습니다. 지급 후 7일은 게임 차감 순서에만 사용합니다. 상품 철회로 복구된 진주도 사용 이력이 있으면 미사용 후보에 들어가지 않습니다. REFUNDED 처리 후 동일 주문은 다시 지급되지 않습니다.

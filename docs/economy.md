# Harbor-Economy

판매·시세·NPC 상점·우편함·수리·제작·경매장을 맡는다. 골드·물비늘은 모두 Core 원장(`CurrencyService`)을 거친다. 자세한 조작법은 [harbor-economy/README.md](../harbor-economy/README.md)에 있다.

## 주요 기능

- **판매 상자 (`/판매`):**
  - 물고기를 넣으면 마릿수와 합계 견적이 바로 보인다. 같은 어종을 많이 팔 때의 미끄러짐도 반영된다.
  - 판매는 한 트랜잭션이다. `FISH_SELL` 원장과 고유 ID 장부 `SOLD`로 처리하고, 실패하면 아이템을 돌려준다.
- **귀한 물고기 보호:**
  - 잠근 아이템(`/잠금`, PDC `harbor:item_locked`), 고유 번호 어종, ★5 어종이 대상이다.
  - 일괄 판매에서 빠지고, 직접 넣으면 판매를 두 번 눌러야 한다.
  - 잠근 아이템은 경매 등록도 막힌다.
- **시세:**
  - 매시 정각에 분산 잠금을 잡은 서버 하나가 계수를 계산하고 Redis `harbor:market`으로 알린다.
  - 어종마다 매시간 수요가 달라진다. 같은 시간에는 재시작하거나 다시 계산해도 수요가 같다. 다음 시간 예측은 다음 시간의 수요를 쓰고, 대량 판매는 현재 시세가 계산된 시간의 수요를 쓴다.
  - 기본 설정에서 판매량이 0이면 105%에 수요 변동 ±15%p가 더해져 90~120%가 된다. 기준량까지는 판매량에 비례해 중심값이 100%까지 내려가고, 그 뒤에는 기준량만큼 더 팔릴 때마다 35%p씩 내려간다. 최종 범위는 50~120%다. `economy.market.demand_swing`을 0으로 설정하면 기존 판매량 공식을 쓴다.
  - `/시세` 시세판에서 보이는 것은 '시세 정보'·'시세 예측' 스킬에 따라 달라진다: 현재 계수, 24시간 추세 ▲▼, 급변 강조, 다음 시간 예측.
  - 기준량 S₀ = Σ(지난 24시간 각 시간의 그 어종 지역 체류 인원) × 80 × 0.85 × 기대 출현 비율 (docs 20 7.4 3단계). 체류 인원은 World가 Redis `harbor:world:occupancy`에 1분마다 올리는 값을 시세 계산 때 시간별로 떠서 `harbor:economy:occupancy:<시각>`(창 + 2시간 보관)에 모은 것이다. 표본이 없는 시간(배포 직후 등)은 있는 시간으로 비례 보정하고, World가 없으면 예전처럼 전체 접속 인원 × 24로 계산한다.
  - **어시장 시세 게시판 (추가 제안):** `stations.yml`의 `type: market_board` 자리에 Text Display로 시세 계수가 1.0에서 가장 먼 어종 `economy.market.board.display_lines`개(★1 현재 가격·▲▼)를 띄우고 매시 갱신한다. 누르면 누구나 시세판 화면(기본 보기, '시세 정보' 2랭크면 24시간 추세)이 열린다. 스킬이 없을 때 `/시세`는 이 게시판 이름을 알려 준다.
- **경매장 (`/경매`):**
  - 분류·정렬(최신·가격·마감 임박·등급)·검색(입력 화면)·내 경매·거래 기록이 있다.
  - 등록할 때 지금 최저가와 최근 낙찰 평균을 보여 준다.
  - 부정 거래가 의심되는 판매 대금은 보류된다 (`FraudMonitor`).
- **우편함 (`/우편함`, `/메일함`)**
  - 선물함에서 편지함을 열거나 `/메일함 편지`로 새 편지를 확인한다. 책 마지막 쪽의 읽음 버튼을 누르면 `/메일함 보관함`에 남는다. 모두 읽음은 모든 쪽에 적용되고 선물은 별도로 수령한다.
  - 로비, 항구, 섬, 인스턴스에서 아이템과 골드를 개별 수령하거나 모두 받을 수 있다. 보류 중인 우편과 가방에 자리가 없는 아이템은 우편함에 남는다.
  - 운영진은 `harbor.admin`과 `harbor.admin.mail` 권한으로 접속 기록이 있는 캐릭터에게 발송한다. 편지는 500자까지이며 `<br>`로 줄을 바꾼다.
    - `/메일함 전송 <닉네임> <내용>`으로 편지를 보낸다.
    - 항구에서 `/메일함 지급 <닉네임> <일수> <내용>`으로 주로 쓰는 손의 아이템 묶음을 복사해 편지에 첨부한다. 원본은 소모되지 않는다.
    - 항구에서 `/메일함 골드 <닉네임> <금액> <일수> <내용>`으로 골드를 지급한다.
    - 일수는 0이면 무기한이며 1~3650이면 발송 시점부터 해당 일수만큼 수령 가능하다. 기한이 지나도 편지는 보관된다.
  - 보상·낙찰품·반환품이 가방이 차면 여기로 온다.
  - 하나씩 받거나 모두 받을 수 있다. 같은 참조 ID로 다시 보내면 무시된다 (재시도 안전).
- **NPC 상점:** 좌클릭 1개, Shift+좌클릭 한 묶음, 우클릭 개수 입력. 일일 한도와 호감도 할인이 있다.
- **제작 (`/제작`):** 근처 제작 스테이션의 레시피만 보인다. 재료 회수, 비용 지불, 결과 지급을 한 트랜잭션으로 처리하고 주간 제한이 있다.
- **수리 (`/수리`)·큰손 거래 (`/큰손`):** 큰손 거래는 경제 계열 캡스톤으로 주 1회다.
- **거래 내역 (`/거래내역`):** 내 골드·물비늘 원장 최근 200줄.

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/판매` · `/판매 손` · `/판매 전부` | `harbor.economy.sell` | 판매 상자 · 손에 든 것 · 인벤토리 전부(귀한 물고기 제외) |
| `/잠금` | `harbor.economy.lock` | 손에 든 아이템 잠금 켜기/끄기 |
| `/시세` · `/시세 <어종>` | `harbor.economy.market` | 시세판 · 한 어종 |
| `/경매` · `/경매 등록 [가격]` · `/경매 검색 <이름>` · `/경매 내목록` | `harbor.economy.auction` | 경매장 (등록·취소는 경매 게시판 반경 안) |
| `/우편함` | `harbor.economy.mail` | 우편함 |
| `/거래내역` | `harbor.economy.history` | 원장 기록 |
| `/수리` | `harbor.economy.repair` | 장비 수리 |
| `/제작` | `harbor.economy.craft` | 근처 제작 스테이션 |
| `/큰손` | `harbor.economy.big_deal` | 큰손 거래 |

## 관리자 명령 (`/harbor admin …`)

| 명령 | 설명 |
|---|---|
| `market recompute` · `market set <어종> <계수> [시간]` · `market unpin <어종>` | 시세 다시 계산 · 계수 고정(기본 1시간, 최대 720시간. Redis `harbor:economy:market_pin`에 만료 시각과 함께 두고 매시 계산이 그때까지 고정값을 쓴다) · 고정 풀기 |
| `mail grant <계정명> <아이템 ID> <지급키>` | 오프라인 계정에도 한 개를 보낸다. 같은 계정·아이템·지급키 조합은 중복 발송하지 않는다. |
| `mail gold <플레이어> …` · `mail send <플레이어> <아이템> [개수]` · `mail held <플레이어>` | 우편으로 골드 보내기 · 아이템 정의로 만들어 보내기(보상 재발송, 한 묶음씩 나눔) · 손에 든 아이템 보내기 |
| `npcshop open <상점>` | 상점 화면 열기 |
| `auction cancel <id>` · `auction list <플레이어>` · `auction expire` | 경매 취소 · 목록 · 만료 처리 |
| `econ report` · `econ flags` · `econ flag release\|resolve …` | 경제 보고 · 부정 거래 의심 목록 · 보류 풀기 / 처리 |
| `econ stations` · `craft open …` | 제작 스테이션 확인 · 제작 화면 열기 |

`harbor.admin.economy.alert` 권한이 있으면 부정 거래·시세 중단 알림을 받는다.

## 콘텐츠·설정

- **콘텐츠:**
  - `content/shops.yml`: NPC 상점
  - `content/recipes.yml`: 제작 레시피
  - `content/stations.yml`: 제작 스테이션·경매 게시판·어시장 시세 게시판(`market_board`)
  - `content/auction_refs.yml`: 경매 참고가
- **balance.yml `economy`:**
  - `market`: 시세 계수 식 (기울기·최소·최대), `market.board`: 시세판 보합 기준·강조 수·게시판 표시 줄 수(`display_lines`)
  - `auction`: 수수료·기간·`price_info_days`
  - 판매 미끄러짐과 부정 거래 기준
- **DB:** `market_*`, `auction_*`, `mail`, `craft_*`, `fraud_*` 테이블 (마이그레이션 `economy/V1~V5`)

## 다른 모듈과의 연결

- **내놓는 서비스:** `PriceService`(시세·견적), `MailService`(Core api 구현), `ShopService`, `CraftService`, `AuctionService`, `RepairService`, `SaleService`, Fishing api `FishEarnings`(오늘 물고기 판매 수익 = 원장 FISH_SELL·BIG_DEAL_SELL 합계, `/낚시 요약`에 쓰임)
- **대신 거래하기:** `SaleService.sellHeld · sellInventory · sellBox`, `ShopService.buy`, `AuctionService.listHeld · buy · listing`, `CraftService.craft`, `RepairService.repairHeld`. 플레이어 화면과 같은 흐름(TradeGuard, 원장 한 트랜잭션, 실패 시 반환)에서 확인 창만 뺀 것이고 `TradeResult`(상태·골드·개수·매물 번호)를 메인 스레드에서 돌려준다. Skript 문법은 harbor-skript 문서의 "대신 거래하기".
- **이벤트:** `FishSoldEvent`, `AuctionListedEvent`, `AuctionSoldEvent`, `ShopPurchaseEvent`, `ItemCraftedEvent`, `MarketUpdatedEvent`, `TradeFlaggedEvent`. Harbor-Web이 `economy.*` 외부 이벤트로 옮긴다.
- **Core:** `CurrencyService.history`로 원장을 읽는다 (`/거래내역`, REST `/v1/players/{id}/ledger`).
- **World (코드 의존 없음):** 지역 체류 인원은 World의 Redis 해시를 직접 읽는다 (docs 20 0.3 의존 방향 유지).
- **Shop (코드 의존 없음):** 경매에 올리는 낚싯대의 코스메틱 스킨은 Shop `CosmeticService.stripSkin`으로 벗긴다 (`CosmeticBridge`가 ServicesManager에서 클래스 이름으로 찾아 부름. Gradle 순환을 피하려고 컴파일 의존을 두지 않음).

## 주의 사항 (실서버 확인 필요)

- **판매 상자 복제 확인:** 판매 상자를 연 채 서버 이동이나 접속 끊김이 일어날 때, 창 닫기와 인벤토리 저장의 순서를 확인해야 한다.
- **입력 화면:** 경매 검색·상점 개수 입력은 Paper 실험 API `Dialogs.input`을 쓴다.
- **MariaDB 쿼리:** 경매 등급 정렬(`FIELD()`)과 평균가 쿼리를 MariaDB 11.4에서 확인해야 한다.
- **아이템 겹치기:** 같은 물고기라도 잠근 것과 안 잠근 것은 PDC가 달라서 겹쳐지지 않는다.

## 제작 재료와 다른 활동

- `/제작`은 범위 안의 길드 작업대, 화로, 조선소 중 가장 가까운 곳을 연다. 시세판과 경매 게시판은 후보에서 빠진다.
- 길드 작업대에서 오징어 한 마리를 손질해 발광 먹물 주머니를 만든다. 발광 찌, 발광 미끼, 어군 탐지기에 쓴다. 제작 목록에 획득처가 표시된다.
- 자동으로 재료를 고를 때는 품질이 낮은 물고기부터 쓴다. 고유 번호가 있는 물고기, ★5, 전설 이상, 방류 전용 어종은 작업대와 화로에서 제외한다. 화로는 레시피를 배워야 하며 넣은 재료와 조리 조건은 완성 직전 다시 검사한다.
- `/잠금` 보호가 켜진 물건은 일괄 판매, 경매 등록, 제작과 조리, 여관 주문, 퀘스트 납품, 수족관 기증, 방류에서 제외한다. 손에 들고 직접 판매하는 명령은 기존 규칙을 따른다.
- 여관 주문은 별도 해금 조건이 없고 숙련 Lv.3 이하인 요리 중에서 고른다. 해당 요리 ★3 이상 한 접시를 주로 쓰는 손에 들고 주문서를 우클릭한다. 대금은 캐릭터당 게임 날짜별 한 번만 지급한다. 로비에서는 요리를 소비하지 않는다.

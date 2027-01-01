# Harbor-Core · Harbor-Common

모든 Purpur 서버에 들어가는 공통 플러그인. 콘텐츠·플레이어 데이터·재화 원장·서버 이동 세션·인벤토리 동기화·문구·리그·가구·리소스팩을 맡고, 게임 모듈에 `Harbor.api()`로 서비스를 준다.

- **Harbor-Common:** Paper·Velocity API를 쓰지 않는 순수 Java 라이브러리다. DB 계층·원장·Redis·세션 잠금·콘텐츠 로더·리그 수학·팩 빌더가 있다. Core와 Proxy jar 안에 shadow로 들어가고, harbor-tools도 같은 로더를 쓴다.
- **Harbor-Core:** Purpur 플러그인이다. Common을 품고 있고, 게임 모듈은 Core가 켜진 뒤 Core의 클래스패스에 붙어 켜진다.

## 주요 기능

플레이어가 느끼는 것:

- **서버를 옮겨도 그대로인 데이터:** 로비·본 서버·인스턴스가 같은 인벤토리·엔더 상자·PDC·경험치·체력·배고픔·효과를 쓴다.
- **골드 잔액과 순위:** `/골드`, `/골드 순위`
- **빠른 메뉴**는 G 키로 연다. 첫 줄에서 파티, 선단, 명령어 안내를 고를 수 있다. 초대를 놓쳤다면 해당 메뉴에서 대기 중인 요청을 확인한다.
- **명령어 안내**는 `/도움말`과 `/명령어`로도 열린다. 현재 서버에서 쓸 수 있는 명령을 `content/help.yml` 순서로 보여 준다. 분류를 고르거나 이름·설명으로 검색한다. 검색 결과는 이름이 일치하는 명령, 해당 이름으로 시작하는 명령, 이름과 설명에 검색어가 들어간 명령 순이다. 버튼에 마우스를 올리면 설명이 나온다. 대상이나 수량이 필요하면 선택 화면이나 입력창이 열린다.
- **콘텐츠 가이드**는 G → 명령어 안내 → 콘텐츠 가이드에서 연다. 첫 이용 기록은 기능 적용 시점부터 쌓인다. 이후 처음 이용한 콘텐츠는 해당 이용자에게만 채팅 두 줄로 알린다. 밑줄을 누르면 브라우저에서 해당 콘텐츠의 위키 가이드(`https://www.creeper.wiki/contents/<id>`)가 열린다. 처음 열었던 메뉴와 조작은 그대로 유지된다. 분야별 목록과 검색 결과에서 콘텐츠를 선택해도 같은 위키 페이지가 열린다. 마우스를 올리면 목적지 주소가 보인다. `/가이드 경매`처럼 이름을 입력하면 해당 위키 링크를 채팅으로 받는다.
- **첫 안내 설정**은 계정에 저장된다. 서버를 옮기거나 다음 시즌에 접속해도 한 번 이용한 콘텐츠의 안내는 반복되지 않는다. 알림을 꺼 둔 동안 이용한 콘텐츠에도 적용된다. 직접 가이드를 읽어도 콘텐츠의 첫 이용 기록은 바뀌지 않는다.
- **서버 간 채팅:** 채팅은 프록시를 거쳐 모든 서버에 보인다. 줄 형식은 `messages_ko.yml`의 `chat.format`·`chat.party_format`으로 이 서버에서 그린다. PlaceholderAPI가 있으면 `%…%`도 쓸 수 있다. `!`와 `/파티 채팅`은 현재 파티원에게만 보낸다. `@`와 `/선단 채팅`은 현재 선단원에게만 보낸다. `/선단채팅 켜기`로 입력 채널을 고정할 수 있다. 사용법은 [선단 채널](groups.md)에 있다. Redis 연결이 끊기면 일반 채팅은 해당 서버 안에만 표시한다. 파티 채팅은 전달을 중단하며 공개 채팅에 노출하지 않는다.
- **채팅 머리:** 채팅 줄 `<head>`에 보낸 사람 얼굴 8×8(모자 겹침 포함)이 나온다 (OGminso/ChatHeadFont 방식).
  - `<head:12>` 크기(4~16 GUI 픽셀, 기본 `balance.yml` `chat.head_size`), `<head:이름>` 다른 사람 머리, `<head:이름:12>`. PlaceholderAPI가 있으면 `%harbor_head%`·`%harbor_head_12%`·`%harbor_head_이름%`·`%harbor_head_이름_12%` (값은 MiniMessage 문자열이라 MiniMessage를 읽는 플러그인에서 보인다).
  - 스킨은 그릴 때마다 지금 프로필의 스킨과 비교한다 (접속 뒤에 스킨을 바꾸는 SkinsRestorer 등도 반영). textures.minecraft.net에서만 받고, 얼굴은 Redis `harbor:skin_face:<스킨>`에 30일 캐시해 네트워크 전체가 한 번만 받는다. 다른 사람 머리는 마지막 접속 때 저장한 `harbor:skin:<이름>`으로 찾는다.
  - 폰트 `harbor:chat_head_<크기>`는 자동 빌드 리소스팩에 생성되어 들어가고 기본 폰트는 건드리지 않는다. 자동 빌드 팩이 없거나 `chat.heads: false`면 비어 있다.
- **잠수 시 로비로:** 본 서버(main)에서 움직임·시점·입력·채팅·명령·클릭이 없으면 경고 뒤 로비로 보낸다. 자리는 유예된다 (`harbor.afk.exempt` 제외).
- **가구·커스텀 블록:** 가구 아이템을 들고 블록을 우클릭하면 놓이고, 웅크리고 우클릭하면 회수한다. 앉을 수 있는 가구도 있다.
- **리소스팩:** 로비 접속 때 필수 리소스팩을 받는다.
- **로비 슈퍼점프** 로비 광장에서 웅크린 채 점프(Shift + Space)하면 지상에서는 기존 속도에 시선 방향으로 1.8블록/틱을 더한다. 정면을 보면 일반 점프 높이로 앞으로 나가고, 위를 볼수록 높이 뛴다. 부두와 미니게임 월드에서는 발동하지 않는다. 물속에서는 두 키 중 하나를 놓았다가 다시 누르면 한 번 더 발동한다. `balance.yml`의 `lobby.super_jump` 값은 수중에서만 적용하며 `vertical`은 최대 상승 속도, `level_lift`는 정면 상승 속도, `forward`는 수평 이동과 하강 속도다. 단위는 블록/틱이다.
- **로비 배경음:** 로비에 있는 동안 balance.yml `lobby.music`(기본 `harbor:music.harbor`)을 곡이 끝날 때마다 다시 낸다. 접속할 때와 리소스팩을 다 받았을 때 처음부터 낸다.

모듈에 제공하는 것 (`wiki.creeper.harbor.core.api`, 진입점 `Harbor.api()`):

| 서비스 | 하는 일 |
|---|---|
| `ContentService` | 콘텐츠 스냅샷 (변경 불가, 아무 스레드에서 읽어도 됨) |
| `PlayerService` · `HarborPlayer` · `PlayerComponent<T>` | 플레이어 데이터. 모듈은 컴포넌트를 붙이고 값은 변경 불가 객체로 교체한다. 5분 자동 저장, `saveNow`, `holdSession`(아래 서버 이동 세션 참고) |
| `CurrencyService` | 골드·물비늘 증감 (원장 경유) |
| `ItemService` · `HarborItem` · `ItemModels` | Harbor 아이템 만들기·읽기, 리소스팩에 있는 모델만 쓰기 |
| `ModifierService` · `Modifier` · `StatKey` | 수치 보정 (ADD 합 → MULTIPLY 곱 → `stats.<키>.min/max` 클램프) |
| `MessageService` | `messages_ko.yml` 키 + MiniMessage |
| `FlagService` | 플레이어 플래그(`player_flags`)·서버 플래그(`server_flags`). 바뀌면 모든 서버에 알림 (플레이어 플래그는 `harbor:player_flags`, 그 플레이어가 접속한 서버만 캐시를 고친다) |
| `AdminLogService` (`adminLog()`) | 명령 없이 일어난 관리 조작을 `admin_log`에 남긴다: `record(actor, action, target, detail)` (아래 관리자 명령 참고) |
| `PlayerLogService` (`playerLog()`, 추가 제안) | 플레이어 행동 기록(`player_log`)에 한 줄 더한다: `record(uuid, category, action, detail[, 위치])`. Core가 이미 남기는 것 외에 운영자가 나중에 확인할 만한 행동(거래·보상 등)에 쓴다 (아래 플레이어 행동 기록 참고) |
| `Ui` · `Dialogs` | 상자 GUI, Dialog 화면(알림·선택지·입력) |
| `ProxyBridge` · `HandoffBlocker` | 서버 이동 요청, 이동 막기 |
| `WorldBorderService` | 화면 가장자리 경고 연출의 우선순위 중재 |
| `RigService` · `RigInstance` | 디스플레이 리그 재생. `RigOptions.withHitboxEvents()`·`RigInstance.callBukkitEvents()`를 쓰면 히트박스 클릭·애니메이션 이벤트가 Bukkit 이벤트로도 나온다 (Skript용) |
| `FurnitureService` | 가구·커스텀 블록. 아이템 외에 위치에 놓기(`place`·`placeAs`, 플레이어와 같은 공간·보호 검사), 찾기(`furnitureAt`·`placedOf`·`furnitureNear`·`furnitureIn` → `Placed`: ID·위치·놓은 사람·히트박스), 치우기(`remove`, 아이템 돌려받기·떨어뜨리기) |
| `HarborSounds` | `sounds.yml` 표로 소리 재생 (팩이 없으면 바닐라 대체음) |
| `MailService` | 우편 발송과 수령 |
| `PartyService` · `PartyNetwork` | 모든 Core 서버의 파티 조회·변경, 초대와 원정 합류 결과. [파티와 선단](groups.md) 참조 |
| `FleetService` · `FleetPort` | 선단 활동 기록과 부두 이동·갱신. 물리적인 이동은 World가 처리 |
| `ExternalEvents` | 외부 연동 이벤트 발행 (아래 참고) |
| `waypoints()` → `WaypointService` | 로케이터 바 웨이포인트. `set(보는 사람, 주인, 목표 목록)`으로 그 주인의 목표를 통째로 맞춘다. 목표마다 그 사람에게만 보이는 투명 표식 갑옷 거치대(`waypoint_transmit_range`)를 두고 색·모양은 `/waypoint modify`로 정한다 (Paper API 없음). `balance.yml` `waypoint` |
| `database()` · `writeBehind()` · `bus()` · `locks()` · `redis()` | DB·지연 쓰기 큐·Redis 메시지 버스·분산 잠금 |

게임 모듈 메인 클래스는 `HarborModule`을 상속하고 `enable(ModuleContext)`에서 콘텐츠 형식, 플레이어 컴포넌트, `/harbor admin` 하위 명령, DB 마이그레이션을 등록한다.

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/도움말` · `/명령어` | (없음) | 현재 서버에서 사용할 수 있는 명령을 분류별로 보거나 검색 |
| `/가이드` · `/콘텐츠가이드` | (없음) | 분야별 이용 방법과 첫 안내 설정 |
| `/가이드 <이름>` · `/가이드 검색 [검색어]` | (없음) | 이름이나 명령어로 바로 열기, 본문까지 검색 |
| `/가이드 설정` | (없음) | 첫 이용 채팅 안내를 켜거나 끄기 |
| `/설정` | (없음) | 그래픽 설정: 셰이더 연출 프리셋·연출 강도·항목별 켜기/끄기 (아래 "그래픽 설정") |
| `/접속보상` · `/플레이보상` | 전체 | 오늘 누적 접속 시간, 단계별 보상과 지급 여부 |
| `/골드` | `harbor.gold` | 내 골드 잔액 |
| `/골드 순위 [페이지]` | `harbor.gold` | 골드 순위 |

## 관리자 명령

`/harbor admin`는 `harbor.admin`, 하위 명령은 `harbor.admin.<하위 명령>`이 필요하다. 모든 실행은 `admin_log`에 남는다.

**관리 기록 규칙 (추가 제안):** 명령은 스스로 `admin_log`에 쓴다 (`admin` = 플레이어 UUID 또는 `CONSOLE`). 모듈 API의 관리 메서드(QuestService `adminComplete`·`adminReset`·`adminSetState`·`adminSetProgress`, JobsService `adminSetLevel`·`adminSetTier`·`adminResetSkills` 등)는 기록하지 않는다. 명령이 그 메서드를 부를 때 두 번 남지 않게 하려는 것이다. 명령 밖에서 부르는 쪽이 `Harbor.api().adminLog().record(...)`로 남긴다. Harbor-Skript의 `harbor admin ...` 효과는 모두 actor `skript`로 자동 기록된다 ([skript.md](skript.md)). actor는 36자, action·target은 64자에서 자른다. action은 `<출처>.<조작>` 형태의 고정 키로 쓴다 (예: `skript.complete_quest`).

| 명령 | 권한 | 설명 |
|---|---|---|
| `/harbor admin reload [all\|content\|balance\|messages]` | `harbor.admin.reload` | 콘텐츠 다시 읽기. 오류가 하나라도 있으면 거부하고 기존 스냅샷을 유지한다 |
| `/harbor admin validate` | `harbor.admin.validate` | 콘텐츠 검사만 |
| `/harbor admin give <플레이어> <아이템\|어종> [개수]` | `harbor.admin.give` | Harbor 아이템 지급 |
| `/harbor admin give <플레이어> <어종> <크기> <품질>` | `harbor.admin.give` | 크기·품질을 정해 어종 지급 |
| `/harbor admin stat <플레이어> <스탯>` | `harbor.admin.stat` | 보정자 적용 결과 확인 |
| `/harbor admin player <플레이어>` | `harbor.admin.player` | 플레이어 데이터 요약 |
| `/harbor admin currency <플레이어> give\|take gold\|mulbineul <양>` | `harbor.admin.currency` | 재화 지급·회수 (원장 `ADMIN_GRANT`·`ADMIN_TAKE`) |
| `/harbor admin post 전송\|지급\|골드 …` | `harbor.admin.mail` | 우편함 관리. 지급과 골드는 메인 서버에서 사용 |
| `/harbor admin debug` | `harbor.admin.debug` | DB 풀·지연 쓰기 큐·접속자·스레드 |
| `/harbor admin inventory history <플레이어>` | `harbor.admin.inventory` | 인벤토리 기록 (번호·시각·이유·서버) |
| `/harbor admin inventory view <플레이어> [번호]` | `harbor.admin.inventory` | 지금 또는 기록 시점 인벤토리를 읽기 전용 창으로 |
| `/harbor admin tp <플레이어>` · `/harbor admin tp <플레이어> <대상>` · `/harbor admin tphere <플레이어>` | `harbor.admin.tp` | 서버가 달라도 순간이동 (추가 제안, `proxy/NetworkTeleport`). 위치는 세션 잠금으로 찾고, 다른 서버면 프록시 이동(저장·인계 그대로)으로 보낸 뒤 도착 서버가 10틱 뒤 순간이동한다(`harbor:tp:pending:<uuid>`, 60초). 같은 서버끼리는 바로, 둘 다 다른 서버에 있으면 그 서버에 `harbor:teleport`로 시킨다. `/harbor admin tp <x y z>`는 이 서버 좌표. CMI의 tp·tphere 별칭은 끄고 쓴다 (CMI `Settings/Alias.yml`) |
| `/harbor admin log <플레이어> [분류\|all] [쪽]` | `harbor.admin.log` | 플레이어 행동 기록 (최근순 15개씩, 아래 플레이어 행동 기록) |
| `/harbor admin log near [반경] [시간]` | `harbor.admin.log` | 내 주변(기본 8칸·24시간)에서 남은 기록: 누가 여기서 무엇을 했는지 |
| `/harbor admin log find <글>` | `harbor.admin.log` | 채팅·명령어·표지판·아이템 내용에서 글 찾기 (최근 `player_log.find_days`일) |
| `/harbor admin inventory restore <플레이어> <번호>` | `harbor.admin.inventory` | 기록으로 되돌림. 이 서버 접속 중이면 바로, 오프라인이면 DB, 다른 서버 접속 중이면 거부 |
| `/harbor admin furniture list` · `menu` · `give <대상> <가구> [개수]` | `harbor.admin.furniture` | 가구 목록·진열장 GUI(클릭 1개, Shift+클릭 한 묶음 수령)·지급 |
| `/harbor admin block list` · `menu` · `give <대상> <블록> [개수]` | `harbor.admin.block` | 커스텀 블록 목록·진열장 GUI·지급 |
| `/harbor admin rig list` · `spawn <리그>` · `play <동작> [once]` · `clear [반경]` · `stats` | `harbor.admin.rig` | 리그 시험 소환·재생·정리·부하 |
| `/harbor admin fish list [지역]` · `give <대상> [지역]` · `spawn <어종> [동작]` · `showcase [지역]` · `play <동작\|special> [반경]` · `clear` | `harbor.admin.fish` | 어종 모델·애니메이션 시연 |
| `/harbor admin pack` · `/harbor admin pack build` | `harbor.admin.pack` | 리소스팩 상태, 다시 빌드 |
| `/harbor admin gold <플레이어>` | `harbor.admin.gold` | 다른 사람 잔액 |
| `/harbor admin gold give\|take\|set <플레이어> <양>` | `harbor.admin.gold` | 골드 조정 |

그 밖의 권한:

| 권한 | 기본 | 뜻 |
|---|---|---|
| `harbor.admin.alerts` | op | 원장 불일치 등 운영 알림 받기 |
| `harbor.furniture.manage` | op | 남이 놓은 가구도 회수 |
| `harbor.afk.exempt` | false | 잠수해도 로비로 보내지 않음 |

## 재화와 원장

- 골드·물비늘은 `CurrencyService`(→ Common `LedgerWriter`)로만 바뀐다. 한 트랜잭션 안에서 잔액 행 잠금 → 음수 거부 → 원장 기록 → 잔액 갱신을 한다.
- 원장의 참조 ID는 유니크라서, 같은 지급이 두 번 들어와도 한 번만 반영된다.
- 사유는 Common `LedgerReason` enum에 있는 것만 쓸 수 있다 (예: `FISH_SELL`, `QUEST_REWARD`, `BOSS_REWARD`, `SEASON_RESET`). 새 사유는 enum에 추가해야 한다.
- 매일 원장 합계와 잔액을 대조한다 (`LedgerAuditJob`). 맞지 않으면 `harbor.admin.alerts` 보유자에게 알린다. 그래서 잔액 열을 직접 UPDATE하면 안 된다.
- 시즌 초기화도 `SEASON_RESET` 원장 기록으로 잔액을 0으로 만든다.
- 재화가 바뀌면 `CurrencyChangedEvent`가 난다.
- 관리자 잔액 설정(`CurrencyService.set`, `/harbor admin gold set`)은 잔액 행을 잠근 같은 트랜잭션 안에서 차이를 계산해 `ADMIN_GRANT`/`ADMIN_TAKE`로 기록한다 (`LedgerWriter.postSet`). 차이가 0이면 기록하지 않는다.

## 서버 이동 세션과 인벤토리 동기화

- **세션 잠금:** Redis `harbor:lock:<uuid>`(값 `OWNED|서버` 또는 `HANDOFF|출발|도착`, 30초 TTL). 도착 서버는 접속 전 단계에서 handoff를 확인하기 전까지 플레이어를 불러오지 않는다. Redis 장애 때는 이동을 막는다 (복제 방지 우선).
- **플레이어 데이터:** 접속 전에 모든 컴포넌트를 병렬로 불러온다. 하나라도 실패하면 접속을 거부한다. 퇴장·서버 이동 때는 그 플레이어 것만 즉시 쓴다.
- **세션 보류 (`PlayerService.holdSession(uuid, future)`, 추가 제안):** 지연 쓰기 큐를 거치지 않고 DB에 바로 쓰는데 다음 서버가 접속 때 읽는 작업(플레이어 플래그, 퀘스트 완료·되돌리기 체인 등)을 등록한다. 아무 스레드에서 불러도 되고, future가 끝나면(실패 포함) 저절로 빠진다. 퇴장 저장·서버 이동은 비동기 작업 안에서(메인 스레드는 막지 않음) `flushNow`·잠금 해제/`beginHandoff` 전에 그 플레이어의 보류를 모두 기다린다. 한도는 `balance.yml` `session.hold_timeout_ms`(제안값 3000, 프록시 이동 제한 5초보다 짧게)이고, 넘으면 경고만 남기고 진행한다. 트랜잭션을 대신하지 않고 오래된 값을 읽을 틈만 줄인다. 쓰기를 시작하는 곳에서 바로 등록한다 (기다리기 시작한 뒤 등록한 보류는 기다리지 않는다). `FlagManager`가 플래그 쓰기마다 쓴다.
- **오프라인 인벤토리 복구:** `/harbor admin inventory restore`가 오프라인 플레이어를 복구할 때는 세션 잠금을 `admin-<서버>` 이름으로 잡고 쓴 뒤 푼다. 그 사이 접속하면 잠금을 기다리므로 옛 행을 읽고 복구를 덮어쓰는 일이 없다. 플레이어가 어딘가 접속 중(BUSY)이면 거부하고, Redis 장애면 복구하지 않는다.
- **인벤토리 동기화:** 인벤토리·엔더 상자·PDC·경험치·체력·배고픔·효과를 `player_inventory`에 저장한다. 접속 전 로드 → 접속 직후 적용. 공유 저장본이 없고 이전 누적 플레이 시간과 로비 접속 이력이 모두 없는 신규 유저는 로비에서 첫 저장을 시작한다. 첫 출항 전에 받은 도구도 이동 저장에 포함된다. 기존 유저의 공유 저장본이 없으면 본 서버(main)의 플레이어 파일을 원본으로 유지한다. 인스턴스에서는 최초 저장을 시작하지 않는다.
- **아이템 이동 표시:** Jobs의 `TagPackets`가 용도 배지를 붙여 전송하므로 클릭 예측을 비교할 때도 커서와 변경된 슬롯 모두 같은 배지를 붙인 사본을 사용한다. 실제 아이템과 클릭 판정은 서버가 관리한다. 클릭마다 전체 인벤토리를 다시 보내면 빠른 연속 이동 중 이전 상태가 덮어쓸 수 있다.
  - 회귀 검사 시 응답을 145ms 늦추고 용도 배지가 붙는 아이템을 65ms 간격으로 집어서 옮긴다. 개인 인벤토리, 엔더 상자, 기부함, 판매함, 선박 화물칸에서 원래 칸과 커서가 비었고 새 칸의 수량이 서버와 같은지 확인한다. 반 나누기, 드래그, 숫자키 교환 및 이동이 취소되는 메뉴에서도 커서와 슬롯을 함께 비교한다.
- **기록:** 퇴장·이동·사망·복구 때 기록을 남기고, 플레이어마다 `inventory.history_keep`개를 보관한다. `/harbor admin inventory`로 보고 되돌린다.
- **거래 뒤 저장**은 재화 변경과 판매·구매·경매·제작 후 `PlayerService.saveSoon`을 사용한다. 퇴장과 이동 때는 대기 중인 자동 저장을 마지막 상태로 교체한 뒤 즉시 저장한다.
- **장비와 재료**를 함께 바꿀 때는 `PlayerComponent.InventoryBound`가 붙은 값과 인벤토리를 같은 저장 단위로 묶는다. 다음 가방 저장이 앞선 요청을 대체해도 재료를 다시 포함한다. 인벤토리 캡처 실패 시 서버 이동을 취소하고, 데이터베이스 저장에 실패하면 두 값을 함께 다시 시도한다.
- **수리와 인챈트**는 `EquipmentPayments`가 결제 전 장비와 요청 번호를 저장하고, 적용할 장비와 요청 번호 제거를 함께 저장한다. 재접속 때 현재 시즌의 미처리 요청은 해당 계정의 골드 원장과 대조한다. 실제 차감액만 돌려주며 같은 요청의 환불은 한 번만 기록한다.
- **아이템 우편 수령**은 한 건마다 `PlayerService.saveNow`를 호출한다. 받는 사람, 첨부 원본, 만료 시각과 수령 상태를 대조하고 `CLAIMING` 상태와 수령 시도마다 다른 `claim_token`을 기록한다. 수령 직전에 가방이 부족하거나 접속이 끊기면 그 예약만 풀고 원래 우편에 남긴다. 골드 우편은 원장과 함께 처리한다.
  - 저장 중에는 해당 아이템을 인벤토리 저장본에 포함한다. 같은 트랜잭션에서 `player_inventory`를 쓰고 우편 상태를 `CLAIMED`로 바꾼 뒤 실제 가방에 넣는다. 자동 저장이나 퇴장·이동 저장이 먼저 실행돼도 같은 예약을 사용한다. 저장 중 마지막 칸이 차면 가방의 복구 대기 목록에 남은 수량을 넣고 빈칸이 생기면 복구한다.
  - 비정상 종료 뒤에는 세션 잠금을 획득한 다음 미완료 예약만 원래 우편으로 되돌린다. 이미 저장한 아이템은 공유 인벤토리에서 불러온다. 이전 접속에서 늦게 도착한 요청은 새 예약을 취소할 수 없다. 이 과정은 Economy의 8번 마이그레이션을 적용한 공용 우편함을 사용하며 인스턴스에서도 Core가 처리한다.
- **맡긴 아이템**은 자동 저장·거래 뒤 저장 때 커서·제작 칸과 `ModuleContext.itemCustody`를 통해 맡긴 물품을 저장본에 포함한다. 가방에 들어가지 않는 수량은 해당 가방의 복구 대기 목록에 보관한다.
- **트랜잭션 우편:** `MailService.sendItemInTx`는 호출한 쪽 트랜잭션 안에서 우편을 넣는다 (통발 자동 회수가 행 삭제와 함께 쓴다). 커밋 뒤 `notifyArrived`를 부른다.
- **이동 중 잠금:** 서버 이동용 데이터를 뜬 뒤 접속이 넘어갈 때까지 드롭·줍기·상호작용·인벤토리·피해·명령어를 막는다 (HuskSync의 locked와 같음). 이동 전 훅을 기다리던 중에 접속이 끊기면 일반 퇴장처럼 저장하고, 훅이 4초 안에 끝나지 않으면 이동을 취소한다. 모듈은 `PlayerService.frozen`이 참이면 아이템을 인벤토리 대신 우편으로 보낸다.

## 플레이어 행동 기록 (`player_log`, 추가 제안)

모든 백엔드가 플레이어 행동을 Core `player_log` 테이블 하나에 남긴다 (`playerlog/`). 서버마다 메모리에 모아 `player_log.flush_ticks`마다 묶어 쓰고(가상 스레드), 종료 때 남은 것을 쓴다. DB가 느려 `max_pending`을 넘으면 버리고 경고한다. 기본은 영구 보관이다 (`retention_days: 0`). 1 이상으로 정하면 매일 04:30 한 서버(분산 잠금)가 그보다 오래된 행을 지운다. 그룹마다 balance.yml `player_log.<그룹>`으로 끈다.

| 분류 (category) | action | 내용 |
|---|---|---|
| `session` | `session.join` · `session.quit` · `session.kick` | 이름·게임 모드·클라이언트 / 퇴장 사유·머문 시간 / 강퇴 원인·문구. 서버 이동도 출발·도착 서버에 각각 남는다 |
| `chat` | `chat.global` · `chat.server` | 전체·서버 채팅. Redis 단절 시 서버에만 표시한 일반 채팅은 `route=local`로 기록한다. |
| `chat` | `chat.party` · `chat.fleet` · `chat.whisper` | 파티 수신자, 선단 ID와 이름, 귓속말·답장 상대를 구분한다. 선단은 금칙어 처리를 마친 본문을 기록한다. |
| `chat` | `chat.dm` · `chat.group` · `chat.open` · `chat.bottle` | 소라톡 1대1·그룹·오픈 채팅과 병편지. 대화방 ID와 메시지 ID 또는 병편지 ID를 포함한다. |
| `chat` | `chat.mahjong` · `chat.team` · `chat.emote` | 마작 탁자 번호, 바닐라 팀 채팅과 행동 명령. 바닐라 `/tell`·`/msg`·`/w`는 `chat.whisper`, `/say`는 `chat.server`로 구분한다. |
| `command` | `command.run` · `command.blocked` | 채팅 명령과 `mask_commands`에 지정한 명령은 인자를 `***`로 가린다 |
| `sign` | `sign.edit` | 표지판 앞·뒷면 글 |
| `death` | `death` | 사망 메시지·죽인 플레이어·떨군 아이템 목록(`+1 harbor:item/rod, +12 cod`)·경험치·인벤토리 유지 여부 |
| `item` | `item.drop` · `item.pickup` · `item.lost` | 아이템(Harbor 아이템은 ID, 어종은 종·별·크기, 고유 ID가 있으면 `uid=`) × 개수. 남이 버린 것을 주우면 `from=이름` (아이템 넘겨주기 추적). 버린 아이템이 주워지지 않고 사라지면 버린 사람 기록에 `item.lost`와 원인(`despawn`·`destroyed`(용암·불·선인장)·`void`·`explosion`·`hopper`·`mob:<종류>`) |
| `inventory` | `inventory.snapshot` | 인벤토리 기록이 저장될 때 번호와 이유 (`#123 quit`). `/harbor admin inventory view|restore <플레이어> 123`으로 그 시점을 본다 |
| `mail` | `mail.received` · `mail.claimed` | 우편 도착(골드 또는 아이템, 출처·참조 ID, 보류 여부)·수령(우편 번호). 경매 낙찰·반환, 제작 실패 반환, 보상 우편 모두 |
| `container` | `container.change` | 상자·통·셜커·호퍼·엔더 상자·엔티티 저장고(상자 보트·당나귀)를 열 때와 닫을 때의 차이 (`+3 cod, -1 harbor:item/rod`). 플러그인 메뉴는 빼고, 닫지 않고 나가도 남긴다 |
| `move` | `move.world` · `move.gamemode` · `move.teleport` | 월드 이동, 게임 모드 변경(원인), `teleport_causes`에 있는 원인의 순간이동 (기본 command·spectate) |
| `block` | `block.break` · `block.place` | 블록 종류 (기본 꺼짐) |
| 모듈 ID (`fishing`·`quest`·`economy`…) | 외부 이벤트 type 그대로 (`quest.completed` 등) | `api.events()`로 나가는 모든 이벤트가 그 이벤트의 `player`와 `buyer`·`seller`의 기록에 `키=값`으로 복사된다 ([web events.md](../harbor-web/docs/events.md) 카탈로그, Harbor-Web 이벤트 중계가 그 서버에서 켜져 있어야 모듈 이벤트가 온다). `server.*`는 빼고, `skip_events`로 더 뺄 수 있다. 발행하지 않는(웹훅에 안 나가는) **기록 전용** 이벤트도 Harbor-Web이 구독해 남긴다: 진주 변동(`shop.pearl_changed`), 가구·커스텀 블록 설치·회수, 진행 플래그, 치장·칭호 착용, 스킬 투자·초기화, 퀘스트 상태 변경·완료 가능, 평판·호감도 변동, 낚시 세션 끝(놓침·줄 끊김), 던전 결과(파티원 모두), 막힌 해역, 배 소환 (`EventCatalog.LOG_ONLY`). `events.publish: false`나 `events.exclude`로 발행을 끈 이벤트도 기록에는 남는다 |
| `admin` | `admin.<조작>` | 그 플레이어를 대상으로 한 관리 조작 (`admin_log`와 같은 내용, `by=` 실행자). 기록 열람(`log.*`) 자체는 `admin_log`에만 남는다 |

- **채팅 조회**는 `harbor.admin.log` 권한이 필요하다. `/harbor admin log 닉네임 chat`은 종전 `chat.message`까지 포함한다. `/harbor admin log 닉네임 chat.fleet`처럼 위 표의 action으로 한 채널만 볼 수 있다. 발신자 UUID·출발 서버·시각은 공통 열이고 `detail`의 `text=` 뒤가 본문이다. 한 행은 한 번의 발신을 뜻한다. 소라톡 시스템 안내와 병편지 답장 방에 다시 표시된 원문은 중복 기록하지 않는다.
- 프록시의 `status=accepted`는 중계 수락, `muted`·`spam`·`offline`은 거부 사유다. 바닐라 채팅 명령은 실행 전에 `status=submitted`로 남겨 도달 여부와 구분한다. 선단과 소라톡은 대화 저장이 확정된 건만 기록한다.
- 백엔드의 `player_log.enabled`와 `player_log.chat`으로 기록 여부를 정한다. 프록시에서 직접 받는 귓속말·답장은 `harbor-proxy.yml`의 `chat.log_whispers`로 제어한다. 프록시의 저장 주기는 1초다. DB 오류가 나면 각 서버의 `player-log-retry` 폴더에 미저장 행을 보관하고 다음 저장 또는 재기동 때 같은 이벤트 ID로 복구한다. 비공개 대화가 들어 있으므로 복구 파일도 DB와 동일하게 접근을 제한한다.
- **조회:** `/harbor admin log <플레이어> [분류|all] [쪽]`(오프라인도 가능), `/harbor admin log near [반경] [시간]`(게임 안에서), `/harbor admin log find <글>`. 조회하기 전에 그 서버의 대기분을 먼저 쓴다 (다른 서버의 대기분은 `flush_ticks` 안에 들어온다). 열람은 `admin_log`(`log.view`·`log.near`·`log.find`)에 남는다.
- **모듈에서 남기기:** `Harbor.api().playerLog().record(uuid, "fishing", "fishing.something", "내용", location)`. 아무 스레드에서 불러도 되지만 위치는 그 스레드에서 읽으므로 메인 스레드가 아니면 위치를 넘기지 않는다.
- 원래 있던 기록과의 관계: 네트워크 접속(IP 해시·클라이언트)은 Proxy `join_log`, 재화는 `ledger`·`pearl_ledger`, 인벤토리 전체는 `player_inventory_history`, 관리 조작은 `admin_log`에 그대로 남는다. `player_log`는 이것들을 한 시간순 줄로 보는 곳이다.

## 콘텐츠 시스템

- 콘텐츠는 `plugins/Harbor/content/` 아래 YAML이다. 형식은 두 가지다. `Entries`는 ID가 있는 항목 목록이고, `Single`은 파일 하나다.
- 읽을 때 오류를 줄·열 위치와 함께 모은다. 다른 콘텐츠를 가리키는 ID는 한꺼번에 존재 여부를 검사한다. 서버 API가 있어야 하는 검사(바닐라 아이템 이름 등)는 서버에서만 한다.
- 오류가 하나라도 있으면 시작을 멈추고(첫 로드), 리로드는 거부한다(기존 스냅샷 유지).
- **기본 콘텐츠 (`DefaultContent`):** Core jar 안에 저장소의 `content/`가 들어 있다. `content_dir`을 비워 기본 폴더를 쓰면 시작할 때마다 다음을 한다.
  - 없는 파일은 만든다.
  - 서버에서 고치지 않은 파일은 새 기본값으로 바꾼다. 기본값에서 빠진 파일은 지운다.
  - 서버에서 고친 파일은 그대로 두고 경고한다. 새 기본값에 생긴 항목만 채워 넣는다.
  - 기록은 `content/.harbor-defaults`에 남는다.
- `content_dir`을 따로 지정하면 그 폴더는 건드리지 않는다.

## 콘텐츠 파일 (Core 소유)

| 파일 | 내용 | 주요 필드 |
|---|---|---|
| `fish/*.yml` | 어종 | `id` `no` `name` `lore` `grade` `region` `size_cm` `base_price` `model` `season` `time` `weather` `moon` `area` `bait` `job_tier_min` `unlock_flag` `release_only` `weight` |
| `items/*.yml` | 아이템 (낚싯대·줄·찌·릴·미끼·통발·선박 증서·도구·장비·음식·재료 등) | `id` `name` `lore` `type` `grade` `base_item` `model` `stats` `buy_price` `sell_price` `tradeable` `season_reset` `region_access` `components` (아래) |
| `regions.yml` | 지역 | `id` `name` `world` `bounds` `biome` `fishing_spots` `rec_level` `trap_zone` `unlock` `music` |
| `balance.yml` | 모든 수치 | 모듈별 절 (아래) |
| `messages_ko.yml` | 모든 문구 | MiniMessage |
| `rigs/*.yml`, `rigs/fish/*.yml` | 디스플레이 리그 (뼈대·부품·동작) | `bones` `animations` `default_animation` `forward`. `rigs/fish/`는 `rigImport`로 만든다 |
| `resource_pack.yml` | 리소스팩에 있는 모델·소리 목록 | 손으로 고치지 않는다 (`packIndex`로 생성) |
| `sounds.yml` | 소리 이벤트 표 | `source` `volume` `pitch` `loop` `fallback` |
| `guides.yml` | 분야별 콘텐츠 가이드 | `sections[].guides[]`의 고정 ID, 이름, 첫 안내 문장, 검색어, 본문 1~2쪽. 쪽별 `aliases`에 넣은 검색어는 해당 쪽을 바로 연다 |
| `help.yml` | `/도움말` 목록 | `sections[].commands[]`: `command` `text` `run` |
| `quick_menu.yml` | 빠른 메뉴 (클라이언트 '빠른 작업' 키, 기본 G). 부트스트랩이 Dialog `harbor:quick_menu`로 등록하고 `minecraft:quick_actions` 태그에 넣는다 (데이터팩 없음). 서버를 다시 켜야 반영. 버튼은 사용자 지정 클릭(`harbor:quick_menu/<번호>`)이라 서버가 명령을 대신 실행하고(`QuickMenuClicks`, 클라이언트의 '명령어 실행 확인' 창 없음), 프록시 명령 `로비`·`출항`은 `ProxyBridge`로 요청한다. `roles`에 없는 서버 역할에서는 그 버튼을 빼고 뒤 버튼이 당겨진다 | `title` `columns` `buttons[]`: `label` `tooltip` `command` `width` `roles`(main·lobby·instance) `skin`(green·blue·slate·beige) `icon`(creeper·squid·boat·book·fish·paper·quill·map·rod·spyglass·chest, 버튼 왼쪽 아이콘 칸의 16×16 그림). 그림은 팩 글꼴 `harbor:quick_menu`의 글자로 버튼 글씨 앞에 넣어 버튼 위에 그린다(글씨는 아이콘 칸 바로 오른쪽(28칸)에서 시작하는 왼쪽 정렬, 글자 폭은 `api.GlyphText`로 재고(합쳐 쓰는 Mc둥근모 글꼴 기준: 공백 3, 한글은 모음·받침에 따라 8 또는 9. 글꼴 팩을 바꾸면 이 표도 맞춰야 그림이 어긋나지 않는다) 공백 글자로 왼쪽 끝까지 갔다 돌아옴, 그림 버튼은 마우스를 올려도 밝아지지 않음) |
| `furniture/furniture.yml` | 가구 | `model` `base_item` `width` `height` `seat` `seats` `seat_spacing` `lie` `solid` `light` `glow` `rotation` `scale` `offset_y` `yaw` |
| `furniture/blocks.yml` | 커스텀 블록 (노트블록 상태) | `state`(1~399, 바꾸지 않음) `texture`/`top`·`side`/`model`/`textures` `rotation` `hardness` `tool` `tier` `drops` `silk_touch` `exp` |

### 아이템 데이터 컴포넌트 (`components:`)

아이템 정의에 종류별 바닐라 컴포넌트를 얹는다 ('8. 시스템 상세 기획' 2장, 추가 제안 형식). 적지 않은 항목은 기본 아이템(`base_item`)의 컴포넌트를 그대로 쓴다. 아이템을 만들 때만 붙으므로, 이미 가진 아이템에는 다시 받아야 반영된다.

```yaml
components:
  consumable: {seconds: 1.6, animation: eat, sound: "minecraft:entity.generic.eat", particles: true}
  food: {nutrition: 6, saturation: 7.2, can_always_eat: true}
  use_remainder: minecraft:bowl                  # 바닐라 아이템만
  use_cooldown: {seconds: 30, group: "harbor:return_conch"}
  equippable: {slot: head, asset_id: "harbor:diving_helmet"}
  max_stack: 16                                  # 1~99, 내구도가 있는 아이템은 1만
```

- `animation`: `none` `eat` `drink` `block` `bow` `trident` `crossbow` `spyglass` `toot_horn` `brush` `bundle` `spear`
- `slot`: `head` `chest` `legs` `feet` `mainhand` `offhand` `body` `saddle`. 기본 아이템이 같은 칸의 장비면 그 값(가죽 모양·소리)에서 시작한다.
- `camera_overlay`·`asset_id`는 그 아이템의 `model`이 지금 리소스팩에 있을 때만 붙인다 (없는 텍스처는 화면 전체를 보라·검정 무늬로 덮는다).
- 캡스톤 아이템의 `use_cooldown`은 핫바 표시용이고 실제 쿨타임은 Jobs가 관리한다. Jobs가 아이템 종류로 쿨타임을 표시하므로 `group`은 비운다.

## 설정 값

`balance.yml`에서 Core가 읽는 절:

| 절 | 내용 |
|---|---|
| `stats` | 보정자 스탯 기본값·하한·상한 (`/harbor admin stat`) |
| `items` | `custom_models`, `fish_base_item`, `tooltip_style`(등급별 툴팁 스타일. 아이템 이름 색 `item.name.<등급>`은 그 테두리 색과 같게 둔다. 색이 없는 설명 줄은 회색으로 나간다: 클라이언트 기본색인 진보라는 팩의 자주색 툴팁에서 읽히지 않는다. 낚은 물고기의 이름·설명은 접속할 때 지금 문구로 다시 쓴다. 물고기 툴팁은 등급(작은 글꼴 `harbor:small`, 영문 대문자) → 품질 별 → 빈 줄 → 설명 → 빈 줄 → 크기 → 낚은 사람 → 날짜 순서이고, 품질은 `harbor:ui` 글꼴의 별 그림(U+E110 채운 별, U+E111 빈 별, 팩이 꺼져 있으면 ★☆ 글자)이다. 태그가 없는 설명 줄은 약 170 GUI 픽셀에서 띄어쓰기 기준으로 줄을 바꾼다) |
| `world_alias` | 개발 서버의 월드 이름을 지역 월드에 대응 (운영 서버는 비움) |
| `inventory` | `sync`(모든 서버가 같은 값이어야 함), `history_keep`, `commit_save_delay_ticks`(거래 커밋 뒤 인벤토리 즉시 저장까지 지연) |
| `session` | `hold_timeout_ms`: 퇴장·이동 저장 전에 세션 보류를 기다리는 한도 |
| `afk` | `lobby_minutes`(0이면 끔), `warn_seconds` |
| `furniture` | `fix_glitched_noteblocks`: 번호 배정 전부터 있던 노트블록이 커스텀 모양으로 보이면 바닐라로 되돌림 |
| `rig` | `fps`(20의 약수여야 함), `max_parts`, `lod_distance`, `tick_budget_ms`, `part_budget` 등 |
| `sounds` | `custom`: 리소스팩 소리 사용 여부 |
| `season_watch` | `check_s`(season_meta 다시 읽기), `restart_when_empty` (추가 제안) |
| `command_relay` | `enabled`, `pending_s`, `run_delay_ticks`, `refresh_s` (추가 제안) |

서버 설정은 `plugins/Harbor/harbor-infra.yml`이다 ([README](README.md#서버-설정-기본-harbor-infrayml)).

**현재 시즌:** Core는 시작할 때 DB 마이그레이션 직후 `season_meta`(Season 소유)에서 ACTIVE 시즌(없으면 TRANSITIONING)을 읽어 그 번호와 시작일을 쓴다. 그래서 시즌 전환 뒤 서버를 다시 켜면 `harbor-infra.yml`을 고치지 않아도 새 시즌으로 돈다. 테이블이나 행이 없으면(새 DB, Season 없음) `season.id`를 쓰고, `season.source: config`면 항상 `season.id`를 쓴다. 실행 중에는 시즌 번호를 바꾸지 않는다 (플레이어·재화·모듈 캐시에 묶여 있어 전환 설계대로 OPEN 뒤 모든 서버를 다시 켠다). 대신 `SeasonWatcher`(추가 제안)가 Season의 `harbor:season` 알림(MetaChanged)과 `season_watch.check_s`(기본 60초)마다 `season_meta`를 다시 읽고, 다른 시즌이 ACTIVE가 되면 이 서버를 "낡음"으로 표시한다: 새 접속을 막고(OP 제외, `server.season_restart_required`), 하트비트에 입장 불가로 알려 프록시가 보내지 않게 하고, `harbor.admin.reload` 보유자에게 재시작을 알린다. `season_watch.restart_when_empty: true`면 빈 낡은 서버가 스스로 종료한다 (호스트가 다시 켜 주는 환경에서만). 읽기 실패는 마지막 결과를 유지하고, `season.source: config`면 감시하지 않는다.

### 다른 서버의 명령 안내

로비에서 `/보스 정보 swamp_catfish`를 입력하면 `[출항하고 실행]`을 선택할 수 있다. 로비의 ‘내 부두’ 버튼과 `/부두`, `/부두 이동`, `/부두 방문 [닉네임]`, 부두 둘러보기·검색·목록·랜덤 방문은 `world.housing.server`로 지정된 전용 섬 서버에 바로 연결한다. 섬에서 요청한 이동 또는 목록 열기를 본인 권한으로 한 번 실행하며 `/부두 나가기`는 로비로 돌아간다. 전용 서버가 입장을 받지 않으면 로비에 남는다. 별칭 `/섬`, `/나의항구`, `/항구`와 부두 메뉴·관리 명령, `/어획전시` 산책도 같은 경로를 쓴다. 로비에서 `/부두 나가기`를 입력하거나 전용 서버 설정이 없을 때는 출항하지 않는다. 로비 전용 명령인 `/마작`은 다른 서버에서 `[로비로 가서 실행]`을 보여 준다. 현재 서버에 등록된 명령의 인수 오류는 해당 명령에서 처리한다.

- `CommandRelay`는 `ServerLoadEvent` 이후 명령 이름을 Redis 해시 `harbor:commands`에 서버 ID별로 등록한다. `command_relay.refresh_s`는 기본 300초, 최소 30초다. 실제 경과 시간을 기준으로 등록하며 다른 서버의 목록은 그 절반 간격으로 읽는다. 갱신 실패나 새 서버 감지 시에도 조회를 한 번에 하나만 진행하고 재조회 간격을 최소 5초로 제한한다.
- 출항 대상은 `command_relay.main_servers`에 지정한 본 서버다. 섬은 같은 `main` 역할을 쓰므로 출항 대상에서 제외한다. 로비 목적지는 설정에 지정한 로비다. 목록이 두 주기를 넘기거나 최근 15초 안에 입장을 받는다는 서버 신호가 없으면 이동을 제안하지 않는다. 클릭할 때도 같은 조건을 확인한다.
- `harbor:relay:<uuid>`에 명령을 `command_relay.pending_s` 동안 보관한다. 기본값은 180초다. 로비 이동이 거절되면 해당 요청만 취소한다. 도착 서버는 일치하는 요청을 한 번만 가져오고 `run_delay_ticks` 뒤 플레이어 자신의 권한으로 실행한다. `command_relay.enabled`를 `false`로 두면 안내를 끈다.

## 디스플레이 리그

- ItemDisplay 여러 개를 뼈대로 묶어 동작을 재생한다. 어종·보스·선박·상점 펫·야생 물고기 연출이 이것을 쓴다.
- 어종 → 리그 규칙: `fish/*.yml`의 `model: harbor:fish/<이름>` → `rig/fish/<이름>`.
- 거리별 생략(LOD)과 틱당 계산 예산(`rig.tick_budget_ms`·`part_budget`)이 있다. `/harbor admin rig stats`로 부하를 본다.

## 가구와 커스텀 블록

- **가구:** ItemDisplay(모델) + Interaction(클릭 판정) + 방벽(solid)·빛 블록(light)으로 놓는다. 보호 구역 권한을 따른다. 하우징 장식 상점(World)이 같은 정의를 `furniture:`로 참조한다. 기본 가구는 두 묶음이다. 항구 가구 16종(낚시 의자·그물 걸이·닻 조각상·등대 모형·통 탁자·생선 상자 더미·조타륜·구명튜브 걸이·부두 가로등·계류주·밧줄 뭉치·보물 상자·부두 벤치·부표·노 거치대·장식 통발)은 `models-src/decor/decorgen.py`가 배 모델처럼 서버 리소스팩의 텍스처(판자·통나무와 나이테·양털·돌·철·통·상자·보트 노)로 만든다: 텍스처는 블록처럼 모델 좌표로 이어 붙이고 판자·나뭇결은 부품의 긴 쪽으로 돌리며, 부품 나누기와 명암(위에서 오는 빛: 윗줄 밝게·아래로 어둡게, 윗면 밝게·아랫면 어둡게, 외곽선 없음)은 손으로 만든 예시 가구를 따른다. 밧줄·그물만 팩 색으로 규칙에 따라 그린다. 예시 가구 51종(침대·벤치·가로등·간판 등)은 `models-src/decor/eximport.py`가 그대로 옮겨 넣는다: 아머스탠드 머리용으로 만든 모델이라 크기 = 0.625 × display.head 배율, 바닥 중앙에 오도록 옮기고 head 회전은 `yaw`로 준다(없는 텍스처를 쓰는 면은 뺀다). 두 생성기 모두 같은 평면에 겹치는 면은 작은 쪽을 0.02 줄이고 0.01 안쪽으로 옮긴다(회전한 부품 포함). 앞 = 모델 +z(놓은 사람 쪽). 회수는 웅크리고 가구나 그 방벽 블록을 우클릭하고, 크리에이티브에서 방벽을 부숴도 회수된다. 한 번 놓은 뒤 6틱 안에는 다시 놓지 않는다 (우클릭을 누르고 있으면 4틱마다 반복돼 방벽 위에 하나가 더 놓이던 문제). 회수한 뒤에도 우클릭을 뗀 채 6틱이 지나기 전에는 놓지 않는다 (가구를 든 채 회수하면 반복 클릭이 뒤의 블록에 닿아 바로 다시 놓이던 문제).
- **커스텀 블록:** 노트블록 상태 하나에 모델 하나를 붙인다. 상태 번호는 블록끼리 겹치면 검사 오류이고, 한 번 정하면 바꾸지 않는다 (설치된 블록 모양이 바뀐다). 캐는 시간·도구·드롭을 정할 수 있다.
- 리소스팩 자동 빌드가 `note_block.json`과 블록·아이템 모델을 만든다.

## 리소스팩 파이프라인

1. **빌드 서버**(`harbor-infra.yml`의 `pack.build: true`, lobby 한 대)가 `plugins/Harbor/pack/`의 에셋을 압축한다. `pack.merge`나 `plugins/Harbor/pack-merge/`의 다른 팩도 합친다 (앞쪽 우선).
2. SHA-1이 바뀌었으면 CDN에 올린다 (API 키는 서버 설정에만 둔다).
3. Redis `harbor:pack`에 주소·SHA-1·모델/소리 목록을 저장하고 발행한다.
4. 모든 서버가 그 목록으로 쓸 수 있는 모델·소리를 판정한다. lobby는 접속자에게 그 팩을 보내고, lobby가 아닌 서버는 팩이 바뀌면 이미 접속해 있는 사람에게 새 자동 빌드 팩만 다시 보낸다 (같은 팩 ID로 교체, 거절해도 끊기지 않게 필수 아님. 다음 lobby 접속 때 필수로 확인).
5. 팩 정보가 없으면 `content/resource_pack.yml`로 판정한다.

### 최적화 (PackSquash 방식)

빌드 서버가 팩을 압축할 때 [PackSquash](https://github.com/ComunidadAylas/PackSquash)의 기법을 쓴다 (`pack.optimize`, 기본 켜짐). 소리 재압축(`pack.audio`, 기본 꺼짐)만 손실이고 나머지는 픽셀·소리 값이 바뀌지 않는다.

- **파일 고르기:** 마인크래프트가 읽는 형식만 넣는다 (png, json, mcmeta, ogg, 셰이더, 글꼴, `texts/`의 txt, OptiFine properties·jem·jpm). README.md, .bbmodel, .psd 같은 작업 파일은 빼고 로그에 남긴다. 꼭 넣을 확장자는 `pack.keep`에 적는다. mp3·wav 등은 마인크래프트가 재생하지 못하므로 빼고 .ogg로 바꾸라고 알린다.
- **JSON:** 주석·공백을 지우고, 모델의 Blockbench 전용 키(`credit`, `groups`)를 지운다. 읽지 못하는 JSON은 그대로 둔다.
- **PNG:** 메타데이터 청크를 지우고, 픽셀을 그대로 담는 가장 작은 색 형식(팔레트 1·2·4·8비트, 회색, RGB, RGBA)과 줄별 필터를 골라 최대로 압축한다. 투명 픽셀의 색도 그대로 둔다. 결과는 `plugins/Harbor/pack-build/cache`에 내용 해시로 저장해 다시 빌드할 때는 바뀐 그림만 처리한다.
- **셰이더 (.fsh·.vsh·.glsl):** 주석·들여쓰기·빈 줄과 토큰을 가르지 않는 공백을 지운다 (`ShaderMinifier`). 토큰은 그대로고 줄바꿈은 남겨 전처리 지시문이 제 줄에 있다. `#define`·`#include` 같은 지시문 줄은 주석과 겹친 공백만 지운다 (`#define F (x)`와 `#define F(x)`는 뜻이 다르다). 클라이언트 셰이더 오류의 줄 번호는 원본 파일과 달라진다.
- **Zopfli (`pack.zopfli`, 기본 15회):** PNG 이미지 데이터와 zip 항목(JSON·셰이더 등)을 [Zopfli](https://github.com/google/zopfli)로 압축한다. 보통의 deflate라 모든 클라이언트·도구가 읽고, zlib 최대 압축보다 3~8% 작다. 느려서(1MB에 1초쯤) 결과를 `pack-build/cache`에 내용 해시로 저장하고, 다시 빌드할 때는 바뀐 파일만 압축한다. Java 포트(`com.github.depsypher:pngtastic`)는 Core의 PluginLoader가 받는다. 0이면 끈다.
- **소리 재압축 (`pack.audio`, 손실, 기본 꺼짐):** ffmpeg(libvorbis)로 .ogg를 Vorbis 품질 `quality`(기본 2 ≈ 스테레오 96kbps·모노 64kbps)로 다시 인코딩하고, `min_saving`(기본 10%) 이상 줄 때만 바꾼다. 채널 수는 유지한다. music_sample_rate가 0이면 원래 샘플레이트를 쓴다. 22050~48000Hz로 설정하면 배포본의 `assets/harbor/sounds/music/`에만 이 상한과 `music_quality`를 적용한다. 24000Hz, 품질 1에서는 고음역이 줄어든다. 이미 그 품질 이하인 소리는 거의 줄지 않아 원본을 쓴다. 결과는 캐시하고, ffmpeg가 없으면 건너뛰고 로그에 남긴다. ffmpeg는 서버에 따로 설치한다 (Windows: `winget install Gyan.FFmpeg`).
- **zip:** 이미 압축된 파일(png·ogg)은 다시 압축하지 않고 저장한다. 시간·순서를 고정해 같은 내용이면 SHA-1이 같다.
- **zip 형식 (`pack.zip`):** `pedantic`(기본, 표준 zip) / `balanced`(같은 내용 파일의 데이터를 한 번만 저장) / `disregard`(압축 해제 방지 추가: 로컬 헤더의 파일 이름을 비우고 CRC를 0으로 두며, 끝 레코드의 "이 디스크의 항목 수"를 0으로 써서 분할 압축처럼 보이게 한다). 마인크래프트는 세 가지 모두 읽는다 (`java.util.zip.ZipFile`은 중앙 디렉터리와 끝 레코드의 전체 항목 수·위치만 보고 CRC를 검사하지 않는다). 확인 결과 `disregard`는 7-Zip(CRC 오류)·Windows 탐색기·.NET/PowerShell(분할 압축 미지원)·Python에서 풀리지 않는다. `disregard`는 일반 압축 프로그램이 풀지 못하거나 손상으로 보이게 할 뿐 진짜 보안은 아니고, 호스팅·백신이 의심할 수 있다.
- PNG 색 줄이기(손실)는 넣지 않았다.

### 소리 길이와 배경음

빌드 때 팩의 Ogg Vorbis 길이를 읽어 소리 이벤트별 길이(틱)를 함께 발행한다 (`PublishedPack.soundTicks`, `ActivePack.soundTicks`). World의 지역 배경음은 곡이 끝날 때 다시 낸다 (sounds.yml `loop`가 더 길면 그만큼 쉰다). 팩 정보가 없으면 sounds.yml `loop`대로다. 긴 곡은 sounds.json에서 `"stream": true`로 둔다.

### 다른 플러그인의 리소스팩 (ModelEngine 등)

- **자동으로 찾아 합치기 (`pack.auto_merge`, 기본 켜짐):** 설치된 플러그인이 기본 위치에 만든 팩을 찾아 합친다. 폴더와 zip이 둘 다 있으면 최근에 쓴 쪽을 쓴다. 지워진 플러그인의 남은 폴더는 쓰지 않는다.

  | 플러그인 | 찾는 위치 (plugins/ 기준) |
  |---|---|
  | ModelEngine | `ModelEngine/resource pack/`, `ModelEngine/resource pack.zip` |
  | BetterModel | `BetterModel/build/`, `BetterModel/build.zip` |
  | ItemsAdder | `ItemsAdder/output/generated.zip` |
  | Nexo | `Nexo/pack/pack.zip` |
  | Oraxen | `Oraxen/pack/pack.zip` |

  다른 위치에 팩을 만드는 플러그인은 `pack.merge`에 경로를 적거나 `plugins/Harbor/pack-merge/`에 넣는다. 우선순위는 Harbor 팩 > `pack.merge` > 자동으로 찾은 플러그인 팩 > `pack-merge/` 폴더다.
- **자동 다시 빌드 (`pack.watch`, 기본 켜짐):** 빌드 서버가 5초마다 에셋 폴더와 합칠 팩의 파일 목록·크기·수정 시각을 확인한다. 바뀐 뒤 한 번 더 같은 상태로 보이면 (쓰는 도중이 아니면) 다시 빌드하고, SHA-1이 바뀌었을 때만 올린다. 그래서 `/meg reload`처럼 팩을 다시 만들면 10초 안팎으로 모든 서버에 새 팩이 알려지고 lobby가 접속자에게 보낸다. 서버 시작 때 첫 빌드도 이 감시를 거쳐서, 시작 직후 팩을 만드는 플러그인의 결과까지 합친 뒤 올린다. 감시 빌드 중 합칠 팩을 읽지 못하면 (쓰는 중) 올리지 않고, 쓰기가 끝나 바뀐 것이 보이면 다시 빌드한다.
- ItemsAdder·Nexo·Oraxen처럼 자기 팩을 직접 보내는 플러그인은 그 플러그인의 팩 전송(호스팅)을 끈다. 켜 두면 접속자가 팩을 두 번 받는다. ModelEngine·BetterModel은 팩만 만들므로 그대로 둔다.

서버 시작 때와 `/harbor admin pack build` 때 (`pack.watch`면 재료가 바뀔 때도) 빌드한다. 커스텀 모델·소리는 `ItemModels`·`HarborSounds`를 거쳐서만 쓴다. 팩에 없는 모델은 바닐라 모양으로, 없는 소리는 대체음으로 나간다.

## 셰이더 연출 (FxService, 추가 제안)

모든 모듈의 셰이더 연출은 리소스팩 후처리 하나(`harbor:fx`)로 그린다. 후처리를 여러 개 쌓으면 앞 단계가 화면 위쪽 데이터 줄을 지워 뒤 단계가 읽지 못하고 비용도 겹치므로, Core가 보는 사람마다 데이터 줄 하나와 후처리 하나를 관리한다.

- **데이터 전달:** 보는 사람 눈앞에 그 사람에게만 보이는 텍스트 디스플레이를 두고 글자 색에 16비트 값을 싣는다. 팩의 `core/text.vsh`가 카메라 2블록 안의 글자를 화면 위쪽 가장자리 픽셀로 옮긴다: 텍스트 불투명도 43 = 보스 페이지(0행, Harbor-Boss `FxBus`), 44 = 공용 페이지(1행, Common `fx/FxShared`). 카메라 행렬은 정점 셰이더가 슬롯 128~149에 채운다. 후처리 첫 단계가 두 줄을 256×2 `bus` 타깃에 저장하고, 페이지가 안 보이면 마지막 값을 유지하며 서서히 끈다.
- **공용 페이지 배치 (`FxShared`):** 머리(원점·플래그·수면 높이·눈 위치), 영역 블록(지역 분위기 12~21, 낚시 22~31, 해상 이벤트 32~39, 스토리 40~47), 효과 표(48~207, 16줄 × 10슬롯), HUD 블록(208~252). 위치는 보는 사람 근처 원점 기준 1/32블록이고, 원점은 512블록 넘게 멀어지면 다시 잡는다(`fx/FxPage`).
- **API (`api.fx()`):** `view(player)`로 영역 블록에 값·위치·스탬프를 쓰고(`get`으로 지금 값을 읽어 HUD 위젯 비트처럼 다른 모듈과 같이 쓰는 슬롯은 자기 비트만 바꾼다), `Effect`(종류·스타일·위치·크기·보조값·방향·틱·색)를 그 사람에게만 또는 `effect(fx, 반경)`으로 주변 모두에게 보낸다. 표가 차면 가장 오래된 효과가 자리를 내준다. 공용 페이지에 그릴 것이 없어도 후처리를 켜 두려면 `hold(player, 사유)` (보스전은 "boss").
- **기본 효과 종류:** 물결 고리, 빛기둥, 점광원, 충격파, 반짝임, 수면 아래 그림자, 베기 궤적, 빛줄기 폭발, 에너지 돔, 임팩트 프레임(화면이 몇 틱 동안 흑백 + 집중선), 선박 항적 조각(`K_WAKE`, 추가 제안: 고물 지점에서 진행 방향으로 주기 동안 자라며 배를 따라가고, 이어진 조각이 V자 물결로 퍼짐. 효과 표가 차지 않게 `View.effectRoom()`으로 빈 줄을 확인하고 넣는다). 16~79는 영역별 종류(낚시·분위기·해상·스토리 각 16개).
- **후처리 단계 (`post_effect/fx.json`):** 버스 저장 → 보스 월드 → 공용 월드(`fx_layers`: 영역 블록과 효과 표) → 블룸 → 보스 화면 → 공용 화면(`fx_overlay`: 영역 화면 효과, 임팩트 프레임, HUD). 공용 단계는 정점 셰이더(`fx_scene.vsh`)가 카메라 역행렬·원점·페이드를 화면당 한 번만 계산한다. 효과 텍스처는 `textures/effect/`(노이즈 `fx_noise`, 픽셀 아트 UI 아틀라스 `fx_ui`).
- **연출 세기:** `/설정`·`/낚시 설정` 연출 세기(플래그 `fishing/settings/intensity`) 0이면 아무것도 보내지 않는다(`view`가 null, 호출 측은 파티클 같은 기본 연출을 쓴다). 1이면 더하는 빛을 줄이고 임팩트 프레임을 끈다. 항목별 설정은 아래 "그래픽 설정".
- **화면 HUD (`api.FxHud`, `fx_hud.glsl`):** HUD 블록(208~252)은 바닐라 UI 대신 셰이더가 그리는 화면 UI다: 보스 막대(위 가운데), 낚시 텐션 게이지(화면 아래쪽 가운데, 액션바 위), 콤보·랭크(오른쪽 위), 플레이어 막대(왼쪽 가운데), 결과 카드(오른쪽 가운데에서 미끄러져 들어옴), 항해 계기판(핫바 오른쪽 옆, `W_SHIP`, HUD 40~44 `H_SHIP_*`, Harbor-World). HUD 블록은 45칸이라 갱신 순번 `SEQ`는 253, 그래픽 설정 `OPTIONS`는 254다. 위젯 비트 슬롯은 여러 모듈이 같이 쓰므로 `View.widgets(비트, 켜기)`(현재 값을 `View.get`으로 읽어 자기 비트만 바꿈)로 켜고 끈다. 빈 슬롯 33~38의 쓰임(보스 남은 시간·눈금·줄다리기 라운드, 콤보 유지 틱·마지막 피해·랭크 변경 스탬프), 카드 종류(1 낚음·2 기록·3 새 어종·4 보스 클리어·5 실패, 100틱 표시), 보조 게이지 종류, 피해 잔상 시간(8틱 유지 → 14틱 동안 줄어듦, `FxHud.Trail`)은 `FxHud` 상수와 셰이더가 같아야 한다(테스트가 검사). 낚시 카드 값은 mm(셰이더가 cm 소수 한 자리로 표시), 등급 슬롯은 등급 0~3비트·별 4~7비트·첫 포획 8비트(`NEW` 꼬리표).
  - **그림 방식:** HUD는 픽셀 아트다 (`fx_hud_pixel.glsl`). 바닐라 자동 GUI 배율(가로 320·세로 240 GUI 픽셀이 남는 가장 큰 배율)의 절반(올림, 최소 2, 1080p에서 2)으로 GUI 픽셀 격자에 맞춰 그리고 (셰이더는 플레이어의 GUI 배율 설정을 알 수 없다. 자동 배율 그대로는 흔한 설정인 2보다 두 배 커 보였다), 아틀라스 `textures/effect/fx_ui.png`(256×64, 최근접 샘플링)에서 낚시 게이지 스프라이트와 5픽셀 글꼴(숫자·`%x/:.+-!`·영문 대문자, HUD 글자 순서 그대로라 `HUD_LABEL_*` 표를 바로 쓴다)을 읽는다. 패널·막대는 서버 리소스팩 UI와 같은 틀로 그린다: 패널은 크림색 테두리 1픽셀(모서리와 양옆 1칸은 비우고 대각 자리에 테두리 1칸)에 짙은 자주 바탕, 막대는 모서리 픽셀을 뺀 크림색 테두리에 어두운 빈 칸, 채움은 2톤(기본색 + 맨 아래 한 줄만 어두운 색)이다. 낚시 텐션 막대는 아틀라스 그림으로 회색 외곽선·크림색 안쪽 테두리·청회색 빈 바탕이다. 채움 색은 팩 UI의 색 계열(빨강·노랑·초록·파랑·보라·분홍·회색, 꺼진 칸은 패널보다 조금 밝은 자주)만 쓴다. 항해 계기판의 속도·선체 막대는 칸 구분선 없이 같은 지점에서 끝나고, 선체 막대는 `HULL` 글자 5픽셀 뒤에서 시작한다. 등급·랭크·테마 색은 색상이 가장 가까운 계열로 맞춘다(`uiTone`). 위젯 배치: 보스 막대는 바닐라 보스바 자리(제목은 그 위 바닐라 글자), 낚시 게이지는 핫바처럼 가운데·액션바 바로 위, 플레이어 막대는 왼쪽 가운데, 콤보·랭크와 결과 카드는 오른쪽, 항해 계기판은 핫바 오른쪽 옆에 바닥을 맞춰(운전 중 보기 쉽게, 자리가 없으면 오른쪽 끝 핫바 높이 위로). 한글(보스 이름 등)은 바닐라 글자로 둔다. 예전 거리장 글자 아틀라스 `fx_hud.png`(`harbor-tools` `HudAtlas`, `./gradlew hudAtlas`)는 글자 순서·라벨 표의 기준으로만 남아 있고 셰이더에 연결하지 않는다 (낚시 패턴 예고 화살표만 벡터로 그린다). **후처리 단계의 샘플러:** 클라이언트는 셰이더(include 포함)에 선언된 `uniform sampler2D`가 그 단계 `inputs`에 하나라도 없으면 후처리 전체를 거부하고(`Unable to find shader defined uniform`), 리소스팩 적용이 실패해 접속이 끊긴다. 선언과 연결이 정확히 같은지는 `FxPackTest`가 검사한다.
  - **바닐라 UI 숨기기:** 하트·핫바처럼 서버가 사람별로 못 바꾸는 UI는 팩에서 숨기지 않는다(연출 세기 0인 사람도 봐야 한다). 사람별로 보내는 보스바·액션바·타이틀만 셰이더 HUD 사용자에게 다르게 보낸다 (보스바는 투명한 분홍 스타일, docs/boss.md).
- **후처리 두 벌:** 빛 번짐(블룸)을 끈 사람에게는 `harbor:fx_lite`(같은 단계에서 밝은 부분 추출 + 흐림 4단계를 뺀 것, 블룸 입력은 1×1 검정 타깃)를 건다. 설정이 바뀌면 Core가 바로 바꿔 끼운다.
- **파일:** 셰이더는 `harbor-common/src/main/resources/harbor-pack/`에 있고 Common `pack/FxPack`이 `index.txt` 목록대로 팩 빌드에 넣는다. 슬롯 번호는 `fx_shared.glsl`·`fx_bus.glsl`과 Java 상수가 같아야 한다(테스트가 검사).

### 그래픽 설정 (`/설정`, 추가 제안)

사양이 낮은 컴퓨터를 위해 셰이더 연출을 프리셋이나 항목별로 끄고 켠다. Dialog 화면이고, 누르면 바로 저장·적용되고(다시 접속할 필요 없음) 화면이 다시 열린다.

- **화면:** 맨 위에 지금 설정(프리셋 이름 또는 "사용자 설정"), 프리셋 버튼 네 개(지금 맞는 것에 ▶ 표시), 연출 강도(최대 → 끄기 → 약하게 순환, `/낚시 설정`과 같은 값), 닫기, 그 아래 항목마다 `[켜짐/꺼짐] 이름 · 사양 부담`. 버튼에 마우스를 올리면 무엇이 바뀌는지와 사양 부담이 나온다.
- **항목과 사양 부담** (셰이더 코드 기준. High = 화면 전체에 반복 계산·흐림 단계, Medium = 일부 화면·일부 상황에서 반복, Low = 거의 공짜):

| 항목 | 키 | 사양 | 끄면 |
|---|---|---|---|
| 빛 번짐 | `bloom` | High | 블룸 단계(밝은 부분 추출 + 전체 화면 흐림 4번)를 건너뛰는 `harbor:fx_lite`로 바꿈. 보스 오라 빛줄기도 빠짐 |
| 그린 하늘·구름 | `sky` | Medium | 지역 하늘·구름·해달·별·오로라를 그리지 않음 (바닐라 하늘) |
| 안개·색보정 | `fog` | Low | 거리 안개, 물안개, 물속 짙은 물색, 지역 색보정·비네트 |
| 물 반사·물결빛 | `water` | Medium | 물 반사·반짝임·물거품·밤 플랑크톤, 물속 일렁이는 빛(커스틱) |
| 지역 입자 | `particles` | High | 포자·눈·불티·심해 플랑크톤 (화면마다 최대 24칸 격자 걷기) |
| 빛줄기 | `light_shafts` | Medium | 햇빛 줄기, 보스 오라 빛줄기(24번 샘플), 등대 렌즈 플레어 |
| 화면 일렁임·굴절 | `distortion` | Low | 아지랑이·물속 일렁임·충격파 굴절·물기둥 굴절 (보스 포함) |
| 화면 흔들림·색수차 | `camera` | Low | 흔들림·색수차·줌 펀치·맥박·번쩍임(번개·스토리 플래시)·낚시 긴장 맥동 (멀미 방지용으로도) |
| 임팩트 프레임 | `impact` | Low | 큰 순간의 흑백 + 집중선 프레임 |
| 해상 이벤트 연출 | `weather` | High | 폭풍·유령선·대이동·대회 셰이더 → 기본 연출(경고 번개 등) |
| 낚시 연출 | `fishing` | Low | 낚시 셰이더 → 기본 파티클·darkness·월드보더 경고 |
| 보스전 연출 | `boss` | Medium | 보스 페이지를 끄고(연출 강도 0과 같음) 공격 예고를 유리 블록으로 |
| 스토리 연출 | `story` | Medium | 등대 빛·컷씬 화면·스토리 순간·보물 표시 셰이더 |
| 셰이더 UI | `hud` | Low | 보스바·콤보·플레이어 막대·낚시 게이지·결과 카드 → 바닐라 보스바·액션바 |

- **프리셋 (`balance.yml` `fx_settings.presets`):** High = 전부 켬(강도 2), Medium = `particles, light_shafts, distortion` 끔(강도 2), Low = `fishing, boss, hud`만 켬(강도 1), 끄기 = 강도 0만 바꾸고 항목은 그대로 둔다(다시 켜면 돌아옴). `off:`(끌 것) 또는 `on:`(켤 것)에 항목 키를 쉼표로 적는다.
- **저장:** 연출 강도는 플래그 `fishing/settings/intensity`(0·1·2), 항목은 PERM 플래그 `fx/settings/options`에 **꺼진 항목 비트**(`FxShared.O_*`의 합, 10진수). 없으면 전부 켬이라 나중에 추가되는 항목은 모두에게 켜진 채로 시작한다. Core `fx/FxSettings`가 읽고 쓰고, `FxManager`가 보는 사람별로 캐시한다(40틱마다 다시 읽고 `/설정`에서 바꾸면 즉시).
- **적용:** 영역 단위 항목(`fishing` `boss` `weather` `story` `hud`)은 서버에서 막는다: `fx().view(player, FxOption)`·`enabled(player, FxOption)`가 null/false를 돌려주므로 각 모듈은 연출 강도 0일 때와 같은 기본 연출을 쓴다. 주변 효과는 `effect(fx, 반경, FxOption)`으로 그 항목을 끈 사람을 건너뛴다. 항목을 끄면 Core가 그 영역 블록을 바로 비운다. 지역 분위기 블록은 `sky fog water particles light_shafts`가 모두 꺼졌을 때만 쓰지 않는다. 화면 항목은 셰이더가 막는다: 공용 페이지 슬롯 249(`FxShared.OPTIONS`, 켜진 비트)가 머리와 같이 가고 `fx_scene.vsh`가 `Scene.options`로 넘긴다(`sceneOpt(s, SH_O_*)`). 보스 셰이더(`fx_world`·`fx_screen`)는 `shOptions(bus)`로 같은 슬롯을 읽는다.
- **API (추가 제안):** `api.FxOption`(키·비트·사양 `Cost`·문구 키), `FxService.enabled(player, option)`·`view(player, option)`·`effect(fx, 반경, option)`·`options(player)`, `Dialogs.choose(..., columns, buttonWidth, ...)`(버튼 폭 지정).

## 다른 모듈과의 연결

- **이벤트 (`core.api.event`):** `NetworkJoinEvent`·`NetworkQuitEvent`(네트워크 전체 접속·퇴장, 서버 이동 때는 안 불림, 모든 서버에서 한 번씩, Harbor-Proxy가 Redis `harbor:network`로 알림), `ContentReloadedEvent`, `CurrencyChangedEvent`, `PlayerFlagChangedEvent`, `ServerFlagChangedEvent`, 가구 `FurniturePlaceEvent`(취소 가능)·`FurnitureInteractEvent`(취소 가능)·`FurnitureSitEvent`(취소 가능)·`FurnitureStandEvent`·`FurnitureRemoveEvent`, 커스텀 블록 `CustomBlockPlaceEvent`·`CustomBlockBreakEvent`(취소 가능), 리그 `RigAnimationEvent`·`RigHitboxClickEvent`(요청한 리그만)

- **ExternalEvents (추가 제안):** 외부 연동 이벤트를 Redis `harbor:events`로 발행한다. 게임 모듈 이벤트는 Harbor-Web이 자동으로 옮기므로, 직접 부르는 것은 주로 다른 플러그인(Skript 등)이다.

  ```java
  Harbor.api().events().emit("skript.lottery_won", player.getUniqueId(), player.getName(),
          Map.of("prize", 1000));
  ```

  `type`은 `모듈.사건` 형식(소문자·숫자·밑줄을 점으로 잇기)이다. 아무 스레드에서 불러도 된다. Redis가 없으면 아무것도 하지 않는다.
- **점검 전환 (`ProxyBridge.maintenance`, 추가 제안):** `Harbor.api().proxy().maintenance(ON|OFF|STATUS, 분, 사유, 추가 bypass, 요청자 UUID, 이름)`으로 프록시 점검을 켜고 끈다 (`/harbor admin proxy maintenance`와 같음, 분 -1 = 끊지 않고 새 접속만 막음). 부르는 쪽이 `harbor.admin.proxy.maintenance` 권한을 먼저 확인한다. 결과(`MaintenanceResult`)는 메인 스레드에서 오고, 10초 안에 답이 없으면 `timeout`이다. Season 전환이 이것을 쓴다.
- **테이블 소유:** `players`·`sessions`·`admin_log`·`ledger`·`pearl_ledger`는 Common, `player_season`·`fish_ledger`·`player_flags`·`server_flags`·`player_inventory`·`player_log`는 Core다. 나머지는 각 모듈이 갖는다. 마이그레이션 이력은 `flyway_<모듈ID>`에 남는다.
- **고유 ID 장부 (`fish_ledger`):** ★5·전설·신화 어종(`fish_id`·`size`·`quality`)과 보스 장비(`item_id`, Boss `RewardService`가 기록, 어종 열은 비움)를 같은 표에 둔다. 상태는 `ACTIVE`·`IN_AUCTION`·`LISTED`·`SOLD`·`DONATED`·`RELEASED`·`GIFTED`·`DESTROYED`·`ARCHIVED`(시즌 전환). 비어종 기록은 `FishLedger.insertItem`.
- **최고 평판 단계 (`players.best_rep_tier`):** 시즌을 넘어 유지된다. Common `BestReputation`으로 읽고 올리며, NPC `ReputationService.bestTier`가 이 값을 쓴다 (예전 `npc_rep_best`는 NPC 마이그레이션이 옮겼고 예비 기록으로 남는다).
- **후원 등급 (`DonorTier`):** Redis `harbor:donor`를 먼저 읽고, 값이 없거나 Redis가 끊겼으면 Shop의 `subscriptions`(state·period_end + 3일 유예)를 읽는다. Core와 Proxy가 시작할 때 `DonorTier.useDatabase`로 DB를 등록하므로 `DonorTier.lookup(redis, uuid)`만 불러도 된다 (가상 스레드에서).

## 주의 사항

- 메인 스레드에서 DB·Redis·파일 입출력을 하면 안 된다. `dev: true`면 감지해서 경고한다.
- `inventory.sync`는 모든 서버가 같은 값이어야 한다.
- 커스텀 블록 `state`와 모든 ID는 운영 중에 바꾸지 않는다.
- 리소스팩 모델 표시와 Interaction 히트박스 크기는 실제 서버에서 아직 확인하지 않았다 (Phase 1 검증 항목).
- **`/설정` 그래픽 설정은 상자 GUI다 (추가 제안):** 첫 줄에 프리셋 4개(High·Medium·Low·끄기, 지금 프리셋은 반짝임), 가운데 두 줄에 셰이더 항목별 켜기/끄기(라임 = 켜짐, 회색 = 꺼짐, 설명에 사양 부담), 아래에 연출 강도와 `/낚시 설정` 바로가기. 누르면 바로 적용되고 창이 다시 그려진다. 다른 모듈의 상자 메뉴도 같은 모양을 쓰도록 `core.gui.MenuIcons`(기울임 없는 이름·설명, `<newline>`을 여러 줄로, 켜기/끄기 아이콘, 테두리 채우기)를 둔다.

### 항구 미니맵

- 기본값은 꺼짐이다. Play 시작 시 `balance.yml`의 `fx_settings.minimap`이 `true`이면 미니맵과 명령어를 등록한다. 끄더라도 개인 설정은 유지한다.
- 켜진 경우 `harbor_main`에서 X와 Z가 모두 −512~512인 구역에 기본으로 표시한다. 셰이더 연출과 HUD가 켜져 있어야 한다. 관전·컷신·보스전·콤보·결과 카드 중에는 숨긴다.
- `/미니맵 켜기|끄기|작게|기본|크게`로 조절한다. 영구 플래그 `fx/settings/minimap`의 절댓값 1·2·3이 크기이며 음수이면 숨김이다. 값이 없으면 2다.
- `/미니맵 낚시용품점` 또는 `/미니맵 조선공`으로 방향과 수평 직선거리를 확인한다. 안내는 `/미니맵 안내종료`, 끄기 또는 퇴장으로 해제한다. 해도 탐사율과 보상은 바뀌지 않는다.
- `fx_minimap.png`의 위쪽 1312×1312는 저장 월드 지형이다. 좌상단은 X·Z −656, 북쪽이 위이며 블록당 1픽셀이다. 아래는 나침반·마커·글자 영역이다. 지형이 바뀌면 위쪽을 다시 측량하고 NPC를 옮기면 `fx_minimap.glsl`의 `MAP_PLACES`를 함께 갱신한다. 두 후처리 체인 모두 화면 합성 단계에만 이 텍스처를 연결한다.

## 서버 간 관리자 명령

명령을 제공하는 서버에서 기존 권한으로 실행한다. 예를 들어 로비에서 `/harbor admin jobs info Steve`로 다른 서버 또는 오프라인 캐릭터를 조회한다. 단일 닉네임은 기존 계정을 확인해 UUID로 고정한다. 선택자와 좌표, 관리자가 직접 여는 화면은 현재 서버 기준이다.

- 접속 중이면 해당 서버에서 캐릭터 로드가 끝난 뒤 실행한다. 오프라인이면 직업 레벨과 경험치, 전직 단계, 스킬 초기화, 평판, 호감도, 낚시 천장, 도감 등록 및 힌트 등은 계정 잠금을 얻어 즉시 처리한다. 어종은 도감 번호 또는 공백을 포함한 이름을 큰따옴표로 묶어 입력한다.
- 캐릭터를 사용하는 지급이나 퀘스트 작업은 해당 기능이 설치된 서버에 접속하면 자동 실행된다. 시즌을 넘겨 실행하지 않는다. 접수 메시지는 실행 완료를 뜻하지 않는다.
- `admin_log`에서 요청자와 대상을 확인한다. `admin_delivery`는 대기(pending), 실행권 획득(claimed), 명령 전달(dispatched), 실패(failed)를 기록한다. 서버 중단으로 claimed에 남은 건은 중복 지급 방지를 위해 자동 재시도하지 않는다. 재처리 전에 실제 저장 결과와 지급 기록을 확인한다.

## 일일 접속 보상

로비·플레이·섬·인스턴스의 접속을 모두 합산한다. 잠수 시간은 포함하며 로그아웃한 시간은 제외한다. 서버 기준일(기본 한국 자정)이 바뀌면 접속 중에도 날짜를 나눠 기록한다. `balance.yml`의 `daily_play` 네 단계에 도달하면 골드는 잔액에 넣고 미끼는 `/우편함`으로 보낸다. 10초마다, 조회 시와 퇴장 시에 정산한다. 서버 이동 중 겹친 구간은 한 번만 합산하고 단계별 원장·우편·지급 기록은 하나의 트랜잭션으로 저장한다.

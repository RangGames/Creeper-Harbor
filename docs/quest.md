# Harbor-Quest

YAML 퀘스트를 상태 기계(조건 → 목표 → 보상)로 돌리는 엔진이다. 어부 길드 게시판(일일·주간 의뢰), 수집 의뢰, 「항구 연대기」와 연대기 회상, 클라이맥스 개방 판정도 맡는다. NPC 엔티티·대화 화면·컷씬은 Npc가, 전직 실행은 Jobs가 맡는다.

퀘스트북 GUI, 게임 안 퀘스트 편집기, YAML 축약형, 알림 설정은 [harbor-quest/README.md](../harbor-quest/README.md)에 자세히 있다.

## 첫 항해와 출항

- 첫 항해 안내가 켜져 있으면 로비의 레오 퀘스트 세 개(`lobby-content/quests/reo_intro.yml`)와 Play의 표류는 첫 항해에서 한 번만 안내한다. 실제 진행과 보상은 퀘스트에 기록한다. 다른 퀘스트의 추적은 유지한다.
- 레오의 대화창에서 보관함을 열거나 출항할 수 있다. `/보관함`을 직접 열어 치장을 장착한 뒤에도 레오에게 다시 말을 걸 수 있다. 항구부터 다녀왔다면 로비에서 남은 도구를 받고 원래 항해 단계부터 이어간다.
- `/튜토리얼`에서 현재 목표와 완료한 단계 수를 확인한다. 전용 부두에서는 `/부두 나가기`로 돌아가며 표류 영상은 항구에서만 재생한다. 도중에 멈춘 영상은 항구에서 `/튜토리얼 시작`으로 다시 볼 수 있다.
- `/튜토리얼 끄기`로 자동 안내를 꺼도 퀘스트와 첫 항해 기록은 유지한다. 안내를 시작한 유저는 표류 완료 후 낚싯대로 잡아 보관한 첫 물고기와 그 뒤 대금이 지급된 첫 물고기 판매를 기록한다. 방생, 통발 수확, 판매 상자를 닫고 돌려받은 물고기는 해당 단계에 포함하지 않는다.
- 레오에게 도구를 받으면 첫 출항 때 [공유 인벤토리](core.md#서버-이동-세션과-인벤토리-동기화)로 넘긴다. 레오를 건너뛴 유저는 Play 첫 접속 때 뜰채를, 표류 완료 때 낚싯대를 받는다. 나중에 레오를 만나더라도 같은 도구를 더 지급하지 않는다.
- Play의 CMI `Settings/EventCommands.yml`에 있던 `firstJoinServer` 뜰채 지급은 꺼 둔다. 인벤토리가 가득 차 우편으로 받은 경우도 레오의 지급 이력으로 판정한다.

## 메인 퀘스트 보고와 재접속

- 아이템은 가방의 기존 묶음과 빈칸에 먼저 넣는다. 들어가지 않는 수량만 종류별로 `/우편함`에 보낸다. 예를 들어 지렁이 60개 한 묶음 외에 빈칸이 없으면 보상 20개 중 4개는 가방에, 16개는 우편함에 들어간다.
- 완료 기록과 처음 계산한 초과분 우편은 함께 저장한다. 이 저장에 실패하면 보고 가능 상태가 유지되고 납품한 물건은 돌려받는다. 같은 퀘스트를 연속으로 보고해도 한 번만 처리한다.
- 보고 직후 연결이 끊기면 해당 퀘스트를 진행하는 서버에 다시 접속할 때 남은 보상을 확인한다. 이미 보낸 수량은 다시 주지 않는다.
- 필수 컷씬은 직전 목표와 복귀 위치·게임 모드를 저장한 뒤 시작한다. 저장이 지연되면 잠시 기다리고, 실패하면 관전자 모드에 들어가기 전에 다시 시도한다.
- 필수 컷씬 도중 접속을 종료하면 앞서 달성한 목표는 유지된다. 재접속하면 중단된 장면을 처음부터 다시 본다. 장면을 다 본 뒤에는 다음 목표나 보고 단계부터 이어진다.

## 주요 기능

- **퀘스트 유형:**

  | 유형 | 설명 |
  |---|---|
  | `main` | 메인 스토리 (프롤로그~7장과 최종장, `quests/main.yml`·`main_late.yml`). 목표는 차례대로 진행한다. 시즌 이월되고 포기할 수 없다 |
  | `region` | 지역 퀘스트 |
  | `job` | 전직 퀘스트. 보고 단계에서 Jobs 전직 확인 화면이 뜬다 |
  | `daily` · `weekly` | 어부 길드 게시판 의뢰 |
  | `collect` | 수집 의뢰 (수집 의뢰 NPC의 게시판) |

- **수락과 보고:** 시작 NPC 대화에서 수락 제안이 뜨고, 목표를 마치면 보고 NPC에게 보고한다. 제안 방식은 퀘스트마다 `offer_style`로 정하고, 비우면 시작 NPC의 대화 방식을 따른다. 요구 조건은 레벨·전직 단계·주차·선행 퀘스트다.
- **목표 유형:** `catch` `deliver` `visit` `talk` `donate` `collection` `job_level` `job_tier` `boss` `chart_percent` `use_item` `flag` `cutscene` `affinity` `reputation` `release`(클라이맥스 뒤 `/방류`, Collection `FishReleasedEvent`. 방류 기록에 품질이 없어 `quality_min`은 쓸 수 없다). `collection`·`job_level` 같은 게이지형은 세지 않고 지금 값을 반영한다. 다른 모듈이 목표 유형을 더 등록할 수 있다.
- **보상:** 골드·경험치·아이템·물비늘·평판·호감도·플래그·칭호·연대기 조각·전직·도감 힌트 (`rewards`의 `gold` `exp` `items` `mulbineul` `reputation` `affinity` `flags` `title` `chronicle` `job_advance` `hints`). 1~7장의 마지막 퀘스트는 각각 진실의 조각 하나와 물비늘 3개, 평판 150, 장 완료 플래그를 준다. 최종장에서는 조각 없이 물비늘 3개와 평판 150, 장 완료 플래그를 받는다.
- **추적:** 퀘스트 하나를 추적하면 지금 목표(보고 가능하면 보고 NPC) 위치가 **위치 표시 막대 waypoint**(Core `WaypointService`)로 뜨고, 액션바 방향 표시(이름·거리·높이 글자, 방향은 글자 위 가운데의 화살표 그림 = 팩 `harbor:waypoint` 글꼴, 팩이 꺼져 있으면 글자 앞 ↑↗ 화살표)도 함께 뜬다. 다른 액션바(지역·배·보스)가 나간 직후에는 덮지 않는다.
  - waypoint 위치는 목표의 `waypoint`, talk·deliver 대상 NPC, 지점 목표 순으로 정한다. 떠돌이 NPC도 1초마다 따라간다. 목표가 `locator_clamp_m`보다 멀면 같은 방향 그 거리에 표식을 둔다 (막대는 방향만 보여 줌). 색은 `waypoint.colors.quest`·`quest_main`·`quest_ready`.
  - **보스바**는 시간 제한 이벤트 퀘스트(`time_window`에 `end`가 있는 퀘스트)를 추적할 때만 뜬다 (docs 20 6.4). `/퀘스트 표시`(또는 퀘스트북 나침반 버튼)로 모든 추적 퀘스트에 보스바를 켤 수 있다. `quest.tracker.bossbar_all: true`면 반대로 모두에게 켜진 것이 기본이고 `/퀘스트 표시`로 끈다.
- **알림:** 수락·보고 가능·완료·포기·실패를 채팅·타이틀·액션바로 알린다. 메인 퀘스트는 따로 정할 수 있다.
- **어부 길드 게시판 (`/의뢰`):** 일일 3개 중 1개, 주간 3개 중 3개, 수집 2개 중 2개를 고른다. 골드는 해금한 가장 높은 지역 기준이다.
- **항구 연대기 (`/연대기`):** 메인 스토리 장 목록과 진행이다. 장의 `final` 퀘스트를 완료하면 장 클리어다.
  - **연대기 회상:** 지난 시즌에 이미 완료한 장의 지역에 새 시즌에 처음 들어가면 회상 보상을 받는다 (장당 물비늘 3, 시즌 최대 27).
  - 1~7장의 조각 7개를 모두 모으면 「연대기를 엮은 자」 칭호를 받는다. `/연대기`에 표시할 전체 조각 수와 칭호 지급 기준은 `chronicle.yml`의 `required_pieces`를 따른다.
- **서버 진행도 · 클라이맥스:** 수족관 기부율 80% 이상이고, 7장(`chronicle.yml` 7장 final `quest/main/ch7_sea_remembers`) 클리어 인원이 3명 이상이고 시즌 활동 인원의 15% 이상이면 클라이맥스가 열린다. 활동 인원이 1~2명인 시즌은 전원 완료가 필요하고, 0명이면 자동으로 개방하지 않는다. 5분마다 판정한다. 시작되면 서버 플래그 `climax_start`로 Boss가 월드 보스를 시작한다. `progress.yml climax.chapter`가 연대기 장에 없으면 콘텐츠 검사가 거부한다.
- **메인 스토리 흐름 (1장~최종장)**

  | 장 | 열리는 조건 | 퀘스트 (NPC) | 장 보상 |
  |---|---|---|---|
  | 1장 · 꺼진 등대 | 프롤로그 | 첫 캐스팅 · 항구 재건 의뢰 · 밧줄 속의 모래(채집·제작·납품) · 두 줄로 난 자국(꽃게 조사) · 심지의 하얀 끝 · 꺼진 등대 | 조각 `rusty_key`, `story/ch1_done` |
  | 2장 · 늪의 노인 | 1장, 그놈은 Lv12 | 늪으로 가는 길 · 물에 잠긴 악보(물길 탐사·연주) · 그놈 · 말 없는 저녁상(요리·납품) · 접시 밑의 파도 · 은둔자의 수수께끼 | 조각 `hermit_riddle`, `story/ch2_done` |
  | 3장 · 지켜진 약속 | 2장, Lv20 | 산호섬의 초대 · 거꾸로 든 해도(망원경·방위 판독) · 첫 물고기 방류 의식 · 바늘구멍 세 개 · 지켜진 약속 | 조각 `logbook_1`, `story/ch3_done` |
  | 4장 · 불을 실은 배 | 3장, Lv30, 2차 | 불을 실은 배의 소문(이슬→석주) · 용암 호수로 · 장부에서 지운 한 상자(장부 대조·미끼 제작) · 화약 창고 잔해(화약고 메기) · 종이에 남은 한 발 · 왕국 항해일지 2권(석주→이슬) | 조각 `logbook_2`, `story/ch4_done`(협만 진입·방한 외투) |
  | 5장 · 얼음 속의 알 | 4장, Lv40, 2주차 | 북쪽의 사냥꾼(한솔→설아) · 얼음 속의 알(오로라 송어, 컷씬 `ice_egg`) · 얼음에 갇힌 대답(증언 두 개, 순서 자유) · 등대지기의 이름표(→은둔자, `story/hermit_revealed`) · 소매를 두 번 접으면 · 형의 털외투(→한솔) | 조각 `keeper_nametag`, `story/ch5_done`(잠수 헬멧), `story/hangyeol_coat` |
  | 6장 · 가라앉은 왕관 | 5장, Lv50, 4주차 | 해구의 괴짜 학자(이슬→지호) · 물속의 계단(제작·잠수 측량) · 해저 유적 · 가라앉은 왕관(컷씬 `last_king`) · 왕명이 뒤집힌 날(탁본 해독) · 그물을 여는 연습 · 군주의 분노(스토리 보스 `boss/trench_lord_story`, 지호 대화로 시작) | 조각 `last_king_record`, `story/ch6_done` |
  | 7장 · 바다의 기억 | 6장, Lv60, 3차 | 바다에게 물어봐라(한결→이슬) · 공허의 고래(공허의 바다, 컷씬 `void_memory`를 본 뒤 이슬에게 보고) · 그날 밤의 당직표(시간 대조) · 명단 맨 아랫줄 · 바다의 기억(→한결→한솔) | 조각 `that_night_memory`, `story/ch7_done` |
  | 최종장 · 등대가 다시 켜지는 날 | 7장 + 서버 플래그 `climax_done` | 등대 언덕 방문 · 희귀 이상 방류 1 · 등대지기 한결(`npc/hangyeol`) | `story/ch8_done` (조각 없음) |
- **단서 대화**에서 `quest:state`에 `state: active`와 `objective: 목표키`를 같이 지정하면 해당 목표가 진행 중일 때만 선택지가 보인다. 정답에만 `quest:talk`를 두고 대화 노드 ID를 목표의 `node`와 맞춘다. 오답은 힌트에서 같은 문제로 돌아간다.
- **기존 진도 보호**를 위해 메인 사이에 추가한 퀘스트의 선행 조건에 `flags: ["!quest/main/기존후속ID"]`를 둔다. 해당 후속 퀘스트를 수락했거나 완료한 플레이어에게 앞선 단계를 다시 제안하지 않는다.
- **게임 안 퀘스트 편집기:** 상자 GUI로 퀘스트를 만들고 고친다. 저장하면 `content/quests/<파일>.yml`의 그 항목만 바꿔 쓰고 리로드한다. 검사에 걸리면 되돌린다.

### 서버 업적 (추가 제안)

- `content/achievements.yml`의 업적이 바닐라 도전과제 화면(L키)에 탭별로 보인다. 바닐라 도전과제는 각 서버 `config/paper-global.yml`의 `advancements.disabled: ['*']`로 끈다 (런타임 등록은 막지 않는다).
- 업적 하나 = 퀘스트 목표 하나 (같은 표기, 같은 이벤트 흐름 `QuestEngine.progress`). 업적 전용 유형은 `quest`(퀘스트 완료)와 `board`(게시판 의뢰 완료). 게이지 목표(도감·레벨·전직·평판·호감도·플래그)는 접속·레벨업·도감 등록·플래그 변경 때 현재 값으로 판정한다.
- 진행은 시즌과 무관하게 영구이고 `quest_achievement` 테이블(플레이어 컴포넌트 `quest_achievement`)에 저장해 서버를 옮겨도 이어진다. 세는 진행은 지연 쓰기 큐, 달성은 즉시 쓴다.
- 도전과제는 서버 시작 직후 메모리에만 등록한다 (`AdvancementJson`, 도감 토스트와 같은 방식). 접속하면 첫 도전과제 패킷 전에(접속 이벤트 LOWEST) 탭 뿌리와 달성한 업적을 다시 주므로 토스트 없이 화면에 채워진다. 실제로 달성하면 토스트 + 본인 채팅, challenge는 그 서버 전체 채팅에도 알린다 (바닐라 채팅 알림은 접속마다 반복되므로 끈다).
- 업적 추가·수정은 리로드로 판정에 바로 반영되지만 도전과제 화면은 재시작 뒤에 바뀐다. 로비는 목표 이벤트가 없어 화면만 보여 준다.

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/퀘스트` | `harbor.quest` | 퀘스트북 GUI (진행 중·받을 수 있음·완료) |
| `/퀘스트 목록` | `harbor.quest` | Dialog 목록 |
| `/퀘스트 표시` | `harbor.quest` | 추적 보스바를 모든 추적 퀘스트에 켜기/기본(이벤트 퀘스트만)으로 |
| `/퀘스트 추적 <퀘스트>` · `/퀘스트 포기 <퀘스트>` | `harbor.quest` | 추적, 포기 (포기 후 같은 주기 재수락 대기 10분) |
| `/의뢰` | `harbor.quest` | 어부 길드 게시판 |
| `/연대기` | `harbor.quest.chronicle` | 항구 연대기 |

## 관리자 명령

`/harbor admin quest …`는 `harbor.admin.quest`와 아래 하위 권한이 필요하다.

| 명령 | 권한 | 설명 |
|---|---|---|
| `/harbor admin quest editor [퀘스트]` | `harbor.admin.quest.editor` | 게임 안 퀘스트 편집기 |
| `/harbor admin quest gui <플레이어>` | `harbor.admin.quest.info` (버튼마다 `set`·`complete`) | 플레이어 퀘스트 상태·목표 진행을 클릭으로 고치기 |
| `/harbor admin quest info <플레이어>` | `harbor.admin.quest.info` | 퀘스트 상태 |
| `/harbor admin quest set <플레이어> <퀘스트> <상태>` | `harbor.admin.quest.set` | 상태 설정 |
| `/harbor admin quest progress <플레이어> <퀘스트> <key> <값>` | `harbor.admin.quest.set` | 목표 진행 설정 |
| `/harbor admin quest reset <플레이어> <퀘스트>` | `harbor.admin.quest.set` | 초기화 |
| `/harbor admin quest complete <플레이어> <퀘스트>` | `harbor.admin.quest.complete` | 완료 처리 |
| `/harbor admin quest board reroll <플레이어> <종류>` | `harbor.admin.quest.board` | 게시판 의뢰 다시 뽑기 |
| `/harbor admin quest server` · `server open` · `server start` | `harbor.admin.quest.server` | 서버 진행도 보기, 클라이맥스 강제 개방, 시작 요청 |

## 콘텐츠 파일

| 파일 | 내용 | 주요 필드 |
|---|---|---|
| `quests/main.yml` · `region.yml` · `job.yml` · `commissions.yml` | 퀘스트 | `id`(quest/…) `name` `type` `chapter` `description` `requires`(`quests` 등) `start_npc` `end_npc` `cutscene` `offer_style` `objectives`(`key` `type` `target` `count` `waypoint` `text`, 또는 축약형 `{catch: …}`) `rewards`(`gold` `exp` `items` `flags` …) |
| `board.yml` | 게시판 규칙 | `location` `collect_npc` `daily`·`weekly`·`collect`(`offers` `pick` `mulbineul` `reputation`) `hint_fallback_gold` `gold_by_region` |
| `chronicle.yml` | 연대기와 장 | `complete_title` `required_pieces` `recap`(`mulbineul` `reputation` `max_mulbineul`) `chapters`(`chapter` `name` `final` `region` `area` `cutscene`) |
| `story_fx.yml` | 스토리 셰이더 연출 (추가 제안) | `lighthouse`(`world` `lamp` `radius` `flag` `dark_color` `dark_strength` `beam_color` `strength` `period_ticks` `reach` `cutscene` `ignite`(`ticks` `radius` `color` `shock_radius` `impact_ticks`)) `beats`(`chapter`·`chronicle`: `enabled` `color` `ticks`) |
| `progress.yml` | 클라이맥스 조건 | `climax`(`donation_rate` `chapter` `min_clears` `clear_ratio`) `check_interval_minutes` `announce` |

- 목표 `key`는 저장된 진행을 이어 붙이는 기준이라 바꾸지 않는다.
- 선행 퀘스트 순환, 장 `final`이 메인 퀘스트인지, 품질 조건이 직업 단계 상한(`jobs.quality_cap`) 안인지를 검사한다.
- 지역 목표는 `point:<월드>,<x>,<y>,<z>,<반경>` 또는 `region:<ID>`로 쓴다.

## 설정 값

`balance.yml` `quest`:

| 키 | 내용 |
|---|---|
| `active_limit` | 진행 중 퀘스트 상한 (의뢰 제외, 20) |
| `abandon_cooldown_minutes` | 포기 후 재수락 대기 |
| `tracker` | `waypoint_actionbar` `waypoint_quiet_s` `waypoint_refresh_ticks` `waypoint_keep_s` `waypoint_arrive_m` `waypoint_vertical_m` `locator` `locator_clamp_m` `bossbar` `bossbar_all` |

`balance.yml` `waypoint`: `quest_range`(추적 목표 표식이 보이는 거리), `colors.quest`·`colors.quest_main`·`colors.quest_ready`, `styles.quest`(선택).
| `journal.style` | `/퀘스트`를 `gui` 또는 `dialog`로 |
| `book.bar_width` · `book.icons` | 퀘스트북 막대 칸 수, 아이콘 재료 |
| `notify` | 사건별 알림 형태 (`chat` `title` `actionbar` `none`), `<사건>_main`은 메인 전용 |

## 다른 모듈과의 연결

- **제공 서비스:** `QuestService`, `ChronicleService`, `ServerProgressService`, `ObjectiveTypeRegistry`(목표 유형 등록), `ObjectiveSignal`(목표 신호 보내기), `RegionProgressProvider`
  - `QuestService` 관리 API: `adminComplete`(진행 중이면 2단계 완료, 보상 생략 가능 · 아니면 상태만 COMPLETED), `adminReset`, `adminSetState`, `adminSetProgress` (`/harbor admin quest complete|reset|set|progress`와 같은 규칙, admin_log는 명령만 남김)
  - 추적: `tracked`·`track`·`untrack`. `QuestView.goals`에 목표별 목표치가 있다
  - 의뢰 게시판: `board`(이번 주기 게시판, 뽑지 않았으면 비어 있음), `drawBoard`(게시판을 열 때처럼 뽑고 저장), `adminRerollBoard`(= `board reroll`). 수락은 `accept`
- **이벤트:** `QuestAcceptedEvent`, `QuestProgressEvent`, `QuestReadyEvent`, `QuestCompletedEvent`, `QuestAbandonedEvent`, `QuestStateChangedEvent`, `ChapterCompletedEvent`, `ChroniclePieceEvent`
- **셰이더 연출 (`present/`, 추가 제안):** 연출 세기 1 이상인 플레이어에게 공용 셰이더로 그린다.
  - **등대:** 등대(`story_fx.yml lighthouse.lamp`)에서 `radius` 안의 플레이어에게 보인다. 서버 플래그 `climax_done` 전에는 녹슨 등이 꺼질 듯 깜박이고, 뒤에는 초록 빛줄기 두 갈래가 `period_ticks`마다 한 바퀴 돌며 바다를 쓸고 지나간다 (빛 속 먼지 결, 지나가는 수면의 반짝임과 빛 길, 비가 오면 더 짙음, 빛줄기가 나를 향할 때 렌즈 플레어). 모든 플레이어가 같은 각도를 본다.
  - **점등:** 플래그가 서는 순간 근처 모두에게, 클라이맥스 컷씬(`lighthouse.cutscene`)을 보던 사람에게는 컷씬의 `lighthouse_ignite` 신호(t 200) 때 등이 빛을 모았다가 터진다: 빛 껍질·빛기둥, 바다 충격파, 빛줄기 폭발, 섬광, 임팩트 프레임. 그 컷씬을 보는 동안은 신호 전까지 꺼진 등대로 보인다. 연출 세기 0이면 등 자리에 파티클 폭발만.
  - **장 클리어 · 진실의 조각:** 기존 타이틀·소리에 더해 제목 뒤로 퍼지는 빛줄기, 열리는 고리, 떠오르는 반짝임, 제목이 잘 보이게 가장자리와 제목 뒤를 살짝 어둡게 하는 비네트가 짧게 뜬다 (컷씬 중에는 생략).
- **쓰는 것:** Npc(대화 액션 `quest:*`, 조건 `quest:state`·`quest:available`, 머리 위 표시), Jobs(전직 확인), Fishing·Collection(포획·기부·도감 목표), Season(주차 조건)
- **선택 의존:** World(지역 진입·해도 목표), Boss(보스 목표). 있으면 이벤트를 이름으로 연결한다.
- **Shop:** 시즌 패스 경험치 출처로 퀘스트 완료를 등록한다.
- **원장 사유:** `QUEST_REWARD`

## 주의 사항

- 6장 '해저 유적'의 마지막 목표는 던전 '가라앉은 왕궁' 클리어다 (Boss가 세우는 영구 플래그 `dungeon_clear/sunken_palace`, 전에 클리어했으면 바로 채워짐).
- 지역 진입 장비: 4장 '불을 실은 배의 소문'(석주와 대화) 보상이 용암 내열 낚싯대·내열 장화, 7장 '바다에게 물어봐라'(이슬과 대화) 보상이 공허 낚싯대다 ('3. 아이템 목록' 획득처 '진입 퀘스트'). 잃어버렸거나 시즌 초기화로 사라지면 (추가 제안) 4장 '불을 실은 배의 소문'을 끝낸 뒤 어부 길드 작업대에서 용암 내열 낚싯대(`recipe/heatproof_rod`: 산호 카본 낚싯대 + 마그마 크림 16 + 보스 비늘 2 + 8,000G)를 만들고 낚시용품점에서 내열 장화(3,000G)를 산다. 7장 '바다에게 물어봐라'(이슬과 대화, 3차 전직)를 끝내면 공허 낚싯대(`recipe/void_rod`: 심해 압력 낚싯대 + 후렴과 16 + 심해 결정 10 + 보스 비늘 4 + 30,000G)를 만든다. 마그마 크림·후렴과는 떠돌이 행상이 판다.
- 5장 보상 플래그 `story/hangyeol_coat`가 켜지면 Shop이 치장 '한결의 털외투'(`cosmetic/story_outfit_hangyeol_coat`)를 준다 (`shop/shop.yml flag_rewards`).
- 위치 표시 막대 waypoint는 Core의 숨김 표식 엔티티(갑옷 거치대)를 쓴다. 투명 엔티티가 실제로 신호를 보내는지는 Phase 1 검증 항목이다 (`waypoint.invisible_marker`).
- 업적 관리: `/harbor admin quest achievement info <플레이어>` · `grant <플레이어> <id>` · `revoke <플레이어> <id>` (권한 `harbor.admin.quest.set`).
- 「항구 연대기」 발전과제 탭(`chronicle.yml` 조각의 `advancement`)은 아직 서버에 없으면 건너뛴다. 조각은 시즌을 넘는 영구 플래그라 서버별로 저장되는 발전과제 진행과 맞추려면 접속할 때마다 기준을 줘야 하고, 그때 토스트가 다시 뜨기 때문에 런타임 등록은 하지 않았다.
- 편집기로 저장한 파일은 DefaultContent가 "고친 파일"로 보고 기본값으로 덮어쓰지 않는다. 저장소 `content/quests/`에는 사람이 옮겨야 한다.
- 게시판·연대기·클라이맥스 수치는 모두 제안값이다.

## 생활 목표와 의뢰

본 서버에서 `/의뢰`를 열면 기존 게시판 규칙에 따라 일일 의뢰와 주간 의뢰가 무작위로 뽑힌다. 이미 정해진 목록과 수락한 의뢰는 그대로 둔다. 다음 갱신부터 일일 **여관의 아침상**, **저녁거리 장만**, **어시장 가는 길**과 주간 **항구의 한 상**이 후보에 들어간다. 일일과 주간 보상은 수락 시점의 지역과 `board.yml` 기준을 따른다. **항구의 하루** 업적은 의뢰 수락과 관계없이 기록한다.

| 목표 | 축약형 예시 | 올라가는 시점 |
|---|---|---|
| 채집 | `{gather: item/material/clam, count: 2}` | 직접 캔 재료를 가방에 넣을 때 |
| 친구와 채집 | `{gather_pair: 1}` | 협동이 성립한 두 친구에게 한 번씩 |
| 요리 | `{cook: item/food/salt_mackerel}` | 조리 성공 시 완성한 접시 수만큼 |
| 식사 | `{eat: any}` | 항구 음식을 끝까지 먹었을 때 |
| 제작 | `{craft: item/material/glow_ink_sac}` | 작업대와 조선소에서 완성한 수량만큼 |
| 여관 납품 | `{inn_order: any}` | 오늘의 주문 대금을 받았을 때 |
| 어시장 판매 | `{sell: 2}` | 어획물 판매 대금을 받은 거래당 한 번 |
| 경매 구매 | `{auction_buy: 1}` | 다른 사람의 경매를 구매했을 때. 보류 거래 제외 |

횟수만 쓰는 목표는 전체 형식에서 `{type: sell, count: 2}`처럼 대상 없이 쓴다. 나머지는 `any` 또는 재료와 완성품 ID를 쓴다. 어획 조건인 `quality_min`, `size_min`, `region`, `source`는 생활 목표에 붙일 수 없다. 채집 보상과 제작법에 없는 대상, 주문에 등장하지 않는 요리는 편집기에서 제외한다. 납품은 날짜별로 바뀌므로 일일 의뢰에는 `inn_order: any`를 권한다. 기존 `use_item`도 소모품은 사용을 끝낸 뒤에만 집계한다.

### 인스턴스에서 돌아올 때

레이드와 던전에서 보상 대상이 된 참가자의 토벌, 직접 먹은 항구 요리는 본 서버 복귀 시 활동 순서대로 반영한다. 방류 전용 보스 어종은 도감에 기록하며 물고기 아이템은 지급하지 않는다. 서버 이동 시 동기화하는 플레이어 데이터에 시즌과 대상 ID만 싣는다. 로비는 기록을 유지한다. 본 서버가 만료된 의뢰를 정리한 뒤 같은 시즌의 기록을 한 번 읽고 지운다. 보스별 업적은 계속 `boss_clear/<보스>` 플래그를 쓴다.

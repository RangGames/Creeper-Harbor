# Harbor-Npc

NPC 엔티티, 대화 트리(조건·액션 레지스트리), 퀘스트 표시, 호감도·선물, 항구 평판, 떠돌이 NPC 일정, 컷씬 재생을 맡는다. 의존은 Core뿐이다. Quest·Economy·Jobs·Collection·Boss가 NPC api에 대화 액션·조건·표시를 등록하는 방향으로만 연결된다.

NPC 머리 위 이름표는 `title`(있으면 윗줄)과 `name`(아랫줄, `npc.entity.name_prefix` 접두어)이다. `name_variants` 항목도 `title`을 따로 둘 수 있다(없으면 NPC의 `title`).

NPC 엔티티는 본 서버(`role: main`)와 로비(`role: lobby`)에 세운다. NPC마다 `server` 필드(`main`·`lobby`, 생략 시 `main`)로 어느 쪽에 설지 정하고, 각 서버는 자기 역할과 같은 NPC만 띄운다. 떠돌이 NPC는 본 서버에만 둔다. 인스턴스 서버에서는 컷씬·평판·호감도만 쓴다.

## 주요 기능

- **NPC:** `npcs.yml`의 위치에 세운다. 스킨은 리소스팩 텍스처 키, 플레이어 닉네임, 스킨 URL, textures 속성 값 중 하나로 정한다. 근처 플레이어를 바라본다. 서버 플래그(`spawn_flag`)가 서야 나타나는 NPC도 있다 (예: 수족관 2단계의 사육사).
- **대화:** 우클릭하면 대화가 시작된다. 조건에 맞는 첫 `entries` 노드에서 시작하고, 쪽(`pages`)을 넘기다 선택지(`options`)를 누르면 액션이 실행된다.
- **대화 방식 5가지:**

  | 방식 | 보이는 모습 | 선택지 |
  |---|---|---|
  | `dialog` (기본) | Dialog 화면. 화면을 막는다 | 화면 버튼 |
  | `hologram` | NPC 머리 위 말풍선. 그 플레이어에게만 보이고 타자 효과가 있다 | 채팅 버튼 |
  | `title` | 타이틀 = 화자, 서브타이틀 = 대사. 너무 길면 채팅에도 남긴다 | 채팅 버튼 |
  | `chat` | 채팅 대사 | 채팅 버튼 |
  | `actionbar` | 액션바 대사 (사라지지 않게 다시 보냄) | 채팅 버튼 |

  정하는 순서는 `dialogs/*.yml` 노드의 `style:` → `npcs.yml`의 `dialog_style:` → `balance.yml npc.dialog.default_style`이다. `dialog`가 아닌 방식은 화면을 막지 않는다. 같은 NPC를 다시 우클릭하면 다음 쪽으로 넘어가고, 노드의 `auto: <초>`로 자동으로 넘길 수도 있다. 멀어지면 대화가 끝난다. 퀘스트 수락 제안과 NPC 퀘스트 목록도 같은 방식을 따른다.
- **바로 열기 (`click`, 추가 제안):** 상점처럼 대화가 메뉴 역할만 하는 NPC는 `click: shop:open`처럼 대화 액션 키를 적는다. 그냥 우클릭하면 그 액션을 바로 실행하고(액션바로 "웅크리고 우클릭하면 대화" 안내), 웅크리고 우클릭하면 대화가 열린다. 이 NPC에게서 받거나 넘길 퀘스트가 있으면(Quest의 조건 `quest:pending`) 대화가 먼저 열린다. 기본 콘텐츠: 덕수·소이·만복 `shop:open`, 태석 `world:shipyard`, 나린 `aquarium:donate`.
- **주민 수첩**은 `/주민`, `/주민수첩`, `/호감도`로 연다. `/주민 한솔`처럼 이름을 붙이면 바로 상세 화면이 열린다. 목록은 다섯 명씩 보이며, 오늘 선물할 수 있는 주민과 근처 주민만 따로 볼 수 있다. 근처의 기본 반경은 `npc.affinity.nearby_radius`에 지정한 64블록이다. 이번 시즌에 아직 방문하지 않은 해역의 주민은 수첩에 이름과 호감도만 표시하고 위치를 짐작할 수 있는 칭호와 거리, 길찾기를 숨긴다. 선물 기록과 퀘스트 자체의 목표 안내는 유지한다. 길찾기는 기존 퀘스트 추적을 보존한다. 도착하거나 안내를 끄면 원래 목표로 돌아간다.
- **선물**은 대화의 선물하기 또는 주민 곁에서 수첩의 오늘 상태 줄을 누르면 고를 수 있다. 선택한 물건과 수량을 대화창에서 확인한다. ‘다시 고르기’를 누르거나 자리를 떠나면 물건과 선물 횟수가 그대로 남는다.
  - 등록 어종, 거래 가능한 음식과 재료, 주민 선물 표에 한 번이라도 등록된 거래 가능 미끼가 대상이다. 잠근 물건, 납품에 필요한 수량, 선박, 장비, 도구, 통발은 제외한다. 고유 물고기는 원장 상태를 확인한 뒤 한 마리만 건넨다.
  - 처음 주는 물건은 같은 안내를 띄우고 가방 순서를 유지한다. 성공한 선물만 그 플레이어와 주민의 조합에 기록한다. 어종은 품질이 달라도 같은 선물로 본다. 수첩과 `/사용처`에는 이미 확인한 반응만 보인다. `npc.affinity.gift_preview`를 끄면 선물 목록에서도 반응과 선호 순 정렬을 숨긴다.
  - 주민별 취향은 `residents/*.yml`에서 설정한다. 기존 `npcs.yml`의 같은 물건에 점수가 있으면 그 값을 우선한다. 인사, 반응과 관계 대사는 `messages_ko.yml`의 `resident_lines` 아래에 둔다. 실제 선물 내역이 없는 이전 호감도 수치로 취향을 추정하지 않는다.
- **호감도**는 주민별로 쌓인다. 첫 인사는 하루에 한 번 2점이다. 선물도 주민당 하루 한 번이며 아주 좋아하면 15점, 좋아하면 5점, 표에 없는 물건은 1점, 싫어하면 감점한다. 물고기 품질은 양수 점수에만 적용된다.
  - 낯섦에서 시작해 아는 사이(100점), 친구(300점), 단짝(600점), 신뢰(1,000점)가 된다. 친구부터 해당 상점에 3%, 5%, 8% 할인이 차례로 적용된다.
  - 각 단계에서 이야기가 하나씩 열린다. 먼저 앞 이야기에 답해야 그다음 이야기가 나온다. 처음 고른 대답은 수첩의 이야기 버튼에서 확인한다. 다시 읽거나 다른 대답을 들어도 최초 기록과 점수는 바뀌지 않는다. 시즌이 바뀌면 기존 규칙에 따라 점수가 초기화되며, 선물 취향과 이야기 기록은 영구 플래그로 남는다.
- **의뢰 대화**는 `quest_exchange.quest` 아래 퀘스트별로 설정한다. 시작 주민에게 되묻는 질문과 답은 `ask`, `answer`에, 진행 중 조언은 `hint`에, 보고받는 주민의 응답은 `ending`에 둔다. 소개는 `quest_voice`가 우선이고 없으면 `voice`나 원래 소개를 읽는다. 질문으로 퀘스트가 수락되거나 보상이 지급되지는 않는다.
- **항구 평판:** 계정 전체 값이다. 등급은 이방인 · 이웃(300) · 단골(1000) · 항구의 일원(2000) · 항구의 기둥(3500).
  - 메인 스토리·지역 퀘스트·의뢰·보스 첫 처치·월드 보스·방류로 오른다. 출처별 기본값과 하루 상한이 있다.
  - 시즌 간 최고 등급(`best_rep_tier`)은 하우징 플롯 크기, 개인 어항 칸, 장식 구매 조건에 쓰인다.
- **떠돌이 NPC (`role: wanderer`):** 3시간 단위 시간대마다 후보 장소 중 하나로 옮긴다. 후보에 시간·날씨 조건을 달 수 있다 (예: 밤 + 폭풍에만 나타나는 선장). 도착을 공지할 수 있고, 대화 중이면 이동을 최대 60초 미룬다.
- **컷씬:** 카메라 경로, 배우(NPC·스킨), 타이틀, 대사, 소리, 시간·날씨를 시간축(틱)으로 재생한다. 본 컷씬은 건너뛸 수 있게 할 수 있다 (`skippable: seen`). 끝나면 원래 자리로 돌아온다.
- **시네마틱 다시보기** /시네마틱 또는 /컷씬으로 본 장면과 길이를 확인한다. 항구에서 제목을 클릭하거나 /시네마틱 번호로 재생한다. 최초 상영을 건너뛴 장면도 기존 시청 기록에 포함된다. 웅크리기 두 번으로 종료한다. 다시보기는 본편 도착점 대신 원래 자리로 복귀하고, 퀘스트 진행이나 시청 기록을 변경하지 않는다. 연출 정리를 위해 종료 이벤트에는 CANCELLED를 전달한다. 새 장면은 ReplayCommand.SCENES 끝에 추가하고 npc.cutscene.replay에 제목을 등록한다.
- **컷씬 셰이더 연출 (추가 제안):** 연출 세기(`/낚시 설정`) 1 이상이면 공용 셰이더(`harbor:fx` 스토리 블록)로 영화처럼 보인다. 시작하면 위아래 레터박스가 미끄러져 들어오고 화면이 페이드(또는 사선 와이프)로 열린다. 재생 중에는 컷씬별 색보정(`look.grade`)·필름 그레인·비네트가 걸리고, 끝나기 `fade_out`틱 전에 화면을 덮었다가 원래 자리로 돌아온 뒤 다시 열린다 (건너뛰기·취소 때도 열림). `fx:` 신호로 정해진 틱에 섬광(`flash`)·임팩트 프레임(`impact`)·바닥에 퍼지며 사라지는 원(`shock`, `pos`·`size` = 끝 반지름)·땅에서 위로 솟는 빛기둥(`pillar`, `pos`·`size` = 굵기·`height`)을 넣고, 그 밖의 신호 이름은 `CutsceneCueEvent`로 다른 모듈에 넘긴다 (클라이맥스의 `lighthouse_ignite` → Quest의 등대 점등). 연출 세기 0이면 예전 그대로다.
- **퀘스트 표시:** Quest가 등록한 표시(받을 수 있음·보고 가능)를 NPC 머리 위에 띄운다.

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/평판` | (없음) | 평판 값·등급·시즌 간 최고 등급·다음 등급 혜택·최근 획득 내역 |
| `/주민 [이름]`, `/주민수첩 [이름]`, `/호감도 [이름]` | (없음) | 주민 수첩과 관계 기록. 개인 부두에서는 귀환 방법과 `/부두 나가기` 버튼 제공 |

## 관리자 명령

`/harbor admin npc …`는 `harbor.admin.npc`가 필요하다. 일부 하위 명령은 `harbor.admin.npc.<하위>`가 더 필요하다.

| 명령 | 추가 권한 | 설명 |
|---|---|---|
| `/harbor admin npc list` | | NPC 목록 |
| `/harbor admin npc tp <npc>` | | NPC에게 이동 |
| `/harbor admin npc respawn [npc]` | | 전체 또는 하나 다시 세우기 |
| `/harbor admin npc dialog <npc> <노드>` | `harbor.admin.npc.dialog` | 대화 노드 바로 열기 (시험용) |
| `/harbor admin npc affinity <플레이어> <npc> get\|set <값>\|add <값>` | `harbor.admin.npc.affinity` | 호감도 보기·설정·증감 |
| `/harbor admin npc rep <플레이어> get\|add <값>` | `harbor.admin.npc.rep` | 평판 보기·증감 |
| `/harbor admin npc wanderer <npc> [move <후보>\|reset]` | `harbor.admin.npc.wanderer` | 떠돌이 위치 보기·옮기기·일정대로 되돌리기 |
| `/harbor admin npc cutscene play <플레이어> <컷씬>` · `stop <플레이어>` · `restore <플레이어>` | `harbor.admin.npc.cutscene` | 컷씬 재생·중지·상태 복구 |

### 게임 안 NPC 배치 (Citizens 방식, 추가 제안)

파일을 직접 고치지 않고 게임 안에서 NPC를 만들고 옮긴다. 모두 `harbor.admin.npc.edit`가 필요하다. 바꾼 내용은 서버 콘텐츠 파일에 바로 쓰고 NPC 형식만 리로드해 적용하므로 재시작해도 남는다 (퀘스트 편집기와 같은 방식). 콘텐츠 검사에 실패하면 파일을 되돌리고 오류를 보여 준다.

먼저 NPC를 **선택**한다: `/harbor admin npc select`(바라보는 NPC, 없으면 8칸 안의 가장 가까운 NPC) · `/harbor admin npc select <npc>` · Shift+좌클릭 · `create`/`copy`로 만든 NPC는 자동 선택. 아래 편집 명령은 선택한 NPC에 적용된다.

| 명령 | 설명 |
|---|---|
| `/harbor admin npc create <id> [이름]` | 내 위치·방향에 새 NPC를 만든다. `id`는 `npc/` 생략 가능 (`fisher` → `npc/fisher`), 이름은 MiniMessage (생략 시 ID 끝부분) |
| `/harbor admin npc select [npc]` | 편집할 NPC 선택 |
| `/harbor admin npc info` | 선택한 NPC의 설정 |
| `/harbor admin npc movehere [center]` | 내 위치·방향으로 옮긴다. `center`는 블록 가운데(x·z .5)에 맞춘다. API로 임시 배치 중이었으면 콘텐츠 배치로 되돌린다 |
| `/harbor admin npc turn [yaw]` | 나를 바라보게 돌린다 (각도를 주면 그 방향) |
| `/harbor admin npc name <이름>` | 이름 (MiniMessage) |
| `/harbor admin npc skin <값>` | 스킨: 리소스팩 텍스처 키 · 닉네임 · `textures.minecraft.net` URL (`npcs.yml`의 짧은 형식과 같음) |
| `/harbor admin npc pose <자세>` | 자세 (Mannequin이 지원하는 것만 제안) |
| `/harbor admin npc set <필드> <값>` | `role` · `dialog` · `dialog_style` · `shop` · `spawn_flag` · `hide_flag` · `look_radius` · `interact_radius` |
| `/harbor admin npc unset <필드>` | 선택 필드 지우기 (`skin` `pose` `dialog` `dialog_style` `shop` `spawn_flag` `hide_flag` `look_radius` `interact_radius`) |
| `/harbor admin npc copy <새 id>` | 선택한 NPC를 내 위치에 복사 (설정 전부) |
| `/harbor admin npc remove <npc>` | NPC 삭제 (ID를 직접 적어 실수 방지) |

- 새 NPC(`create`·`copy`)는 `content/npcs/placed.yml`에 들어간다. 기본 콘텐츠가 아니라 서버 시작 때 기본값 동기화가 건드리지 않는다.
- 기본 `npcs.yml`에 있는 NPC를 고치면 그 파일은 "서버에서 고친 파일"이 되어 이후 새 기본값으로 덮어쓰지 않는다 (시작 때 경고). 고친 항목 안의 YAML 주석은 사라지고, 다른 항목의 주석·서식은 그대로다.
- 저장소 `content/`로 옮기는 것은 사람이 한다.
- 떠돌이 NPC는 `location`이 없어 `movehere`·`turn`을 거부한다 (후보 위치는 파일에서 고친다).
- 엔티티는 만든 서버에 선다: 로비에서 `create`·`copy`하면 `server: lobby`가 붙고, 본 서버에서 하면 `server`를 쓰지 않는다(기본 `main`). 다른 서버용 NPC는 그 서버에서 배치한다. 모든 변경은 `admin_log`에 `npc.edit.*`로 남는다.

## 콘텐츠 파일

| 파일 | 내용 | 주요 필드 |
|---|---|---|
| `npcs.yml` | NPC | `id` `name` `title`(머리 위 이름표에서 이름 윗줄에 뜨는 칭호·직업, 대화창·메시지엔 안 씀) `role`(story·job·collect·shop·region·wanderer, 생략 시 story) `server`(main·lobby, 생략 시 main) `location` `skin` `pose` `dialog` `dialog_style` `gifts` `gift_lines` `affinity_levels` `spawn_flag` `hide_flag` `shop` `look_radius` `interact_radius` `schedule`(`slot_hours` `announce` `candidates`) |
| `dialogs/*.yml` | 대화 트리 | `id`(dialog/…) `entries`(`conditions` `node`) `nodes.<이름>`(`pages` `options`(`label` `actions` `goto` `conditions`) `style` `auto`) |
| `cutscenes/*.yml` | 컷씬 | `id` `world` `skippable` `time` `weather` `camera`(`t` `pos` `yaw` `pitch`) `actors`(`id` `npc` `skin` `viewer`(true면 보는 플레이어 자신의 스킨) `name` `pose` `path`) `titles` `lines` `sounds` `duration` `end` `look`(`letterbox` `grade` `grade_strength` `grain` `vignette` `transition`(fade·wipe) `fade_in` `fade_out` `fade_color`) `fx`(`t` `cue` `color` `ticks`) |

대사·버튼 문구는 `messages_ko.yml` 키로 쓴다. 키가 없으면 콘텐츠 검사에서 거부한다.

**대화 액션:**

| 제공 | 액션 |
|---|---|
| Npc 기본 | `goto` `page` `close` `affinity:add` `flag:set` `flag:unset` `gift:open` `cutscene:play` `sound` `message` `server:depart`(출항) `server:lobby`(로비로) |
| Quest | `quest:list` `quest:offer` `quest:accept` `quest:talk` `quest:turn_in` |
| Economy | `shop:open` `mail:open` `auction:open` `craft:open` |
| Jobs | `job:change_line` `job:reset_skill` |
| Collection | `aquarium:donate` `collection:hint` |
| Boss | `boss:enter` |

**대화 조건:** `affinity_min` `rep_tier_min` `flag` `not_flag` `server_flag` `not_server_flag` `job_tier` `level_min` `time` `weather` (기본), `quest:state` `quest:available` (Quest 등록)

## 설정 값

`balance.yml`:

| 절 | 내용 |
|---|---|
| `reputation.tiers` | 평판 등급 문턱·이름 |
| `reputation.sources` · `daily_caps` · `recent_size` | 출처별 기본 평판, 하루 상한, `/평판` 최근 내역 줄 수 |
| `npc.affinity` | 단계(`levels`: 문턱·이름·할인), `greet`, `gift_default`, `gift_quality_bonus`, `gifts_per_day`, `reactions` |
| `npc.dialog` | `timeout_seconds` `option_distance` `click_cooldown_ticks` `default_style` `watch_ticks`, `hologram`(높이·줄 너비·타자 속도·보이는 거리·배경), `title`(`stay_seconds` `max_chars`), `actionbar.refresh_ticks` |
| `npc.entity` | 시선 갱신 간격, Interaction 크기, 이름·표시 높이 |
| `npc.wanderer` | `slot_hours` `check_interval_ticks` `max_delay_seconds` |
| `npc.cutscene` | `restore_timeout_ms` `skip_window_ticks` `max_entities` `camera_step_ticks` |

## 다른 모듈과의 연결

- **제공 서비스:** `NpcService`, `DialogService`(액션·조건 등록, 대화 열기), `AffinityService`, `ReputationService`, `WandererService`, `CutsceneService`, `NpcMarkerRegistry`(머리 위 표시)
- **배치 제어 (`NpcService`):** `spawn`(설정 자리 또는 지정 위치, 시간 제한 임시 소환 가능) · `despawn` · `teleport` · `release`(콘텐츠 배치로 복귀) · `lookAt`(위치·플레이어) · `resetLook`. `spawn_flag` · `hide_flag` · 떠돌이 일정보다 우선하고 메모리에만 있다 (모듈 꺼짐·재시작 때 사라짐). 본 서버에서만 동작한다. Skript 문법은 harbor-skript 문서의 "NPC 배치 · 시선".
- **이벤트:** `NpcInteractEvent`, `DialogOptionSelectedEvent`, `DialogEndEvent`, `GiftGivenEvent`, `AffinityChangedEvent`, `AffinityLevelUpEvent`, `ReputationChangedEvent`, `ReputationTierChangedEvent`, `WandererMovedEvent`, `CutsceneStartEvent`, `CutsceneEndEvent`, `CutsceneCueEvent`(컷씬 `fx:` 신호)
- **스토리 셰이더 블록:** `api/StoryFx`가 공용 셰이더 페이지 스토리 블록(슬롯 40~47)과 스토리 효과 종류(64~68: 전환·레터박스·축하·등대 점등·빛 표식)를 정한다. 셰이더 `fx_story.glsl`과 같은 값인지 테스트가 검사한다. 등대 슬롯은 Quest, 컷씬 슬롯(`CUT`·`GRADE`)은 Npc가 쓴다

## 주의 사항

- NPC 모습은 Mannequin 엔티티가 기본이다. 스킨·자세 지원 범위는 Phase 1 검증 항목이다. 지원하지 않는 자세(`pose`)는 오류 대신 경고 뒤 기본 자세로 둔다. Mannequin이 부족하면 Core 리그 인형으로 바꿔 끼울 수 있게 되어 있다.
- 컷씬 관전 카메라와 Interaction 히트박스 크기도 실제 서버에서 확인하지 않았다.
- NPC 좌표와 호감도·평판 수치는 맵 확정 전 제안값이다.

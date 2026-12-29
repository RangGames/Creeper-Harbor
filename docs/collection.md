# Harbor-Collection

도감·힌트·최대어 기록·항구 수족관(수조 연출)·개인 어항 전시·방류·랭킹 전광판을 맡는다. 포획 판정은 하지 않는다. Fishing의 포획 이벤트를 받아 기록만 한다.

화면 구성(도감 탭·필터·정렬, 보상 트랙, 기록 GUI, 수족관 진행 화면)은 [harbor-collection/README.md](../harbor-collection/README.md)에 자세히 있다.

## 주요 기능

- **도감:** 처음 낚은 어종을 등록한다. 누적 도감과 시즌 도감이 따로 있다.
  - 낚싯대 포획은 도감과 최대어 기록에 모두 들어간다. **통발 수확**(Fishing `TrapHarvestEvent`)은 도감에만 들어가고 기록에서는 빠진다.
  - **release_only 보스 어종**(해구의 군주·녹빛 폭뢰어)은 아이템이 없다. 낚으면(방류 포획) 도감에 등록되고, Boss 보스전(`BossEncounterEndEvent`)이 CLEARED로 끝나면 이 서버에 있는 참가자 모두의 도감에 등록된다. 크기는 어종 범위 안에서 무작위, 품질 ★1(제안값)이고 기록에는 들어가지 않는다. 스토리 전투(`story: true`, 6장 진정 전투)는 등록하지 않는다.
  - 시즌 도감 첫 등록은 **토스트**(발전과제 알림)로 알린다. 데이터팩 없이 서버 시작 때 `harbor:codex/root`·`harbor:codex/<지역>/<어종>` 발전과제를 메모리에만 등록하고(`UnsafeValues.loadAdvancement(…, false)`, 파일을 쓰지 않음), 등록 순간 기준을 줬다가 `collection.toast.keep_ticks` 뒤 다시 회수한다. 그래서 발전과제 화면에는 남지 않고 다음 시즌에도 다시 뜬다. 아이콘은 어종 모델(리소스팩에 있을 때), 테두리는 등급(전설 이상 challenge, 영웅 goal). 등록에 실패하거나 끄면 예전처럼 제목 알림을 쓴다. 리로드로 추가된 어종은 재시작 전까지 제목 알림이다.
  - 희귀 이상을 처음 낚으면 물비늘 1개를 받는다.
  - **지역 완성**(시즌 도감, 신화 제외): 칭호와 물비늘 3개. 칭호는 7개 지역 모두 `titles.yml`의 `title/codex_region/<지역>`에 있다 (항구·늪지·산호·용암·협만·해구·공허 박물학자, 이름은 제안값).
  - **누적 달성률 25·50·75·100%:** 칭호. 치장품은 Shop이 같은 이벤트로 준다.
  - **시즌 도감 달성률 20·40·60·80%:** 버프 (경험치·판매가·희귀 가중치 소폭).
- **힌트:** 미등록 어종은 실루엣과 힌트로 보인다. 힌트 단계(0~3)는 NPC 대화(`collection:hint`), 퀘스트 보상(`rewards.hints`), 보물 지도 수령으로 오른다.
  - 단계별 공개: 0 지역 → 1 시간대 → 2 날씨·미끼(아이템 이름으로) → 3 세부 구역·달·필요 직업 단계·`hint_text`.
  - `hint_text`(추가 제안): `fish/*.yml` 어종의 선택 필드. 힌트 3단계에 "메모"로 보인다.
  - 보물 지도: World `TreasureClaimedEvent`의 `hint()`가 참이면 그 지도의 지역을 먼저 보고 무작위 힌트 하나를 준다 (`HintService.grantRandom`, 출처 `treasure`). 줄 힌트가 없으면 안내만 한다.
- **최대어 기록:** 어종마다 시즌·누적 최고 크기를 남긴다. 포획 당시 시즌 낚시 리그 등급(브론즈·실버·골드)과 전체에 기록한다. 승급해도 기존 기록은 유지된다. 서버 TOP 10과 "TOP 10까지 몇 cm"를 보여 준다. 서버 기록을 깨면 이벤트가 나고, 명예의 전당(Season)에 제출된다.
- **항구 수족관**은 함께 채우는 시설이다. 현재 시즌까지 공개된 어종에서 신화 등급과 방류 전용 어종을 뺀 뒤, 어종별 참여 칸을 합산해 단계를 정한다.
  - 어종 하나당 서로 다른 5명까지 한 칸씩 채운다. 목표 인원은 `aquarium.yml`의 `donors_per_species`와 시즌 활동 인원 중 작은 값이다(최소 1명). 시즌 인원이 목표보다 적을 때 신규 참여자가 늘면 표시 기부율이 낮아질 수 있다. 이미 열린 단계와 해금 기록은 유지한다.
  - 예를 들어 대상이 100종이고 목표가 5명이면 500칸 중 400칸이 차야 80%다. 한 사람이 전부 한 번씩 기부하면 20%다. 한 번만 기부해도 전시는 시작한다. 기존 기부와 의뢰 납품도 같은 방식으로 계산한다.
  - 기부율이 10%, 25%, 45%, 65%, 80%에 이르면 차례대로 동관 수조 2개, 사육사 나린, 기념품 가판대, 심해관, 방류 의식 준비가 열린다. 단계별 서버 효과는 누적된다.
  - 기부함에 물고기를 넣고 닫으면 기부 수량과 예상 점수가 나온다. 잠근 물건과 기부 대상이 아닌 물건은 돌려준다. 확인 없이 닫으면 60초 뒤 반환한다. 그 전에 기부함을 다시 열거나 접속을 종료해도 보관하던 물건을 돌려준다.
  - 같은 어종은 한 사람이 한 시즌에 5마리까지 점수를 받는다. 추가로 기부하면 물고기는 소모되고 점수는 0점이다. 서버에서 처음 받은 어종 한 마리에만 3배를 적용한다. 확정 점수는 저장할 때 계산하며 기여 순위에 반영한다.
  - 수집 의뢰의 `donate_delivered: true`는 납품한 물고기를 기부로 기록한다. 퀘스트 완료, 고유번호 처리, 기부 이력을 함께 저장한다. 완료가 실패하면 모두 취소한다.
  - 건물 안에 들어온 사람에게만 물고기와 최초 기부자 이름표가 보인다. 한 번에 보이는 어종 수는 관별 수조 자리와 전체 표시 한도에 맞춘다. 남은 어종은 기본 10분마다 교대하고 심해관이 열리면 별도로 교대한다.
  - 3단계부터 건물 중앙 가판대를 우클릭하면 개인 수조와 항구 장식을 살 수 있다. 부두 장식 상점과 가격, 평판 조건, 부두 가방을 공유한다. 가판대의 범위와 개방 단계는 `aquarium.yml`의 `display.souvenir_counter`와 `display.souvenir_stage`로 정한다.
  - 건물은 북쪽 부두 동쪽 물 위에 있다. 본 서버 월드의 `generated/harbor/structure/aquarium/stage_<n>.nbt`에서 현재 단계 이하의 가장 최근 구조물을 사용한다. 수조 좌표는 마지막 물 블록까지 포함한다. 건물이 일치하면 그대로 두며, 증축 전에는 안에 있는 사람을 입구로 옮긴다. 입구가 막혔거나 이동이 취소되면 다음 점검 때 다시 시도한다.
  - **수족관 배경음:** 건물 안(`display.view`)에 있는 동안 지역 배경음 대신 `collection.aquarium.music`(기본 `harbor:music.aquarium`) 곡을 음악 채널로 반복하고, 나가면 지역 배경음으로 돌아간다. 보스 테마가 나는 중에는 끊지 않는다.
- **방류:** 손에 든 물고기를 도감에 남기고 바다로 돌려보낸다. 골드는 없다.
  - 희귀 이상은 평판 +3(하루 상한 30)과 30분 크기 행운 버프를 준다.
  - 서버 플래그 `climax_done`(월드 보스 클리어)이 선 뒤에 열린다.
- **개인 어항 전시:** 하우징 플롯의 수조 자리(World `kind: tank` 장식)에 물고기를 전시한다.
  - 기본 6칸이고, 시즌 간 최고 평판 등급 3·5에서 +2·+4칸.
  - 수조 관리에서 각 자리의 물고기 목록과 비우기를 열 수 있다. 1칸도 같은 방식이다. 수조 테마는 첫 앵커에 저장하며 물고기를 모두 비워도 유지한다. 기존 테마가 여러 개면 칸 번호가 가장 작은 유효한 테마를 사용한다.
  - 모래사장과 추가 5종은 자유롭게 적용한다. 치장 테마 3종도 항상 표시하며 소유 여부와 적용 가능한 수조 수를 확인한다.
  - 장식에 `tank_model`(World housing_decor.yml)이 있으면 수조 블록 위에 그 모델(틀·물·장식)을 씌운다. 수조 상자 크기만큼 늘리고(모델이 여러 칸 크기로 만들어졌으면 `tank_model_size`로 나눈 만큼만), 놓은 쪽이 앞이 되게 돌린다. 물고기와 같이 저장되지 않는 표시 엔티티라 플롯을 볼 때마다 다시 그린다.
  - 큰 수조(World `size`·`fish`)는 물고기 여러 마리가 수조 전체를 헤엄친다. 마리마다 전시 칸 하나를 쓰고, 수조가 넓을수록 물고기가 크게 보인다. 우클릭하면 어느 물고기를 바꿀지 고르는 창이 열리고, 바라보면 수조 안 물고기 목록이 뜬다.
  - 수조를 바라보면 물고기 정보가 바라보는 사람에게만 뜬다 (`display_case.yml` `hover_distance`, 0이면 끔).
- **랭킹 전광판:** 어시장 광장에 Season 랭킹 캐시를 페이지로 돌려 보여 준다.

## 플레이어 명령

| 명령 | 권한 (`paper-plugin.yml`) | 설명 |
|---|---|---|
| `/도감 [플레이어]` | `harbor.collection.view` | 도감 GUI |
| `/도감 보상` · `/도감 최근` | `harbor.collection.view` | 보상 트랙, 최근 등록순 |
| `/기록 [어종] [채팅]` | `harbor.collection.record` | 최대어 기록 창. `/기록 항구 고등어 채팅`은 채팅으로 표시. 어종명이 완성된 뒤 Tab으로 채팅 옵션 선택 |
| `/수족관` · `/수족관 상태` | `harbor.collection.aquarium` | 수족관 진행 화면, 상태 한 줄 |
| `/수족관 기부` · `/수족관 기부함` | `harbor.collection.aquarium` | 손에 든 한 마리 기부, 기부함 |
| `/방류` | `harbor.collection.release` | 손에 든 어종 방류 |

## 관리자 명령

`/harbor admin collection …`은 `harbor.admin.collection`이 필요하다.

| 명령 | 설명 |
|---|---|
| `/harbor admin collection display <플롯> clear <칸>` | 개인 어항 전시 칸 비우기 |
| `/harbor admin collection entry <플레이어> set <어종> [크기 품질]` | 도감 등록 |
| `/harbor admin collection entry <플레이어> remove <어종>` | 도감 삭제 |
| `/harbor admin collection record remove <어종> <리그> <플레이어>` | 최대어 기록 삭제 |
| `/harbor admin collection hint <플레이어> <어종> <0~3>` | 힌트 단계 설정 |
| `/harbor admin collection aquarium recount` | 수족관 기부율 다시 세기 |
| `/harbor admin collection aquarium stage <단계>` | 수족관 단계 강제 설정 |

## 콘텐츠 파일

| 파일 | 내용 | 주요 필드 |
|---|---|---|
| `collection.yml` | 도감 보상 | `first_catch`(`min_grade` `mulbineul`) `region_complete`(`mulbineul` `title_prefix`) `total_milestones`(`percent` `title`) `season_buffs`(`percent` `modifiers`) |
| `aquarium.yml` | 수족관 | `points` `quality_bonus` `first_species_mult` `per_player_species_cap` `stages`(`stage` `rate` `flag` `modifiers` `structure`) `display`(수조 좌표·`tanks`·`visible_max`·`rotate_minutes` 등) |
| `release.yml` | 방류 | `flag` `reward_min_grade` `reputation` `buff`(`stat` `value` `minutes`) |
| `display_case.yml` | 개인 어항 | `base_slots` `rep_bonus` `base_theme_slots` `part_budget` `view_radius` `info_seconds` `hover_distance` `swim_radius` `simple_rig` `default_theme` `themes`(`builtin` 또는 `cosmetic` `floor` `particle`) |
| `billboard.yml` | 랭킹 전광판 | `server` `world` `at` `yaw` `line_width` `page_seconds` `lines` `pages`(`board` `league` 또는 `region`) |

## 설정 값

- `balance.yml` `collection.menu.bar_width`: 도감·보상 트랙·수족관 막대 칸 수 (제안값 10)
- `balance.yml` `collection.toast.enabled`: 도감 등록 토스트 (false면 제목 알림. 등록은 시작 때라 켜기는 재시작 뒤)
- `balance.yml` `collection.toast.keep_ticks`: 토스트 뒤 발전과제를 회수하기까지 틱 (제안값 20)
- 문구: `messages_ko.yml`의 `collection.*`

## 다른 모듈과의 연결

- **제공 서비스:** `CollectionService`, `HintService`, `RecordService`, `AquariumService`, `ReleaseService`, `DisplayCaseService`
  - `CollectionService.registerEntry`·`removeEntry`: `/harbor admin collection entry set|remove`와 같은 관리용 쓰기 (접속 중인 플레이어만)
  - `RecordService.weeklyRecords`: 이번 주 서버 기록 (최신순, 이 서버가 받은 것만, 주간 초기화 때 비움)
- **이벤트:** `CollectionRegisteredEvent`, `CollectionMilestoneEvent`, `RecordBrokenEvent`, `AquariumDonatedEvent`, `AquariumStageChangedEvent`, `FishReleasedEvent`
- **쓰는 것:**
  - Fishing: 포획·통발 수확 이벤트를 받고, `CollectionProvider`로 첫 포획 여부를 알려 준다.
  - Season (필수): 칭호 지급, 랭킹 원천, 명예의 전당 제출, 시즌 훅.
  - Npc (선택): 대화 액션 `aquarium:donate`·`collection:hint`, 최고 평판 등급(어항 칸), 방류 평판.
  - World (선택): 개인 어항 수조 자리(`DisplayAnchor`), 편집 권한, 플롯 로드·언로드, 보물 지도 힌트(`TreasureClaimedEvent`).
  - Boss (선택): `BossEncounterEndEvent`로 release_only 보스 어종 도감 등록. Boss가 Shop을 거쳐 Collection 위에 있으므로 컴파일 의존 없이 서버 시작이 끝난 뒤(`ServerLoadEvent`) 클래스 이름으로 구독한다 (`CatchSources`).
  - Shop (선택): 어항 테마 보유 확인. Shop은 Collection보다 뒤에 켜지므로 서비스로 찾는다.
- **원장 사유:** `CODEX_FIRST_CATCH`, `CODEX_REWARD`

## 주의 사항

- `paper-plugin.yml`에 플레이어 권한(`harbor.collection.*`)과 `harbor.admin.collection.display`가 정의되어 있다. 하지만 지금 명령 코드는 이 권한을 따로 확인하지 않는다. 플레이어 명령은 누구나 쓸 수 있고, 관리 명령은 `harbor.admin.collection`만 본다.
- 수조 좌표·단계 기부율·점수는 시제품 맵 기준 제안값이다.
- 수조 구조물(.nbt)은 아직 준비되지 않았다.

# Harbor-Jobs

직업 단계·계열·레벨·경험치·스킬 트리·물비늘 사용을 맡는다. 결과는 Core 보정자로 올리고, 다른 모듈은 `JobsService`만 쓴다.

## 주요 기능

- **레벨과 경험치:** 낚시 등으로 경험치를 얻어 최대 Lv.70까지 오른다. 필요 경험치는 `2 × L^2.05`(10 단위 반올림)이다. 직업 단계마다 레벨 상한이 있다 (1차 30, 2차 60, 3차 70). 레벨이 오를 때마다 물비늘 1개를 받고, 시즌 첫 접속 때도 1개를 받는다 (원장 참조 ID `lvl:<시즌>:<uuid>:1`, 레벨업 69회와 합쳐 시즌 70개). 같은 참조 ID라 서버를 옮기거나 다시 접속해도 한 번만 나간다.
- **HUD (추가 제안):** 화면 아래 HUD는 팩이 셰이더로 다시 배치한다 (`harbor-pack` `shaders/core/position_tex_color.vsh`·`gui.vsh`·`text.vsh`, 그림은 `textures/gui/sprites/hud/`). 하트·허기 아이콘은 하나하나가 막대의 한 조각으로 바뀌어 빨간 체력 막대(왼쪽)·파란 허기 막대(오른쪽, 가운데 쪽부터 빈다)가 되고, 경험치 바는 화면 맨 아래 2줄 전체 폭으로 늘어나며, 핫바 칸은 2픽셀·아이템(개수·내구도·쿨다운 포함)은 3픽셀 올라간다. 갑옷·산소·탈것 체력·점프 바·로케이터 바는 그리지 않는다. 가운데 레벨 숫자와 경험치 바는 직업 레벨·다음 레벨까지의 경험치다: `service/JobHud`가 나가는 경험치 패킷을 모두 직업 값으로 바꿔 보낸다(바닐라 경험치는 화면에 나오지 않는다). 웨이포인트가 있으면 게임이 경험치 바 대신 로케이터 바를 그리므로, 3초마다 진행도를 float 한 칸 바꿔 다시 보내 경험치 바를 유지한다. 왼쪽 아래 `EXP 98% (1234/1234)`는 분홍(팩에서 투명) 보스바 제목으로 보내고 `text.vsh`가 글자색(#FEFDFE 큰 글자, #FEFDFC 작은 글자)으로 찾아 옮긴다. 글꼴은 `harbor:hud`(MINI 폰트, 작은 글자는 반 픽셀). 이 보스바는 다른 보스바가 추가될 때마다 다시 추가해 항상 맨 뒤에 둔다 (다른 보스바를 밀어내지 않게). 최대 체력이 20을 넘는 경우와 살아 있는 탈것을 탈 때(허기 대신 탈것 체력)는 고려하지 않았다.
- **직업 단계(차수)와 계열:** 모두 1차 "견습 어부"로 시작한다. 2차 전직 때 계열 네 개 중 하나를 고른다.

  | 계열 | 2차 | 3차 | 자동 패시브 (예) |
  |---|---|---|---|
  | 탐험 `explore` | 원양 탐험가 | 바다의 개척자 | 보트 속도, 폭풍 피해 감소, 혹한·화염·산소 디버프 시간 감소 |
  | 수집 `collect` | 희귀어 추적자 | 전설의 강태공 | 희귀·영웅 가중치 |
  | 생산 `produce` | 통발 장인 | 심해 명인 | 통발 슬롯·설치 개수 |
  | 경제 `economy` | 어시장 중개인 | 항구 거상 | 판매가, 경매 수수료 감소 |

- **전직:** 전직 퀘스트 보고 단계에서 확인 화면이 뜨고 골드를 낸다 (2차 15,000G, 3차 90,000G). 2차는 계열 선택이 먼저 나온다: **직업 선택 화면**(`service/JobSelectScreen`, 추가 제안)이 열린 월드 위에 뜬다. 화면 구성은 가운데 캐릭터, 그 위에 계열 이름과 두 줄 설명(배경 없는 글자판, `jobs.select.description.<계열>`의 첫 줄과 둘째 줄), 캐릭터 좌우에 이전·다음 화살표, 아래에 `직업 결정` 버튼이다 (버튼 그림은 게임 글꼴 쪽 그림에서 뽑아 두 배 해상도로 구운 `font/job_confirm.png`). 글리프 줄은 상자 화면의 제목 자리(창 왼쪽에서 8픽셀)에서 시작한다. 카메라는 발 위 0.99에서 6도 올려다본다: 캐릭터가 화면 아래쪽에 놓이고 뒤의 등대가 더 많이 보인다. 글자판(이름·설명·효과 세 개)은 같은 각도로 기울여 카메라를 정면으로 본다 (기울이지 않으면 글자가 뭉개진다). 결정 버튼 그림은 클릭 칸 맨 아랫줄보다 6픽셀 아래에 그린다: 그 줄 아래는 클릭이 닿지 않아 버튼 위쪽 12픽셀만 눌린다 (더 내리면 글자 부분이 안 눌린다). 글자 크기는 기본 시야각(70)·GUI 높이 360픽셀에서 설명 한 픽셀이 GUI 한 픽셀, 이름은 정확히 그 두 배가 되게 잡았다 (글자 픽셀이 고르게 보이는 조건. 시야각이나 창 크기가 다르면 어긋난다). 글자판은 배경이 없다: 밤하늘 위에서 읽히도록 지역 분위기 셰이더가 플레이어에게 고정된 시간을 따른다 (docs/world.md). 화면이 열린 동안 그 플레이어에게만 밤으로 보인다 (`balance.yml jobs.select_time`, 기본 15000. 닫으면 원래 시간으로). 내 캐릭터가 앞에 서고 (Model Engine이 있으면 자기 스킨을 입은 자세 모델 `job_pose`: 블루프린트 `ModelEngine/blueprints/Harbor/job_pose.bbmodel`, 옛 방식 플레이어 부위 뼈대 `phead_`·`pbody_`·`prarm_`·`plarm_`·`prleg_`·`plleg_`라 스킨 업로드가 필요 없고, 계열 키와 같은 이름의 반복 애니메이션 `explore`·`collect`·`produce`·`economy`를 튼다. 빌드 서버(lobby)와 화면이 뜨는 서버 양쪽에 블루프린트가 있어야 한다. Model Engine이 없으면 마네킹) 양옆 글자 패널에 계열 이름·설명과 전직 효과·비용이 나오며, 화면의 이전·다음·결정 버튼을 마우스로 누른다 (닫으면 취소). 버튼은 6줄 상자 화면의 칸이다 (칸이 화면 가운데에서 가장 아래까지 내려가는 화면). 팩의 상자 그림(`gui/container/generic_54.png`)은 투명하고, 다른 모든 상자 화면의 판은 Core `gui/ChestPanel`이 제목 앞에 `harbor:chest` 글꼴 글리프로 그린다 (`InventoryOpenEvent.titleOverride`, 줄 수별 그림 `font/chest_1..6.png`. 홀더가 `api.BareScreen`이면 건너뛴다). 버튼 그림은 제목에 넣은 `harbor:job` 글꼴 글리프다. 화면이 열린 동안 클라이언트에는 빈 컨테이너를 보내 자기 아이템이 떠 보이지 않게 한다 (NMS 패킷, 실제 인벤토리는 건드리지 않고 닫을 때 다시 보낸다). 마우스를 올린 칸 표시(`gui/sprites/container/slot_highlight_back`·`_front`)는 화면별로 끌 수 없어 팩에서 투명하게 했다 (모든 인벤토리·상자 화면에서 사라진다). 팩은 게임 안 화면 뒤의 어두운 막을 없애고(`shaders/core/gui.fsh`, 모든 컨테이너 화면에 적용됨) 서버 팩 폴더의 언어 파일이 "인벤토리" 라벨을 비운다. 화면이 열린 동안 플레이어는 고정 카메라에 붙은 관전 모드다 (핫바·하트·손이 화면에서 사라진다. 손은 같은 스킨 텍스처를 같은 묶음으로 그려 스킨 모델의 겉옷 층을 깜빡이게 했다). 구도는 `balance.yml jobs.select_view`로 정한다: 캐릭터가 설 자리에 플레이어가 서서 F3으로 읽은 눈 위치와 방향(`x,y,z,yaw,pitch`, 메인 월드. 캐릭터 발 위치는 y에서 눈높이 1.62를 뺀 값, 비우면 플레이어 앞). 카메라는 캐릭터 앞 3.2블록에서 캐릭터를 본다 (3인칭 정면 시점과 같은 구도). Model Engine의 스킨 셰이더(`shaders/core/entity.vsh`)는 머리의 어느 면인지를 정점 번호로 가려서, 묶음이 머리 하나 단위로 시작하지 않으면 면과 겉옷 층이 프레임마다 뒤바뀐다(스킨 깜빡임). 서버 팩 폴더에 고친 사본(`entity.vsh`·`entity.fsh`)을 둔다: 정점은 면 안에서의 자리와 머리 면의 시작점만 넘기고, 스킨 위치는 조각 셰이더가 픽셀마다 계산한다 (정점 하나로는 머리 아랫면과 옆면을 구분할 수 없어 손바닥·발바닥 면이 틀어졌다) (Harbor 팩이 플러그인 팩보다 우선). Model Engine을 올리면 이 사본을 새 셰이더에 맞춰 다시 만든다. 서버는 관전자의 컨테이너 클릭을 이벤트 전에 버리므로 클릭은 들어오는 패킷에서 직접 읽는다. 닫으면 게임 모드와 위치를 되돌리고, 열린 채 서버가 꺼졌으면 다음 접속 때 되돌린다(플레이어 PDC `job_select_restore`). `/harbor jobs select`로 전직 없이 화면만 열어 볼 수 있다. 문구는 `jobs.select.*`. NPC 모듈이 있으면 전직 컷씬이 재생된다. 전직 순간에는 플레이어 발밑에서 금빛 원이 퍼지며 사라지고 같은 순간 빛기둥이 위로 솟는다 (컷씬은 `job_advance.yml`의 `fx:` 신호, 컷씬이 없으면 `JobAdvancement`가 같은 효과를 플레이어 자리에 띄운다). 화면이 열린 동안에는 나가는 아이템 패킷을 모두 비워 보낸다 (`JobScreenPackets`: 클릭할 때 서버가 실제 칸을 다시 보내 인벤토리가 깜빡이던 것). 버튼은 누르면 1픽셀 눌린 그림으로 3틱 바뀐다 (마우스오버는 서버가 마우스 위치를 몰라 없음).
- **품질 상한:** 직업 단계에 따라 낚을 수 있는 최고 품질이 정해진다 (1차 ★3, 2차 ★4, 3차 ★5). 전직 후 처음 ★4(2차)·★5(3차)를 낚으면 물비늘을 받는다.
- **스킬 트리 (`/스킬`):** 물비늘을 투자해 스킬을 배운다. 공통 트리와 계열 트리(2차·3차)와 캡스톤이 있다. 2단·3단은 투자 포인트(8·30)가 차야 열린다. 다른 계열 트리에는 `other_line_limit`까지만 투자할 수 있다.
- **계열 변경·스킬 초기화:** 길드 마스터 NPC 대화에서 한다.
  - 계열 변경: 2차 30,000G·3차 80,000G. 계열 트리(2차·3차·캡스톤·다른 계열) 투자분의 80%(`refund_ratio`, 내림)를 돌려받고 공통 트리는 유지한다. 바꾼 뒤 7일(`line_change_cooldown_days`) 동안은 다시 바꿀 수 없다 (`jobs_state.line_changed_at` 기준, 관리자 `/harbor jobs tier`는 쿨타임과 무관).
  - 공통 트리 초기화: 시즌 첫 1회 무료, 이후 5,000G. 공통 트리 투자분을 100% 돌려받는다.
- **사라진 스킬 노드:** `skill_tree.yml`에서 노드가 빠지면 그 노드에 투자한 물비늘을 다음 접속 때 전액 돌려받고 행을 지운다 (사유 `SKILL_REFUND`, 참조 ID `removed:<시즌>:<노드>:<uuid>`). 금액은 `skill_alloc.invested`(투자 때마다 실제 낸 물비늘 누계)다. 이 열이 생기기 전(V2 마이그레이션 이전)의 투자분은 0으로 남아 있어 환급하지 못하고 경고 로그만 남긴다 (관리자가 `/harbor currency`로 처리).
- **캡스톤:** 계열마다 하나다. 예: "미개척 해역"은 반경 64블록 영역 효과(10분, 쿨타임 2시간, 영역 안의 사용자와 그 파티원만 받음. 파티가 없으면 본인만), "큰손 거래"는 주 1회 판매 보너스. 쿨타임은 즉시 저장하므로 재접속이나 서버 이동으로 지워지지 않는다.
- **지역 감쇠:** 내 레벨보다 15 이상 낮은 지역에서는 경험치가 절반이다.
- **캐치업:** 매일 한 서버가 최근 7일 접속자의 레벨 중앙값을 계산한다. 시즌 5주차부터 중앙값보다 10 이상 낮으면 경험치 +50%, 9주차부터 +100%.

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/직업` | (없음) | 계열·단계·레벨·경험치·품질 상한·다음 전직 조건·캐치업 중앙값 |
| `/스킬` | (없음) | 스킬 트리 GUI (투자) |

## 관리자 명령

`/harbor jobs …`는 `harbor.admin.jobs`가 필요하다.

| 명령 | 설명 |
|---|---|
| `/harbor jobs info <플레이어>` | 계열·단계·레벨·경험치·스킬·캡스톤 |
| `/harbor jobs exp <플레이어> <양>` | 경험치 지급 |
| `/harbor jobs level <플레이어> <1~70>` | 레벨 설정 |
| `/harbor jobs tier <플레이어> <1~3> [계열]` | 단계 설정 (2·3차는 계열 지정) |
| `/harbor jobs reset <플레이어> <common\|line\|all> [환급 true/false]` | 스킬 초기화 |
| `/harbor jobs cooldown <플레이어> clear` | 캡스톤 쿨타임 지우기 |
| `/harbor jobs median` · `median recalc` | 캐치업 중앙값 보기·다시 계산 |

## 콘텐츠 파일

| 파일 | 내용 | 주요 필드 |
|---|---|---|
| `jobs.yml` | 계열 정의 | `id`(job/…) `line` `names`(단계별 이름) `passives`(`tier` `modifier` `value`) `capstone`(`node` `item` `duration_s` `cooldown_s` `radius` `weekly_uses`) |
| `skill_tree.yml` | 스킬 노드 | `id`(skill/…) `name` `tree`(common·계열) `tier` `max_rank` `cost` `effects`(`modifier` `value_per_rank`) |

- 수치가 아닌 효과는 값 1의 `feature_` 스탯으로 둔다 (예: `feature_storm_sailing`).
- 레벨 곡선이 `jobs.curve_check` 표와 다르면 리로드를 거부한다. 계열 트리 노드와 캡스톤 정의가 서로 맞는지도 검사한다.

## 설정 값

`balance.yml` `jobs`:

| 키 | 기본값 | 뜻 |
|---|---|---|
| `exp_formula` | `{coef: 2, exp: 2.05, round: 10}` | 레벨업 필요 경험치 |
| `max_level` · `tier_level_cap` | 70 · `{1: 30, 2: 60, 3: 70}` | 레벨 상한 |
| `quality_cap` | `{1: 3, 2: 4, 3: 5}` | 단계별 품질 상한 |
| `advance_cost` | `{2: 15000, 3: 90000}` | 전직 골드 |
| `line_change_cost` | `{2: 30000, 3: 80000}` | 계열 변경 골드 |
| `refund_ratio` · `common_reset_cost` | 0.8 · 5000 | 계열 변경 환급 비율, 공통 트리 초기화 비용 |
| `line_change_cooldown_days` | 7 | 계열 변경 쿨타임 (제안값) |
| `region_decay` | `{gap: 15, mult: 0.5}` | 지역 감쇠 |
| `catchup` | 5주차 +0.5, 9주차 +1.0 (중앙값 −10) | 캐치업 |
| `tier_first_quality_bonus` | 2 | 전직 후 첫 상한 품질 물비늘 (제안값) |
| `tier_points` · `capstone_requires` · `other_line_limit` | `{2: 8, 3: 30}` · 60 · 40 | 트리 잠금 |
| `curve_check` | 레벨별 누적 경험치 표 | 곡선 검사 |

`stats` 절의 `exp_gain`, `boat_speed`, `trap_slots` 같은 보정자 스탯 범위도 영향을 준다.

## 다른 모듈과의 연결

- **제공 서비스:** `JobsService`: `state`, `qualityCap`, `grantExp`(감쇠·캐치업·`exp_gain` 적용), `requestAdvance`(Quest의 전직 보고), `claimTierFirstQuality`(Fishing이 포획 때), `capstone`, `consumeWeeklyUse`(Economy 큰손 거래). 스킬: `skillNodes`·`skillNode`(`SkillNodeInfo`), `skills`(보유 등급), `skillPoints`(물비늘), `checkInvest`·`invest`(스킬 GUI와 같은 검사·원장, `InvestResult`), `resetCommonSkills`·`changeLine`(NPC 대화와 같은 비용). 관리: `adminResetSkills`·`adminSetTier`·`adminSetLevel`(`/harbor jobs reset|tier|level`과 같은 경로)

- **이벤트:** `JobExpGainEvent`, `JobLevelUpEvent`, `JobAdvancedEvent`, `JobLineChangedEvent`, `SkillAllocatedEvent`, `SkillResetEvent`, `CapstoneUsedEvent`
- **원장 사유:** `LEVEL_UP`, `JOB_ADVANCE`, `LINE_CHANGE`, `SKILL_INVEST`, `SKILL_REFUND`, `SKILL_RESET`, `TIER_FIRST_QUALITY`
- **NPC (선택):** 대화 액션 `job:change_line`(계열 변경), `job:reset_skill`(공통 트리 초기화), 전직 컷씬(`cutscene/job_advance`). Harbor-Npc가 없으면 이 연결만 빠진다.

## 주의 사항

- 캐치업 중앙값은 분산 잠금을 잡은 한 서버만 계산한다.
- `jobs_state.join_bonus_given`은 시즌 첫 접속 물비늘을 접속마다 원장에 다시 쓰지 않게 하는 표시다. 실제 중복 방지는 원장 참조 ID가 한다.
- 패시브·캡스톤 수치 중 문서에 없던 값은 YAML에 제안값으로 표시되어 있다.

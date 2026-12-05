# Harbor-Boss

보스전 전체를 맡는다. 보스 정의, 조우 수명, 경기장(field·instance·world), 보스 리그·부위 판정, 패턴 예고, 페이즈 상태 기계, 최후의 줄다리기 QTE, 파티(Core `PartyService` 구현), 기여도, 전리품, 최단 기록, 월드 보스, 레이드 인스턴스가 여기 있다.

## 주요 기능

- **보스 유형:**

  | 유형 | 인원당 체력 증가 | 제한 시간 | 주간 보상 횟수 | 클리어 골드 |
  |---|---|---|---|---|
  | `intro` 입문 | 60% | 6분 | 5 | 300 |
  | `sea` 해역 | 50% | 8분 | 3 | 800 |
  | `dimension` 차원 | 45% | 12분 | 2 | 1500 |
  | `raid` 레이드 | 40% | 20분 | 1 | 3000 |
  | `world` 월드 | – | 30분 | 1 | 2000 |

  콘텐츠에 있는 보스: 늪지의 주인 '그놈'(intro), 난파선 수호 곰치(sea), 백색 철갑상어(sea), 해구 대왕오징어(sea), 불꽃왕 잉어(dimension), 공허 성운어(dimension), 해구의 군주(sea, 스토리), 군주의 분노(raid), 녹빛 폭뢰어(world, 클라이맥스).
- **Phase 3 보스 4종 (추가 제안, 수치·좌표는 제안값):** 모두 체력 단계 2개(두 번째는 분노)·반격 패턴·소환 미끼(`item/boss/summon_<이름>`, 제작 레시피는 그 지역 희귀 어종 3 + 새우 미끼 10 + 5,000G)가 있다. 리그(`rigs/boss/*.yml`)는 어종 모델 부품과 어종 리그의 idle·swim 동작을 그대로 쓰고 보스 동작만 키프레임으로 더했다.
  - 백색 철갑상어 (서리 협만, 2~4인): 얼음판 깨기(줄 버티기로 반격), 눈보라 호출, 철갑 돌진(선장 회피), 꼬리 내려치기. 60% 얼음 조각 비, 30% 화이트아웃(분노). 발판 붕괴는 블록을 깨지 않고 넉백·감속으로 대신한다.
  - 해구 대왕오징어 (잿빛 해구, 3~5인): 촉수로 배 붙잡기(예고 50틱 동안 촉수 끝(약점)을 작살로 3번 맞히면 끊김), 먹물(어둠), 다리 내리치기, 심해 끌어당김. 55% 먹물 폭풍, 25% 촉수 광란(분노). 다리 쪽이 갑판을 본다(`forward: +z`).
  - 불꽃왕 잉어 (용암 호수·네더, 4~6인): 용암 기둥 분출(3연속), 화염 비늘 발사, 용암 잠수, 용암 돌진. 60% 불비, 30% 대분화(분노). 전설의 미끼 15%.
  - 공허 성운어 (공허의 바다·엔드, 4~6인, ID `boss/void_nebula`: 처치 플래그를 용비늘어가 읽음): 중력 반전(공중 부양), 성운 폭발(조작 반전), 별똥별, 공허 돌진. 60% 중력 우물, 30% 특이점(분노). 전설의 미끼 15%.
- **경기장:**
  - `field`: 본 서버 필드의 칸(slot)에서 연다.
  - `instance`: 인스턴스 서버의 경기장 칸에 배정받아 파티가 옮겨 간다. 인스턴스 서버(`harbor-infra.yml` `server.role: instance`, 프록시 `velocity.toml`에 등록)는 시작 때 레이드 월드(보스 정의의 `arena.world`, 기본 `harbor_instance`)를 평평한 깊은 바다(수면 y 62)로 만든다 (추가 제안). 인스턴스 서버에는 Core·Jobs·Season·Fishing·Npc·Boss만 있으면 되고(Shop은 치장 표시용 선택), 수치가 어긋나지 않게 `content_dir`로 본 서버의 콘텐츠 폴더를 같이 쓴다. 인스턴스 서버가 없는 환경은 `boss.instance.local: true`로 메인 서버가 직접 연다: 자기 요청에 자기가 응답해 프록시 이동 없이 파티를 그 칸으로 보내고, 끝나면 떠나기 전 자리로 돌려보낸다.
  - `world`: 월드 보스.
- **목표:** `capture`면 보스 어종을 실제로 낚는다 (품질 보너스). calm 보스는 방류 전용 어종(`release_only`)을 쓴다.
- **전투 흐름:**
  1. 파티 대기(30초, 역할 선택)
  2. 등장 연출
  3. **걸기**(hook): 텐션 안전 구간을 유지해 게이지를 채운다
     - **협동**(`assist`, 추가 제안): hook 페이즈에 `assist`가 있으면 앵커 말고도 할 일이 생긴다. 보스가 앵커 줄 위로 진흙 덩이를 던지면 누구나 우클릭(기본 2번)하거나 작살을 맞혀 치운다 (못 치우면 그 줄 텐션이 튄다). 작살을 보스에 맞히면 걸기 게이지가 조금 오르고, 보스가 배를 한쪽으로 끌면 조타륜의 선장이 같은 쪽(A·D)을 눌러 모든 줄을 느슨하게 한다 (놓치면 텐션이 튄다). 도움은 앵커가 줄을 잡고 있을 때만 게이지에 들어가고, 1번마다 텐션 유지 기여로 쳐 준다. 줄을 잡지 않은 사람이 없으면 진흙 덩이를, 조타륜에 사람이 없으면 끌기를 하지 않으므로 혼자 앵커면 보통 걸기다. 기본값은 balance.yml `boss.hook.assist`.
  4. **반격**(counter): 약점 노출 주기마다 부위 피해가 3배. 갑옷 부위는 0.2배
     - **체력 단계**(`stages`, 추가 제안, 예전 `enrage`를 대신함): 체력이 단계의 `hp_below` 아래로 내려가면 `pause`초 동안 새 패턴을 내지 않고 포효·제목·채팅 알림(`boss.stage.<message>`, 없으면 `boss.phase.enrage`)·화면 연출을 한다. 그 뒤로는 `patterns`를 더하고 `remove`를 뺀 패턴 묶음에서 고르고, `pattern_gap`·`weak_interval`·`fx`(셰이더 색·안개·색보정)가 바뀐다. 단계는 차례로 쌓이며 `enraged: true`면 분노 표시(셰이더·HUD)가 켜진다. 들어선 단계는 줄다리기 실패로 체력이 회복돼도 되돌아가지 않는다.
     - **반격 → 그로기**(패턴 `counter`, 추가 제안): 반격 단계에서 패턴을 받아치면 그 패턴은 피해 없이 취소되고 보스가 `groggy`초 동안 그로기가 된다. 그로기 중에는 새 패턴이 없고(끝난 뒤 `boss.counter.groggy_recover_seconds` 더 쉼), 약점이 그동안 계속 열리고, armor 부위도 `boss.counter.groggy_armor` 배율(1.0)로 맞으며, 보스가 헤엄을 멈추고 갑판을 본다. `by`: `captain_dodge`(charge 패턴을 선장이 피함), `anchors_hold`(예고 시간의 `hold` 비율 동안 들고 있는 줄이 모두 안전 구간), `harpoon_weak`(예고 중에 약점 부위를 작살로 `hits`번 맞힘, 맞히는 즉시 끊김). 반격할 수 있는 패턴은 경고에 반격 방법이 붙는다. 실패하면 예전처럼 처리된다.
  5. **최후의 줄다리기**(final_tug): 체력 20% 아래에서 QTE

  패턴은 예고 모양(line·circle·cone·ring)으로 갑판 바닥 위에 미리 보여 준다. `repeat`가 있는 패턴은 같은 예고를 간격을 두고 여러 번 깐다 (연사: 매번 대상을 다시 고르므로 `at: member`면 움직이는 사람을 따라간다. 연사가 끝날 때까지 다음 패턴은 나오지 않는다). `expose_weak`가 있는 패턴은 끝난 뒤 약점이 그 시간 동안 열린다 (반격 단계만, 이미 열려 있으면 늘어난다): 큰 공격을 피하면 반격 기회가 온다. 핑이 150ms 이상인 파티원이 있으면 예고가 0.2초 늘어난다. 앵커는 액션바를 텐션 게이지가 쓰고 있어 패턴 경고를 부제목으로 받는다. 예고 중에는 역할 안내 액션바를 띄우지 않는다.
- **역할:** 고르지 않으면 직업 계열 추천 역할이 배정된다.

  | 역할 | 하는 일 | 추천 계열 |
  |---|---|---|
  | 앵커 `anchor` | 낚싯대로 보스를 붙잡는다 (텐션) | 수집 |
  | 작살수 `harpooner` | 작살 투척·근접 찌르기 (피해) | 탐험 (계열 없으면 기본) |
  | 선장 `captain` | 조타륜에서 돌진 회피 | 탐험 |
  | 정비사 `mechanic` | 선체 파손 지점 수리 | 생산 |
  | 보급관 `quartermaster` | 버프 요리 배포, 전리품 보너스 | 경제 |

- **기여도와 보상:** 피해 30% · 텐션 30% · 수리 20% · 회피 20%로 점수를 낸다.
  - 상위 20%는 재료를 1개 더 받는다.
  - 점수가 최고점의 5% 미만이고 활동 시간이 30% 미만이면 보상이 없다.
  - 주간 횟수를 넘긴 클리어는 골드 20%만 받는다.
  - 받지 못한 보상은 `/보스 보상`으로 받는다.
  - **치장 전리품 (추가 제안):** `loot.cosmetics`의 치장은 주간 전리품 횟수를 쓰는 클리어마다 정한 확률로 Shop이 지급한다 (출처 `BOSS`, 이미 가진 사람은 굴리지 않음, 거래·선물 불가). 백색 철갑상어 '백색 철갑상어 방한 외투'(10%), 불꽃왕 잉어 '용암 내열 낚싯대'(8%), 공허 성운어 '공허 낚싯대'(8%) 외형. Shop이 없는 서버에서는 굴리지 않는다.
- **이탈:** 퇴장해도 60초 동안 자리가 유지된다. 전원이 60초 이탈하면 실패다. 물에 빠지면(물속에서 발밑이 비었거나 갑판보다 12칸 넘게 아래) 5초 동안 실명된 뒤 갑판으로 돌아온다. 발판 위에 서 있으면 얕은 물이어도 빠진 것이 아니다.
- **갑판 위치:** 보스 정의의 `deck.spawn` 좌표에서 위로 4칸·아래로 24칸 안의 실제로 설 수 있는 바닥(단단한 블록 위, 머리 위 빈칸)을 찾아 그 위로 소환·복귀한다. 그 자리에 발판을 깔아야 한다. 발판이 없으면 설정 좌표 그대로 쓰고 서버 로그에 경고를 남기며, 그동안 물에 빠짐은 높이(갑판보다 12칸 아래)로만 판정한다 (모두 물에 서 있어 풍덩이 반복되지 않게).
- **임시 갑판:** 갑판 좌표에 설 바닥이 없으면(`boss.deck.auto`) 소환 지점 바로 아래 한 층에 임시 갑판(`boss.deck.block`)을 깐다. 범위는 소환·조타륜·수리 지점을 감싸고 사방으로 `margin`칸 더. 공기·물 같은 대체 가능한 블록 자리에만 깔고 원래 블록을 기억했다가, 전투가 끝나고 `keep_seconds` 뒤 되돌린다 (그 사이 같은 자리에서 다음 전투가 시작되면 이어서 쓴다). 서버 종료 때는 바로 되돌린다. 원래 블록은 메모리에만 있어 서버가 비정상 종료되면 판자가 남는다.
- **전장 구조물 (`arena.structure`, 추가 제안):** 필드·인스턴스 보스는 전투 동안만 놓이는 전장을 쓴다. 전투가 시작되면 슬롯 중심 + `origin` 자리에 구조물 파일(`content/structures/<file>.nbt`)을 놓고, 구조물이 덮는 칸의 원래 블록(물·용암·공기)을 기억했다가 임시 갑판과 같은 시점(`keep_seconds` 뒤, 서버 종료 때는 바로)에 되돌린다. 파일에는 지은 칸만 들어 있어 주변 바다는 그대로다. 파일이 없거나 못 읽으면 경고를 남기고 임시 갑판으로 넘어간다. 전장은 harbor-tools `BossArenas`가 만든다 (`./gradlew dungeonStructures`): 늪 뗏목(`boss/swamp_raft`, 그놈)·난파선 갑판(`boss/wreck_deck`, 곰치)·빙판(`boss/ice_floe`, 철갑상어)·해구 바지선(`boss/trench_barge`, 대왕오징어·군주 스토리전)·갤리온(`boss/lord_galleon`, 레이드)·현무암 단(`boss/basalt_platform`, 불꽃왕 잉어)·공허 단(`boss/void_platform`, 공허 성운어). 모두 슬롯 중심 블록이 갑판 바닥이고(-z가 보스 쪽) |x| ≤ 3, z -3~4 안은 평평하게 비워 둔다 (소환·조타륜·수리 지점 자리). 게임 안에서 직접 지은 전장을 쓰려면 구조물 블록으로 저장해 같은 경로에 넣고 `origin`을 맞춘다 (그 뒤로는 그 전장에 생성기를 돌리지 않는다).
- **앵커 줄:** 낚싯대를 들고 있는 동안 줄을 잡는다 (Shift 당기기·떼기 풀기, 텐션 초록 구간이면 보스가 묶이고 피해). 게이지의 초록 구간은 `boss.anchor.safe_min`~`safe_max` 그대로 그려 화면과 판정이 같다. 다른 아이템을 들면 줄을 잠시 놓아 움직이거나 작살·수리 키트를 쓸 수 있고, 그동안은 묶는 것으로 치지 않는다. 텐션이 끝까지 차면 끊어지고(`reopen_ticks` 뒤 다시 걸림), 느슨해서는 끊어지지 않는다. 보스 피해는 초당 최대 체력의 `reel_damage_per_second`이고, 인원이 적으면 `reel_party_mult`(혼자 2.5배, 둘 1.5배)를 곱한다. 줄을 놓은 동안에는 패턴의 텐션 충격도 받지 않는다. 경기장을 벗어났다 돌아온 앵커는 1초 뒤 다시 줄을 건다. 처음 걸 때 앵커 설명을 한 번 보여 준다.
- **작살 회수:** 아이템 `stats.recoverable: 1`인 작살(견습·고래잡이)은 맞히면 바로, 빗나가면 블록에 박히거나 추적 시간(`harpoon_track_ticks`)이 지났을 때 인벤토리로 돌아온다. 회수가 없는 작살은 맞히면 사라진다.
- **보스 이동:** 보스는 경기장 보스 지점 주변(`boss.move.radius`)을 헤엄쳐 다니고 갑판에는 `min_deck_distance`보다 가까이 오지 않는다. 패턴 예고 중에는 멈추고 갑판을 본다. 판정 상자도 함께 움직인다. `speed: 0`이면 제자리.
- **줄 잡은 닻:** 줄을 잡은 동안은 움직일 수 없으므로 사람을 노리는 패턴(`at: member`)은 움직일 수 있는 사람을 먼저 노린다. 닻이 장판 안에 있으면 배 내구도 피해만 받고 넉백·디버프는 받지 않는다.
- **최단 기록:** 보스별 클리어 시간 순위가 있다. 명예의 전당(Season)에 제출된다.
- **월드 보스:** 서버 전체가 참여한다. 유효 참여 최소 10명(최근 60초 기여 기준), 반경 64블록이다. 진행을 Redis로 모든 서버에 방송하고 저장해서, 서버가 재시작해도 10분 안이면 이어 간다. 클라이맥스(Quest 서버 플래그 `climax_start`) 때 녹빛 폭뢰어가 시작되고, 클리어하면 서버 플래그 `climax_done`이 선다.
- **보스 방향:** 참가자의 로케이터 바에 보스 위치 웨이포인트를 보여 준다 (`balance.yml` `waypoint.boss_range`, Core `WaypointService`).
- **파티원 위치:** 로케이터 바에 같은 월드의 파티원 표식을 보여 준다 (`waypoint.party_range`). `waypoint.hide_players`(기본 true)면 다른 플레이어의 바닐라 위치 표시는 끈다.
- **파티:** 보스전용 파티(최대 인원은 보스 정의). 초대는 60초 동안 유효하다. 채팅을 `!`로 시작하면 파티원에게만 간다 (다른 서버에 있어도 됨).
- **서버를 넘나드는 파티 (추가 제안, 기획 탭 18 7장 A안):** 파티는 모든 Boss 서버가 같이 쓴다 (`party/PartySync`).
  - 한 서버에서 바뀌면 파티 전체를 Redis `harbor:party` 채널로 보낸다. 다른 서버는 버전이 더 높을 때만 받는다 (같으면 서버 ID가 큰 쪽). 해산은 10분 동안 표시를 남겨 늦게 온 옛 상태가 파티를 되살리지 못하게 한다.
  - 사본은 Redis 해시 `harbor:parties`에 두어 나중에 켜진 서버가 불러온다. 파티원이 있는 서버가 5분마다 갱신하고, 12시간 갱신되지 않은 사본은 버린다.
  - 초대와 알림(초대 받음·들어옴·나감·추방·해산)은 대상이 다른 서버에 있어도 간다. `/파티 초대 <이름>`은 이 서버 → 다른 서버에서 본 이름 → `players` 표 순으로 찾고, 세션 잠금(`harbor:lock:<uuid>`)이 있으면 접속 중으로 본다. 추방·위임·역할은 파티원 이름으로 찾는다.
  - 서버를 옮겨도 파티는 그대로다. 서버를 나간 뒤 좌석 유지 시간(`slot_hold`)이 지났는데 세션 잠금이 없으면(네트워크를 떠남) 파티에서 빠진다.
  - 보스전 중 변경 금지는 그 사람이 있는 서버에서만 판단한다. `/파티` 목록의 "(다른 서버)"는 이 서버에 없는 파티원이다.
- **퀘스트·대화 소환 (`boss:start`, 추가 제안):** 대화 액션 `{type: boss:start, boss: boss/<이름>}`이 말을 건 사람의 파티(파티가 없으면 혼자)를 가장 가까운 빈 필드 슬롯으로 보내 소환 미끼 없이 시작한다 ('3. 아이템 목록' 3장: 메인 2장 그놈 첫 조우는 퀘스트가 직접 소환). 파티장만 쓸 수 있고, 최소 인원·경기장 반경은 보지 않으며(최대 인원은 적용), 같은 파티장 재시작 대기는 보스의 `summon.cooldown`, 없으면 `boss.scripted_cooldown_seconds`다. 필드 경기장 보스만 되고 콘텐츠 검사에서 확인한다. 은둔자 대화(`dialogs/hermit.yml`)에 메인 2장 '그놈' 진행 중일 때만 보이는 선택지가 있다. 6장 스토리 전투 `boss/trench_lord_story`도 같은 액션으로 시작한다 (6장 '군주의 분노' 진행 중일 때 심해 연구원 지호 대화 `dialogs/morae.yml`의 '군주를 진정시키러 간다').
- **보스전 보조 도구 ('3. 아이템 목록' 7장, 동작은 제안):** 손에 들고 우클릭 (`encounter/SupportItems`).
  - **응급 붕대** (`item/tool/first_aid_bandage`, 낚시용품점 20G, 소모): 어디서나 체력 `boss.support.bandage_heal` 회복, 쿨타임 `bandage_cooldown_seconds`. 체력이 가득하면 쓰지 않는다.
  - **구조 신호탄** (`item/tool/rescue_flare`, 낚시용품점 50G, 소모, 보스전 중에만): 머리 위로 초록 불빛 기둥을 올리고, 같은 월드 `flare_radius` 안에서 그 보스전에 없는 플레이어에게 채팅 알림과 경기장 웨이포인트(`flare_seconds` 동안)를 보낸다. 바닐라 폭죽 발사·겉날개 가속은 막는다.
- **셰이더 연출 (추가 제안):** 보스전 참가자(월드 보스는 반경 안 플레이어)에게 공용 후처리 `harbor:fx`의 보스 페이지를 그린다 (Core `FxService`에 hold "boss"를 걸면 Core가 `Player#postEffects`로 켜고 끈다, 다른 후처리는 그대로 둔다). 셰이더 파일은 Common `pack/FxPack`이 팩 빌드 때 넣는다 (`harbor-common/src/main/resources/harbor-pack/`, 목록은 `index.txt`).
  - **그리는 것 (3D):** 깊이 버퍼와 카메라 행렬로 실제 공간에 그린다. 보스 입에서 포물선으로 날아가는 진흙 덩어리와 잔방울(mud 예고), 예고 테두리에서 솟아오르는 에너지 커튼, 레이마칭한 물기둥 고리·굴러오는 물결 벽·진흙 왕관(굴절·거품·반사), 튀는 물방울, 수면 아래 보스의 어두운 그림자와 빛 테두리·물결무늬, 떠오르는 거품, 블룸(밝은 효과가 번짐)과 보스에서 뻗는 빛줄기, 전투 중 하늘 오로라, 분노 때 먹구름과 번개 섬광.
  - **그리는 것:** 바닥 예고 데칼(실제 갑판·수면 위에 깊이 버퍼로 투영. 스타일별 진흙 거품·물결 굴절무늬·베기 줄·전기, 채워지는 진행 표시, 끝나기 직전 깜빡임), 착탄 효과(충격파·진흙 얼룩과 튀김·물결 고리·베기 잔광·번개), 보스 주변 빛과 주변 바닥 조명(약점 노출 때 금빛 맥동, 적중 때 번쩍임, 약점 적중 때 빛 고리), 포효 고리, 수면 위 낮은 물안개와 빛나는 포자(`fx.mist`), 화면 효과(흔들림, 피격 붉은 테두리·색수차, 진흙을 맞은 사람 화면에 묻는 진흙, 약점 노출 금빛, 페이즈 전환 충격파, 분노 색조·비네트, 배 내구도 30% 아래 붉은 맥동, 최후의 줄다리기 터널 시야·심장 박동·방사 흐림), 보스 테마 색보정.
  - **데이터 전달:** 서버가 참가자 눈앞에 그 사람에게만 보이는 텍스트 디스플레이 2개를 두고(전역 값은 매 틱, 효과 목록은 바뀔 때), 글자 색에 값을 싣는다 (`logic/FxBus`, 텍스트 불투명도 43). 팩의 `core/text.vsh`가 카메라 2블록 안의 그런 글자를 화면 위쪽 가장자리 픽셀로 옮기고 카메라 행렬을 덧붙이면, 후처리가 그 픽셀을 읽는다. 다른 글자는 바닐라와 똑같이 그린다. 3인칭 시점에서는 값이 끊겨 효과가 서서히 사라진다.
  - **연출 세기:** `/낚시 설정` 연출 세기(플래그 `fishing/settings/intensity`) 0이면 셰이더를 켜지 않고 예전 붉은 유리 바닥 타일을 본다 (셰이더팩(Iris 등)을 쓰는 사람은 0으로 두면 된다). 1이면 화면 흔들림·색수차 같은 카메라 효과를 절반으로 줄인다. 셰이더를 켠 사람에게는 유리 타일을 보내지 않고(데칼이 대신한다) 가장자리 파티클은 그대로 둔다. `/설정`(Core 그래픽 설정)에서 "보스전 연출"을 끄면 연출 세기 0과 같이 보스 페이지 없이 유리 타일을 보고, "셰이더 UI"를 끄면 바닐라 보스바를 본다. "화면 흔들림·색수차"를 끄면 `fx_screen`의 흔들림·충격파 왜곡·줌 펀치·색수차·맥동이, "화면 일렁임·굴절"을 끄면 `fx_world`의 굴절이, "빛줄기"·"빛 번짐"을 끄면 오라 빛줄기와 블룸이 빠진다.
  - **셰이더 HUD (추가 제안):** 연출 세기 1·2인 참가자는 바닐라처럼 보이지 않는 화면 UI를 본다 (공용 페이지 HUD 블록, `encounter/BossHud` → 팩 `fx_hud.glsl`). 픽셀 아트로 낚시 게이지와 같은 틀·색을 쓴다(docs/core.md "그림 방식"). 위 가운데(바닐라 보스바 자리): 테두리 틀 안의 10칸 분할 체력 막대, 맞으면 막대가 하얗게 번쩍이며 1픽셀 흔들리고 깎인 만큼 따뜻한 흰색 잔상이 0.4초 버틴 뒤 줄어든다, 오른쪽에 남은 %, 최종 줄다리기 체력 지점에 눈금. 걸기 단계에는 막대 위에 빗금 친 유리 "보호막"(1 − 걸기 게이지)이 있고 걸리면 사라진다. 아래 줄: 단계 마름모 3개, `ENRAGED`(분노, 틀 테두리와 막대가 붉게 맥동)·`WEAK POINT`(약점 노출, 깜박임) 꼬리표, 남은 시간(30초 이하 붉게), 배 내구도 `HULL` 막대(30% 이하 붉게 깜박임), 줄다리기 중 `HEAT` 막대와 라운드 승·패 칸. 오른쪽: 작살 콤보 수(명중마다 튀어 오름), 랭크 팔각 배지(D·C·B·A·S·SS, 오를 때 하얗게 번쩍이며 퍼지는 고리, S부터 도는 점선 고리), 콤보 타이머 줄, 마지막 피해 `+123`. 왼쪽: 자기 체력 막대(하트 수만큼 칸, 맞으면 붉게 번쩍)와 물속이면 `O2` 막대. 끝나면 오른쪽에서 결과 카드가 미끄러져 들어온다(`BOSS CLEAR`/`FAILED`, 내 피해량, 이번 전투 최고 랭크 배지, 5초).
    - **바닐라 보스바:** 셰이더 HUD를 보는 사람의 보스바는 분홍(PINK)·PROGRESS 스타일로 바꾸고 제목은 `boss.bar.hud`(기본 빈 문자열: 보스 이름이 HUD 틀 위에 겹쳐 가려서 비움, `"<boss>"`로 바꾸면 이름이 보인다)로 보낸다. 팩이 `boss_bar/pink_background`·`pink_progress` 스프라이트를 투명으로 덮어서 막대는 보이지 않는다. 연출 세기 0인 사람은 예전 빨간 10칸 보스바 그대로다. 그래서 다른 곳에서 분홍 보스바를 쓰면 막대가 보이지 않는다 (Skript `PINK` 포함).
    - **수치:** `balance.yml` `boss.hud.combo_seconds`(명중 간격이 이보다 길면 콤보 끊김, 5초), `boss.hud.rank_hits`(랭크별 연속 명중 수 1·4·8·14·22·35). 모두 제안값.
  - **작살 타격감 (추가 제안, `encounter/HitFeedback`·`DamageNumbers`, 팩 `fx_boss_hit.glsl`):** 작살이 맞으면
    - **히트스톱:** 보스 리그 애니메이션이 잠깐 멈춘다 (일반 2틱·약점 4틱·장갑 1틱). 연타로 늘어나도 한 번에 `max` 틱까지, 풀린 뒤 `gap` 틱은 다시 멈추지 않아 월드 보스가 계속 굳지 않는다. 멈춘 동안 헤엄치기는 기다린다.
    - **움찔:** 맞힌 사람 반대쪽으로 리그 전체가 밀리고(피해 ÷ `harpoon_base`의 제곱근 배) 맞은 쪽 반대로 몇 도 몸을 틀었다가, 멈춤이 풀리면 제자리로 미끄러져 돌아온다.
    - **화면:** 맞힌 사람만 흔들림(일반·약점·장갑 "땡" 작게, 공용 흔들림보다 셀 때만 그 사람 전역 값에 덮어씀), 모두에게 보스 빛 번쩍임. 3D로 맞은 자리(맞은 부위 히트박스 표면)에 섬광·별 모양 줄기·퍼지는 껍질·튀는 불꽃 (종류별 색·크기: 일반 흰빛, 약점 금빛 크게, 장갑 차가운 흰빛 가는 줄기, 큰 타격 테마색). 맞은 자리 슬롯 2개(112~123)를 번갈아 쓴다.
    - **콤보:** 콤보가 이어질수록 타격음 피치가 오른다 (`combo_pitch`). 랭크가 `combo_milestone_rank`(C) 이상으로 오르면 큰 소리와 그 사람 화면 가장자리가 랭크 색으로 번쩍인다 (보는 사람별 슬롯 125·126). 셰이더 HUD가 없는 사람은 액션바에 콤보 수(`boss.hit.combo`).
    - **피해 숫자:** 맞은 자리에 텍스트 디스플레이가 튀어나와 떠오르며 흐려지고 1초 뒤 지워진다 (맞힌 사람 크게, 같이 싸우는 사람은 작게, `boss.hit.number.*`). 저장되지 않는 엔티티이고 동시 `max`개를 넘으면 오래된 것부터, 전투가 끝나면 모두 지운다.
    - **훅 (다른 기능이 부를 것):** `HitFeedback.bigImpact(Location, power 0~1)` 큰 타격(큰 섬광·긴 멈춤·모두 흔들림·충격음), `HitFeedback.groggyStart()` 그로기 시작(큰 타격 + 강제 12틱 멈춤·크게 밀리며 고개 젖힘·포효 고리(소리 없음)·스태거 화면 번쩍임과 줌 펀치, 임팩트 프레임 옵션이 켜져 있으면 몇 틱 흑백 고대비 `ST_STAGGER`(124)·기절 소리). 그로기 동안의 자세·애니메이션은 부른 쪽이 맡는다. 접근: `e.fx.feedback`.
    - **설정:** 흔들림·번쩍임은 `/설정` "화면 흔들림·색수차", 스태거 흑백은 "임팩트 프레임"을 따른다. 소리는 `sounds.yml` `boss.hit_flesh`·`hit_armor`·`combo_rank`·`big_impact`·`stagger` (팩 소리가 없으면 바닐라 대체음).
  - **테마 예고·착탄 (추가 제안, `fx_boss_styles.glsl`):** 예고 `frost`(가장자리에서 서리가 번지고 얼음 금이 빛나며 눈발이 날림), `ink`(먹물이 소용돌이치며 바닥을 검게 덮음), `lava`(녹은 금이 빛나고 열기 아지랑이로 화면이 일렁이며 불티가 오름), `void`(성운이 소용돌이치고 별이 가운데로 빨려 들어감). 착탄 `shatter`(금이 번쩍이며 얼음 가시 왕관이 솟음, 3D), `ink`(먹물 얼룩이 천천히 걷힘), `erupt`(용암 기둥이 솟았다 떨어지고 빛나는 웅덩이가 식으며 불티가 튐, 3D), `nebula`(빛 고리가 가운데로 좁혀 들며 화면이 빨려 들었다가 별빛 고리로 터짐).
  - **단계 전환 파동 (추가 제안):** 걸기 성공(반격 시작)·체력 단계 진입·최후의 줄다리기 시작 때 보스 자리에 빛기둥이 서고 새 테마 색의 빛 벽이 경기장 전체로 굴러 나간다 (효과 표 한 칸, `I_SURGE`, 길이 balance.yml `boss.counter.stage_surge_seconds`). 분노 때 먹구름은 보스 테마 색을 띤다.
  - **빈사 (추가 제안):** 반격 단계에서 체력(진정 보스는 분노 게이지) 35% 아래면 보스 빛이 심장처럼 두 번씩 뛰고(낮을수록 빠름) 몸에서 테마 색 빛 알갱이가 피어오른다. 연출 세기 1이면 알갱이 수가 절반이다.
  - 난파선 수호 곰치·해구의 군주·녹빛 폭뢰어에도 셰이더 테마(`fx`)와 패턴별 `fx`를 붙였다.
  - **주의:** 셰이더는 문법 검사(glslang)만 했고 실제 클라이언트 화면은 확인하지 않았다. 효과 위치·세기는 게임에서 보며 조정해야 한다.
- **월드 보스 하늘 연출:** 75·50·25% 단계(`WorldBossProgressEvent`)마다 경기장 `boss.world.sky_radius` 안 플레이어에게 개인 비, 노을(50%)·밤(25%) 개인 시간, 피해 없는 번개 연출, 25%에는 초록 빛기둥을 보여 주고 월드 보스가 끝나면 되돌린다 (`encounter/WorldBossSky`, 연출 수치는 제안).

## 해저 유적 던전 (추가 제안)

기획 탭 4 "잠수 장비로 들어가는 단계별 방 구성 던전, 산소 관리 + 퍼즐 + 유적 어종, 상시 (일일 입장 제한)"와 스토리 6장 "가라앉은 왕관"(유적 = 가라앉은 옛 왕궁)을 따른다. 기획서에 던전 수치·방 구성이 없어 아래는 모두 제안이다.

- **던전 1개:** `dungeon/sunken_palace` 가라앉은 왕궁 (`content/dungeons/sunken_palace.yml`). 방 5개:

  | 순서 | 방 | 목표 |
  |---|---|---|
  | 1 | 무너진 회랑 | `explore`: 끝의 목표 지점까지 헤엄치기 |
  | 2 | 문양의 방 | `glyphs`: 문양 기둥 4개가 빛나는 순서를 보고 같은 순서로 누르기. 틀리면 누른 사람 산소 −15, 다시 보여 줌 |
  | 3 | 물살 회랑 | `rings`: 고리 5개를 순서대로 통과. 첫 고리부터 40초 |
  | 4 | 수호어의 뜰 | `guardians`: 가디언·드라운드 2차례 |
  | 5 | 가라앉은 왕좌 | `elite`: 유적의 파수꾼(엘더 가디언) 처치 뒤 보물 상자 열기 |

- **와우식 진행 (추가 제안):** 런마다 보스바 하나가 방 번호·지금 목표와 숫자(문양 3/6, 고리 2/5·남은 초, 웨이브·남은 적, 보스 체력·선체)·남은 시간·목숨을 보여 주고 진행만큼 찬다 (`dungeon/DungeonTracker`). 남은 적이 3마리 이하면 빛나고(벽 너머로 보임), 방을 벗어난 적은 나온 자리로 돌아간다. 고리 코스는 다음 고리까지 점선 안내.
- **보스 방 (`objective: boss`, 추가 제안):** 보스 엔진 보스전. 방은 아래가 물, 위가 공기인 홀이고 수면 높이 갑판 가운데에 경기장 표식(`arena`)이 있다 (harbor-tools `SunkenPalaceBosses`). 방에 들어서면 그 자리에서 `boss`(bosses/dungeon.yml, `arena.mode: dungeon`)를 런 파티로 연다 (역할 선택 준비 → 갑판으로 이동). 깨면 방 클리어(마지막 방이면 갑판 위 보물 상자), 전멸(선체 파괴·시간 초과·전원 이탈)하면 던전 목숨이 하나 줄고 10초 뒤 보스가 처음부터 다시 시작한다 (`dungeon/DungeonBosses`). 보스전 중 치명타는 보스 엔진이 받는다 (갑판 복귀). 던전이 끝나면 진행 중인 보스전도 끝낸다. `/harbor dungeon skip`은 보스전을 클리어로 끝낸다. 보스 처치 보상(보스 전리품·주간 횟수)은 보스 엔진 규칙 그대로 따로 받는다.
  - 왕궁 수문장 곰치(`boss/palace_gate_moray`, 수문장의 저수조): 난파선 수호 곰치 리그·패턴 바탕, 체력 1,800·선체 110.
  - 왕좌를 감은 대왕오징어(`boss/throne_kraken`, 가라앉은 왕좌의 대전당): 해구 대왕오징어 리그·패턴(촉수 끊기·먹물·심해 끌어당김, 55%·25% 단계) 바탕, 체력 2,600·선체 130.
  - 배치: 시작 → 퍼즐·코스·전투(섞임) → **첫 보스** → 갈림길 → **마지막 보스**. 7방, 제한 40분.
  - 방을 놓기 전에 그 자리를 공기로 비운다 (예전 방의 물이 남으면 바닐라 구조물 배치가 울타리·쇠창살을 물에 잠기게 해서 보스 홀 공기 층으로 물이 샜다). 공기 층에 있는 표식은 물 대신 공기로 바뀐다.
- **랜덤 던전 (추가 제안):** 입장할 때마다 방 구성이 바뀐다 (`layout`, 판마다 다른 시드).
  - **방 묶음:** 시작(무너진 회랑·잠긴 대계단) → 퍼즐(문양의 방·문장의 회랑)·코스(물살 회랑·솟구치는 수직굴)·전투(수호어의 뜰·익사한 근위대 막사)를 하나씩 섞은 순서 → **갈림길** → 가라앉은 왕좌. 한 판 6방, 같은 방은 한 판에 한 번만.
  - **갈림길:** 앞 방을 깨면 파티장에게 상자 창이 열린다 (`/던전 갈림길`로 다시 열기, 다른 사람은 보기만). 왕실 보물 창고(싸움 없음, 보상 +15%) 또는 파수꾼의 묘실(작은 파수꾼, 보상 +40%). 30초 안에 고르지 않으면 무작위. 고른 방을 그 자리에 짓고 문을 연다.
  - **보너스 상자:** 중간의 보물·정예 방 상자를 열면 그 방의 `bonus`만큼 클리어 보상이 늘어난다 (다음 방으로 넘어간 뒤에 열어도 됨).
  - **방 안 변화:** 문양 순서가 0~2번 길어짐(같은 문양 반복 가능, 연달아는 아님) · 고리 순서 정방향 50%·역방향 25%·섞임 25%(시간 +25%) · 전투 방 40%는 웨이브 +1, 몬스터 자리마다 30%는 다른 작은 몬스터 · 정예 체력 +0~25%.
  - **오늘의 변수:** 게임 날짜로 `affixes_per_day`(2)개를 골라 그날 모든 판에 같게 붙는다. 거센 물살(산소 1.5배)·칠흑(어둠)·복어 떼(15초마다 복어)·단단한 비늘(몬스터 체력 ×1.4)·빠른 조류(고리 시간 −25%)·흐려진 문양(+1, 벌칙 ×1.5)·보물 냄새(보상만). 변수마다 보상이 붙는다. 입장할 때와 `/던전 정보`에서 보인다.
  - **보상 배율:** 1 + 변수 보상 + 연 보너스 상자. 골드에 곱하고, 유적 어종 확률은 최대 2배까지 곱한다.
  - 구현: 순수 로직 `logic/DungeonPlan`(방 뽑기·오늘의 변수·보상 배율·긴 문양 순서, 테스트), 실행 `dungeon/DungeonPaths`(갈림길·보너스 상자·변수 효과)·`DungeonVariations`(방 안 변화). 방이 없는 묶음·첫 단계 갈림길·마지막 방에 상자 없음은 콘텐츠 검사에서 막는다. `layout`이 없는 던전은 예전처럼 `rooms` 순서 그대로다.
- **입장:**
  - 파티장이 `/던전 입장 sunken_palace`로 신청한다. 잿빛 해구 유적 제단(-3150, 450) 수평 48블록 안에서만 된다.
  - 심해 연구원 지호 대화 `가라앉은 왕궁으로 잠수한다`(대화 액션 `dungeon:enter`)는 위치를 보지 않는다.
  - 조건:
    - 파티 1~4명. 파티가 없으면 혼자 들어간다.
    - 모두 잠수 헬멧을 갖고 있어야 한다.
    - 보스전·다른 던전 중이 아니어야 한다.
    - 하루 2번(게임 일자). 실패해도 차감되고, 운영진 종료·서버 이상 종료는 돌려준다. Season `weekly_counter`에 `dungeon:<이름>:day:<날짜>` 키로 센다.
- **진행 서버:** 신청한 서버의 던전 월드(`harbor_dungeon`, 빈 심해 월드, 처음 쓸 때 만든다)에서 연다.
  - 한 서버에서 칸 4개(동시 4파티)를 쓴다.
  - 칸마다 방 구조물을 다시 놓으므로 매번 새 상태로 시작한다.
  - 인스턴스 서버 배정(`instance_servers.dungeon`)은 아직 없다.
- **산소:**
  - 던전에서는 수중 호흡 효과로 바닐라 공기를 끄고, 던전 산소 게이지를 쓴다 (최대 90초, World 잿빛 해구 산소와 같은 규칙).
  - 물속에서 초당 1씩 줄고, 잠수 헬멧을 안 쓰면 2배로 준다.
  - 천장에 매달린 공기 종(air 표식)이나 물 밖에서 회복한다.
  - 0이 되면 초당 피해를 입는다.
- **목숨:**
  - 죽는 대신 방 입구에서 체력·산소를 채우고 다시 시작하며, 파티 공용 목숨(3)이 하나 준다.
  - 목숨 0, 제한 시간(25분) 초과, 모두 나가면 실패다.
- **보상 (클리어, 사람마다):**
  - 골드 1,000~1,500. 원장 사유 `DUNGEON_REWARD`, 참조 `dungeon:<진행 ID>`.
  - 아이템 (심해 수정, 보스 비늘, 보물 지도 30%).
  - 유적 어종 (잿빛 도미 100%, 투구 물고기 35%, 유적 수호어 15%, 왕실 근위 갑주어 8%).
  - 아이템·어종은 보스 보상과 같은 미지급 보상(`boss_reward_pending`, kind `dungeon`)으로 넣어 가방이 차면 `/보스 보상`으로 받는다.
  - 영구 플래그 `dungeon_clear/<이름>`.
  - 시즌 기록 `/던전 기록`.
- **이벤트:** `DungeonEndEvent`(CLEARED·FAILED·ABORTED, 보상 전에 메인 스레드).
- **방 구조물:** `content/structures/dungeon/sunken_palace/*.nbt` (바닐라 구조물 파일).
  - `./gradlew dungeonStructures`(harbor-tools `DungeonStructures`·`SunkenPalace`)로 다시 만든다.
  - 프리즈머린·석재 벽돌·바다 랜턴·켈프·무너진 기둥을 코드로 직접 배치한다 (무작위 없음).
  - 구조물 안의 DATA 구조물 블록이 방 표식이다:

    | 표식 | 뜻 |
    |---|---|
    | `spawn [yaw]` | 시작·부활 지점 |
    | `air` | 공기 주머니 |
    | `gate` | 출구 문 (클리어 때 열림) |
    | `goal` | 탐색 목표 |
    | `glyph <n>` | 문양 기둥 |
    | `ring <n>` | 고리 중심 |
    | `mob <종류>` | 몹 (`guardian`·`drowned`·`pufferfish`·`elder_guardian`) |
    | `elite <종류>` | 정예 |
    | `chest [방향]` | 보물 상자 |

  - 게임 안에서 고친 방을 구조물 블록으로 저장해 파일을 바꿔도 된다. 그러면 생성기를 다시 돌리지 않는다 (`DungeonStructuresTest`가 생성기 결과와 같은지 검사하니 그때는 그 방을 생성기에서 빼야 한다).
- **확인 안 됨:** 실제 서버에서 구조물 배치·표식 읽기·몹 행동은 아직 돌려 보지 않았다.

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/보스 정보 <보스>` | `harbor.boss` | 보스 정보 |
| `/보스 기록 <보스> [전체]` | `harbor.boss` | 최단 기록 (이번 시즌 / 전체) |
| `/보스 보상` | `harbor.boss` | 받지 못한 보상 받기 |
| `/보스 입장 <보스>` | `harbor.boss` | 인스턴스 보스 입장 신청 |
| `/보스 역할 <역할>` | `harbor.boss` | 내 역할 고르기 |
| `/파티 만들기` · `수락` · `나가기` · `해산` | `harbor.party` | 파티 만들기·초대 수락·나가기·해산 |
| `/파티 초대 <플레이어>` · `추방 <플레이어>` · `위임 <플레이어>` | `harbor.party` | 초대·추방·파티장 넘기기 |
| `/파티 역할 <역할> [플레이어]` | `harbor.party` | 내 역할 또는 파티원 역할 지정 |
| `/던전 입장 <던전>` | `harbor.dungeon` | 파티와 던전 입장 (파티장, 입구 근처. `harbor.dungeon.anywhere`면 어디서나) |
| `/던전 나가기` | `harbor.dungeon` | 던전에서 나가기 (입장 횟수는 돌려받지 못함) |
| `/던전 갈림길` | `harbor.dungeon` | 갈림길 선택 창 다시 열기 (파티장이 고르고, 다른 사람은 보기만) |
| `/던전 정보 <던전>` · `/던전 기록 <던전>` | `harbor.dungeon` | 던전 정보·오늘 남은 횟수·오늘의 변수, 이번 시즌 최고 기록 |

## 관리자 명령

`/harbor boss …`는 `harbor.admin.boss`와 아래 하위 권한이 필요하다.

| 명령 | 권한 | 설명 |
|---|---|---|
| `/harbor boss start <보스> [플레이어]` | `harbor.admin.boss.start` | 보스전 시작 |
| `/harbor boss end <조우> clear\|fail\|abort` | `harbor.admin.boss.end` | 조우 강제 종료 |
| `/harbor boss world start <보스>` · `resume` · `stop` · `status` | `harbor.admin.boss.world` | 월드 보스 시작·이어 하기·중지·상태 |
| `/harbor boss pending <플레이어> [redeliver]` | `harbor.admin.boss.pending` | 받지 못한 보상 보기·다시 보내기 |
| `/harbor boss debug <조우>` · `/harbor boss list` | `harbor.admin.boss.debug` | 조우 상태(두 번째 줄에 그 조우의 메인 스레드 틱 비용: 이동 평균·최근 10초 최대, 기준 0.5ms), 진행 중 조우 목록 |

`/harbor dungeon …`는 `harbor.admin.dungeon`과 아래 하위 권한이 필요하다.

| 명령 | 권한 | 설명 |
|---|---|---|
| `/harbor dungeon start <던전> [플레이어]` | `harbor.admin.dungeon.start` | 위치·준비물·일일 횟수 검사 없이 그 사람의 파티로 시작 |
| `/harbor dungeon end all\|<플레이어>` | `harbor.admin.dungeon.end` | 던전 종료 (입장 횟수 환급) |
| `/harbor dungeon skip` | `harbor.admin.dungeon.skip` | 내가 있는 던전의 지금 방 클리어 (테스트) |
| `/harbor dungeon list` | `harbor.admin.dungeon.list` | 진행 중인 던전 |
| `/harbor dungeon build <던전>` | `harbor.admin.dungeon.build` | 미리보기 칸(칸 번호 = `dungeon.cells`)에 방을 놓고 첫 방으로 이동 (구조물·표식 확인). 이 권한이 있으면 던전 월드 블록도 고칠 수 있다 |

## 콘텐츠 파일

`bosses/intro.yml` · `sea.yml` · `raid.yml` · `world.yml`

| 필드 | 내용 |
|---|---|
| `id` `name` `type` `goal` `region` | 기본 정보 (`goal: capture` 등) |
| `arena` | `mode`(field·instance·world) `world` `slots`(`center` `radius`) `deck`(`spawn` `boss` `wheel` `repair`) `structure`(`file` `origin`: 전투 동안만 놓이는 전장) |
| `party` | `min` `max` `base` |
| `hp` | `base` (인원 보정은 유형 표) |
| `rig` · `parts` | 보스 리그와 부위 (`bone` `weakpoint` `armor`) |
| `hull` | 선체 `max` `repair_per_action` |
| `phases` | `id`(hook·counter·final_tug) `patterns` `hook_seconds` `weak_interval` `weak_seconds` `enter`(`hp_below`) `stages`(counter만, 체력 큰 순: `hp_below` `patterns` `remove` `pattern_gap` `weak_interval` `pause` `message` `enraged` `fx`) `assist`(hook만, 추가 제안: `credit_seconds`, `snag`{`interval` `window` `tension` `gauge` `clicks` `distance` `max` `block` `animation`}, `harpoon`{`gauge` `cooldown`}, `pull`{`interval` `window` `relief` `jolt` `gauge`}. 비운 값은 balance, `interval: 0`이면 그 일만 끔) |
| `patterns` | `id` `name` `animation` `telegraph`(`shape` `size` `length` `angle` `inner` `ticks` `at`) `effect`(`hull_damage` `knockback` `debuff` `tension`) `cooldown` `weight` `charge` `repeat`(`count` `interval`) `expose_weak`(초) `counter`(`by`: captain_dodge·anchors_hold·harpoon_weak, `groggy`(초) `hits` `hold` `message`) `fx`(`telegraph`: danger·mud·water·slash·storm·frost·ink·lava·void, `impact`: none·shock·mud·wave·slash·bolt·shatter·ink·erupt·nebula, `color` "#rrggbb", `impact_seconds`) |
| `fx` | 보스 셰이더 테마: `primary`(보스 빛) `secondary` `warning`(기본 예고 색) `mist` `aura` `grade`(화면 색보정 0~1) |
| `fish` | 보스 어종 (`fish/boss.yml`) |
| `loot` | `gold`(`min` `max`) `drops`(`item` `chance` `count` `pity`) `top_bonus` `participation` `pity_after` `title` `cosmetics`(`cosmetic` `chance`, 추가 제안: Shop 치장) |

보스 리그는 `rigs/boss/*.yml`에 있다. 모두 어종 모델 부품(`harbor:fish/<어종>/<부위>`)과 어종 리그 동작을 옮기고 보스 동작만 더한 것이고, 크기는 보스 정의의 `rig_scale`로 맞춘다. 리그의 뼈 이름과 부위가 맞는지 검사한다.

`dungeons/*.yml` (해저 유적 던전, 추가 제안)

| 필드 | 내용 |
|---|---|
| `id` `name` `region` `world` | 기본 정보 (`world`: 던전 월드 이름, 기본 `harbor_dungeon`) |
| `entry` | `/던전 입장` 위치 `world` `x` `y` `z` `radius`(수평 거리). 없으면 어디서나 |
| `party` · `daily` · `time_limit` · `lives` | 인원 `min` `max`, 하루 입장 횟수, 제한 시간(초), 파티 공용 목숨 |
| `requires` | `items`(갖고 있어야 하는 아이템) `flags`(플레이어 플래그) |
| `rooms` | `id` `name` `structure`(content/structures/ 아래 경로, 확장자 없이) `objective`(explore·glyphs·rings·guardians·elite·treasure, elite·treasure는 마지막 방만이고 마지막 방은 둘 중 하나) `seconds`(rings) `waves`(guardians) `elite`(`hp` `per_player` `add_interval` `max_adds`) |
| `loot` | `gold`(`min` `max`) `drops`(`item` `chance` `count`) `fish`(`fish` `chance`) |

## 설정 값

`balance.yml` `dungeon` (해저 유적 던전, 모두 제안값): `cells`(서버당 동시 던전) `cell_spacing` `base_y` `start_delay_seconds` `leave_keep_seconds`(접속이 끊긴 사람 자리 유지) `end_return_seconds` `gate_block` `goal_radius` `oxygen.*`(`max_s` `no_helmet_mult` `recover` `damage` `pocket_radius` `warn_ratio` `helmet_item`) `glyph.*`(`reveal_ticks` `gap_ticks` `penalty_oxygen` `retry_seconds` `idle_block` `lit_block`) `ring.radius` `mob.*`(`hp_per_player` `wave_gap_seconds`). `local_fallback`은 지금 읽기만 하고 쓰지 않는다 (인스턴스 서버 배정을 넣을 때 쓸 자리).

`balance.yml` `boss`:

| 키 | 내용 |
|---|---|
| `types` | 유형별 `per_player_rate` `time_limit` `weekly` `gold` `telegraph_ticks` `pattern_gap_ticks` `anchors_min` `tension_mult` |
| `latency` | 핑 보정 |
| `prepare_seconds` · `intro_seconds` | 대기·등장 연출 |
| `hook` · `anchor` · `counter` | 걸기 게이지, 앵커 텐션 안전 구간·감기 피해, 약점 노출 주기 |
| `move` | 보스 이동 반경·속도·갑판 최소 거리·멈춤 시간 |
| `damage` | 부위 배율, 작살 피해·찌르기 |
| `qte` | `rounds` `inputs` `window_seconds` `pass` `win` `lose` `recover` |
| `contribution` | 가중치, 상위 비율, 무보상 기준, 보급관 버프 시간 |
| `loot` | 주간 초과 골드 비율, 보급관 보너스, 보스 어종 품질 보너스 |
| `leave` | 이탈 자리 유지, 전원 이탈 실패, 낙수 복귀 |
| `limits` | 동시 조우 상한 (`field` 6, `instance` 4) |
| `party.invite_seconds` · `items.repair_kit` | 초대 유효 시간, 정비사 수리 키트 |
| `scripted_cooldown_seconds` | `boss:start` 대화 소환 뒤 같은 파티장 재시작 대기 (보스에 `summon`이 없을 때) |
| `support` | 응급 붕대 `bandage_heal` `bandage_cooldown_seconds`, 구조 신호탄 `flare_radius` `flare_seconds` `flare_cooldown_seconds` (제안값) |
| `world` | 월드 보스 `min_participants` `active_seconds` `radius` `sky_radius` `max_anchors` `resume_minutes` `climax_boss` 등 |
| `instance` | 경기장 칸 수·간격, 배정·도착 대기, 재접속 TTL |
| `hud` | 셰이더 HUD 콤보 `combo_seconds`, 랭크 기준 `rank_hits` (제안값) |
| `feel` | 작살 타격감: `hit_stop_ticks`(종류별·`max`·`gap`), `flinch_blocks`, `flinch_degrees`, `flinch_return_ticks`, `shake`, `combo_pitch`, `combo_milestone_rank`, `numbers` (제안값) |

## 다른 모듈과의 연결

- **제공 서비스:** `BossService`(`weeklyRewards`: 플레이어·보스별 이번 주 보상 횟수 사용·남음·제한, 비동기), `BossRecordService`, `WorldBossService`, Core `PartyService` 구현(`PartyActions`: `/파티`와 API가 같은 규칙·알림을 쓴다)

- **이벤트:** `BossEncounterStartEvent`, `BossEncounterEndEvent`, `BossPhaseChangeEvent`, `WorldBossProgressEvent`, `DungeonEndEvent`
- **쓰는 것:** Fishing(텐션 세션, 보스 어종 포획), Season(주간 제한, 명예의 전당 제출, 칭호), Core 리그(보스·부위 판정)
- **선택 의존:** Npc(대화 액션 `boss:enter`·`boss:start`·`dungeon:enter`, 첫 처치·월드 보스 평판), Shop(보스전 중 펫 숨김, 치장 전리품 지급 `CosmeticService.grant`. Shop이 Boss 이벤트를 듣기 때문에 Shop이 뒤에 켜진다)
- **Quest:** 보스 목표, 클라이맥스 시작 플래그
- **원장 사유:** `BOSS_REWARD`, `DUNGEON_REWARD`

## 주의 사항

- 해저 유적 던전은 방 5개짜리 하나만 있다(docs 위 던전 섹션). Phase 3 네 보스의 테마 곡은 Suno로 만든 곡을 lobby 팩 `sounds/music/boss_<보스>.ogg`(Vorbis q2, 44.1kHz 스테레오, 태그 ARTIST·AUTHOR=CreeperHarbor와 pack.png 앨범 이미지)에 두고 `boss.<보스>` 이벤트(sounds.json·sounds.yml)로 `presentation.music`에 연결했다. 곡 파일은 저장소가 아니라 lobby 팩 폴더에만 있다.
- 네더(용암 호수)·엔드(공허의 바다) 경기장 좌표는 맵이 없어 제안값이다. 용암 위 갑판에서 떨어지면 용암에 빠진다: 실제 맵에서 갑판·경계를 확인해야 한다.
- Interaction 히트박스 크기(부위 판정)는 실제 서버에서 확인하지 않았다.
- 유형 표는 기획 문서 값이고, 나머지 수치와 경기장 좌표는 제안값이다.

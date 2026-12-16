# Harbor-Fishing

낚시의 핵심. 캐스팅 판정, 미니게임, 크기·품질, 미끼·내구도, 잡템, 신화 이벤트, 그림자 연출, 통발, 요리 버프, 매크로 방지를 맡는다. 다른 모듈은 `FishingService`·`TrapService`와 이벤트로 결과를 받는다.

## 주요 기능

- **캐스팅과 입질:** 지역(`regions.yml`) 안 물에 던지면 15~35초 뒤 입질이 온다. 미끼가 없으면 대기가 1.2배다. 입질 창은 20틱이고 핑이 높으면 보정된다.
- **어종 판정:** 지역·시간·날씨·달·세부 구역·미끼·직업 단계·특수 조건(`extra`)을 만족하는 어종 중에서 등급 가중치로 고른다.
  - 특수 조건 `extra` (추가 제안): `player_flag`(플레이어 플래그), `world_flag`(서버 플래그), `equipment_tag`(입은 갑옷 재질: gold·iron·diamond 등, 한 부위 이상). 황금 탐욕어 = 금 장비, 기억 잉어 = `story/ch7_done`, 용비늘어 = `boss_clear/void_nebula`. 조건이 있는 어종은 통발에서 나오지 않는다.
  - 어종 `tags` (추가 제안): `sea`(항구·산호·협만·해구), `fresh`(늪지), `carnivore`(육식), `toothy`(이빨 있음). 미끼·부품의 조건부 보정 대상이다.
  - 기본 가중치: 일반 60 · 고급 25 · 희귀 10 · 영웅 4. 그 지역에 없는 등급은 빼고 다시 100%로 맞춘다.
  - 희귀 이상 보정 합계는 +60%가 상한이다.
  - **전설:** 기본 0.4%. 천장(pity) 카운터가 150회를 넘으면 회당 +0.02%씩 올라 최대 2.5%.
  - **신화:** 해상 이벤트 중에만 나온다 (캐스팅당 1%, 이벤트당 서버 마릿수 상한).
- **미니게임:** Shift를 누르고 있으면 감기, 떼면 풀기다. 텐션 막대를 안전 구간에 두고 물고기 체력을 깎는다.
  - 물고기가 ◀◀/▶▶ 쪽으로 도망치면 A/D를 같은 쪽으로 누르고 있어야 제 속도로 감긴다.
  - 등급이 높을수록 체력·텐션 상승·패턴 수가 늘어난다. 패턴은 돌진·잠수·점프·지침이다.
  - 텐션이 85%를 넘으면 화면 가장자리 경고가 뜬다. 줄 강도 1당 텐션 한계가 +8%다.
- **크기와 품질:** 크기는 어종의 `size_cm` 범위에서 정한다. 품질 ★1~★5는 백분위 경계(★2 40%, ★3 70%, ★4 90%, ★5 98%)로 정하고, 직업 단계 상한을 넘으면 깎인다. 상한 때문에 깎이면 "놓친 대어" 안내가 나오고 횟수를 센다. 횟수는 `fishing_state.missed_big`(시즌별)에 저장돼 재접속·서버 이동 뒤에도 남고, 길드 마스터·전직 퀘스트 쪽은 `FishingService.missedBigCount`로 읽고 `resetMissedBig`로 지운다.
- **조건부 미끼·부품 보정:** 아이템 stats에 `weight_bonus.<조건>[+<조건>]`을 두면 조건이 모두 맞는 어종의 가중치가 `1 + 값`배가 된다. 조건은 어종 tags, 시간대(dawn·day·dusk·night), 지역 이름(frost_fjord 등)이다. 같은 값이 희귀·영웅 등급에도 "그 등급 후보 중 맞는 어종의 가중치 비율 × 값"만큼 붙는다 (미끼 범주, +60% 상한 안). 그래서 지역 전체에 맞는 보정(얼음 벌레의 협만 +15%)은 희귀 이상 +15%와 같다.
  - 밀가루 떡밥 `fresh` +10%, 새우 미끼 `sea` +10%, 야광 미끼 `night` +15%, 얼음 벌레 `frost_fjord` +15%, 반짝이 루어 `carnivore+day` +15%.
  - `<스탯>.<조건>`은 조건이 맞을 때만 더한다 (야광 찌 `bite_wait.night` −10%: 밤 낚시 입질 대기).
- **미끼:** 왼손에 든 미끼를 먼저 쓰고, 없으면 `/미끼`로 고른 종류를 인벤토리에서 하나씩 쓴다 (아이템은 인벤토리에 그대로 있다. 선택은 플레이어 플래그 `fishing/bait`). 던질 때 액션바에 쓰는 미끼·루어 남은 횟수를, 미끼가 없으면 입질 대기 벌칙과 `/미끼` 안내를 띄운다. 미끼 아이템 설명에는 `stats` 효과 줄(`item.stat.*` 문구)이 자동으로 붙는다.
- **미끼 소모:** 챔질 순간 1개를 쓴다 (성공·실패 모두). `bait_save_chance`(미끼 절약)는 챔질 순간 판정하고, 걸리면 결과와 상관없이 그 미끼를 쓰지 않는다 (액션바 안내). 전설의 미끼는 전설 어종을 실제로 낚았을 때만 쓴다. 강제 이동(ABORTED)은 챔질 때 쓴 미끼만 돌려준다.
- **장비 내구도:** 루어 사용 횟수, 낚싯대 내구도가 있다. 망가지기 직전이면 수리를 안내한다. 미끼를 바꾸면 걸린 물고기가 달아난다.
- **낚싯대 부품:** `/낚싯대`로 손에 든 낚싯대에 낚싯줄·찌·릴(items의 type: line·float·reel)을 자리마다 하나씩 단다. 단 부품은 낚싯대 PDC에 아이템 ID로 저장되고, 떼면 아이템으로 돌려받는다 (다른 부품을 달면 원래 부품을 돌려받음). 낚싯대 설명에 단 부품·인챈트가 붙는다. 판정·미니게임의 장비 스탯 = 낚싯대 stats + 단 부품 stats + 인챈트 + 미끼 stats. 낚시 중에는 바꿀 수 없다.
  - 이빨 있는 어종(`toothy`)이 걸리면 줄 강도가 `fishing/rod.yml` `toothy_line_penalty`(2, 제안값)만큼 약해진다. `bite_proof` 스탯이 있는 줄(강철 와이어 줄)을 달면 벌칙이 없다.
- **낚싯대 전용 인챈트:** '조류 읽기'(입질 대기 −5/−10/−15%)·'단단한 매듭'(줄 강도 +1/+2/+3), 단계 값은 제안값. 낚시용품점 NPC 대화의 "낚싯대 인챈트"(대화 액션 `fishing:enchant`, Harbor-Npc가 있을 때)로만 손에 든 낚싯대에 부여한다. 가격 I 1,500 / II 4,000 / III 8,000G, 높은 단계를 바로 살 수 있고 이미 가진 단계가 있으면 차액만 낸다. 결제는 원장 `ROD_ENCHANT`이고, 결제 사이에 낚싯대가 사라지면 같은 사유로 돌려준다. 새 낚싯대는 인챈트 없이 시작한다 (바닐라 인챈트가 아니라 낚싯대 PDC 값).
- **잡템:** 낚시 중 함께 건지는 아이템 (`fishing/junk.yml`).
- **포획 연출:** 등급별 프리셋(`fishing/presets.yml`)으로 입질·포획 때 화면 어둡게·타이틀·흔들림·빛기둥(등급 색)·폭죽·결과 Dialog·주변 알림·퍼덕임을 낸다. 대기 중에는 등급에 맞는 물고기 그림자를 던진 사람에게만 보여 준다 (어종 리그가 없으면 그림자 리그).
  - 캐스팅: 날아가는 찌를 따라 낚싯줄 궤적(dust), 착수 물보라. 챔질 순간 손 스윙(26.3 swing 애니메이션, `hook_swing`).
  - 대기: 전설 이상은 찌 주변이 어두워지고 낮은 진동음이 2초마다 난다 (`wait`, 본인만).
  - 입질: 찌 위에 등급 색 "!" Text Display가 입질 창 동안 뜬다 (본인만, `mark`·`mark_color`). 단계에 `camera_overlay`가 있으면 본인 화면에만 카메라 오버레이(실제 투구는 그대로 두고 그 플레이어에게만 머리 아이템을 보냄)가 `effect_ticks` 동안 걸린다. 예전 `post_effect`(`harbor:legend_bite`, 어느 팩에도 없었음)는 쓰지 않고 그 모습을 공용 셰이더가 그린다 (아래 "셰이더 연출").
  - 챔질 스윙 길이는 낚싯대 아이템 스탯 `swing_ticks`가 있으면 그 값 (무거운 낚싯대일수록 길게).
  - 파이팅: 텐션을 `rod_bend_steps` 단계로 나눠 손에 든 낚싯대의 custom_model_data float 0(0~1)에 넣는다. 리소스팩 낚싯대 모델이 range_dispatch로 휘는 모델을 고른다. 끝나면 원래 값으로 되돌린다 (Boss 텐션 세션도 같음).
  - 측정(`measure`): 일반~고급 액션바, 희귀~영웅 타이틀, 전설~신화는 계측 숫자가 공중에 올라가며 세어진 뒤 타이틀 (주변 16블록에도 보임). 결과 Dialog는 측정이 끝난 뒤 뜬다.
  - 결과 카드: 크기·★·첫 포획, 전설 이상 첫 포획은 어종 설명(`lore`)까지 보여 주고 "도감 보기(/도감) / 자랑하기(이 서버 전체 채팅, 30초 쿨다운) / 닫기" 버튼이 있다.
  - 어종 아이템에는 custom_model_data float 0 = 어종 크기 범위 안 비율(0~1), float 1 = ★ 수가 들어간다 (Core `createFish`). 큰 개체를 더 크게 그리는 리소스팩 모델용.
- **셰이더 연출 (추가 제안):** 연출 강도 1 이상이고 `/설정`의 "낚시 연출"을 켠 사람은 Core 공용 셰이더(`harbor:fx`, `fx_fishing.glsl`)로 낚시 전 과정을 본다. 연출 강도 0이면 지금까지의 파티클·효과를 그대로 보고, 셰이더를 보는 사람에게는 셰이더가 대신하는 파티클(착수 물보라, 입질 파티클, 포획 파티클·빛기둥, 전설 대기 먹물)을 보내지 않는다.
  - 캐스팅: 찌가 떨어진 자리에 작은 물 왕관(물방울이 튀었다 떨어짐)과 물결 고리. 기다리는 동안 찌 둘레에 잔잔한 고리가 천천히 번지고, 물고기 그림자(부드러운 몸통 + 꼬리, 뒤로 V자 물살)가 수면 아래에서 다가온다. 그림자 색 테두리는 그림자 감별 스킬(`feature_shadow_grade`)이 있고 등급에 `glow`가 있을 때만. 전설 이상은 찌 주변 물이 보랏빛으로 깊어진다.
  - 입질: 찌에서 등급 색 물 왕관 + 가운데 물기둥, 충격파, 빠른 고리, 찌 아래에서 등급 색 빛이 맥박친다. 화면 가장자리가 등급 색으로 번쩍인다. `bite.flags`에 `sky`가 있으면(전설·신화) 하늘이 폭풍 구름 낀 밤처럼 어두워지고(먼 번개 깜빡임) 세상이 차갑게 가라앉으며, 찌에서 물결 왜곡이 화면과 수면으로 퍼진다. 파이트가 끝날 때까지 유지되고, 셰이더를 보는 사람에게는 darkness 효과 대신 이것이 나간다. `impact`가 있으면 챔질 순간 임팩트 프레임(흑백 + 집중선, 연출 강도 2만).
  - 파이트: 낚싯대 끝에서 물고기까지 팽팽한 낚싯줄이 그려진다 (느슨하면 처지고, 한계에 가까우면 빨갛게 떨림, 감는 동안 빛 구슬이 따라 올라옴). 물고기 자리에 거품·고리가 일고 패턴마다 모양이 바뀐다 (돌진 = 긴 물살, 잠수 = 소용돌이와 어두운 눈, 휴식 = 잔잔, 패턴 직전 등급 색으로 부풂). 점프에는 머리 방향으로 물보라가 튄다 (주변 사람도). 텐션이 0.6을 넘으면 화면 가장자리에서 핏줄 같은 붉은 압박이 심장 박동처럼 조여 오고 화면이 숨 쉬듯 당겨지며, 0.9 넘어서는 떨린다. 경고 구간 진입 때 붉은 번쩍임 (월드보더 경고 대신).
  - HUD: 파이트 중 텐션·안전 구간·진행도·상태·등급 색·경고 시각·위험 구간 시작(`warn_tension`)을 HUD 블록(`FxShared.H_FISH_*`, 위젯 `W_FISHING`)에 채우고, 이 사람에게는 액션바 텐션 게이지를 보내지 않는다 (Boss 텐션 세션도 같음). 게이지와 결과 카드는 `/설정`의 "셰이더 UI"를 따르고(끄면 액션바 게이지), 낚시 블록·효과는 "낚시 연출"을 따른다(끄면 파티클·darkness·월드보더 경고). 포획하면 결과 카드(`H_CARD_*`: 종류 1 = 포획, 값 = 크기 mm, 등급 비트 0-3·★ 4-7·첫 포획 8, 등급 색, 시작 시각, 위젯 `W_CARD`)를 `shader.card_ticks` 동안 채운다. 그리는 것은 HUD 셰이더(`fx_hud.glsl`) 몫이다: 게이지는 픽셀 아트 스프라이트(`textures/effect/fx_fishing_ui.png`, 최근접 샘플링)를 바닐라 자동 GUI 배율로 그린다 (핫바처럼 가운데, 액션바 바로 위: 물고기 바늘이 올라간 텐션 막대·안전 구간(초록)·위험 구간(빨강, 바늘이 들어가면 깜박임), 그 아래 진행도 막대와 %, `SHIFT REEL IN` 안내). 패턴 예고 화살표(`<<`/`>>`)는 막대 양옆에 그대로 그린다. 상태 비트: 감기 0, 패턴 예고 1, 방향 2-3(0 가운데·1 왼쪽·2 오른쪽), 패턴 4-7(1 돌진·2 잠수·3 점프·4 휴식), 등급 8-11, 방향 맞춤 12.
  - 포획: 물고기가 나온 물에서 물 왕관. `pillar`면 등급 색 빛기둥과 점광원, 희귀 이상은 반짝임 폭발과 충격파, `streaks`면 빛줄기 폭발, `halo`면 빛의 장막이 올라가며 고리가 떠오르고 수면에 눈금 원이 돈다 (`rainbow`면 무지개색, 신화). `impact`면 임팩트 프레임 (전설·신화). 측정이 타이틀·계측(`measure: title/tape`)이면 눈앞에 등급 색 자가 물고기 길이만큼 눈금을 그으며 뻗고 끝에서 번쩍인다.
  - 수치: `presets.yml` `shader`(`card_ticks` 결과 카드 시간, `shadow_length` 그림자 길이 = `shadow_scale` × 이 값, `view_radius` 다른 사람의 착수·입질·포획 효과가 보이는 거리). 슬롯·종류 번호는 `present/FishingFx.java`와 `fx_fishing.glsl`이 같아야 한다 (테스트가 검사).
- **전설·신화 전체 공지:** 전설·신화를 낚으면 서버 전체에 알린다.
- **통발:** 지역의 통발 구역 부표 자리에 설치한다.
  - 통발은 블록이 아니라 주인에게만 보이는 외형(통발 아이템 ItemDisplay + 클릭용 Interaction)이다 ('17-1' 3.4). 그래서 한 부표 자리에 여러 사람이 각자 하나씩 둘 수 있다 (DB 유니크 키 `season, world, x, z, owner`, 마이그레이션 V5). 외형은 저장하지 않는 엔티티라 주인이 그 서버에 접속해 있고 청크가 로드돼 있을 때만 생기고, 접속·청크 로드 때 DB 행으로 다시 만든다. 외형을 우클릭하면 통발 화면이 열린다.
  - 예전 방식(실제 배럴 블록 + 저장되는 ItemDisplay)으로 놓인 통발은 청크가 로드될 때 블록과 표시를 걷어 내고 새 외형으로 보인다 (DB 행은 그대로).
  - 미끼를 넣어 두면 8시간 주기로 물고기가 들어온다 (주기 2회까지 쌓임).
  - 설치 개수 기본 2개, 생산 계열 2·3차에 +1씩 최대 4개.
  - 슬롯 확장은 슬롯당 2,000G × 통발 단계이고, 통발당 3칸까지다.
  - 하루 수익 상한: 계정의 모든 통발 24시간 산출 가치 합이 "주인이 해금한 가장 높은 지역"의 수동 낚시 시간당 골드(`trap.hourly_gold`) × 40%(생산 2차 50%, 3차 60%)를 넘으면 더 산출하지 않는다. 해금 = World가 첫 방문 때 거는 플레이어 플래그 `visited/<지역>` (Core FlagService로 읽음). 통발을 둔 지역은 하한으로만 쓴다 (World가 없을 때 대비).
  - 7일 동안 손대지 않으면 자동 회수한다. 심해 통발은 생산 캡스톤 "심해 통발"이 있어야 쓴다.
- **요리 버프:** 요리를 먹으면 일정 시간 효과가 이어진다. 요리 효과는 하나만 유지되고, 새로 먹으면 바뀐다. 연회 요리(생산 3차 `feast_share`)는 16블록 안 파티원과 함께 받는다. 2랭크면 공유 버프 지속이 `food.feast_share_bonus`(+50%)만큼 늘어난다.
- **매크로 방지:** 신호별 의심 점수(제안값)를 더해 60 이상이면 확인 상자 창(30초)을 띄운다: 창 제목이 물고기 하나를 이름으로 부르고(예: "복어를 고르세요", 클라이언트 언어의 아이템 이름), 상자 27칸 중 무작위 자리에 그 물고기·다른 물고기 3종·비슷한 바다 물건 5개가 이름 없이("?") 놓여 그림으로 골라야 한다. 창을 닫았으면 다시 던질 때 다시 열린다. 점수는 10분마다 5씩 줄고, 통과하면 0이 된다. 통과하지 못하면 5분 동안 낚시를 막고 `fishing_flags`에 남긴다.

  | 신호 (`/harbor fishing macro`의 이유 키) | 점수 |
  |---|---|
  | 최근 30회 캐스팅 간격 표준편차 150ms 미만 (`cast_interval`) | +25 |
  | 20회 이상 시선 각도가 소수점까지 같음 (`same_look`) | +25 |
  | 입질 반응 120ms 미만이 10회 이상 (`fast_reaction`) | +20 |
  | 미니게임 감기·풀기 전환 간격(틱)이 최근 20회 이상에서 두 가지 값 이하로 일정 (`reel_rhythm`) | +20 |
  | 3시간 이상 이동(위치 변경)·채팅 없이 낚시 (`no_activity`) | +10 |

  하루(`fishing.daily_zone` 기준)에 확인 실패가 3회 이상이면 모든 서버의 `harbor.admin.alerts` 권한자에게 알림(`fishing.macro.admin_alert`, Redis `harbor:fishing_alert`)을 보낸다. 자동 제재는 없다.
- **해상 이벤트 효과:** World가 일정을 돌리는 이벤트(유령선·물고기 대이동·첫 물고기의 귀환 등) 동안 신화 어종 출현과 어종 가중치 배율을 적용한다.

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/낚시 설정` | (없음) | 방향 입력(A·D 이동 키 ↔ 시점 회전), 포획 결과 화면 켬/끔(영웅 이상), 연출 강도(최소·보통·최대). 연출 강도는 Core `/설정`(그래픽 설정)과 같은 값이고, 셰이더 항목별 켜기/끄기는 `/설정`에 있다 (docs/core.md "그래픽 설정") |
| `/낚시 요약` | (없음) | 오늘의 어획: 낚은 마릿수·최고 등급·최대어·물고기 판매 수익 (날짜 기준 `fishing.daily_zone`, 서버를 옮겨도 이어짐. 수익은 Economy가 등록한 `FishEarnings`로 원장의 FISH_SELL·BIG_DEAL_SELL 합계, Economy가 없으면 빠짐). G 키 빠른 메뉴에도 있다 |
| `/통발` | (없음) | 내 통발 목록 (지역·위치·다음 주기·미끼·보관 수·자동 회수까지 남은 시간) |
| `/미끼` | (없음) | 낚시에 쓸 미끼 고르기 (가진 미끼 종류·개수·효과, 선택 해제) |
| `/낚싯대` | (없음) | 손에 든 낚싯대의 부품 보기·달기·떼기 (낚싯줄·찌·릴, 인챈트 단계 표시) |

통발 자체는 설치한 통발을 우클릭해 연다 (미끼 넣기·모두 꺼내기·슬롯 확장·철거).

## 관리자 명령

`/harbor fishing …`은 `harbor.admin.fishing`이 필요하다.

| 명령 | 설명 |
|---|---|
| `/harbor fishing roll <플레이어> [횟수]` | 그 플레이어 조건으로 판정만 반복해 등급 분포 보기 (기본 1,000회) |
| `/harbor fishing simulate <지역> [횟수] [조건]` | 지역 시뮬레이션 (등급 분포, 전설 첫 포획 평균 횟수). 횟수 기본 100,000. 조건은 공백으로 나눈 `키=값`: `time=dawn\|day\|dusk\|night` `weather=clear\|rain\|thunder` `moon=full\|new\|none` `bait=<아이템 ID>` `tier=1~3` (기본 낮·맑음·미끼 없음·3차) |
| `/harbor fishing pity <플레이어> <어종> [set <값>]` | 천장 카운터 보기·설정 |
| `/harbor fishing session <플레이어>` | 진행 중인 낚시 상태 (어종·텐션·체력·패턴) |
| `/harbor fishing force <플레이어> <어종> [품질 1~5]` | 다음 판정을 그 어종으로 고정 (품질을 주면 품질도 고정, 직업 상한 무시) |
| `/harbor fishing macro <플레이어> [reset\|test]` | 매크로 의심 점수 보기·초기화, `test`는 확인 창을 지금 띄움 (틀려도 제한·기록 없음, 결과는 명령을 친 사람에게) |
| `/harbor fishing stats` | 최근 24시간 등급별 미니게임 시도·성공률·평균 시간 |
| `/harbor fishing trap list <플레이어>` | 그 플레이어의 통발 |
| `/harbor fishing trap calc <id>` · `trap remove <id>` | 통발 산출 계산, 통발 지우기 |
| `/harbor fishing event list` · `start <프리셋>` · `stop <이벤트>` | 해상 이벤트 낚시 효과 시험 (`fishing/sea_events.yml`) |
| `/harbor fishing food <플레이어>` | 지금 걸린 요리 버프와 만료 시각 |

## 콘텐츠 파일

| 파일 | 내용 |
|---|---|
| `fishing/presets.yml` | 등급별 연출 프리셋. `sounds`(던짐·착수·챔질·감기 반복·텐션 경고·줄 끊김 등 단계 소리), `cast_trail`·`hook_swing`·`rod_bend_steps`, 등급별 `shadow_rig`·`shadow_scale`·`glow`·`mark`·`mark_color`·`measure`·`wait`, `bite`·`catch`의 `flags`(darkness title shake pillar firework dialog nearby flop, 셰이더 sky impact streaks halo rainbow. `flop`: 어종 리그가 찌에서 물 밖으로 나와 곡선을 그리며 낚은 사람 손으로 날아온 뒤(거리에 따라 8~18틱, 진행 방향으로 머리를 두고 파닥임, 손이 움직이면 따라감) 손에서 30틱 파닥이고 사라진다, `present/CatchFlight`)와 `sound`, `shader`(card_ticks shadow_length view_radius). `intensity`로 생략할 수 있는 항목에 trail mark tape ambience rod_bend가 추가됨 |
| `fishing/sea_events.yml` | 해상 이벤트의 낚시 효과 기준표. `id` `region` `duration_min` `fish_effects`(`type: mythic`의 `fish` `chance` `cap`, `type: species_weight`의 `fish` `mult`) |
| `fishing/junk.yml` | 잡템 표 |
| `fishing/food.yml` | 요리 버프 규칙 |
| `fishing/rod.yml` | 낚싯대 전용 인챈트(`enchants`: `id` `stat` `values` `prices`), 이빨 있는 어종 줄 벌칙 `toothy_line_penalty` |

어종(`fish/*.yml`)·아이템(`items/*.yml`)·지역(`regions.yml`)은 Core 형식이다 ([core.md](core.md#콘텐츠-파일-core-소유)). 통발 부표 자리는 `regions.yml`의 `trap_zone`에 있다.

## 설정 값

`balance.yml` `fishing`:

| 키 | 내용 |
|---|---|
| `grade_weight` · `rare_bonus_cap` | 등급 가중치, 희귀 이상 보정 상한 |
| `legend` | `base_chance` `pity_start` `pity_step` `max_chance` |
| `mythic.event_chance` | 이벤트 중 신화 확률 |
| `bite_wait_s` · `no_bait_wait` · `bite_window_ticks` · `ping_comp_s` | 입질 대기·창·핑 보정 |
| `line_strength_step` | 줄 강도 1당 텐션 한계 증가 |
| `grade_exp` · `first_catch_mult` · `region_exp_mult` | 등급별 경험치, 첫 포획 배율, 지역 배율 |
| `minigame` | `release_rate` `reel_per_tick` `safe_low` `safe_width` `escape_ticks` `warn_tension`, 등급별 `hp` `tension_rise` `patterns` `pattern_interval_s` |
| `quality` | 품질 경계, `tier_cap` |
| `long_cast.distance` | 원투 기준 거리 |
| `trap` | `cycle_h` `min_cycle_h` `max_cycles` `bait_capacity` `base_count` `max_count` `revenue_cap` `hourly_gold` `slot_price` `max_extra_slots` `retrieve_days` `buoy_radius` `refund_bait_item` |
| `food.feast_radius` · `food.feast_share_bonus` | 연회 요리 공유 거리, 2랭크 공유 지속 보너스 |

`stats` 절의 `rare_weight`, `bite_wait`, `reel_speed`, `line_strength`, `tension_safe_zone`, `size_luck`, `bait_save_chance`, `cast_distance`, `legend_chance` 등이 낚시 수치를 보정한다. `event_spawn_bonus`(추가 제안, 물때 읽기 +5%)는 해상 이벤트가 진행 중인 지역에서 희귀 이상 출현 보정(직업 범주)으로 더한다.

## 다른 모듈과의 연결

- **제공 서비스:** `FishingService`(포획 결과·세션·그림자·도감 제공자 등록), `TrapService`
  - `FishingService` 관리·조회 API: `sessionInfo`(상태·굴린 어종·입질 대기·미니게임 장력·지역·미끼), `forceNextFish`·`clearForcedFish`(= `/harbor fishing force`), `setPity`·`resetPity`(= `pity ... set`), `missedBigCount`·`resetMissedBig`(놓친 대어 횟수, 시즌별 저장), `foodBuff`·`applyFood`·`clearFood`(요리 버프, 먹은 것과 같은 규칙)
  - `TrapService` 행동 API: `trap(id)`·`trapIdAt(위치)`, `place`(손으로 설치할 때와 같은 검사, 아이템을 가져가거나 무료), `harvest`·`addBait`·`remove`(통발 화면과 같은 흐름: 오프라인 계산 → DB 커밋 뒤 아이템, 서버 이동 중이면 우편), `adminRemove`. 결과는 `TrapAction`(결과 키·통발 ID·수량)
- **확장 지점:** `RegionKeyResolver`(World가 세부 구역 판정을 등록), `TreasureDropHook`(World 보물 지도 드롭), `CollectionProvider`(Collection이 첫 포획 여부를 알려 줌), `ShadowDriver`(Wildlife가 그림자 대신 야생 물고기를 움직임), `CatchPresentationOverride`(Shop 포획 연출 코스메틱)
- **이벤트:** `FishingCastEvent`, `FishBiteEvent`, `FishRollEvent`, `QualityRolledEvent`, `MinigameEndEvent`, `FishCaughtEvent`, `FishingSessionEndEvent`, `TrapHarvestEvent`
- **쓰는 것:** Jobs(경험치 지급, 품질 상한, 전직 첫 품질 보상), Season(시즌 훅: 통발 정리), Npc(선택: 대화 액션 `fishing:enchant` 등록), Core 보정자
- **원장 사유:** `TRAP_SLOT_EXPAND`, `ROD_ENCHANT`

## 주의 사항

- 미니게임 조작은 지금 Shift 감기 + A/D 방향이다. 기획 문서의 "낚싯대 consumable을 누르고 있기" 방식은 바닐라 낚싯대 동작과 충돌하는지 Phase 1에서 확인한 뒤 바꾼다. 탈것 위에서는 자동으로 시점 회전 방식이다.
- 입질 대기·텐션 상승·통발 상한 등 다수 값이 제안값이다 (시간당 약 80마리 목표로 CBT에서 조정).
- **상자 GUI (추가 제안):** `/낚시 설정`(방향 조작·포획 결과 화면·연출 강도, `/설정` 바로가기), `/미끼`(가진 미끼를 아이템 그대로 보여 주고 누르면 그 미끼를 씀, 지금 쓰는 미끼는 반짝임), `/낚싯대`(위에 손에 든 낚싯대, 가운데 부품 칸 3개는 누르면 떼기, 아래 가방의 부품은 누르면 달기)는 대화창이 아니라 상자 메뉴다.

## 낚싯대와 뜰채 전투

주 손에 뜰채(`item/tool/bugnet`)를 들고 RPG 몬스터를 좌클릭한다. 일반 등급 뜰채의 공격력은 2다. 근접 무기는 `items/*.yml`의 `stats.rpg_attack`(양의 정수)으로 지정한다. 설명과 전투 모두 이 값과 `balance.yml`의 `rpg.hit_ticks`(기본 10틱, 0.5초)를 사용한다. 기존 무기는 접속 시 인벤토리와 엔더 상자에서 설명이 갱신된다.

피해가 들어가면 공격자에게 실제로 깎인 체력이 숫자로 떠오르고 타격음과 불꽃이 난다. 마지막 일격에는 금색 숫자와 물보라가 나타난다.

낚싯대도 사용할 수 있다. 낚싯대 기본 공격력은 2이며 낚시용품점의 낚싯대 인챈트에서 공격력 강화를 선택하면 I·II·III 단계에 따라 총 공격력이 3·4·5가 된다. 강화 수치와 누적 가격은 `fishing/rod.yml`의 `rod_power`로 설정한다.

Play에서 `harbor.admin`과 `harbor.admin.rpg` 권한이 있는 플레이어가 구역을 관리한다.

- `/harbor rpg add`는 현재 위치를 월드에 저장한다. 중심에서 반경 15블록, 높이 차 ±3블록 이내의 빈 지면에 Lv. 1 빨간 꽃게가 생성된다.
- `/harbor rpg list`로 현재 월드의 구역 중심과 거리를 확인한다.
- `/harbor rpg remove`로 15블록 이내에서 가장 가까운 중심과 해당 구역의 꽃게를 제거한다.

주변 40블록 안에 관전자가 아닌 플레이어가 있으면 10초마다 한 마리씩 최대 세 마리까지 생성한다. 주변이 비면 꽃게만 제거한다. `balance.yml`의 `rpg`에서 기본 공격력, 체력, 구역당 개체 수, 생성 간격(초), 타격 간격(틱)을 조정한다.

꽃게는 구역 안에서 옆으로 걷고 쉬기를 반복한다. 이동할 때는 원본 `walk`의 옆걸음을 사용하고 정지 중에는 `idle`을 재생한다. 평소에는 가끔 `dance`를 재생하며 반격할 때는 `pinch`에서 집게가 닫히는 순간에 사거리와 시야를 다시 확인한다. 체력이 0이 되면 이름표와 판정을 즉시 없애고 `death`가 끝나면 모델을 제거한다. 빨간 꽃게 리그를 다시 변환할 때는 `models-src/fish/meimport.py`에 `--crab-rpg`를 지정한다. 원본과 변환 결과는 서버에만 보관한다. `balance.yml`의 `rpg.crab_behavior` 기본값은 후공격형(`retaliatory`)이다. 마지막으로 자신을 때린 생존·모험 모드 플레이어를 추적한다. 공격자가 보이는 동안 추적을 유지하고 시야를 잃은 뒤 `rpg.crab_chase_seconds`(기본 10초)가 지나거나 공격자가 생성 중심에서 32블록을 벗어나면 추적을 끝낸다. 추적이 끝나면 처음 생성된 위치로 돌아온다. 선공격형(`aggressive`)은 시야에 들어온 8블록 이내의 플레이어를 먼저 추적하고, 평화형(`peaceful`)은 공격하지 않는다.

### 꽃게의 반격과 복귀

생존·모험 모드의 공격자마다 반격 기록을 따로 관리한다. 평화형은 보호 판정을 사용하지 않는다. 높은 지형이나 벽이 있으면 우회로를 찾고, 현재 대상에게 반격하기 어렵다면 최근 공격자 중 접근 가능한 사람을 우선한다.

- 집게가 적중하기 전에 두 번 맞으면 마지막 타격부터 최대 3초간 초당 5.8블록까지 가속한다. 집게가 적중하면 연속 피격 기록을 지운다.
- 경로를 찾지 못하거나, 반격 없이 3회 이상 맞고 거리가 벌어지거나, 두 번 이상 맞고 집게를 연속 두 번 빗맞히면 보호 시간을 센다. 사거리 밖에서 연속으로 맞거나 접근이 불가능한 상황에서는 보호 전에 처치되지 않도록 체력을 최소 1 남긴다. 일방적인 추격이 시작된 뒤에는 사거리에 잠깐 들어와도 집게가 적중할 때까지 판정을 유지한다.
- 3초 후 체력바가 회색으로 바뀌며 해당 공격자의 피해를 차단한다. 5초가 지나거나 추적 대상이 사라지고 대체 대상이 없으면 체력을 회복하고 ‘복귀 중’을 표시한다. 복귀하는 동안 피해와 재추적을 막는다. 10초 동안 돌아오지 못하면 해당 개체를 제거하고 구역 생성 규칙에 따라 다시 생성한다.
- `balance.yml`의 `rpg`에서 `crab_pressure_hits`, `crab_burst_speed`, `crab_protect_ticks`, `crab_reset_ticks`로 조절한다.

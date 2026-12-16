# Harbor-World

장소와 이동의 규칙을 맡는다. 지역 판정·진입 조건·밀어내기, 해도, 환경 디버프, 선박·탈것, 물고기 떼, 보물 지도, 해상 이벤트 스케줄러(폭풍·유령선·물고기 대이동·주간 낚시 대회), 하우징(플롯·권한·방문·좋아요·장식·개인 어항 자리)이 여기 있다.

## 주요 기능

- **지역과 해금:** 지역은 7개다. 크리퍼 항구 & 잔잔한 만 → 이끼 강 & 버섯 늪지 → 산호 군도 → 용암 호수 → 서리 협만 → 잿빛 해구 → 공허의 바다.
  - 해금 조건: 레벨, 퀘스트 플래그(메인 장 보상), 전직 단계, 아이템, 탈것(선박 탑승).
  - 조건이 안 되면 경계에서 밀어내고 조건 안내 Dialog를 띄운다. 막힌 지역에서 접속하면 안전 지점으로 옮긴다.
  - 지역 월드가 다른 서버에 있으면 그 서버로 옮긴다.
- **해도 (`/해도`):** 지역마다 탐사한 비율을 기록한다. 25·50·75·95%(완성) 단계마다 골드를 받고, 완성하면 물비늘 2개를 받는다. `/해도 지도 <지역>`은 방문한 지역의 해도 지도 아이템을 준다.
- **항해 (/항해):** 해도에서 해역을 우클릭하거나 /항해 <지역 ID>를 입력한다. 잠긴 해역은 진입 조건을 보여 준다. 부두가 있으면 부두까지, 없으면 해역에 들어갈 때까지 안내한다. /항해 귀항은 같은 차원의 부두를 가리킨다. 화살표는 배의 선수 방향(도보에서는 시선) 기준이며 예상 시간은 목표까지 거리가 줄어드는 속도로 계산한다. 장애물을 우회하거나 배를 자동 조종하지 않는다.
- **연속 탐사:** /항해 탐사는 현재 해역에서 가까운 미탐사 칸을 안내한다. 실제 해도에 찍히면 자동으로 다음 칸을 찾는다. 측량한 육지 중심점은 제외한다. 접근하기 어려우면 /항해 건너뛰기로 이번 탐사에서 제외한다. /항해 취소·사망·차원 이동·접속 종료로 안내가 끝나도 해도 기록은 유지된다.
- **해도 그림 (추가 제안):** 지도 아이템에는 항해도 풍 그림(`chart/ChartArt`)이 그려지고, 아직 지나지 않은 칸은 양피지 빗금 안개로 가린다. 육지(높이별 모래색, 진한 해안선)·수심 4단계와 흰 점선 등심선·32칸 경위선·세부 구역 점선·정류장 닻·시설 네모·눈금 테두리·나침반. 육지와 수심은 `/harbor world chart survey <지역>`이 실제 월드에서 화소마다 한 기둥씩 읽은 측량(`plugins/Harbor-World/charts/<지역>.terrain`, 확인용 `<지역>.png`)에서 온다. 측량 전에는 바다만 그린다. 손으로 그린 `charts/<지역>.custom.png`(128×128)가 있으면 그것을 쓴다. 지역 경계가 바뀌면 측량이 맞지 않아 무시되니 다시 측량한다. 같은 그림을 `gradlew.bat chartImages`로 `models-src/chart/`에 만들 수 있다 ([tools.md](tools.md)).
- **환경 디버프:**
  - 혹한: 실외·물속에서 쌓이고, 열원 근처에서 줄어든다. 60 이상이면 느려지고 100이면 피해.
  - 산소: 투구가 없으면 2배로 소모. 노틸러스를 타면 0.5배. 공기 주머니에서 회복.
  - 열기: 장화를 신으면 절반.
- **선박:**
  - `/선박`으로 가진 배를 근처 물에 소환하고, `/선박 회수`로 회수한다.
  - 배마다 속도 보정·화물 칸·내구도와 특성(쇄빙·폭풍 해역 진입·원양)이 있다.
  - 조선소(시설 8블록 안)에서 구매·업그레이드(속도·적재·선체 3갈래 × 3단계)·수리를 한다. 수리 키트도 쓸 수 있다.
  - 시즌 첫 접속 때 나룻배를 받는다.
  - 폭풍 해역에서는 내구도가 깎이고 번개를 맞는다. 내구도가 0이 되면 난파한다.
  - **선박 모델과 항해 연출 (추가 제안):** 배마다 선체·돛대·돛·깃발 모델(`rigs/ships.yml`, 모델은 `models-src/ship/boatgen.py`)이 보트에 타고 (선체는 서버 리소스팩이 그리는 바닐라 보트를 배 크기만큼 늘린 것: 배의 `wood`에 맞는 팩 보트 텍스처의 판자 벽·바닥, 노 자루로 만든 돛대·활대, 상자 보트의 상자, 같은 나무 판자·양털·철·유리 블록 텍스처로 만든 조타실·돛·깃발. 텍스처는 팩에서 읽어 만들므로 저장소에는 넣지 않는다), 그 밑의 바닐라 보트는 대나무 뗏목으로 띄워 Harbor 팩이 투명하게 그린다 (장식이 안 뜨거나 선박 스킨이면 `wood` 보트 그대로). 보트가 아니라 뗏목인 이유: 보트는 바닐라 선체 크기의 물 마스크를 그려 더 큰 선체 모델에 바닷속이 비치는 구멍을 내고, 좌석이 뗏목보다 0.3125 낮아 수면에 맞춘 선체 바닥 밑에 앉는다. 장식은 보트 방향을 따라 돌고, 속도에 따라 뱃머리를 들며, 폭풍 해역에서는 `storm` 동작으로 크게 구른다. 보트 좌석 배치(혼자면 가운데, 둘이면 앞 0.2·뒤 0.6)가 바뀌면 리그를 보트 가운데로 되돌린다(`RigInstance.setOffset`). 방향은 엔티티 회전(1.4° 단위로 끊기고 탑승 중 보간 없음) 대신 부품 변환에 넣어 클라이언트가 부드럽게 보간하고(`RigInstance.turnTo`), 회전 속도로 `turn_lead`틱 앞을 보내 운전자 화면의 보트를 따라간다. 높이는 매 틱 실제 수면과 리그 원점 높이를 재서 모델 흘수선(`waterline`)을 수면에 맞춘다. 화물선(chest_boat)은 장식이 하나뿐인 좌석을 차지하므로 선원이 우클릭하면 강제로 태운다(웅크리고 우클릭은 바닐라대로 화물).
    - **항적 (셰이더, `물 반사·물결빛` 설정):** 달리는 배 뒤로 일정 틱마다 항적 조각(`FxShared.K_WAKE`, `harbor:fx_wake.glsl`)을 근처 사람에게 보낸다. 조각이 이어져 배가 지나간 길을 따라 휘는 V자 물결(켈빈 각), 가운데 프로펠러 거품, 안쪽 가로 물결이 생기고 시간이 지나며 퍼지고 흐려진다. 끊김 없이 이어지도록 조각은 양 끝을 조금씩 넘겨 서로 겹치고 겹친 곳은 가장 진한 조각 하나만 칠하며(`fx_layers`), 다음 조각이 늦게 와도 고물 뒤가 비지 않게 주기의 1.5배까지 자라고, 조각 줄은 가장 새 물거품이 다 사라질 때까지(`wake_ticks` + 주기×1.5) 남는다. 가장 새 조각은 선체 밑 물만 비운다. 거품은 물빛을 따라 칠하므로 밤에 빛나지 않는다. 보는 사람의 효과 표에 빈 줄이 `wake_room`개 이상일 때만 넣어 다른 연출(보물 빛기둥 등)을 밀어내지 않는다. 회전할 때 새 조각은 4틱 이상 간격을 둔다(효과 표 16줄을 넘으면 조각이 빠져 끊김). 부딪힘 판정은 2틱 연속 거의 안 움직였을 때만 한다(운전자 클라이언트가 배를 움직여 한 틱 업데이트가 빠지는 일이 잦다. 이를 부딪힘으로 보면 항적·뱃머리 물보라가 0.6초씩 꺼졌다). 셰이더가 없는 사람에게는 고물 거품 파티클.
    - **뱃머리 물보라 (모두):** 수면 위 물밀림 대신, 달리는 동안 뱃머리 앞쪽 1/3 양옆 흘수선에서 물방울(`SPLASH` 파티클)이 바깥 위로 튄다. 속도에 비례해 틱마다 한쪽 최대 4개, 0.4블록/틱에서 가장 많이·멀리 튄다(제안값).
    - **항해 계기판 (셰이더 HUD, `셰이더 UI` 설정):** 운전 중 핫바 오른쪽 옆에 나침반 띠(N·E·S·W), 속도(노트, 소수 한 자리)와 그 배 최고 속도까지 차는 막대, 선체 막대(25% 아래 깜박임, 맞으면 번쩍임)가 나온다. 폭풍 해역이면 테두리가 회색으로 바뀐다. HUD 슬롯 `H_SHIP_*`(HUD 40~44), 위젯 `W_SHIP`.
    - 속도는 위치 변화로 잰다(운전자 클라이언트가 보트를 움직여 서버 쪽 속도는 믿을 수 없음). 수치는 `balance.yml` `world.ship.fx`.
- **탈것:**
  - **항구 비행선 (해피 가스트):** 해금 지역 정류장끼리 노선이 있다. 그 지역을 배로 한 번 방문해야 노선이 열린다. 3분마다 출발하고, 한 마리에 4명이 탄다 (넘치면 한 마리 더). 비행 중에는 내릴 수 없다.
  - **노틸러스:** 잿빛 해구 잠수 정류장에서 무료로 빌린다. 내린 뒤 30초가 지나거나 해구를 벗어나면 회수된다.
- **물고기 떼:** 지역마다 `fishing_spots`개의 낚시터를 후보 자리에서 골라 10~20분마다 옮긴다. 물고기 떼 안에서 던지면 입질 대기 −20%, 희귀 가중치 +10%다. 숨은 낚시터는 탐험 2차 스킬로만 보인다.
- **보물 지도:** 낚시 중 드롭된다. 처음에는 어긋난 위치를 보여 주고, 64블록 안에 오면 정확한 위치를 보여 준다. 3블록 안에서 쓰면 3초 파는 연출 뒤 보상(골드·아이템, 지역 배율)을 받는다. 수령 때 도감 힌트를 줄 수도 있다. 연출 세기 1 이상이면 (추가 제안) 정확한 위치 안에서 보물 자리 위에 옅은 빛기둥과 떠오르는 반짝임이 보이고(END_ROD 파티클 대신), 파는 동안 먼지 파동, 상자가 열릴 때 빛기둥·빛줄기 폭발·충격파·반짝임이 터진다. 숨은 낚시터도 감지 스킬이 있으면 GLOW 파티클 대신 수면 위 보랏빛 표식과 잔물결로 보인다. 색·크기는 `balance.yml world.treasure.fx`.
- **해상 이벤트:** 한 서버가 1분마다 일정을 확인한다. 정해진 시간대에 확률로 발동하고, 5분 전에 예고한다.

  | 형식 | 내용 |
  |---|---|
  | `storm` 폭풍 | 해역 안 선박 내구도 피해·속도 감소·번개, 입질 대기 보정 |
  | `ghost_ship` 유령선 | 유령선 등장, 신화 어종 |
  | `migration` 물고기 대이동 | 대상 어종 가중치 ×3, 신화 어종 |
  | `tournament` 주간 낚시 대회 | 순위 보상 골드 |
  | `special` | 클라이맥스 다음 날 "첫 물고기의 귀환" 등 |

  - **셰이더 연출 (추가 제안):** 연출 강도 1·2인 플레이어는 이벤트 해역(지역이 없으면 어디서나)에 있는 동안 Core 공용 셰이더(`harbor:fx`)의 해상 이벤트 블록으로 이벤트를 본다 (World `sea/SeaFx`, 셰이더 `harbor:fx_sea*.glsl`). 여러 이벤트가 겹치면 진행 중 > 예고, 폭풍(해역 근처) > 유령선 > 물고기 대이동 > 특별·대회 순으로 하나만 보인다. 해역에 들어오면 몇 초에 걸쳐 차오르고, 나가거나 끝나면 3초 동안 걷힌다. 연출 강도 1은 카메라 효과·빗줄기·안개 단계를 줄인다.
    - **예고:** 시작이 다가올수록 짙어지는 현상이 이벤트 쪽 수평선에 보인다. 폭풍: 비구름 덩어리와 번개, 꼬이는 물기둥(해역 방향). 유령선: 초록 번개와 떠다니는 유령불. 대이동: 수평선의 은빛 반짝임과 물보라. 대회: 대회 구역 쪽에서 흔들리는 금빛 탐조등. 특별: 따뜻한 빛기둥. 이 플레이어에게는 기존의 수평선 번개를 치지 않는다.
    - **폭풍:** 해역 안에서는 화면이 어둡고 차갑게 바뀌고, 바람 따라 굴러가는 먹구름(가끔 속에서 번쩍임), 먼 비 장막, 화면 빗줄기, 큰 너울(수면 굴절·명암), 바람결 흰 물마루와 빗방울 고리, 수면 위를 낮게 날리는 물보라가 보인다. 해역 밖에서는 해역 쪽 수평선에 폭풍 벽이 보이고 `reach` 거리 안에서 점점 짙어진다. 기존 번개(개인 날씨·피격)는 그대로 치고, 같은 자리에 갈래 번개·섬광·충격파를 겹쳐 그린다.
    - **유령선:** 초록빛으로 가라앉은 색감과 낮은 녹색 안개. 반투명 유령선(선체·돛대 3개·찢어진 돛·초록 테두리 빛·랜턴)이 플레이어 무리 주위를 `size` 반지름으로 천천히 돌고, 배를 따라 초록 안개 둑과 유령불이 움직인다. 시작할 때와 해적 웨이브마다 배에서 초록 번개가 떨어지고, 선장 웨이브와 시작 때는 임팩트 프레임이 들어간다.
    - **물고기 대이동:** 수면 아래로 큰 물고기 떼 그림자가 한 방향으로 흘러가고, 떼 앞머리가 지나는 자리에 은빛 반짝임이 인다. 시작 때 큰 물결.
    - **주간 낚시 대회:** `fx.zone`이 있으면 그 수면에 점선이 흐르는 금빛 경계 링과 낮은 빛 장막이 서고, 시작·종료 때 링에서 빛 벽이 솟고 빛줄기와 섬광이 터진다 (구역에서 `reach`만큼 멀어지면 옅어짐).
    - **특별 (첫 물고기의 귀환 등):** 따뜻한 금빛 색감, 수면의 금빛 반짝임, 은은한 빛기둥과 떠오르는 빛 입자, 화면의 부드러운 보케. 시작 때 빛기둥과 반짝임.
    - 연출 강도 0이면 이전과 같다 (예고 번개, 폭풍 개인 날씨·번개, 소리, 채팅·액션바). 셰이더는 문법만 검사했다: 색·세기·크기는 게임 안에서 맞춰야 한다.

- **하우징 (`/부두`):** 하우징 월드(`harbor_homes`)에 개인 플롯을 받는다.
  - 하우징 월드는 시작할 때 없으면 만든다: `housing.server`로 정한 서버, 비우면 main 역할 서버. 칸마다 최대 플롯 크기의 풀밭 마당이 있고 사이 길은 얕은 물 위 가문비 판자다.
  - 기본 24칸이고, 평판 4등급(항구의 일원)부터 32칸.
  - 방문(`/부두 방문 <이름>`)과 좋아요가 있다. 공개 범위·입구 위치를 정할 수 있다.
  - 기본 입구는 플롯 남쪽 끝 줄(안쪽)이라 도착하자마자 `/부두 장식`을 쓸 수 있다. 예전 기본 입구(플롯 밖 길)로 저장된 플롯도 이 위치로 보낸다.
  - 건축자를 추가·제거할 수 있다. 플롯 밖과 권한 없는 사람의 편집은 막는다.
  - **부두 메뉴 (`/부두` · `/부두 메뉴`):** 관리 화면에서 내 부두 이동·둘러보기·랜덤 방문·장식 보관함·상점·입구 지정·나가기, 이름·인사말·시간·날씨·경계 보기·넓히기·방명록, 방문 설정·방문객 허용·공동 건축자·출입 금지·지금 방문객 관리를 한다. 부두가 없으면 만들기 버튼이 나온다. 다른 사람 부두 안에서 열면 방문객 메뉴(좋아요·방명록 쓰기/보기·경계·둘러보기·랜덤·내 부두·나가기)가 나온다.
  - **성장과 순위** — `/부두 성장`에서 이름 짓기, 인사말 쓰기, 수조 설치, 최대 크기 달성, 누적 방문 10회, 좋아요 5개를 확인한다. 목표를 누르면 관련 설정이나 상점, 통계가 열린다. 현재 충족한 목표마다 1레벨씩 올라간다. 기본 1레벨부터 최대 7레벨까지 칭호가 달라지며 수조를 모두 치우는 등 조건을 잃으면 레벨도 내려간다. 공개 명패에 레벨과 칭호가 붙는다. `world.housing.goal_visits`, `goal_likes`로 기준을 조정한다. 성장 순위의 동점은 좋아요, 방문 수, 플롯 번호 순이다.
  - **주간 통계** — `/부두 통계`는 오늘을 포함한 7일의 일별 방문 수, 좋아요, 남아 있는 방명록 글 수와 합계를 주인에게 보여 준다. 방문 수는 주인과 공동 건축자를 제외하고 하루에 한 사람당 한 번 센다.
  - **개인 목록** — `/부두 협업`은 건축자로 참여 중인 곳, `/부두 최근`은 방문객으로 들른 곳, `/부두 추천목록`은 좋아요를 누른 곳을 보여 준다. 출입할 수 없는 곳은 숨기고 이동할 때도 권한을 다시 확인한다.
  - **명패:** 모든 부두 앞 길(마당 남쪽 끝 바로 앞)에 이름·주인·좋아요·방문 수·공개 여부를 적은 글자 표시와 가문비 울타리 가로등 두 개가 선다. 목록은 1분마다, 설정을 바꾸면 2초 뒤에 다시 읽는다. 글자 표시는 저장하지 않는 엔티티라 청크가 불러와질 때 생기고, 가로등은 빈 자리에만 한 번 놓는 진짜 블록이다.
  - **경계 보기 (`/부두 경계`):** 서 있는 부두(없으면 내 부두)의 경계를 `world.housing.border_seconds`(15초) 동안 보는 사람에게만 파티클로 그린다 (지을 수 있으면 하늘색, 아니면 주황).
  - **넓히기 (`/부두 확장`):** 골드로 `expand_step`(4)칸씩 가장 큰 크기(32)까지 넓힌다. 값은 `expand_price_<크기>`(28: 30,000G, 32: 80,000G). 원장 사유 `HOUSING_EXPAND`와 크기 변경이 한 트랜잭션이고, 크기가 그새 바뀌었으면 거부한다. 평판 4등급이면 지금처럼 32×32를 무료로 받는다.
  - **방명록 (`/부두 방명록`, `/부두 방명록 쓰기 <글>`):** 방문객이 부두 한 곳에 하루 한 번 `guestbook_max`(80)자까지 남긴다. 주인은 접속해 있으면 알림을 받고, 목록에서 쉬프트 우클릭으로 지운다.
  - **방문객 허용:** 주인이 방문객에게 문·다락문·울타리 문(기본 켬), 버튼·레버, 소리 블록·주크박스·종을 열어 줄 수 있다. 상자 같은 보관함과 철문은 언제나 막는다.
  - **둘러보기 (`/부두 둘러보기 [주간|인기|방문|새|성장|협업|최근|추천]`, `/부두 방문`만 쳐도 같음. `/부두 랜덤`은 무작위 공개 부두로):** 공개 부두를 이번 주 인기(최근 7일 좋아요)·좋아요순·방문순·새 부두 순으로 머리 아이콘 목록(쪽당 28개, 최대 270곳)으로 보여 주고, 클릭하면 방문한다.
  - **이름·인사말 (`/부두 이름|인사말 <글>`, `-`로 지움):** 들어오는 사람에게 제목(이름)과 부제(인사말, 없으면 주인·좋아요·방문 수)로 보인다. 길이는 `world.housing.name_max`(24)·`greeting_max`(60). 같은 부두 제목은 30초에 한 번만 뜬다.
  - **시간·날씨 (`/부두 시간 새벽|낮|노을|밤|기본`, `/부두 날씨 맑음|비|기본`):** 부두 안에 있는 사람에게만 개인 시간·날씨로 적용하고, 나가면 되돌린다.
  - **방문 수:** 주인·공동 건축자가 아닌 사람이 들어오면 하루 한 번 센다 (`housing_visit`). 주인이 접속해 있으면 액션바로 알린다.
  - **출입 관리:** 공개 범위나 출입 금지(`/부두 차단|차단해제 <이름>`)로 못 들어오는 사람은 길에서 걸어 들어오려 해도 플롯 가장자리에서 막힌다. 이미 안에 있으면(차단·비공개 전환·서버 이동 도착) 플롯 남쪽 길로 내보낸다. `/부두 추방 <이름>`은 지금 안에 있는 방문객을 길로 내보낸다. 차단하면 공동 건축자에서도 빠진다. 방문 명령·API도 출입 금지를 따른다 (정책 무시 방문은 예외).
  - `/부두 정보`: 서 있는 부두(없으면 내 부두)의 이름·크기·좋아요·방문 수·건축자 수·방문 설정·시간·날씨.
  - 관리자 초기화는 출입 금지·이름·인사말·시간·날씨·방문 수도 지운다. 테이블: `housing_profile`·`housing_ban`·`housing_visit` (V2), `housing_profile.visitor_flags`·`housing_guestbook` (V3). 관리자 초기화는 방명록도 지운다.
  - 엔티티·레드스톤 수에 상한이 있다.
  - **장식 상점:** 골드로 블록·가구·수조를 산다. 산 장식은 인벤토리가 아니라 보관 수량으로 쌓이고, `/부두 장식` 팔레트에서 꺼내 설치한다. 일부는 평판 등급 조건이 있다.
  - **수조:** Collection 개인 어항 전시 자리가 된다. `size: [가로, 높이, 깊이]`·`fish`로 큰 수조를 만들 수 있다: 놓은 블록에서 놓는 사람의 오른쪽·앞쪽·위로 그 크기만큼 유리를 채우고(빈 공간이 같은 플롯 안에 있어야 함), 물고기 수만큼 전시 자리를 만든다 (마리마다 `anchor_limit` 하나). 어느 블록을 부숴도 수조 전체가 회수된다. 기본 상점에 긴 수조(2×1×1, 2마리)·대형 수조(3×2×2, 4마리)가 있다. `tank_model`이 있으면 Collection이 놓인 블록 위에 그 모델(틀·유리·물·장식)을 수조 크기에 맞춰 씌우고 놓은 쪽을 앞으로 돌린다. 리소스팩 모델을 1칸이 아니라 여러 칸 크기로 만들었으면 `tank_model_size: [가로, 높이, 깊이]`를 적는다: 수조 크기 ÷ 이 값만큼만 늘려서, 2칸짜리 모델은 2칸 수조에 그대로 맞는다. `model`은 상점·손에 든 아이콘이다. 기본 수조는 `material: minecraft:barrier`(보이지 않는 충돌 블록)라 여러 칸 수조에도 유리 이음새가 없고, 왼클릭 한 번에 부서져 회수된다. 모델을 쓸 수 없으면 유리 블록 하나를 수조 크기로 늘려 보여 준다. 예전에 유리로 놓은 수조도 그대로 회수된다.
  - **부수기:** 플롯 주인이 장식(블록·수조·가구)을 부수면 그 장식 아이템이 바로 인벤토리에 들어온다 (꽉 차면 남은 것은 장식 보관함으로). 공동 건축자가 부수면 주인 보관함으로 간다. 수조를 부수면 전시하던 물고기는 도감으로 돌아가고, 다시 놓은 수조는 비어 있다.
  - **조합:** 장식만으로 만든 조합 결과는 "부두 장식 · 조합" 표시가 붙은 조합 장식이 된다 (재료 몫을 아이템마다 기억, 예: 판자 6개 → 계단 4개 = 계단 하나에 판자 1.5개). 장식과 일반 아이템을 섞은 조합은 결과가 나오지 않는다. 조합 장식도 플롯에 놓고 부술 수 있고, 하우징 월드를 나가면 재료 몫(정수만, 나머지는 버림)이 보관함으로 돌아간다.
- **해역 분위기 (데이터팩 없음):** `world/ambience.yml`대로 그 지역에 있는 플레이어에게만 배경음·환경음 루프, 셰이더 분위기, 개인 날씨, 주변 파티클을 낸다. 시간대 `phases`(새벽 물안개, 노을 바다, 밤 야광 플랑크톤 등)는 오버월드 시간으로 판정하고 앞뒤 `fade` 틱 동안 서서히 바뀐다 (네더·엔드 지역도 오버월드 시간). 배경음은 곡이 끝나면 다시 낸다 (자동 빌드 팩이 알려 준 곡 길이, sounds.yml `loop`가 더 길면 그 간격). 다시 낼 때 바닐라 배경음은 끊는다. 연출 강도 0(`/낚시 설정`)이면 셰이더 없이 파티클을 절반으로 낸다.
  - **셰이더 분위기 (`shader`, Core FxService 공용 페이지의 지역 분위기 블록):** 지역마다 `style`(harbor·swamp·coral·lava·fjord·trench·void·plain)이 그릴 연출을 고르고 색·짙기 값을 정한다. 플레이어에게 보이는 것: 애니풍으로 그린 하늘(위아래 그라데이션, 부드러운 2톤 구름과 해 쪽 은빛 테두리, 해·달 빛무리, 밤하늘 별, 노을 때 주황·보라 띠)이 바닐라 하늘을 `sky_blend`만큼 덮는다. 가까운 곳은 맑고 멀수록 짙어지며 물 위로 갈수록 옅어지는 안개(`fog_*`, 해 쪽은 햇빛이 비침), 해 쪽 빛줄기(`shafts`), 물 표면의 색조·하늘 반사·해/달 반짝임·물거품 줄, 밤 야광 플랑크톤(`glow`), 물 위 낮은 물안개(`mist`), 색 보정·톤매핑(`grade`: 어두운 부분은 `grade_color`, 밝은 부분은 노을 주황·밤 파랑, 채도 강조, 가장자리 어둡게). 물속에 들어가면 물 색 안개와 바닥의 물결빛(커스틱), 화면 일렁임. 스타일별: 늪 포자, 용암 연기 하늘·아지랑이·불티·용암 열기, 협만 눈·밤 오로라, 해구 어둠과 생물 발광 입자, 공허 별 하늘·오로라·지평선 일렁임·보랏빛 입자, 산호섬 강한 커스틱. 시간대는 같은 키를 일부만 적어 그 세기만큼 섞는다. 지역에 들어오면 `blend`(60틱) 동안 나타나고, 다른 지역으로 가면 색은 미끄러지듯 바뀌고 스타일 연출은 교차해서 바뀌며, 나가면 사라진 뒤 블록을 비운다 (그러면 Core가 다른 연출이 없을 때 후처리를 끈다). 셰이더를 보는 플레이어의 파티클은 `particles` 배율(0.5)로 줄인다. 연출 강도 1이면 화면 일렁임·가장자리 어둡게를 절반으로.
  - 밤하늘은 어둡고 푸른 기가 옅다: 색 보정이 받은 색을 끌어올리고 채도를 높이므로 밤 바탕색을 낮게 잡고, 밤에는 채도 보강(vibrance)을 거의 끈다 (켜 두면 하늘이 선명한 파랑이 된다).
  - 시간대 연출은 오버월드 시간을 따르지만, 클라이언트에 고정 시간을 보여 주는 플레이어(`setPlayerTime`: 컷씬, 직업 선택 화면의 밤)는 그 시간을 따른다 (셰이더가 하늘을 직접 그려서 그대로 두면 서버의 낮 하늘이 남는다).
  - 구현: 서버 Core `api/AmbienceFx`(매 틱 값을 목표로 부드럽게 옮겨 블록에 씀, World `env/AmbienceManager`가 지역 값을 넘김), 콘텐츠 형식 Common `content/type/AmbienceDef`(Core가 등록), 슬롯 배치 Common `fx/AmbienceSlots`(스타일·이전 스타일·교차 진행, 오버월드 시간 차, 하늘·안개·보정·물·빛 색 RGB565, 안개 짙기·높이·빛줄기, 하늘 덮기·보정 세기, 물안개·빛), 셰이더 `harbor:fx_ambience.glsl`(같은 상수, 테스트가 검사).
  - 로비: World가 없는 로비는 Core `fx/LobbyAmbience`가 balance.yml `lobby.ambience`(지역 ID, 기본 `region/harbor`)의 셰이더 분위기를 연출을 켠 모든 플레이어에게 보여 준다 (시간대 포함, 소리·파티클·날씨는 내지 않음. 배경음은 `lobby.music`).
  - 바이옴 안개 색·거리, 하늘 색, 조명 색은 데이터팩으로만 바뀌므로 post effect 색조로 대신한다.
- **웨이포인트 (로케이터 바):** 지금 지역의 물고기 떼(숨은 낚시터는 감지 스킬이 있을 때만)를 `waypoint.spot_range` 안에서, 보물 지도를 들고 있으면 지도가 가리키는 지점을 보여 준다 (Core `WaypointService`). 탐험 계열 `waypoint_range` 스탯만큼 거리가 늘어난다.
- **항해·탐험 도구 ('3. 아이템 목록' 5·6장, 동작은 제안):** 손에 들고 우클릭한다 (`tool/WorldTools`).
  - **귀환 소라** (`item/tool/return_conch`, 어시장 상인 100G, 소모): `world.tools.conch_region`(기본 항구)의 안전 지점으로 바로 이동, 공용 쿨타임 `conch_cooldown_s`. 같은 서버 이동은 텔레포트 원인 `CONSUMABLE_EFFECT`라 보스 경기장 안에서는 Boss가 엔더 진주처럼 막고, 다른 서버면 handoff 차단 규칙을 따른다. 이동에 성공했을 때만 소모된다.
  - **항해용 나침반** (`item/tool/nav_compass`, 조선소 800G): 같은 월드에서 이번 시즌 아직 가 보지 않은 가장 가까운 지역의 안전 지점을 로케이터 바에 `compass_seconds` 동안 띄운다.
  - **망원경** (`item/tool/telescope`, 낚시용품점 500G, 바닐라 확대도 그대로): 진행 중 해상 이벤트(남은 시간)·예고된 이벤트(시작까지 남은 시간)·출현 중인 월드 보스(남은 게이지·참여 인원)를 채팅으로 보여 준다. 월드 보스는 Boss에 의존하지 않고 `harbor:worldboss` 방송을 같은 모양의 레코드로 받아 읽는다 (`telescope_boss_stale_s` 넘게 방송이 없으면 끝난 것으로 봄).

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/해도 [지역]` | `harbor.world.chart` | 지역 해도 완성도 |
| `/해도 지도 <지역>` | `harbor.world.chart` | 해도 지도 아이템 받기 (방문한 지역만) |
| `/부두` · `/부두 이동` | `harbor.world.housing` | 관리 화면 열기 · 내 부두로 바로 이동(없으면 생성) |
| `/부두 성장` · `/부두 순위` · `/부두 통계` | `harbor.world.housing` | 성장 목표 · 공개 부두 레벨 순위 · 주간 통계 |
| `/부두 협업` · `/부두 최근` · `/부두 추천목록` | `harbor.world.housing` | 공동 건축 · 방문 기록 · 좋아요 목록 |
| `/부두 방문 <이름>` | `harbor.world.housing` | 다른 사람 플롯 방문 |
| `/부두 나가기` | `harbor.world.housing` | 부두에 들어오기 전 자리로 (서버가 달라도, 기억한 자리가 없으면 항구 광장) |
| `/부두 설정` · `좋아요` · `입구` | `harbor.world.housing` | 플롯 설정, 좋아요, 입구를 지금 위치로 |
| `/부두 장식` · `/부두 상점` | `harbor.world.housing` | 장식 팔레트, 장식 상점 |
| `/부두 건축자 추가\|제거 <이름>` | `harbor.world.housing` | 건축 권한 |
| `/부두 메뉴` · `/부두 정보` | `harbor.world.housing` | 부두 메뉴 GUI, 부두 정보 |
| `/부두 둘러보기 [주간\|인기\|방문\|새]` · `/부두 랜덤` | `harbor.world.housing` | 공개 부두 목록 (클릭해 방문), 무작위 방문 |
| `/부두 경계` · `/부두 확장` | `harbor.world.housing` | 경계 보기, 골드로 넓히기 |
| `/부두 방명록 [쓰기 <글>]` | `harbor.world.housing` | 방명록 보기·쓰기 |
| `/부두 이름\|인사말 <글>` | `harbor.world.housing` | 부두 이름·입장 인사말 (`-`로 지움) |
| `/부두 시간 <새벽\|낮\|노을\|밤\|기본>` · `/부두 날씨 <맑음\|비\|기본>` | `harbor.world.housing` | 부두 안 개인 시간·날씨 |
| `/부두 추방\|차단\|차단해제 <이름>` | `harbor.world.housing` | 방문객 내보내기·출입 금지 |
| `/선박` · `/선박 소환` · `회수` · `화물` · `정보` | `harbor.world.ship` | 선박 소환·회수·화물 칸·정보 |
| `/조선소` | `harbor.world.ship` | 조선소 (선박 구매·업그레이드·수리, 조선소 근처에서만) |
| `/비행선 [지역]` | `harbor.world.travel` | 항구 비행선 노선 |
| `/노틸러스` | `harbor.world.travel` | 심해 탈것 대여 |

`harbor.world.bypass`(op): 지역 진입 조건·하우징 보호·조선소 거리 제한을 무시한다.

## 관리자 명령

`/harbor world …`는 `harbor.admin.world`와 아래 하위 권한이 필요하다.

| 명령 | 권한 | 설명 |
|---|---|---|
| `/harbor world region info` · `region list` | `harbor.admin.world.region` | 지금 위치의 지역·세부 구역, 지역 목록 |
| `/harbor world chart set <플레이어> <지역> <0~100>` | `harbor.admin.world.chart` | 해도 비율 설정 |
| `/harbor world chart survey <지역>` | `harbor.admin.world.chart` | 지역 월드를 측량해 해도 그림을 만든다 (만들어진 청크만, 틱당 몇 청크씩) |
| `/harbor world ship give <플레이어> <선박>` · `repair <플레이어>` · `recall <플레이어>` | `harbor.admin.world.ship` | 선박 지급·수리·회수 |
| `/harbor world event list` · `start <이벤트> [분]` · `stop <실행 ID>` | `harbor.admin.world.event` | 해상 이벤트 목록·시작·종료 |
| `/harbor world spot list` · `spot move <지역>` | `harbor.admin.world.spot` | 물고기 떼 위치, 즉시 옮기기 |
| `/harbor world plot info` · `tp <플레이어>` · `reset <플레이어>` · `transfer <원래 주인> <새 주인>` | `harbor.admin.world.plot` | 플롯 정보·이동·초기화·이전 |

## 콘텐츠 파일

| 파일 | 내용 | 주요 필드 |
|---|---|---|
| `world/regions.yml` | 지역 확장 (`regions.yml`과 같은 ID) | `order` `hourly_gold` `server` `spawn` `unlock`(`flags` `job_tier` `vehicle` `first_entry_only`) `areas` `docks`(airship·dive·pier) `stations`(shipyard·housing·decor_shop) `treasure_sites` `spot_candidates` `hidden_spots` `env` `air_pockets` `ice_area` |
| `world/ships.yml` | 선박 | `item` `base`(boat·chest_boat) `wood` `price` `speed` `cargo` `durability` `flags`(ice_break·storm·ocean) `requires` `upgrades`(`speed` `cargo` `hull`) `starter` `decor` `decor_donor` `engine_sound` `engine_pitch` `length` `beam` |
| `world/events.yml` | 해상 이벤트 일정 | `type` `regions` `area` `window`(`days` `start` `end`) `chance` `min_gap_h` `duration_min` `warn_min` `requires_flag` `max_per_season` `modifiers` `fish_effects` `sounds` `fx`(`color` `size` `reach` `zone`) + 형식별 값(`storm` 등) |
| `world/treasure.yml` | 보물 지도 보상 | `region_mult` `tiers`(`weight` `gold` `items` `picks` `region`) `hint_chance` |
| `world/ambience.yml` | 해역 분위기 (데이터팩 없이) | `music` `ambient` `shader`(`style` `sky_blend` `sky_tint` `fog_color` `fog_density` `fog_height` `grade_color` `grade` `water_color` `glow_color` `shafts` `mist` `glow` `particles` `blend`) `weather` `particles`(`type` `count` `radius` `height` `water` `color`) `phases`(`id` `time` `fade` `particles` `shader`(style·particles·blend 제외)) |
| `world/housing_decor.yml` | 장식 상점 | `kind`(block·furniture·tank) `material`·`block`·`furniture`·`model` `amount` `price` `reputation_min` `category` `size`·`fish`·`tank_model`·`tank_model_size`(tank) |

지역의 경계·진입 레벨·통발 자리는 Core `regions.yml`에 있다.

## 설정 값

`balance.yml` `world`:

| 키 | 내용 |
|---|---|
| `region` | `safe_distance` `push_speed` `dialog_cooldown_s` |
| `chart` | `step_count` `steps` `step_gold_ratio` `complete_mulbineul` |
| `treasure` | `fuzz` `exact_within` `claim_radius` `dig_seconds` |
| `ship` | `starter` `summon_water_radius` `summon_cooldown_s` `upgrade_cost` `repair_kit_ratio` `repair_kit_seconds` `ice_restore_s` `vanilla_accel` `fx`(`wake_period` `wake_ticks` `wake_min_speed` `wake_view` `wake_room` `wake_color` `top_speed` `pitch` `turn_ticks` `turn_lead` `waterline` `hide_boat`, 제안값) |
| `env` | `cold` `oxygen` `heat` |
| `spot` | `radius` `move_min_s` `move_max_s` `particle_radius` `radar_radius` `bite_wait` `rare_weight` `modifier_s` |
| `airship` | `interval_s` `capacity` `speed` `altitude` `board_radius` |
| `nautilus.return_after_s` | 노틸러스 회수 시간 |
| `housing` | `world` `server` `cell` `base_size` `large_size` `large_tier` `floor_y` `entity_limit` `redstone_limit` `anchor_limit` |
| `occupancy` | 서버 인원 발행 주기 |
| `event.check_s` | 이벤트 일정 확인 주기 |
| `tools` | 항해·탐험 도구 `conch_region` `conch_cooldown_s` `compass_seconds` `compass_cooldown_s` `compass_color` `telescope_cooldown_s` `telescope_boss_stale_s` (제안값) |

`stats` 절의 `boat_speed` `boat_damage` `debuff_damage` `debuff_duration` `env_rate` `cold_debuff_time` `chart_reward_gold` `event_forewarn_s` `feature_storm_sailing` `feature_hidden_spot` `feature_school_radar`가 World 수치를 보정한다.

## 다른 모듈과의 연결

- **제공 서비스:** `RegionService`, `ChartService`, `ShipService`, `HousingService`, `FishingSpotService`, `TreasureService`, `SeaEventService`, `RideService`
- **제어 API:** `ShipService.summon`(증서 사용과 같음, 대기 시간 무시 선택) · `recall` · `setDurability`(관리자, 1~최대), `HousingService.visit`(방문 정책 검사, 무시 선택) · `setMember` · `setVisitPolicy`(`/부두` 명령과 같은 DB 기록 + 서버 간 부지 변경 알림), `RideService.board`(`/비행선 <지역>`) · `launch`(관리자, 바로 출발) · `riding` · `queued` · `destination` · `stop`. 지역 해금은 따로 API가 없고 입장 조건의 플래그로 한다. Skript 문법은 harbor-skript 문서의 월드 절.
- **확장 지점:** `DisplayAnchor`(Collection 개인 어항 자리), `ShipSkinProvider`(Shop 선박 스킨)
- **이벤트:** `RegionEnterEvent`, `RegionLeaveEvent`, `RegionFirstVisitEvent`, `RegionBlockedEvent`, `ChartProgressEvent`, `ShipSummonEvent`, `ShipWreckedEvent`, `FishingSpotMovedEvent`, `TreasureClaimedEvent`, `SeaEventWarnEvent`, `SeaEventStartEvent`, `SeaEventEndEvent`, `PlotLoadedEvent`, `PlotUnloadedEvent`, `PlotLikedEvent`, `DisplayAnchorChangedEvent`
- **Fishing 확장 지점 구현:** `RegionKeyResolver`(세부 구역 판정), `TreasureDropHook`(보물 지도 드롭). 해상 이벤트의 낚시 효과는 `harbor:event` 메시지로 Fishing에 보낸다.
- **선택 의존:** Economy(조선소 결제 `ShopService.charge`, 수리 `RepairService`), Npc(평판 등급·대화), Season(시즌 훅)
- World는 Quest·Collection·Shop에 의존하지 않는다. 그쪽이 World api에 등록한다.
- **원장 사유:** `TREASURE`, `HOUSING_DECOR`, `SHIP_PURCHASE`, `SHIP_UPGRADE`, `CHART_REWARD`, `TOURNAMENT_REWARD`, 선박 수리는 `REPAIR`

## 주의 사항

- **Phase 1 검증 항목:**
  - 보트 속도 보정: 조종자가 앞으로 누르는 동안 틱마다 가속을 더하는 방식. 기준값은 `vanilla_accel`.
  - 해피 가스트 비행선 조종 방식
  - 보물 지도 위치 표시: Paper API가 없어 위치 표시 막대 대신 액션바로 보여 준다.
- 탈것 엔티티는 저장하지 않는다. 서버가 꺼지면 비행선 탑승자를 도착지로 옮긴다.
- 구조물(.nbt)은 아직 준비되지 않았다. 해도 그림은 서버에서 지역마다 `chart survey`를 한 번 돌려야 육지가 나온다. 해도·보물 지도 아이템 아이콘은 `models-src/pack`에 있고 서버 팩에 복사해야 쓰인다.
- 좌표·이벤트 확률·내구도 등 문서에 없는 값은 모두 제안값이다.

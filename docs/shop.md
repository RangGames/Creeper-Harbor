# Harbor-Shop

유료 재화 진주와 그 사용처(코스메틱 상점, 시즌 패스, 진주 보물함), 후원 등급 구독, Tebex 결제 수신을 맡는다.

원칙('6. BM 기획' 1장):

- 진주는 골드·물비늘·어종과 교환할 수 없다.
- 유료 상품은 거래·경매할 수 없다.
- 코스메틱은 계정 영구 소유다.
- 보물함 확률을 공개한다.
- 결제로 성능이 오르지 않는다.

## 주요 기능

- **진주:** Tebex 결제로 충전한다 (10원 = 진주 1개, 보너스 없음). 잔액과 내역은 `/진주`로 본다. 진주는 Core 원장과 같은 도구로 `pearl_ledger`에 따로 기록한다.
- **진주 상점 (`/진주상점` · `/상점`):** 탭은 진열(주간 로테이션) · 상시 · 시즌 한정 · 묶음이다.
  - 분류: 낚싯대 스킨 · 줄 효과 · 포획 연출 · 보트 스킨 · 펫 · 칭호 테두리 · 이름 색 · 채팅 아이콘 · 이모트 · 옷 · 모자 · 손 치장 · 등 장식 · 풍선 · 어항 테마 · 하우징 장식
  - 전설 어종 기념 스킨은 그 어종을 직접 잡은 사람만 산다.
  - 묶음은 계정당 구매 한도와 판매 주차가 있다 (예: 첫 항해 패키지).
- **보관함 (`/보관함`):** 가진 코스메틱을 보고 장착한다. 처음에는 가진 종류별 아이콘(보유 수·장착 중인 것)이 나오고, 누르면 그 종류만 등급 높은 순·이름 순으로 보인다. 아래 줄에 전체 보기·칭호 슬롯·치장 보이기 설정이 있다.
  - **펫:** 플레이어를 따라다니는 리그다. 보스전 중에는 숨긴다. MCPets처럼 자기 위치를 갖고, 주인이 `follow_distance`보다 멀어질 때만 걸어서 따라온다 (멀수록 빨라지고 `teleport_distance`를 넘으면 옆으로 순간이동). 화면을 돌려도 펫은 그대로이고, 가만히 있을 때는 천천히 주인 쪽을 본다. 땅·물 높이를 찾아 물 위에서는 수면에 떠 있고, 배(탈것)를 타면 뱃머리(`perch_forward`·`perch_height`)에 앉아 매 틱 따라온다. 우클릭하면 쓰다듬기(하트·`pet_sound`·폴짝). 주인이 웅크린 채 우클릭하거나 `/펫`을 쓰면 펫 돌보기 Dialog(기다려/따라와 · 이름 짓기 · 이름 지우기 · 다른 사람 교감 허용/금지)가 열린다. 이름은 머리 위 텍스트 디스플레이(리그 루트에 태움, 펫을 보는 사람에게만)로 보이며 `name_max_length`자 이하 일반 문자만 받고, 프록시 채팅 금칙어(`harbor-proxy.yml chat.banned_words`, 띄어쓰기·기호를 빼고도 검사)가 들어가면 거절한다 (`shop.pet.name_banned`). 이름·교감 금지는 Core 영구 플레이어 플래그 `shop/pet_name`(값 = 이름)·`shop/pet_private`라 서버를 옮겨도 유지되고, 교감 금지면 다른 사람이 우클릭해도 액션바 안내만 나온다. 클릭은 Interaction 히트박스로 받고, 낚싯대를 든 사람에게는 히트박스를 숨겨 던지기를 막지 않으며 찌·화살은 통과한다. 리그에 `walk`(따라갈 때)·`swim`(물 위)·`sit`(배 위)·`happy`(쓰다듬기, `mode: once`) 애니메이션이 있으면 쓰고, 없으면 기본 애니메이션 (갈매기 `rigs/shop.yml`에 넣어 둠). 가만히 있을 때 `pet.voice`의 리그별 소리로 가끔 울고(간격·피치 무작위, 가끔 `happy`, 펫이 보이는 사람에게만), 낚시 서버에서는 주인이 물고기를 낚으면 하트·물보라와 함께 주인 쪽을 보고 폴짝 뛰며 운다 (`pet.catch_reaction`. 영웅 이상·★5·크기 상위 10%·첫 포획이면 더 크게, `bridge/FishingBridge` → `cosmetic/PetReactions`). 갈매기·수달 울음은 sounds.yml `pet.seagull`·`pet.otter`(팩 소리가 없으면 앵무새·여우 소리). 이동 방식은 펫(리그)마다 `pet.rigs`로 정한다: 목록에 없는 펫(갈매기)은 날아다녀 땅 위로 `hover_height`만큼 떠서 벽도 지나가고, `movement: walk` 펫(수달)은 땅을 딛고(리그 원점 = 발) `step_up`만큼 오르고 `step_down`만큼 내려가며, 벽에 막히면 45°·90° 옆으로 돌아가 보고(지난번에 돈 쪽 먼저) 안 되면 기다린다. 따라가는 동안 `stuck_ticks` 넘게 주인에게 가까워지지 못하면 주인 옆(설 수 있는 곳, 없으면 주인 자리)으로 순간이동한다. 걷는 펫도 물에서는 수면에 떠서 `swim`(수달은 배를 하늘로 뒤집고 물장구), 배 위에서는 `sit`이고 앉는 높이·걷는 속도는 `pet.rigs`의 `perch_height`·`move_speed`로 따로 줄 수 있다. 수달 모델: 초콜릿색 몸통, 옅은 황갈색 머리와 크림색 주둥이, 작은 둥근 귀, 납작한 꼬리, 짧은 네 다리(뒷발은 물갈퀴) — `models-src/cosmetic/cosmeticrigs.py`.
  - **포획 연출:** Fishing 포획 연출의 색·모양을 바꾼다 (강도는 등급 기준).
  - **보트 스킨:** World 선박 외형.
  - **낚싯대 스킨:** 장착하면 낚싯대 모델만 바뀐다. 스킨은 아이템이 아니라 플레이어 것이라, 낚싯대를 버리거나(던지기·사망·상자 파괴로 땅에 떨어짐) 상자 같은 보관함에 넣으면 원래 모델로 돌아가고, 다시 줍거나 보관함에서 꺼내면(또는 손에 들면) 그 사람이 장착한 스킨이 바로 다시 입혀진다 (엔더 상자는 그대로). 보관함은 넣고 빼는 순간(클릭·드래그 다음 틱)에 맞추므로, 여러 명이 같은 상자를 열어 두어도 남의 스킨을 든 채 꺼낼 수 없다. 다른 사람이 줍거나, 경매장에 올리면(Economy가 `CosmeticService.stripSkin`을 클래스 이름으로 찾아 부름) 원래 모델로 돌아간다.
  - **어항 테마:** Collection 개인 어항.
  - **칭호 테두리 · 채팅 아이콘 · 이름 색:** 채팅 줄에 들어간다. Core `ChatTags`에 `<title>`(장착 칭호를 테두리 글리프로 감쌈, 없으면 `[칭호]`)·`<chat_icon>`(장착 아이콘, 없으면 후원 등급 아이콘)을 등록하고, 이름 색은 표시 이름(`<display_name>`)·탭 목록 이름·머리 위 이름표에 들어가며 장착·해제 즉시 바뀐다. 형식은 messages_ko.yml `chat.format`·`chat.party_format`.
    - `content/titles.yml`을 변경하면 Gradle이 `generateTitleFrames`로 칭호별 테두리 이미지, 폰트와 Shop 글자 목록을 함께 갱신한다. 원본 팩 위치가 다르면 `-PpackDir=<팩 폴더>`를 지정한다. 생성 시 Node.js와 팩의 `assets/minecraft/font/pretendard.ttf`가 필요하다. 기존 산출물이 최신이면 설치와 생성을 건너뛴다.
    - 한 칭호에 여러 색을 쓰려면 `<aqua>시즌 1 <gold>정점에 선 자`처럼 색이 바뀌는 위치마다 색 태그를 연다. 수동으로 갱신할 때는 저장소 루트에서 `npm ci --prefix models-src/ui`와 `node models-src/ui/title_frames.cjs <TTF 경로>`를 실행한다. `TitleFramesTest`로 실제 칭호·테두리와 팩의 문자 누락을 확인한다.
  - **옷 · 모자:** 장비 패킷으로 보이는 겉모습이다 (HMCCosmetics의 갑옷 칸처럼, 코드는 새로 작성). 본인에게도 보내며(`accessory.show_own_outfit`, 인벤토리 갑옷 칸에도 보인다) 인벤토리 클릭·닫기 뒤 다시 보낸다. 관전 모드에서는 본인에게 보내지 않는다. 크리에이티브 클라이언트는 인벤토리를 서버로 되보내므로, 가짜 아이템(PDC `harbor:shop_look` 표시)이 돌아오면 그 갑옷 칸은 진짜 아이템으로 바꿔 받고 다른 칸·버리기는 거부해 진짜가 되지 않는다. 보고 있는 사람에게 장비 패킷(`sendEquipmentChange`)으로 옷 아이템을 보낸다. 실제 갑옷·능력치는 그대로이고, 갑옷이 바뀌거나 새로 보이게 되면 다시 보낸다. 옷은 `slot`(head·chest·legs·feet) + `equipment`(팩 `assets/<ns>/equipment/<이름>.json`, 갑옷 층으로 그림), 모자는 `model`(머리 위에 그 모델)을 쓴다. 모자와 옷은 따로 장착한다.
  - **손 치장:** 실제 왼손이 비어 있을 때만 다른 사람에게 왼손에 든 모습(`model`)으로 보인다 (HMCCosmetics의 왼손 칸). 방패·지도 같은 실제 왼손 아이템을 가리지 않는다.
  - **내 치장 숨기기:** `/치장숨기기 [나만|모두|끄기]` 또는 보관함의 보이기 설정 버튼(보임 → 나에게만 숨김 → 모두에게 숨김). 모두에게 숨기면 옷·모자·손 치장·등 장식·풍선·펫·선박 장식을 숨기고(낚싯대 스킨·연출·채팅 꾸밈은 그대로), 나에게만 숨기면 다른 사람에게는 보이고 내 화면에서만 옷·모자·손 치장·등 장식·풍선·펫이 안 보인다. 인자 없이 쓰면 보임 ↔ 모두에게 숨김. Core 영구 플레이어 플래그 `shop/cosmetics_hidden`(모두)·`shop/cosmetics_hidden_self`(나만)라 서버를 옮겨도 유지된다.
  - **머리 위 이름표:** 바닐라 이름표는 계정 이름만 보이고 색은 스코어보드 팀으로만 바꿀 수 있는데, 팀은 CMI(이름표·충돌·발광)가 쓰고 있다. 그래서 클라이언트에만 있는 글자 디스플레이를 등 장식처럼 패킷으로 플레이어에 태운다(`cosmetic/NameTagManager`, `RiderDisplay`). 탑승자가 있어도 바닐라 이름표는 그대로 그려지므로, 이름표 플러그인들처럼 플레이어가 속한 팀(CMI 팀, 없으면 Harbor 팀 `harbor_nametag`)의 이름표 표시 옵션만 `never`로 바꿔 바닐라 이름표를 숨긴다 (팀의 다른 설정은 그대로, 매 틱 다시 맞춘다. `name_tag.enabled: false`면 되돌린다). 글자는 표시 이름(닉네임 + 이름 색 또는 후원 색, 그라데이션 그대로)이고, 메인 스코어보드 팀의 접두사·접미사(CMI `/cmi nameplate`)를 앞뒤에 붙인다. 모두에게 치장을 숨기면 색 없이 이름만 보인다. 투명·사망·관전 중이면 안 보이고, 웅크리면 벽 너머로 안 보이고 흐려진다(바닐라와 같음). 보는 사람이 플레이어를 놓치면(거리·월드 이동·퇴장) 그 사람 화면에서 클라이언트 전용 탑승 엔티티(이름표·등 장식)를 지운다. 끄려면 `name_tag.enabled: false`.
  - **염색:** `dyeable: true`인 옷·모자·손 치장·등 장식·풍선은 보관함 목록에서 Shift+클릭하면 염색 메뉴가 열린다 (HMCCosmetics 염색 메뉴처럼, 코드는 새로 작성, 무료). 염료 16색 + `dye.presets` 색 + 기본색 되돌리기. 좌클릭은 염색, 우클릭은 그 색으로 마네킹 미리보기. 고른 색은 `cosmetics_owned.dye`(Shop 마이그레이션 V2)에 저장해 서버를 옮겨도 유지되고, 다른 사람·나·마네킹에 보이는 모든 겉모습 아이템에 `minecraft:dyed_color`로 실린다. 에셋이 염색용이어야 색이 바뀐다: equipment 층에 `"dyeable": {"color_when_undyed": …}`(회색 텍스처, 염색하지 않을 부분은 다른 층), item_model은 `tints: [{type: minecraft:dye, default: …}]` + 염색할 면에 `tintindex: 0`(회색). 예시는 노란 비옷(`models-src/outfit/outfitgen.py`, `raincoat.png` + `raincoat_overlay.png`)과 밀짚모자 띠(`models-src/cosmetic/cosmeticwear.py`, `cosmeticrigs.DYE_TINTS`).
  - **옷장 미리보기:** 상점·보관함에서 옷·모자·손 치장·등 장식·풍선·낚싯대 스킨을 우클릭하면, 내 스킨을 입힌 마네킹(26.x Mannequin)이 내 앞에 나에게만 보인다 (HMCCosmetics 옷장 대신). 지금 장착한 치장 위에 고른 것을 실제로 입혀 천천히 돌며, `wardrobe.preview_seconds`가 지나거나 멀어지면 사라진다. 옷·모자·손 치장은 본인 화면에 안 보이므로 자기 모습을 보는 방법이기도 하다.
  - **메뉴 아이콘:** 치장 아이템 정의는 `minecraft:display_context` 선택으로 메뉴 칸(`gui`)에서는 32×32 아이콘(`<id>_icon`), 머리·손·디스플레이에서는 3D 모델을 쓴다 (`models-src/cosmetic/cosmeticicons.py`).
  - **등 장식 · 풍선:** 등 장식은 HMCCosmetics처럼 클라이언트에만 있는 아이템 디스플레이를 패킷으로 만들어 플레이어에 태운다(`cosmetic/RiderDisplay`, NMS). 클라이언트가 직접 플레이어에 붙여 그려 위치 지연이 없고, 서버는 탑승을 모르므로 텔레포트를 막지 않는다 (서버 쪽으로 태우면 Paper가 다른 월드 텔레포트를 막는다). 방향은 클라이언트가 몸통을 그리는 규칙대로 계산한 몸 방향(고개를 50° 넘게 돌리거나 걸을 때만 따라 돎)과 자세(웅크리기는 목을 축으로 앞으로 기울임, 수영·활공은 눕힘, 잠자기는 숨김)를 디스플레이 변환으로 보내 클라이언트가 `accessory.follow_ticks` 동안 보간한다. 본인에게는 따로 사본을 태우고(`accessory.show_own_backpack`), 잠수하면 본인의 낚시 가방·크리퍼 가방·거북 등껍질만 수중 모델로 전환한다. 불투명도는 면당 약 25%이고 카메라 앞 1블록부터 0.35블록까지 약 5%로 낮아진다. 수면 위로 나오면 6틱 뒤 복구한다. 팩 빌드가 원본 모델과 염색 정보를 유지한 수중용 모델을 만든다. 풍선은 서버 디스플레이로 오른쪽 어깨 위로 느리게 따라오며 흔들리고 끌려오는 반대쪽으로 기울며, 손과 풍선 매듭은 마인크래프트 기본 끈으로 이어진다. 옷장 미리보기에도 같은 끈을 표시하며, 매듭 쪽 엔티티는 클라이언트에만 존재한다. 관전 모드·투명·펫 숨김 조건(보스전 등)에서는 숨긴다.
  - **이모트:** `/이모트`(장착한 것 = 메인 이모트) · `/이모트 <이름>`(가진 것) · 웅크린 채 F(이모트 창, `emote.quick_key`). 이모트 창(`cosmetic/EmoteWheelScreen`)은 월드 위에 뜨는 3×3 칸이고 가운데 큰 칸이 메인 이모트다. 좌클릭으로 쓰고, 우클릭(빈 칸은 그냥 클릭)으로 가진 이모트 목록을 열어 그 칸에 넣는다. 이미 다른 칸에 있는 이모트를 넣으면 두 칸이 바뀐다. 바깥 8칸은 `cosmetics_equipped`에 `emote_wheel_<칸>` 슬롯 키로 저장한다(칸 번호 0~8, 가운데 4는 장착 슬롯 `emote`). 창은 6줄 상자 화면(`BareScreen`)이고 칸 그림·포즈 그림은 제목의 `harbor:emote` 글꼴 글리프다. 아래 줄 칸은 플레이어 인벤토리 줄을 쓰므로, 창이 열린 동안 아이템 패킷을 바꿔 보내 자기 아이템은 보이지 않는다(`EmoteWheelPackets`, 핫바도 비어 보임). 동작은 `wave`(손 흔들기·물보라) · `big_catch`(든 Harbor 물고기를, 없으면 `emote.fish_model`을 머리 위로 들어 올림) · `cheer`(환호·폭죽 입자) · `clap`(양손 번갈아 박수·탁 소리) · `dance`(박자마다 웅크렸다 일어나며 팔을 흔들고 음표 입자와 노트블록 뱃노래) · `heart`(앞 허공에 분홍 하트를 그린 뒤 하트 입자) · `think`(머리 위 퀘스트 물음표 글리프가 퀘스트 느낌표로 바뀌며 딩, `shop.emote.mark_think`·`mark_idea`) · `shiver`(바닐라 얼어붙음 떨림을 잠깐 걸어 다른 사람에게 몸이 덜덜 떨려 보임, 눈송이·입김. 그동안 동상 피해는 막고 끝나면 녹임) · `sit`(발밑에 보이지 않는 디스플레이 좌석을 놓고 태워 그 자리에 앉은 자세. 웅크리면(바닐라 내리기) 일어나고 좌석 자리에 그대로 선다. Shift+F로 시작했으면 Shift를 뗄 때 앉는다. 최대 `emote.sit_max_seconds`) · `nap`(가구 침대와 같은 방식: 땅속에 낮춘 보이지 않는 좌석에 태우고 플레이어를 투명하게 한 뒤, 플레이어 스킨·갑옷을 입힌 Mannequin을 SLEEPING 자세로 그 자리에 눕힌다(`NapBody`). 본인도 3인칭에서 누운 모습이 보인다. 머리 위 `Zzz`·코골이. 웅크리면 일어나 원래 자리에 서고 최대 `emote.nap_max_seconds`. 서버가 도중에 꺼져도 다음 접속 때 투명을 푼다) · `taunt`(약 올리기, 추가 제안: Model Engine이 있으면 플레이어를 투명하게 하고 그 자리에 플레이어 스킨을 입은 자세 모델 `emote_body`(`cosmetic/EmoteBody`, 블루프린트 `ModelEngine/blueprints/Harbor/emote_body.bbmodel`은 서버 폴더 `tools/emote_body.py`가 만든다. 동작 이름과 같은 반복 애니메이션)를 세워, 오른손의 흰 L을 이마 옆에 대고 한 발씩 깡충거리며 다리를 옆으로 차는 춤을 5초 춘다. 모델은 시작한 자리에 서 있어 자리를 뜨면 끝난다. 땅 위에 서 있지 않거나 Model Engine·블루프린트가 없으면 웅크렸다 펴기와 팔 흔들기로 대신한다. 둘 다 노트블록 플루트 놀림 가락) · 같은 몸 모델을 쓰는 자세 이모트 14종(추가 제안, `EmoteMotions.POSED`에 길이, `posedFx`에 소리·입자): `salute`(경례) · `bow`(허리 숙여 인사) · `jacks`(팔 벌려 뛰기) · `flex`(두 팔 벌려 힘주기) · `shrug`(어깨 으쓱) · `facepalm`(이마 짚고 고개 젓기) · `laugh`(배 잡고 웃기) · `spin`(제자리 돌기) · `robot`(끊어지는 로봇 춤) · `cry`(얼굴 가리고 울기, 물방울) · `point`(앞 가리키기) · `disco`(팔 위아래로 찌르기, 베이스 가락) · `hooray`(두 팔 들고 뛰기) · `cancan`(다리 높이 차기, 실로폰 가락). 새 자세 이모트는 `tools/emote_body.py`의 `ANIMATIONS`에 동작 이름으로 애니메이션을 넣고 `POSED`·`CosmeticDef.EMOTES`·이모트 창 그림 순서에 이름을 더하면 된다. `sit`·`nap`은 땅 위에 서 있을 때만(탈것·수영·활공·비행 중 불가) 쓰고, 그동안 다시 이모트를 쓰면 끝난다. 한 번에 하나, `emote.cooldown_seconds` 쿨다운. 피해를 받거나 죽거나 나가면 바로 끝나고 바꾼 자세·웅크리기·얼음 상태를 되돌린다 (동작 구현은 `cosmetic/EmoteMotions`).
- **시즌 패스 「항해 일지」 (`/패스`):** 50단계, 무료·프리미엄·프리미엄+(즉시 10단계) 트랙이 있다.
  - 시계는 일간 퀘스트, 나침반은 주간 퀘스트, 상자는 단계별 보상을 연다. 패스를 열기 전에도 여섯 목표가 동시에 진행되며 완료 즉시 패스 경험치를 받는다. 길드 게시판 수락 횟수는 사용하지 않는다.
  - 매일 자정에 일간 목표가 갱신된다. 첫 물고기, 누적 10마리, 고급 이상 2마리로 각각 200 EXP를 받는다.
  - 월요일 자정에 주간 목표가 갱신된다. 서로 다른 3일에 낚시 성공, 누적 70마리, 고급 이상 12마리로 각각 1,000 EXP를 받는다. 단계당 1,000 EXP이며 주당 최대 7,200 EXP다.
  - 보상은 코스메틱·칭호·진주이며 단계 도달 시 자동 지급한다. /패스는 다음 보상이 있는 쪽을 열고, 무료와 프리미엄 보상을 단계별로 정렬하고 오른쪽에 프리미엄+ 전용 보상을 표시한다. 지급한 보상에는 광택이 난다.
  - Social이 있는 서버에서는 캐릭터 아래에 단계와 진행률이 표시된다. 패스가 없는 시즌에는 이 줄을 비운다.
- **진주 보물함 (`/보물함`):** 확률표를 공개하는 코스메틱 뽑기다. 1회·10회를 고른다.
  - 50회 안에 최상위 등급이 확정된다 (시즌 안에서 이월).
  - 중복은 진주 조각으로 바뀌고, 조각으로 교환할 수 있다.
  - 기능 스위치 `features.chest`(기본 꺼짐, 시즌 2 이후).
- **시즌 번호:** `season/seasons.yml`에서 시즌 번호 1은 CBT(항해 일지 `pass/cbt`, 25단계 칭호 새벽 항해사), 2가 정식 시즌 1이다. 그래서 시즌 1 패스(`pass/s1`)·항구 축제·시즌 한정 낚싯대 스킨은 `season: 2`, 진주 보물함(시즌 2 이후)은 `season: 3`이다.
- **선물 (`/선물`):** 다른 플레이어에게 코스메틱을 선물한다. 하루 5회이고, 플레이 시간 5시간 이상이어야 한다 (현금 거래 우회 방지).
- **닉네임 표시 변경권 (`/닉네임`):** 진주 500, 2~12자. 프록시 채팅 금칙어가 들어간 이름은 결제 확인 전에 거절한다 (`shop.name.banned`).
- **크리에이터 코드 (`/크리에이터`):** 코드를 등록해 크리에이터를 후원한다. 기능 스위치 `features.creator_codes`(기본 꺼짐).
- **항구 축제 (`/축제`):** 서버 공동 후원 목표. 달성하면 보상 코스메틱, 참여자는 칭호를 받는다. 기능 스위치 `features.festival`(기본 꺼짐).
- **후원 등급:** 항구 후원자(`harbor`)·선단 후원자(`fleet`) 월 구독이다.
  - 월 진주(300·700), 이름 색, 채팅 아이콘, 칭호를 준다. 선단 후원자는 월 한정 코스메틱도 받는다.
  - 등급별 `cosmetics`(소유형, 해지 뒤에도 유지)는 그 등급인 동안 접속·등급 변경 때 지급한다. 선단 후원자는 전용 선박 깃발 `cosmetic/donor_fleet_flag` ('6. BM 기획' 3.2).
  - 해지 뒤 3일 유예한다.
  - 등급은 Redis `harbor:donor`에 실어 프록시 우선 대기열과 다른 모듈이 읽는다.
- **도감 치장품:** Collection 도감 이정표를 달성하면 정해진 코스메틱을 자동으로 준다.
- **스토리·보스 치장품 (추가 제안):** 퀘스트가 세운 플래그(`flag_rewards`)와 Boss 전리품(`loot.cosmetics`)으로 무료 코스메틱(`availability: free`, 선물 불가)을 준다. 받으면 "치장 획득!" 알림이 뜬다 (`shop.cosmetic_reward`). 지금 있는 것: 한결의 털외투(5장), 백색 철갑상어 방한 외투·용암 내열 낚싯대·공허 낚싯대 외형(보스). 모델은 `models-src/outfit/outfitgen.py`(외투 장비 층), `models-src/rod/gen/rodskins.py`(낚싯대 외형).
- **결제 수신 (Tebex 웹훅):** 한 서버(로비 권장)에서만 켠다.
  - 서명을 검증하고, 수신함에 넣은 뒤 처리한다. 실패하면 1·5·30분 뒤 재시도하고, 5번 실패하면 관리자에게 알린다.
  - 매일 새벽 최근 48시간 결제를 Tebex와 대조한다.
  - 환불·지불 거절이 오면 지급한 진주를 되돌린다. 잔액은 음수가 되지 않고, 모자란 만큼은 미납으로 남아 다음 충전에서 먼저 갚는다. 관리자는 계정을 잠글 수 있다.
  - 매일 새벽 진주 원장 합계와 잔액을 한 서버가 대조하고, 틀리면 관리자에게 알린다.

## 미사용 상품 청약철회

- 진주 상점 하단의 책이나 `/청약철회`를 열고 주문을 누르면 회수할 상품과 돌려받을 진주를 확인할 수 있다. 확정 시 해당 구매로 추가된 치장만 회수하고 무료·유료 진주를 차감했던 원래 묶음으로 돌려준다. `/진주`에서 청약철회 내역을 확인할 수 있다. 현금 충전·결제 취소는 결제 시스템에서 따로 처리한다.
- 기본 기한은 주문 시각부터 7일이다. `shop/shop.yml`의 `returns.days`로 기간을, `returns.cosmetics`와 `returns.bundles`로 단품과 묶음의 적용 여부를 정한다. 설정 변경은 이후 주문부터 반영된다. 철회 가능 시간이 끝나도 상품은 그대로 보유한다.
- 첫 장착, 염색, 감정표현 사용, 전시장 어항 테마 적용 시 주문의 철회 기회가 종료된다. 미리보기와 목록 조회는 사용에 포함하지 않는다. 묶음은 새로 받은 구성품을 하나라도 사용하면 전체가 제외된다. 철회한 주문은 구매 횟수에 포함하지 않는다.
- 선물·패스·보물함·닉네임 변경·지급품 및 사용 이력이 남지 않은 기존 주문은 자동 처리에서 제외한다. 계정 잠금, 미납, 결제 취소, 소유권 불일치 상태에서 지급하지 않는다.
- 하단 시계로 마감순과 최신순을 바꾸고 비교기로 기한 만료 24시간 이내 접속 알림을 켜거나 끈다. 설정은 계정별로 유지된다.
- 창을 열고 나서 사용하거나 기한이 만료될 수 있다. 확정할 때 지갑 잠금을 잡은 뒤 소유권·기한·최초 사용 여부를 다시 검사한다. 원장, 차감 묶음, 보유품 회수, 철회 상태는 한 트랜잭션으로 처리한다. 이력은 `shop_return_window`, 차감 명세는 `shop_return_lot`, 개인 설정은 `shop_return_settings`에 저장한다.

## 플레이어 명령

| 명령 | 권한 | 설명 |
|---|---|---|
| `/상점` · `/상점 진열\|상시\|시즌\|묶음` | `harbor.shop` | 코스메틱 상점 (탭 바로 열기) |
| `/보관함` | `harbor.shop` | 코스메틱 보관함·장착 |
| `/패스` | `harbor.shop` | 시즌 패스 |
| `/진주상점` | `harbor.shop` | 주간·상시·시즌·묶음 상품과 청약철회 |
| `/청약철회` | `harbor.shop` | 미사용 주문 확인, 철회 확정, 정렬과 알림 설정 |
| `/진주` | `harbor.shop` | 진주 잔액·내역 |
| `/보물함` | `harbor.shop.chest` | 진주 보물함 (`features.chest`) |
| `/축제` | `harbor.shop` | 항구 축제 진행 |
| `/선물 <플레이어> <상품명>` | `harbor.shop` | 닉네임 뒤에 Tab을 눌러 판매 중인 선물용 상품을 고른다. 예시 `/선물 SeaWind 산호 낚싯대`. 기존 상품 ID도 허용하며 확인 후 결제한다. |
| `/닉네임 <이름>` | `harbor.shop` | 한글·영문·숫자·밑줄 허용. 길이와 금칙어를 확인한 뒤 변경 확인창 표시 |
| `/크리에이터 <코드>` | `harbor.shop` | 크리에이터 코드 등록 |
| `/이모트` · `/이모트 <이름>` | `harbor.shop` | 메인 이모트 / 가진 이모트 쓰기 (웅크린 채 F는 이모트 창) |
| `/치장숨기기 [나만\|모두\|끄기]` | `harbor.shop` | 내 치장 숨기기 (나에게만·모두에게)·보이기 |
| `/펫` · `/펫 이름 <이름>` · `/펫 이름지우기` · `/펫 교감 허용\|금지` | `harbor.shop` | 펫 돌보기 메뉴, 펫 이름, 다른 사람 교감 허용 여부 |

## 관리자 명령

`/harbor admin shop …`은 `harbor.admin.shop`과 아래 하위 권한이 필요하다.

| 명령 | 권한 | 설명 |
|---|---|---|
| `/harbor admin shop pearl give\|take <플레이어> …` | `harbor.admin.shop.pearl` | 진주 지급·회수. `admin.pearl_confirm_over`(5,000)보다 많으면 다른 관리자 확인이 필요하다 |
| `/harbor admin shop pearl confirm <id>` | `harbor.admin.shop.pearl` | 다른 관리자의 대량 지급 확인 |
| `/harbor admin shop tx <거래>` | `harbor.admin.shop.tx` | 결제 거래 조회 |
| `/harbor admin shop inbox` · `inbox retry [id]` | `harbor.admin.shop.inbox` | 웹훅 수신함 보기·재처리 |
| `/harbor admin shop cosmetic give\|revoke <플레이어> <코스메틱>` | `harbor.admin.shop.cosmetic` | 코스메틱 지급·회수 |
| `/harbor admin catchfx` (GUI) · `<스킨> [등급]` · `cast <스킨>` · `card <스킨>` · `off` · `list` | `harbor.admin.shop.catchfx` | 포획·찌 착수 연출과 cm 숫자 스킨을 바로 재생(숫자는 예시 카드)하고, 끌 때까지 내 낚시에 그 스킨을 씀 (소유 불필요) |
| `/harbor admin shop flag <플레이어> lock\|unlock\|clear_debt` | `harbor.admin.shop.flag` | 계정 잠금·해제, 미납 지우기 |
| `/harbor admin shop chest stats <보물함>` | `harbor.admin.shop.chest` | 보물함 통계 |
| `/harbor admin shop reconcile` · `reconcile audit` | `harbor.admin.shop.reconcile` | Tebex 결제 대조 즉시 실행, 진주 정합성 검사 즉시 실행 |
| `/harbor admin shop pass exp <플레이어> <양>` | `harbor.admin.shop.pass` | 패스 경험치 지급 |
| `/harbor admin shop donor reconcile` · `donor show <플레이어>` | `harbor.admin.shop.donor` | 후원 등급 대조, 보기 |

## 콘텐츠 파일

| 파일 | 내용 | 주요 필드 |
|---|---|---|
| `cosmetics.yml` | 코스메틱 | `id` `name` `category` `availability`(permanent·rotation·season·pass·chest·donor·free) `grade` `price` `model` `dyeable`(옷·모자·손 치장·등 장식·풍선만) |
| `shop/products.yml` | Tebex 패키지 ↔ 지급 | `tebex_package_id`(겹치면 오류) `type`(pearls·pearls_custom·subscription·festival) `pearls` `tier` `price_krw` |
| `shop/rotation.yml` | 주간 로테이션 | `repeat` `weeks`(`week` `items`) |
| `shop/bundles.yml` | 묶음 | `price` `items` `account_limit` `weeks` |
| `shop/pass_s*.yml` | 시즌 패스 | `season`(시즌당 하나) `levels` `exp_per_level` `prices` `premium_plus_levels` `exp_sources` `rewards`(`level` `track` `cosmetic`·`pearls`·`title`) |
| `shop/chests.yml` | 보물함 확률표 | `price` `table_version` `pity` `shards` `exchange` `entries`(chest 전용 코스메틱, 등급 일치, 합계 100%) |
| `shop/catch_fx.yml` | 포획 연출 프리셋 | `pillar_particle` `pillar_colors` `firework` `firework_colors` `splash_particle` `sound` `shader`(셰이더 스킨: aurora · sakura · starfall · flame · thunder · tide · hearts · galaxy) |
| `shop/festivals.yml` | 항구 축제 | `season` `goal_krw` `rewards` `contributor_title` |
| `shop/creators.yml` | 크리에이터 코드 | `code`(겹치면 오류) `name` `share_rate` `supporter_title` |
| `shop/shop.yml` | 수치·기능 스위치 | 아래 표 |

보물함 확률표를 바꾸면 `table_version`을 올리고 바꾸기 전에 공지한다. 게임 안 확률표는 이 파일에서 그대로 만든다.

## 설정 값

### `content/shop/shop.yml`

| 키 | 내용 |
|---|---|
| `features` | `chest` `festival` `creator_codes` `gifting` `name_change` |
| `topup` | 결제 통화, 최소·단위 금액 |
| `admin.pearl_confirm_over` | 이보다 많은 관리자 지급은 다른 관리자 확인 |
| `gift` | `daily_limit` `min_playtime_hours` |
| `name_change` | `price` `min_length` `max_length` |
| `donor` | `grace_days`, 등급별 `monthly_pearls` `name_color` `chat_icon` `title` `cosmetics`(등급 동안 지급하는 소유형 코스메틱), `monthly_cosmetics` |
| `inbox` | `retry_minutes` `max_attempts` `poll_seconds` |
| `reconcile` | `hour` `window_hours` |
| `pet` | `view_distance` `follow_distance` `update_ticks` `max_parts` `teleport_distance` `move_speed` `hover_height` `perch_forward` `perch_height` `pet_cooldown_ticks` `pet_sound` `name_max_length` `step_up` `step_down` `stuck_ticks` `rigs.<리그 ID>.{movement, move_speed, perch_height}`, `voice.{enabled,min_seconds,max_seconds,volume,pitch_min,pitch_max,happy_chance,sounds,default}`, `catch_reaction.{enabled,big_grade,big_stars,big_size_ratio,hop,big_hop,hearts,big_hearts,sound,big_sound,volume}` |
| `catch_fx` | 등급별 빛기둥 높이·폭죽 여부 |
| `collection_rewards` | 도감 이정표 키 → 코스메틱 |
| `flag_rewards` | 플레이어 플래그 → 코스메틱 (추가 제안). 플래그가 켜지면 한 번 지급하고, 접속 때 빠진 것도 다시 확인한다. 예: `story/hangyeol_coat` → '한결의 털외투' (메인 5장 보상) |
| `emote` | `cooldown_seconds` `quick_key` `fish_model` |
| `accessory` | `backpack_back` `backpack_height` `backpack_yaw` `balloon_height` `balloon_side` `balloon_follow` `follow_ticks` `show_own_backpack` `show_own_outfit` |
| `wardrobe` | `preview_seconds` `distance` `turn_seconds` |
| `dye` | `presets`(염색 메뉴의 추가 색 `#rrggbb`, 9개까지) |
| `name_tag` | `enabled`(머리 위 이름표를 글자 디스플레이로) `height`(히트박스 꼭대기에서 글자 아랫면까지) |

### `plugins/Harbor-Shop/config.yml` (서버별, 비밀키 포함이라 커밋하지 않음)

| 키 | 내용 |
|---|---|
| `webhook.enabled` · `bind` · `port` · `path` | Tebex 웹훅 수신기. 내부 주소에만 묶고 앞단 리버스 프록시가 TLS를 맡는다 |
| `webhook.signature` · `secret` · `allowed_ips` | 서명 형식(`tebex_v1`·`hmac_body`), 비밀 키, 허용 IP |
| `webhook.process_inbox` | 이 서버가 수신함 처리기도 돌릴지 |
| `tebex.secret` · `payments_url` | 일일 결제 대조용 API |

## 다른 모듈과의 연결

- **로비:** Shop은 Season만 필수이고 Fishing·Collection은 선택이다. 로비에는 Shop·Season만 넣어 치장(옷·모자·손 치장·등 장식·풍선·펫·채팅 꾸밈)·상점·보관함을 쓴다. Fishing이 있을 때만 포획 연출·착수·cm 숫자 스킨(`bridge/FishingBridge`), Collection이 있을 때만 도감 치장품·어항 테마 소유 확인·기념 스킨 구매 조건(`bridge/CollectionBridge`)이 붙는다. Collection이 없는 서버에서는 기념 스킨을 살 수 없다.

- **제공 서비스:** `PearlService`, `CosmeticService`, `SeasonPassService`(`registerSource`로 경험치 출처 등록), `DonorService`
- **이벤트:** `PearlBalanceChangedEvent`, `CosmeticGrantedEvent`, `CosmeticEquipEvent`, `SeasonPassLevelUpEvent`, `DonorTierChangedEvent`, `FestivalProgressEvent`
- **쓰는 것:** Fishing(포획 연출 덮어쓰기), Collection(도감 이정표 → 코스메틱, 어항 테마 보유 확인 제공), Season(칭호, 주차, 패스 정리 훅)
- **선택 의존:** Fishing의 `FishCaughtEvent`로 패스 목표를 집계한다. World 선박 스킨(`ShipSkinProvider`), Boss 보스전 중 펫 숨김. 일부 이벤트는 클래스 이름으로 반사 구독한다.
- **원장 사유 (진주):** `TOPUP` `SUBSCRIPTION_MONTHLY` `DONOR_MONTHLY` `PASS_REWARD` `PASS_PREMIUM` `PASS_LEVEL_BUY` `CHEST_OPEN` `NAME_CHANGE` `GIFT` `SHOP_RETURN` `REFUND_REVERSAL` `CHARGEBACK_REVERSAL` `CHARGEBACK_RESTORE`

## 주의 사항

- Tebex 서명 형식은 법률·기술 검토 항목이다. Phase 3 착수 때 Tebex 최신 문서로 다시 확인한다. 결제 목록 API 주소도 마찬가지다.
- `products.yml`의 `tebex_package_id`는 예시 번호다. 실제 상점을 만든 뒤 바꾼다.
- `paper-plugin.yml`에 `harbor.admin.shop.festival` 권한이 있지만, 대응하는 `/harbor admin shop festival` 하위 명령은 지금 코드에 없다. `flag`의 빚 지우기 하위 명령 이름은 `clear_debt`다 (`paper-plugin.yml` 설명의 `debt clear`와 다름).
- 가격·확률·한도 중 문서에 없는 값은 제안값이다.

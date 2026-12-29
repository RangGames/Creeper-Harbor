# Harbor-Quest 사용법

퀘스트·의뢰 게시판·항구 연대기 모듈. 이 문서는 운영자·콘텐츠 디자이너용 요약이다. 설계는 CreeperWiki docs 20 6장.

## 플레이어

| 명령 | 하는 일 |
|---|---|
| `/퀘스트` | 진행 중인 퀘스트, 받을 수 있는 퀘스트, 완료 기록을 탭별로 연다. 아이콘에 마우스를 올리면 지금 할 일과 남은 수량, 보상 요약, 조작법을 볼 수 있다. |
| `/퀘스트 목록` | 예전 Dialog 목록 |
| `/퀘스트 표시` | 화면 위 추적 보스바를 모든 추적 퀘스트에 켜기/끄기 (기본은 시간 제한 이벤트 퀘스트만. 목표 위치는 늘 위치 표시 막대에 뜬다) |
| `/퀘스트 추적 <퀘스트>` · `/퀘스트 포기 <퀘스트>` | 명령으로 추적·포기 |
| `/의뢰` · `/연대기` | 어부 길드 게시판 · 항구 연대기 |

### 퀘스트북 읽기

- **우클릭**하면 순서대로 해야 할 일과 순서에 상관없이 해도 되는 일을 구분해서 보여 준다. 각 목표에는 완료 여부, 수량, 필요한 도구나 장소가 표시된다. 조건과 보상은 한 쪽에 최대 8줄로 나누고, 이전·다음 쪽을 넘겨 읽을 수 있다.
- **납품**은 가방에 있고 잠금이 풀린 물건만 센다. 다른 목표를 끝낸 뒤에도 물건이 모자라면 부족한 수량이 표시된다. 물건을 모두 모은 뒤 지정된 주민에게 보고한다. 보고할 주민이 없는 의뢰는 표시된 대로 목록에서 좌클릭한다.
- **대화 다시 읽기**에서 부탁을 받은 장면과 직접 고른 답, 그에 대한 주민의 대답을 볼 수 있다. 아직 고르지 않은 답과 이전 저장 기록에 없는 선택은 표시하지 않는다. **더 물어보기**는 배경을 설명하는 별도 문답이다. 읽는 동안 진행도나 보상은 바뀌지 않는다.
- **좌클릭**하면 진행 중인 퀘스트를 추적한다. 받을 수 있는 퀘스트라면 시작 주민의 위치를 안내하고, 시작 주민이 없으면 수락 화면을 연다. **Shift + 우클릭**하면 포기할 수 있는 퀘스트의 확인 창을 연다.
- 의뢰 게시판에는 수락한 시점의 보상이 표시된다. 일일 의뢰를 이미 골랐다면 다른 후보는 잠긴다. 포기한 의뢰를 다시 받는 조건은 그대로 적용된다.

## 관리자

| 명령 | 권한 | 하는 일 |
|---|---|---|
| `/harbor quest editor [퀘스트]` | `harbor.admin.quest.editor` | 게임 안 퀘스트 편집기 |
| `/harbor quest gui <플레이어>` | `info` (버튼마다 `set`·`complete`) | 그 플레이어의 퀘스트 상태·목표 진행을 클릭으로 고친다 |
| `/harbor quest info · set · progress · complete · reset · board reroll · server` | 각 권한 | 예전 명령 그대로 |

관리 GUI와 편집기도 명령과 같이 모든 변경을 `admin_log`(`quest.*`)에 남긴다.

### 퀘스트 편집기

YAML을 몰라도 상자 GUI로 퀘스트를 만들고 고친다.

1. `/harbor quest editor`에서 퀘스트를 고르거나 **새 퀘스트**(유형 → ID → 이름)를 누른다.
2. 편집 화면에서 다음을 정한다.
   - 이름·설명: 입력 화면
   - 시작·보고 NPC: 좌클릭은 목록, 우클릭은 가장 가까운 NPC, Shift는 비우기
   - 요구 조건: 레벨·전직·주차·선행 퀘스트
   - 수락 제안 방식
   - 목표
   - 보상: 클릭으로 증감, 손에 든 Harbor 아이템 추가
3. 목표는 유형을 고른 뒤 대상을 고른다.
   - 대상 고르는 법: 낚기는 등급·어종·지역, 대화는 NPC, 방문은 **지금 서 있는 곳 + 반경**이나 지역
   - 수량·품질·문구·안내 위치도 여기서 정한다
4. **미리보기**는 저장될 YAML을 채팅으로 보여 준다. **저장**하면 다음 순서로 처리된다.
   1. `plugins/Harbor/content/quests/<파일>.yml`에서 그 항목만 바꿔 쓴다. 다른 항목의 주석·서식은 그대로다.
   2. quest 콘텐츠를 리로드한다.
   3. 검사에 걸리면 파일을 원래대로 되돌리고 오류를 채팅으로 보여 준다. 고치던 초안은 남아 있다.

알아 둘 것:

- **저장소 반영:** 서버에서 고친 파일은 DefaultContent가 "고친 파일"로 보고 기본값으로 덮어쓰지 않는다. 저장소 `content/quests/`에는 사람이 옮긴다.
- **주석:** 편집기로 저장한 항목 **안쪽**의 주석은 사라진다. 다른 항목의 주석은 남는다.
- **목표 `key`:** 저장된 진행을 이어 붙이는 기준이다. 편집기는 기존 목표의 key를 바꾸지 않는다. 불러올 때 생략된 key를 실제 값으로 적어 둔다.
- **목표 순서:** 바꾸면 차례대로(sequence) 퀘스트는 진행 순서가 바뀐다.
- **ID:** 만든 뒤에는 바꾸지 않는다.

## YAML로 쓸 때

목표는 기본형과 한 줄 축약형 둘 다 된다.

```yaml
objectives:
  - {key: mackerel, type: catch, target: fish/harbor_mackerel, count: 3}   # 기본형
  - {catch: fish/harbor_mackerel, count: 3}       # 축약형: key는 catch_harbor_mackerel
  - {talk: npc/bawi, waypoint: npc/bawi}          # key: talk_bawi
  - {visit: "point:harbor_main,-14,72,-50,8"}
  - {job_level: 5}                                # 값이 수량인 유형 (job_level · job_tier · reputation)
  - {release: "grade:rare+"}                      # 방류 (클라이맥스 뒤 /방류, quality_min 불가)
```

- **key 생략:** 축약형은 `유형_대상` key를 만든다. 기본형은 예전처럼 순서 번호(`o1`, `o2`…)다.
- **key가 겹칠 때:** 같은 대상을 두 번 쓰는 것처럼 key가 겹치면 `key:`를 직접 적는다.
- **축약형 제한:** 축약형에는 `type`·`target`을 같이 쓰지 않는다. 값이 수량인 유형에는 `count`도 쓰지 않는다.

보상의 `furniture`는 가구 아이템(furniture/furniture.yml)을 준다. 인벤토리가 차면 우편으로 간다.

```yaml
rewards:
  furniture:
    - {furniture: furniture/creeper_flag, amount: 1}
```

로비는 퀘스트를 보기만 하는 서버다. 로비에 서 있는 NPC가 주는 퀘스트는 `lobby: true`를 달면 로비에서도 받고·진행하고·보고한다 (NPC 느낌표·대화 연결, 플래그 목표, NPC에게 보고). 다른 퀘스트는 그대로 보기만 된다.

빠른 메뉴(G 키)는 열 때 서버로 신호가 없어서, 메뉴 버튼을 처음 누를 때 Core가 켜는 플래그로 확인한다: `{flag: tutorial/quick_menu}`.

수락 제안을 어떤 형태로 보여 줄지 퀘스트마다 정할 수 있다 (비우면 시작 NPC의 대화 방식을 따른다).

```yaml
- id: quest/region/harbor_tackle_errand
  offer_style: hologram     # dialog · hologram · title · chat · actionbar
```

## NPC 대화 방식 (Harbor-Npc)

항구에서 퀘스트를 주는 주민의 대사는 화면 아래에 나온다. 대사가 나오는 동안 클릭하면 문장이 모두 표시된다. 한 번 더 클릭하면 다음 쪽으로 넘어간다. 선택지가 보일 때는 휠로 답을 고르고 클릭으로 확정한다. 대사만 보일 때는 휠을 위로 돌려 앞쪽을 다시 읽을 수 있다. 여러 쪽짜리 대화의 마지막 선택지 목록에서는 **이전 대사 보기**를 고르면 된다.

수락 전에는 `play-content/quest-voices.yml`과 `quest_exchange`의 첫 대사를 우선 사용한다. 지역 연작의 소제목은 기록에서만 보여 준다. 플레이어가 답을 정하기 전까지 선택에 따른 후속 대사와 호감도 보너스는 공개하지 않는다. 최종 확인 화면에는 완료 조건과 보상이 나온다.

```yaml
# npcs.yml
- id: npc/peddler
  dialog_style: hologram
# dialogs/*.yml 노드
    rumor:
      pages: [...]
      style: title      # 노드마다 덮어쓰기
      auto: 5           # 말풍선·타이틀 등에서 5초마다 다음 쪽
```

대화 스타일을 개별 데이터에 지정할 수 있다. 현재 월드에서 진행하는 퀘스트 대화는 화면 아래 대화창을 공통으로 사용한다.

## 알림·표시 설정 (balance.yml `quest`)

```yaml
quest:
  journal:
    style: gui              # /퀘스트: gui 또는 dialog
  tracker:
    locator: true           # 추적 목표를 위치 표시 막대 waypoint로
    bossbar: true           # 추적 보스바 (기본은 시간 제한 이벤트 퀘스트에만)
    bossbar_all: false      # true면 모든 추적 퀘스트에 보스바가 기본
  notify:                   # chat · title · actionbar · none (쉼표로 여러 개). <사건>_main은 메인 퀘스트 전용
    accepted: chat
    accepted_main: chat, title
    ready: chat, actionbar
    completed_main: chat, title
```

타이틀·액션바 문구는 `messages_ko.yml`의 `quest.notify.title/subtitle/actionbar.<사건>`에 있다.

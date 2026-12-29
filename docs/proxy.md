# Harbor-Proxy

Velocity 프록시 플러그인. 접속 진입점(점검·제재·후원 등급·세션 잠금 확인), 본 서버 대기열, 서버·인스턴스 이동 지휘, 서버 간 채팅·공지 중계, 접속 기록·다계정 탐지, MOTD·서버 링크를 맡는다.

Common을 품고 있고 (DB 풀 5개, Redis 연결 1개) Paper API는 쓰지 않는다. 설정 폴더는 `plugins/harbor-proxy/`다.

## 주요 기능

- **로비 → 본 서버 대기열:** 처음 접속하면 로비에 들어간다. 리소스팩이 적용되면 출항 대기열에 자동으로 들어간다 (`queue.auto_join`). 끄면 로비에 머물고 `/출항`·NPC 대화·Skript로 출발한다. 같은 접속 안에서 로비로 돌아오면 팩을 다시 보내지 않도록 Redis `harbor:pack_applied:<uuid>`에 적용한 팩 묶음을 기록하는데, 프록시가 새 접속의 로그인 때와 종료 직전(아직 접속한 사람 것)에 이 기록을 지워 다음 접속에서는 항상 팩을 다시 받는다 (예전에는 퇴장 때만 지워, 프록시 재시작으로 끊긴 사람은 12시간 동안 팩 없이 들어왔다).
- **우선 줄:** 후원 등급(Redis `harbor:donor`)과 `priority` UUID는 우선 줄에 선다. 입장 `normal_share`명 중 최소 1명은 일반 줄에서 들어간다.
- **재접속 유예:** 본 서버에서 끊긴 사람은 `grace_seconds`(기본 3분) 동안 자리가 유지된다.
- **TPS 보호:** 본 서버 TPS가 `tps_freeze` 아래면 수용 한도를 동결하고, `tps_resume` 이상이 1분 이어지면 푼다. 1초에 최대 `per_second`명만 들여보낸다.
- **서버 이동:** 백엔드의 이동 요청을 받아 세션 잠금 handoff와 함께 옮긴다. 승인되지 않은 방법(바닐라 `/server`)으로는 서버를 옮길 수 없다. Velocity 기본 `/server` 명령은 해제한다.
- **연결 끊김:** 본 서버와 연결이 끊기면 로비로 돌려보내고 자리를 유예한다.
- **림보 대기 서버 (추가 제안):** `limbo.server`(velocity.toml의 서버, 아무 플러그인 없는 빈 Purpur)를 정하면, 로비가 꺼지거나(킥 사유가 `shutdown_reasons`) 접속할 수 없을 때·본 서버가 꺼졌는데 로비도 꺼져 있을 때 접속을 끊지 않고 림보로 보낸다. 림보에서는 제목과 액션바로 기다린 시간을 보여 주고, 로비 하트비트가 다시 들어오면(하트비트를 받아 본 적이 없으면 핑) `return_delay_seconds` 뒤 모두 로비로 돌려보낸다. 본 서버 자리 유예는 그대로다 (`LimboService`). 로비로 보내기 전에 로비를 핑해 응답이 없으면 림보로 보낸다 (Velocity는 리다이렉트가 실패하면 다시 묻지 않고 끊는다). 서버가 크래시로 죽으면(종료 킥이 아니고 핑도 없음) 그 서버의 세션 잠금이 TTL(30초)까지 남아 로비가 "세션 사용 중"으로 거절하므로, 림보에서 기다리며 5초마다 다시 시도한다. 정상 종료는 Paper가 플러그인을 먼저 끄고(Core가 저장·잠금 해제) 그다음 플레이어를 내보내므로 저장이 끝난 뒤 림보로 간다.
- **인스턴스 배정:** 던전·레이드 같은 인스턴스 서버 목록(`instance_servers`)으로 보낸다.
- **점검:** 점검 중에는 `maintenance.bypass` UUID만 들어온다. 시작 전 카운트다운 공지 뒤 접속자를 정리한다. MOTD도 점검 문구로 바뀐다.
- **점검 전환 API (추가 제안):** 백엔드가 `harbor:proxy`로 `MaintenanceRequest`(ON·OFF·STATUS, 분, 사유, 추가 bypass, 요청자)를 보내면 `/harbor admin proxy maintenance`와 똑같이 바꾸고 `harbor:proxy:<요청 서버>`로 `MaintenanceResult`를 돌려준다. 분 -1은 끝 시각 없이 새 접속만 막는다 (카운트다운·강제 종료 없음). 보내는 쪽(Core `ProxyBridge.maintenance`)이 권한을 확인하고, 요청자가 프록시에 접속한 플레이어면 프록시가 `harbor.admin.proxy.maintenance`를 다시 확인해 없으면 `permission`으로 거절한다. 모든 전환은 `admin_log`(`proxy.maintenance.on|off`, admin = 요청자 UUID 또는 `backend:<서버>`)에 남고 운영진에게 `maintenance.remote`로 알린다. Redis는 사설망 안에만 있어야 한다 (Redis에 쓸 수 있으면 점검을 바꿀 수 있다).
- **제재:** 밴·뮤트·킥. 접속 때 DB로 제재를 확인하고, 시간 안에 확인하지 못하거나 DB 오류면 접속을 거부한다.
- **다계정 탐지:** 최근 `alt.window_days`일 동안 같은 IP를 쓴 계정이 `alert_accounts`개 이상이면 운영진에게 알린다. 자동 차단은 없다. 공유 IP를 등록해 제외할 수 있다.
- **접속 기록:** 시각·서버·프로토콜·클라이언트 브랜드·IP 해시를 `retention_days`일 보관한다.
- **서버 간 채팅·귓속말:** 백엔드가 그린 채팅 줄을 모든 서버에 중계한다. 금칙어·도배(같은 문장 반복, 초당 줄 수)를 거른다.
- **하트비트 감시:** 서버 하트비트가 `heartbeat.alert_seconds` 이상 끊기면 운영진에게 알린다.
- **서버 링크:** 일시정지 메뉴에 웹사이트·디스코드 같은 링크를 띄운다 (`links`).

## 플레이어 명령

| 명령 | 별칭 | 권한 | 설명 |
|---|---|---|---|
| `/로비` | `/lobby` `/hub` | (없음) | 로비로 이동. 대기실에서는 로비가 열리면 자동으로 복귀한다고 안내 |
| `/출항` | | (없음) | 로비에서 출항 대기열에 등록. 전용 인스턴스에서는 G 메뉴의 ‘항구로 이동’과 같은 복귀 절차 적용 |
| `/대기열` | `/queue` | (없음) | 내 대기 순번과 예상 시간 |
| `/귓 <대상> <메시지>` | `/w` `/whisper` | (없음) | 귓속말 (다른 서버에 있어도 됨) |
| `/답장 <메시지>` | `/r` `/reply` | (없음) | 마지막 귓속말 상대에게 답장 |

전용 인스턴스에서는 보스전과 던전 등 이동 제한을 먼저 확인한다. 본 서버에 예약한 자리가 살아 있으면 그곳으로 복귀한다. 예약이 없으면 로비에서 리소스팩 적용을 확인한 뒤 출항 대기열에 들어간다. 접속을 끊거나 로비에 머무르기를 선택하면 해당 복귀 요청은 종료된다.

발신 기록은 [플레이어 행동 기록](core.md)에 채널별로 저장한다. `chat.log_whispers`의 기본값은 `true`다. 중계 채팅은 발신 서버가 보낸 기록 설정을 따른다. `chat.log_max_pending`에 도달하면 기록이 필요한 새 전송을 거절하고 발신자에게 재시도를 안내한다. DB 저장 실패 시 플러그인 데이터 폴더의 `player-log-retry`에서 복구한다.

귓속말·답장과 별칭에 필요한 인수가 빠지면 사용법을 보여 준다. 받는 사람 이름까지만 입력한 경우에도 메시지를 전송하지 않는다.

## 관리자 명령

`/harbor admin proxy`는 아래 하위 명령 권한 중 하나라도 있어야 보인다.

| 명령 | 권한 | 설명 |
|---|---|---|
| `/harbor admin proxy maintenance on [분] [사유]` · `off` · `status` | `harbor.admin.proxy.maintenance` | 점검 시작(기본 10분 뒤)·해제·상태 |
| `/harbor admin proxy send <대상> <서버>` | `harbor.admin.proxy.send` | 플레이어 서버 이동 |
| `/harbor admin proxy queue list` · `move <대상> <순번>` · `pause` · `resume` · `cap <수>` | `harbor.admin.proxy.queue` | 대기열 보기·순번 변경·멈춤·재개·수용 한도 |
| (권한만) | `harbor.admin.proxy.queue.bypass` | 대기열 건너뛰기 |
| `/harbor admin proxy servers` | `harbor.admin.proxy.servers` | 서버별 역할·인원·TPS·하트비트·상태 |
| `/harbor admin proxy announce <메시지>` | `harbor.admin.proxy.announce` | 전체 공지 |
| `/harbor admin proxy ban <대상> [기간] [사유]` · `unban <대상>` | `harbor.admin.proxy.sanction` | 접속 제한. 기간 예: `30m` `12h` `7d` `2w` `perm` (생략하면 `sanction.default_ban`) |
| `/harbor admin proxy mute <대상> [기간] [사유]` · `unmute <대상>` | `harbor.admin.proxy.sanction` | 채팅 제한 (기간 생략하면 `sanction.default_mute`) |
| `/harbor admin proxy kick <대상> [사유]` | `harbor.admin.proxy.sanction` | 연결 끊기 |
| `/harbor admin proxy lookup <대상>` | `harbor.admin.proxy.lookup` | 접속 여부·후원 등급·최근 접속 기록·제재 내역 |
| `/harbor admin proxy alts <대상>` | `harbor.admin.proxy.lookup` | 같은 IP를 쓴 계정 |
| `/harbor admin proxy sharedip add\|remove <대상>` | `harbor.admin.proxy.lookup` | 그 사람의 최근 IP를 공유 IP로 등록·해제 |

## 설정 값

### `harbor-infra.yml`

`server.id: proxy`, `server.role: proxy`, `database`(기본 풀 5), `redis`, `season`. 백엔드와 같은 DB·Redis를 본다.

### `harbor-proxy.yml`

| 키 | 내용 |
|---|---|
| `lobby` | 로비 서버 이름 (잠금 없음) |
| `main_servers` | 본 서버와 수용 한도 (기본 150명) |
| `instance_servers` | 인스턴스 종류별 서버 목록 (`dungeon`, `raid`) |
| `queue` | `normal_share` `grace_seconds` `per_second` `tps_freeze` `tps_resume` `auto_join` |
| `priority` | 우선 줄 UUID (운영진·테스터) |
| `login` | `lookup_timeout_ms`(후원 등급·세션 잠금 조회 제한, 넘기면 기본값으로 진행), `sanction_timeout_ms`(넘기면 접속 거부) |
| `sanction` | 기간을 생략했을 때의 밴·뮤트 기간 |
| `alt` | `window_days`, `alert_accounts` |
| `join_log.retention_days` | 접속 기록 보관 기간 |
| `heartbeat.alert_seconds` | 하트비트 끊김 알림 |
| `links` | 일시정지 메뉴 서버 링크 (`type`: 바닐라 기본 이름, 또는 `label`: MiniMessage) |
| `maintenance` | `bypass` UUID, `fallback`(Redis가 없을 때 점검 상태로 볼지) |
| `ip_hash_secret` | 접속 기록 IP 해시용 비밀 키. **반드시 바꾼다** |
| `chat` | `repeat_limit` `lines_per_second` `block_seconds` `banned_words` (채팅에서는 `*`로 가림. 시작할 때 Redis `harbor:chat:banned_words`에 올려 백엔드가 펫 이름·닉네임 검사에 쓴다, Common `chat/WordFilter`) |
| `limbo` | `server`(""면 끔) `shutdown_reasons`(서버 종료로 볼 킥 사유 평문) `return_delay_seconds` |
| `messages` | 프록시 문구 (MOTD·제재·대기열·이동·채팅). 백엔드 `messages_ko.yml`과 별개 |

## 다른 모듈과의 연결

- 백엔드 Core와 Redis로 연결한다. 서버 이동 요청, 세션 잠금(`harbor:lock:<uuid>`), 하트비트, 채팅, 공지가 오간다.
- 네트워크 접속·퇴장을 모든 백엔드에 알린다 (`harbor:network`의 `NetworkJoin`·`NetworkQuit`). 백엔드 Core가 `NetworkJoinEvent`·`NetworkQuitEvent`로 바꾸고, Skript에서는 `on network join`·`on network quit`이다.
  - 접속·퇴장 문구: 각 백엔드의 바닐라 접속·퇴장 문구(서버 이동 때도 뜸)는 Core `proxy/NetworkAnnouncer`가 숨기고, 네트워크 접속·퇴장 때만 각 서버가 자기 플레이어에게 `network.join`·`network.quit`(messages_ko.yml)을 보낸다. 다른 플러그인(CMI 등)이 HIGHEST보다 뒤에서 문구를 다시 넣으면 그쪽 설정을 끈다.
- 후원 등급은 Shop이 Redis `harbor:donor`에 쓰고 프록시가 읽는다 (Common `DonorTier`). Redis에 값이 없거나 Redis가 끊겼으면 `subscriptions`의 state·period_end(+3일 유예)로 판정한다.
- Skript 애드온의 `harbor send player to sea`도 출항 대기열로 보낸다.

## 주의 사항

- 제재 확인이 `sanction_timeout_ms` 안에 끝나지 않거나 DB 오류면 접속을 거부한다. DB가 불안정하면 접속이 막힐 수 있다.
- Redis 장애 때는 복제 방지를 위해 서버 이동을 막는다.
- 대기열 수치(`normal_share`, `grace_seconds` 등)와 도배 기준은 제안값이다. CBT 지표를 보고 조정한다.

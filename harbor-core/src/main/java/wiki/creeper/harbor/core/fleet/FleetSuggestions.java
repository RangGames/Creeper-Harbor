package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.group.NetworkRoster;

/** Cache lists, not prefixes. Concurrent keystrokes share the same nonblocking lookup. */
final class FleetSuggestions {
    private record Key(UUID viewer, String purpose) {}

    private record Page(long until, CompletableFuture<List<String>> rows) {}

    // Fallback lifetime in case an invalidation is missed (proposed value).
    private static final long TTL = Duration.ofSeconds(15).toNanos();
    private final Map<Key, Page> cache = new HashMap<>();
    private final Database database;
    private final NetworkRoster roster;

    FleetSuggestions(Database database, NetworkRoster roster) {
        this.database = database;
        this.roster = roster;
    }

    synchronized void invalidate() {
        cache.clear();
    }

    private synchronized CompletableFuture<List<String>> names(Key key) {
        long now = System.nanoTime();
        cache.values().removeIf(p -> p.until() <= now || p.rows().isCompletedExceptionally());
        return cache.computeIfAbsent(
                        key,
                        k ->
                                new Page(
                                        now + TTL,
                                        database.async(c -> load(c, k.viewer(), k.purpose()))))
                .rows();
    }

    CompletableFuture<List<String>> complete(UUID viewer, String raw) {
        String[] parts = raw.stripLeading().split(" +", -1);
        String command = FleetCommands.command(parts[0]);
        String prefix = parts[parts.length - 1].toLowerCase(Locale.ROOT);
        List<String> words = new ArrayList<>(Arrays.asList(parts));
        if (parts.length > 1) words.set(0, command);
        if (parts.length == 1) {
            if (prefix.matches("[a-z]+"))
                return CompletableFuture.completedFuture(
                        filter(
                                List.of(
                                        "list",
                                        "info",
                                        "help",
                                        "create",
                                        "join",
                                        "invite",
                                        "accept",
                                        "decline",
                                        "leave",
                                        "home",
                                        "chat",
                                        "channel",
                                        "members",
                                        "kick",
                                        "transfer"),
                                prefix));
            return names(new Key(viewer, "commands"))
                    .thenApply(all -> filter(all, prefix))
                    .exceptionally(e -> filter(List.of("도움말", "정보", "목록"), prefix));
        }
        if (parts.length == 2 && (command.equals("원정") || command.equals("창고")))
            return names(new Key(viewer, command))
                    .thenApply(all -> filter(all, prefix))
                    .exceptionally(e -> List.of());
        if (parts.length == 3 && command.equals("직책"))
            return names(new Key(viewer, "grades"))
                    .thenApply(all -> filter(all, prefix))
                    .exceptionally(e -> List.of());
        var base = FleetText.choices(String.join(" ", words));
        if (parts.length != 2 || !base.isEmpty())
            return CompletableFuture.completedFuture(filter(base, prefix));
        if (command.equals("초대") || command.equals("조회")) {
            var players =
                    roster.online().stream()
                            .filter(p -> !p.uuid().equals(viewer) || command.equals("조회"))
                            .map(PlayerRef::name)
                            .sorted(String.CASE_INSENSITIVE_ORDER)
                            .toList();
            return CompletableFuture.completedFuture(filter(players, prefix));
        }
        if (!Set.of("가입", "응원", "방문", "수락", "초대거절", "초대취소", "신청취소", "위임", "직책", "추방", "승인", "거절")
                .contains(command)) return CompletableFuture.completedFuture(List.of());
        return names(new Key(viewer, command))
                .thenApply(all -> filter(all, prefix))
                .exceptionally(e -> List.of());
    }

    static List<String> filter(List<String> values, String prefix) {
        return values.stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix))
                .distinct()
                .limit(60)
                .toList();
    }

    /** Command discovery is a convenience. Authorization is repeated inside the write. */
    static List<String> actions(int grade) {
        return FleetText.COMMANDS.stream()
                .filter(
                        action ->
                                switch (action) {
                                    case "도움말", "목록", "순위", "정보", "방문", "응원", "조회", "대화" -> true;
                                    case "가입", "생성", "초대장", "내신청", "수락", "초대거절", "신청취소" ->
                                            grade < 0;
                                    case "탈퇴" -> grade >= 0 && grade < 4;
                                    case "승계" -> grade == 3;
                                    case "위임", "해산" -> grade == 4;
                                    case "원정대", "원정" -> grade >= 0;
                                    case "버프" -> grade >= 2;
                                    case "거절" -> grade < 0 || grade >= 3;
                                    case "직책",
                                            "운영",
                                            "초대",
                                            "보낸초대",
                                            "초대취소",
                                            "신청",
                                            "승인",
                                            "추방",
                                            "모집",
                                            "공개",
                                            "공지",
                                            "소개",
                                            "축제",
                                            "문양" ->
                                            grade >= 3;
                                    case "칸", "색", "추출", "지우개", "되돌리기", "초기화", "저장" -> false;
                                    default -> grade >= 0;
                                })
                .toList();
    }

    static List<String> load(Connection c, UUID actor, String cmd) throws SQLException {
        long now = System.currentTimeMillis();
        if (cmd.equals("응원") || cmd.equals("방문"))
            return lines(
                    c, "SELECT name FROM social_fleet WHERE visitors AND NOT closed ORDER BY name");
        if (cmd.equals("가입"))
            return lines(
                    c,
                    "SELECT name FROM social_fleet f WHERE NOT closed AND dissolve_at=0 AND (admission<>'초대' OR EXISTS(SELECT 1 FROM social_fleet_request r WHERE r.fleet=f.id AND r.invite AND r.uuid=? AND expiry>?)) ORDER BY name",
                    actor,
                    now);
        var me = get(c, actor, false);
        if (cmd.equals("commands")) return actions(me == null ? -1 : me.rank());
        if (cmd.equals("원정"))
            return me == null
                    ? List.of()
                    : me.rank() < 2 ? List.of("참가") : List.of("참가", "모집", "종료");
        if (cmd.equals("창고"))
            return me == null ? List.of() : me.rank() < 1 ? List.of("입고") : List.of("입고", "출고");
        if (cmd.equals("grades"))
            return me == null || me.rank() < 3 ? List.of() : FleetRules.RANKS.subList(0, me.rank());
        if (me == null) {
            if (!Set.of("수락", "초대거절", "신청취소", "거절").contains(cmd)) return List.of();
            return lines(
                    c,
                    "SELECT name FROM social_fleet f JOIN social_fleet_request r ON r.fleet=f.id WHERE r.uuid=? AND r.invite=? AND r.expiry>? AND NOT f.closed AND f.dissolve_at=0 ORDER BY name",
                    actor,
                    !cmd.equals("신청취소"),
                    now);
        }
        if (me.rank() < 3) return List.of();
        if (Set.of("승인", "거절", "초대취소").contains(cmd))
            return lines(
                    c,
                    "SELECT name FROM players p JOIN social_fleet_request r ON r.uuid=p.uuid WHERE r.fleet=? AND r.invite=? AND r.expiry>? ORDER BY name",
                    me.id(),
                    cmd.equals("초대취소"),
                    now);
        if ((cmd.equals("위임") && me.rank() < 4) || !Set.of("위임", "추방", "직책").contains(cmd))
            return List.of();
        return lines(
                c,
                "SELECT p.name FROM social_crew t JOIN players p ON p.uuid=t.uuid WHERE fleet=? AND grade<? ORDER BY grade DESC,p.name",
                me.id(),
                me.rank());
    }
}

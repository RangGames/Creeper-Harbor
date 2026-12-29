package wiki.creeper.harbor.social.play;

import static wiki.creeper.harbor.social.play.BondLedger.*;

import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.social.Pair;
import wiki.creeper.harbor.social.Social;

/** Permanent, symmetric familiarity and elective daily objectives. */
public final class BondStore {
    private final Social social;

    public BondStore(Social social) {
        this.social = social;
    }

    static int day() {
        return Math.toIntExact(LocalDate.now(ZoneId.of("Asia/Seoul")).toEpochDay());
    }

    CompletableFuture<Map<UUID, List<String>>> haul(List<UUID> crew, String detail) {
        int today = day();
        long now = System.currentTimeMillis();
        return social.api()
                .database()
                .async(c -> BondLedger.haul(c, crew, detail, today, now))
                .thenApplyAsync(
                        results -> {
                            Map<UUID, List<String>> rows = new HashMap<>();
                            if (!results.isEmpty())
                                for (var id : crew) rows.put(id, new ArrayList<>());
                            results.forEach(
                                    (pair, result) -> {
                                        var lines = finish(result);
                                        for (UUID id : List.of(pair.a(), pair.b())) {
                                            var peer = org.bukkit.Bukkit.getPlayer(pair.other(id));
                                            if (peer != null)
                                                for (String line : lines)
                                                    rows.computeIfAbsent(
                                                                    id,
                                                                    ignored -> new ArrayList<>())
                                                            .add(peer.getName() + " · " + line);
                                        }
                                    });
                            return rows;
                        },
                        social.main());
    }

    public CompletableFuture<List<String>> credit(UUID a, UUID b, String activity, String detail) {
        int today = day();
        long now = System.currentTimeMillis();
        return social.api()
                .database()
                .async(c -> BondLedger.credit(c, a, b, activity, detail, today, now))
                .thenApplyAsync(this::finish, social.main());
    }

    public CompletableFuture<List<String>> select(UUID player, int slot) {
        int today = day();
        return social.api()
                .database()
                .async(c -> BondLedger.select(c, player, today, slot))
                .thenApplyAsync(this::finish, social.main());
    }

    private TagResolver[] tags(Object... args) {
        TagResolver[] tags = new TagResolver[args.length];
        for (int i = 0; i < tags.length; i++) tags[i] = Social.text("arg" + i, args[i]);
        return tags;
    }

    private String text(String key, Object... args) {
        var message = social.api().messages().get("companion_bonds." + key, tags(args));
        return PlainTextComponentSerializer.plainText().serialize(message);
    }

    private List<String> finish(Outcome outcome) {
        outcome.prizes().forEach(this::send);
        return outcome.lines().stream()
                .map(
                        n ->
                                switch (n.key()) {
                                    case "levelup" ->
                                            text(n.key(), n.task(), text("rank_" + n.task()));
                                    case "gained" -> text(n.key(), n.gain(), n.total(), DAILY);
                                    case "selected", "completed" ->
                                            text(n.key(), text("task_" + n.task()));
                                    default -> text(n.key());
                                })
                .toList();
    }

    public void recover(UUID player) {
        var _ =
                social.api()
                        .database()
                        .async(c -> pending(c, player))
                        .thenAcceptAsync(list -> list.forEach(this::send), social.main())
                        .exceptionally(
                                error -> {
                                    social.log().warn("동행 보상 복구 실패", error);
                                    return null;
                                });
    }

    private void send(Prize prize) {
        var api = social.api();
        var mail = api.mail().orElse(null);
        if (mail == null) return;
        UUID owner = prize.owner();
        boolean decor = prize.kind().equals("decor");
        int amount = prize.kind().equals("quest") ? 3 : 1;
        var stack =
                decor
                        ? api.furniture().furnitureItem(HarborId.parse("furniture/anchor_statue"))
                        : api.content()
                                .snapshot()
                                .get(ItemDef.TYPE, HarborId.parse("item/bait/glow"))
                                .map(item -> api.items().create(item, amount));
        stack.ifPresent(
                item -> {
                    var delivery = mail.sendItemInTx(owner, item, "companion", prize.ref());
                    var _ =
                            api.database()
                                    .async(c -> deliver(c, prize, delivery))
                                    .thenAcceptAsync(
                                            sent -> {
                                                if (!sent) return;
                                                mail.notifyArrived(owner);
                                                social.sendIfOnline(
                                                        owner,
                                                        "companion_bonds.delivery",
                                                        tags(
                                                                text(
                                                                        switch (prize.kind()) {
                                                                            case "quest" -> "quest";
                                                                            case "catch" -> "team";
                                                                            default -> "milestone";
                                                                        }),
                                                                decor
                                                                        ? text("statue")
                                                                        : text("bait", amount)));
                                            },
                                            social.main())
                                    .exceptionally(
                                            error -> {
                                                social.log().warn("동행 보상 우편 지급 실패", error);
                                                return null;
                                            });
                });
    }

    record Goal(int slot, int progress, int goal, boolean selected) {
        String state() {
            if (selected) return progress >= goal ? "done" : "active";
            return progress >= goal ? "ready" : "waiting";
        }
    }

    record Quests(int day, List<Goal> goals) {
        int selected() {
            return (int) goals.stream().filter(Goal::selected).count();
        }

        boolean available(Goal goal, int today) {
            return day == today && !goal.selected() && selected() < 2;
        }
    }

    CompletableFuture<Quests> quests(UUID player) {
        int today = day();
        return social.api().database().async(c -> quests(c, player, today));
    }

    private Quests quests(Connection c, UUID player, int today) throws SQLException {
        var marks = new HashMap<Integer, Integer>();
        var chosen = new HashSet<Integer>();
        try (var p =
                        prepare(
                                c,
                                "SELECT task,progress,chosen FROM social_companion_quest WHERE uuid=? AND day_id=?",
                                player,
                                today);
                var r = p.executeQuery()) {
            while (r.next()) {
                marks.put(r.getInt(1), r.getInt(2));
                if (r.getBoolean(3)) chosen.add(r.getInt(1));
            }
        }
        return new Quests(
                today,
                TASKS.stream()
                        .map(
                                t ->
                                        new Goal(
                                                t.id(),
                                                marks.getOrDefault(t.id(), 0),
                                                t.goal(),
                                                chosen.contains(t.id())))
                        .toList());
    }

    public CompletableFuture<Integer> level(UUID a, UUID b) {
        return social.api()
                .database()
                .async(c -> blocked(c, a, b) ? 0 : BondLedger.level(points(c, Pair.of(a, b))));
    }

    public CompletableFuture<List<String>> profile(UUID player, UUID other) {
        int today = day();
        return social.api()
                .database()
                .async(
                        c -> {
                            if (blocked(c, player, other)) return List.of(text("private_bond"));
                            var pair = Pair.of(player, other);
                            long total = points(c, pair);
                            int lv = BondLedger.level(total);
                            long earned =
                                    value(
                                            c,
                                            "SELECT SUM(points) FROM social_bond_day WHERE a=? AND b=? AND day_id=?",
                                            pair.a(),
                                            pair.b(),
                                            today);
                            List<String> lines = new ArrayList<>();
                            lines.add(
                                    lv < 5
                                            ? text(
                                                    "level",
                                                    lv,
                                                    text("rank_" + lv),
                                                    total,
                                                    THRESHOLDS.get(lv))
                                            : text("maximum", lv, text("rank_" + lv), total));
                            lines.add(text("today", earned, DAILY));
                            lines.add(text("perks"));
                            lines.add(text("once"));
                            if (lv >= 3) {
                                lines.add(text("memories"));
                                try (var p =
                                                prepare(
                                                        c,
                                                        "SELECT day_id,task,detail FROM social_bond_memory WHERE a=? AND b=? ORDER BY id DESC LIMIT 5",
                                                        pair.a(),
                                                        pair.b());
                                        var r = p.executeQuery()) {
                                    while (r.next())
                                        lines.add(
                                                text(
                                                        "moment",
                                                        LocalDate.ofEpochDay(r.getInt(1)),
                                                        text("task_" + r.getInt(2)),
                                                        r.getString(3)));
                                }
                            }
                            return lines;
                        });
    }

    public CompletableFuture<List<String>> history(UUID player) {
        return social.api()
                .database()
                .async(
                        c -> {
                            List<String> lines = new ArrayList<>();
                            lines.add(text("history"));
                            try (var p =
                                            prepare(
                                                    c,
                                                    "SELECT MAX(m.day_id),MAX(m.detail) FROM social_bond_memory m WHERE m.task=3 AND (m.a=? OR m.b=?) AND NOT EXISTS(SELECT 1 FROM social_block x WHERE (x.owner=m.a AND x.target=m.b) OR (x.owner=m.b AND x.target=m.a)) GROUP BY m.catch_id ORDER BY MAX(m.id) DESC LIMIT 10",
                                                    player,
                                                    player);
                                    var r = p.executeQuery()) {
                                while (r.next())
                                    lines.add(
                                            text(
                                                    "catch_row",
                                                    LocalDate.ofEpochDay(r.getInt(1)),
                                                    r.getString(2)));
                            }
                            if (lines.size() == 1) lines.add(text("empty_history"));
                            return lines;
                        });
    }

    record Friend(UUID id, String name, int level, long points) {}

    CompletableFuture<List<Friend>> bonds(UUID player) {
        return social.api()
                .database()
                .async(
                        c -> {
                            List<Friend> lines = new ArrayList<>();
                            try (var p =
                                            prepare(
                                                    c,
                                                    "SELECT p.name,MAX(m.points) AS score,p.uuid FROM (SELECT a,b,points FROM social_bond WHERE a=? OR b=? UNION ALL SELECT a,b,points FROM social_friend WHERE a=? OR b=?) m JOIN players p ON p.uuid=IF(m.a=?,m.b,m.a) WHERE NOT EXISTS(SELECT 1 FROM social_block x WHERE (x.owner=m.a AND x.target=m.b) OR (x.owner=m.b AND x.target=m.a)) GROUP BY p.uuid,p.name HAVING score>0 ORDER BY score DESC,p.name LIMIT 10",
                                                    player,
                                                    player,
                                                    player,
                                                    player,
                                                    player);
                                    var r = p.executeQuery()) {
                                while (r.next())
                                    lines.add(
                                            new Friend(
                                                    r.getObject(3, UUID.class),
                                                    r.getString(1),
                                                    BondLedger.level(r.getLong(2)),
                                                    r.getLong(2)));
                            }
                            return lines;
                        });
    }
}

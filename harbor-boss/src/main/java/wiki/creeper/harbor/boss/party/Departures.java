package wiki.creeper.harbor.boss.party;

import io.papermc.paper.command.brigadier.Commands;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.boss.api.event.BossEncounterStartEvent;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.PartyService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.task.Tasks;

public final class Departures implements Listener {
    private record Post(UUID leader, String goal, long expiry) {}

    private final Map<UUID, Post> posts = new LinkedHashMap<>();
    private final Map<UUID, Post> requests = new LinkedHashMap<>();
    private final DepartureChecks checks = new DepartureChecks();
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private final HarborApi api;
    private final PartyActions parties;
    private final Predicate<UUID> busy;
    private final Tasks tasks;

    public Departures(HarborApi api, Tasks tasks, PartyActions parties, Predicate<UUID> busy) {
        this.api = api;
        this.tasks = tasks;
        this.parties = parties;
        this.busy = busy;
        var _ = tasks.timer(200, 200, this::clean);
    }

    private boolean available(UUID id) {
        Player p = Bukkit.getPlayer(id);
        return p != null && p.hasPermission("harbor.party") && !busy.test(id);
    }

    private boolean host(UUID id) {
        return available(id)
                && parties.partyOf(id)
                        .map(
                                g ->
                                        g.leader().equals(id)
                                                && g.members().size() < PartyService.MAX_MEMBERS)
                        .orElse(true);
    }

    private boolean active(Post post) {
        return post.expiry() > System.currentTimeMillis()
                && post.equals(posts.get(post.leader()))
                && host(post.leader());
    }

    private void clean() {
        posts.values().removeIf(post -> !active(post));
        requests.entrySet()
                .removeIf(
                        entry ->
                                !active(entry.getValue())
                                        || !available(entry.getKey())
                                        || parties.partyOf(entry.getKey()).isPresent());
        cooldown.values().removeIf(time -> time <= System.currentTimeMillis());
    }

    private void remove(UUID id) {
        checks.cancel(id);
        posts.remove(id);
        requests.remove(id);
        requests.values().removeIf(post -> post.leader().equals(id));
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(ignoreCancelled = true, priority = org.bukkit.event.EventPriority.MONITOR)
    public void start(BossEncounterStartEvent e) {
        e.encounter().members().forEach(this::remove);
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("동행")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender().hasPermission("harbor.party"))
                        .executes(
                                c -> {
                                    show((Player) c.getSource().getSender(), 0);
                                    return 1;
                                })
                        .build(),
                "같이 갈 선원 구하기",
                List.of());
    }

    private static void message(Player p, String line) {
        p.sendMessage(Component.text(line, NamedTextColor.AQUA));
    }

    private void show(Player p, int requestedPage) {
        clean();
        UUID id = p.getUniqueId();
        if (!available(id)) {
            message(p, "전투나 던전을 마친 뒤 동행을 찾아요.");
            return;
        }
        List<UUID> waiting =
                requests.entrySet().stream()
                        .filter(entry -> entry.getValue().leader().equals(id))
                        .map(Map.Entry::getKey)
                        .toList();
        int last = DepartureChecks.lastPage(posts.size(), waiting.size());
        int page = Math.clamp(requestedPage, 0, last);
        var m = new Menu(Component.text("동행 · 초행 환영  " + (page + 1) + "쪽"), 6);
        m.band(0).band(5);
        List<String> choices = List.of("낚시", "갯벌", "그놈", "해상 보스", "왕궁", "레이드");
        int cell = 1;
        for (String goal : choices) {
            m.button(
                    cell++,
                    MenuIcons.of(
                            Material.OAK_BOAT,
                            Component.text(goal + " 모집", NamedTextColor.GOLD),
                            List.of(Component.text("10분간 게시 · 다른 모집을 올리면 교체됩니다"))),
                    e ->
                            m.afterClick(
                                    p,
                                    () -> {
                                        if (!host(id)) {
                                            message(p, "혼자이거나 자리가 있는 파티의 대표만 모집할 수 있어요.");
                                            return;
                                        }
                                        remove(id);
                                        posts.put(
                                                id,
                                                new Post(
                                                        id,
                                                        goal,
                                                        System.currentTimeMillis() + 600000));
                                        show(p, 0);
                                    }));
        }
        m.button(
                7,
                MenuIcons.of(Material.BARRIER, Component.text("모집·신청 취소"), List.of()),
                e ->
                        m.afterClick(
                                p,
                                () -> {
                                    remove(id);
                                    show(p, 0);
                                }));
        int i = 0;
        for (UUID applicant : waiting.stream().skip((long) page * 7).limit(7).toList()) {
            Post request = requests.get(applicant);
            if (request == null) continue;
            m.button(
                    10 + i++,
                    MenuIcons.of(
                            Material.PLAYER_HEAD,
                            Component.text(PartyActions.name(applicant) + " · " + request.goal()),
                            List.of(Component.text("왼쪽 클릭 초대 · 오른쪽 클릭 거절"))),
                    e ->
                            m.afterClick(
                                    p,
                                    () -> {
                                        if (!request.equals(requests.get(applicant))) return;
                                        if (e.isRightClick()) {
                                            requests.remove(applicant);
                                            show(p, page);
                                            return;
                                        }
                                        check(applicant, request, true);
                                    }));
        }
        if (i == 0)
            m.button(
                    13,
                    MenuIcons.of(
                            Material.PAPER,
                            Component.text("위쪽은 모집 · 아래쪽은 참가 신청"),
                            List.of(Component.text("신청자가 생기면 이곳에 표시돼요."))),
                    null);
        List<Post> all = List.copyOf(posts.values());
        int start = page * 21;
        for (int k = 0; k < 21 && start + k < all.size(); k++) {
            Post post = all.get(start + k);
            UUID owner = post.leader();
            int count = parties.partyOf(owner).map(g -> g.members().size()).orElse(1);
            String label =
                    owner.equals(id)
                            ? "내 모집"
                            : post.equals(requests.get(id)) ? "신청 대기 중" : "클릭해서 동행 신청";
            m.button(
                    19 + k / 7 * 9 + k % 7,
                    MenuIcons.of(
                            Material.SPYGLASS,
                            Component.text(post.goal() + " · " + PartyActions.name(owner)),
                            List.of(
                                    Component.text(
                                            "현재 "
                                                    + count
                                                    + "명 · 모집 "
                                                    + ((post.expiry() - System.currentTimeMillis())
                                                                    / 60000
                                                            + 1)
                                                    + "분 남음"),
                                    Component.text(label))),
                    e ->
                            m.afterClick(
                                    p,
                                    () -> {
                                        if (posts.containsKey(id)
                                                || parties.partyOf(id).isPresent()) {
                                            message(p, "모집 중이거나 파티에 속해 있어요.");
                                            return;
                                        }
                                        if (cooldown.getOrDefault(id, 0L)
                                                > System.currentTimeMillis()) {
                                            message(p, "신청 후 10초만 기다려 주세요.");
                                            return;
                                        }
                                        cooldown.put(id, System.currentTimeMillis() + 10000);
                                        check(id, post, false);
                                    }));
        }
        if (page > 0)
            m.button(
                    45,
                    MenuIcons.of(Material.ARROW, Component.text("이전"), List.of()),
                    e -> m.afterClick(p, () -> show(p, page - 1)));
        if (page < last)
            m.button(
                    53,
                    MenuIcons.of(Material.ARROW, Component.text("다음"), List.of()),
                    e -> m.afterClick(p, () -> show(p, page + 1)));
        m.button(
                49,
                MenuIcons.of(Material.CLOCK, Component.text("새로 고침"), List.of()),
                e -> m.afterClick(p, () -> show(p, page)));
        m.open(p);
        if (m.equals(p.getOpenInventory().getTopInventory().getHolder())) {
            if (!api.flags().hasPlayer(p.getUniqueId(), "journey/crew")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        p.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/crew");
            }
        }
    }

    private void check(UUID id, Post post, boolean approve) {
        UUID host = post.leader();
        var check = checks.start(id);
        var _ =
                api.database()
                        .async(
                                c -> {
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT 1 FROM social_block WHERE (owner=? AND"
                                                            + " target=?) OR (owner=? AND target=?)"
                                                            + " LIMIT 1")) {
                                        ps.setString(1, host.toString());
                                        ps.setString(2, id.toString());
                                        ps.setString(3, id.toString());
                                        ps.setString(4, host.toString());
                                        try (var rows = ps.executeQuery()) {
                                            return !rows.next();
                                        }
                                    }
                                })
                        .handleAsync(
                                (ok, error) -> {
                                    if (!checks.finish(id, check)) return null;
                                    Player leader = Bukkit.getPlayer(host),
                                            guest = Bukkit.getPlayer(id);
                                    Player actor = approve ? leader : guest;
                                    if (actor == null) return null;
                                    if (!Boolean.TRUE.equals(ok)
                                            || !active(post)
                                            || !available(id)
                                            || guest == null
                                            || leader == null
                                            || posts.containsKey(id)
                                            || parties.partyOf(id).isPresent()) {
                                        message(actor, "지금은 연결할 수 없어요. 모집 목록을 다시 확인해 주세요.");
                                        return null;
                                    }
                                    if (approve) {
                                        if (!post.equals(requests.get(id))) return null;
                                        var result = parties.invite(host, id);
                                        if (result == PartyService.Result.OK) requests.remove(id);
                                        message(
                                                leader,
                                                result == PartyService.Result.OK
                                                        ? "초대를 보냈어요. 상대방이 수락하면 합류해요."
                                                        : "파티 상태를 확인해 주세요.");
                                        if (result == PartyService.Result.OK) {
                                            var invite = parties.invitation(id);
                                            if (invite.isEmpty()) return null;
                                            String command = "/파티 수락 " + invite.get().token();
                                            guest.sendMessage(
                                                    Component.text(
                                                                    "[동행 초대 수락]",
                                                                    NamedTextColor.GREEN)
                                                            .clickEvent(
                                                                    CommandClicks.run(command)));
                                        }
                                    } else {
                                        requests.put(id, post);
                                        message(guest, "신청했어요. 대표가 초대하면 /파티 수락으로 합류해요.");
                                        leader.sendMessage(
                                                Component.text(
                                                                guest.getName()
                                                                        + " 님이 "
                                                                        + post.goal()
                                                                        + " 동행을 신청했어요. [확인]",
                                                                NamedTextColor.AQUA)
                                                        .clickEvent(CommandClicks.run("/동행")));
                                    }
                                    return null;
                                },
                                tasks.main());
    }
}

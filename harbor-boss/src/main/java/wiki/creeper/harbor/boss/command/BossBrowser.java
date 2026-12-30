package wiki.creeper.harbor.boss.command;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import wiki.creeper.harbor.boss.api.BossRecord;
import wiki.creeper.harbor.boss.api.BossRecordService;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.DialogPage;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.PartyRoles;
import wiki.creeper.harbor.season.api.SeasonNames;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.WeeklyLimitService;

/** Resolves the chosen boss again after a reload and keeps both rankings on the same target. */
record BossBrowser(HarborApi api, EncounterManager encounters, BossRecordService records) {
    private static final String PERMISSION = "harbor.boss";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private DialogMenu menu(Player p) {
        return new DialogMenu(api, p, PERMISSION).guide(GuideTopic.BOSS);
    }

    private Component line(String key, TagResolver... tags) {
        return api.messages().get("boss.cmd." + key, tags);
    }

    private Component name(BossDef def) {
        return MiniMessage.miniMessage().deserialize(def.name());
    }

    int open(CommandSender sender, String section) {
        if (!(sender instanceof Player p)) {
            api.messages().send(sender, "boss.cmd.usage");
            return 1;
        }
        switch (section) {
            case "정보", "기록" -> select(p, section.equals("기록"), 0);
            case "역할" -> roles(p);
            default -> {
                var controls =
                        menu(p).add(line("info_action"), () -> select(p, false, 0))
                                .add(line("record_action"), () -> select(p, true, 0))
                                .add(line("notes_action"), () -> p.performCommand("보스수첩"))
                                .add(line("raid_action"), () -> p.performCommand("보스 입장"))
                                .add(line("role_action"), () -> roles(p))
                                .add(line("reward_action"), () -> p.performCommand("보스 보상"));
                if (p.hasPermission("harbor.party"))
                    controls.add(
                            api.messages().get("party_menu.title"), () -> p.performCommand("파티"));
                controls.add(api.messages().get("dialog_menu.close"), () -> {})
                        .show(line("title"), List.of(line("hint")), 2);
            }
        }
        return 1;
    }

    private void roles(Player p) {
        var controls = menu(p);
        for (var role : BossRole.values()) {
            controls.add(
                    api.messages().get("boss.role." + role.key()),
                    api.messages().get("boss.role.desc." + role.key()),
                    () -> p.performCommand("보스 역할 " + PartyRoles.label(role.partyRole())));
        }
        controls.add(line("back"), () -> open(p, ""))
                .show(line("role_action"), List.of(line("role_hint")), 2);
    }

    void select(Player p, boolean scores, int requested) {
        var page =
                DialogPage.of(
                        encounters.definitions().stream()
                                .sorted(Comparator.comparing(d -> EntryNames.plain(d.name())))
                                .toList(),
                        requested,
                        8);
        var controls = menu(p);
        for (BossDef def : page.items()) {
            controls.add(
                    name(def),
                    summary(def),
                    () -> show(p, def.id().id().toString(), scores, false, page.index()));
        }
        page.navigation(controls, api.messages(), next -> select(p, scores, next));
        controls.add(line("back"), () -> open(p, ""))
                .show(
                        page.title(api.messages(), line(scores ? "record_action" : "info_action")),
                        List.of(line(page.items().isEmpty() ? "empty" : "choose")),
                        2);
    }

    int show(CommandSender sender, String name, boolean scores, boolean all, int page) {
        var found = new BossArguments(encounters).byName(name);
        if (found.isEmpty()) {
            if (sender instanceof Player p) select(p, scores, page);
            else api.messages().send(sender, "boss.cmd.unknown_boss");
            return 0;
        }
        var boss = found.orElseThrow();
        int season = SeasonServices.clock().current().value();
        var current = sender instanceof Player p ? api.dialogs().reserve(p) : null;
        var ranking =
                scores && all
                        ? records.allTime(boss.id(), 10)
                        : records.top(boss.id(), season, scores ? 10 : 1);
        var weekly =
                !scores && !boss.story() && sender instanceof Player p
                        ? remaining(p, boss)
                        : CompletableFuture.completedFuture(Optional.<Component>empty());
        var _ =
                ranking.thenCombine(
                                weekly,
                                (rows, quota) -> {
                                    List<Component> body = new ArrayList<>();
                                    if (!scores) body.add(summary(boss));
                                    quota.ifPresent(body::add);
                                    if (rows.isEmpty()) body.add(line("no_record"));
                                    else
                                        IntStream.range(0, rows.size())
                                                .forEach(
                                                        i ->
                                                                body.add(
                                                                        recordLine(
                                                                                i + 1,
                                                                                rows.get(i))));
                                    return body;
                                })
                        .whenCompleteAsync(
                                (body, error) -> {
                                    if (current != null && !current.getAsBoolean()) return;
                                    if (error != null) {
                                        api.messages().send(sender, "boss.cmd.failed");
                                        return;
                                    }
                                    Component title =
                                            scores
                                                    ? line(
                                                            all ? "records_all" : "records",
                                                            component("boss", name(boss)),
                                                            unparsed(
                                                                    "season",
                                                                    SeasonNames.shortName(
                                                                            api, season)))
                                                    : line("info_action");
                                    if (!(sender instanceof Player p)) {
                                        if (scores) sender.sendMessage(title);
                                        body.forEach(sender::sendMessage);
                                        return;
                                    }
                                    var controls = menu(p);
                                    String key = boss.id().id().toString();
                                    if (scores)
                                        controls.add(
                                                line("info_action"),
                                                () -> show(p, key, false, false, page));
                                    if (!scores || all)
                                        controls.add(
                                                line("season"),
                                                () -> show(p, key, true, false, page));
                                    if (!all)
                                        controls.add(
                                                line("all_time"),
                                                () -> show(p, key, true, true, page));
                                    controls.add(line("pick_again"), () -> select(p, scores, page))
                                            .add(line("back"), () -> open(p, ""))
                                            .show(title, body, 2);
                                },
                                Bukkit.getScheduler()
                                        .getMainThreadExecutor(
                                                JavaPlugin.getProvidingPlugin(BossBrowser.class)));
        return 1;
    }

    private CompletableFuture<Optional<Component>> remaining(Player p, BossDef boss) {
        int limit = encounters.balance().weeklyLimit(boss.type());
        return SeasonServices.limits()
                .remaining(
                        p.getUniqueId(), WeeklyLimitService.bossKey(boss.id().id().name()), limit)
                .thenApply(
                        result ->
                                Optional.of(
                                        line(
                                                "weekly",
                                                unparsed(
                                                        "left",
                                                        Integer.toString(result.remaining())),
                                                unparsed("limit", Integer.toString(limit)))));
    }

    private Component summary(BossDef boss) {
        var balance = encounters.balance();
        int seconds =
                boss.timeLimitSeconds() > 0
                        ? boss.timeLimitSeconds()
                        : balance.timeLimitSeconds(boss.type());
        return line(
                "info",
                component("boss", name(boss)),
                component("type", api.messages().get("boss.type." + boss.type().key())),
                unparsed("min", Integer.toString(boss.party().min())),
                unparsed("max", Integer.toString(boss.party().max())),
                unparsed("time", String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)),
                unparsed("limit", Integer.toString(balance.weeklyLimit(boss.type()))));
    }

    private Component recordLine(int rank, BossRecord r) {
        var leader =
                r.members().stream()
                        .findFirst()
                        .map(uuid -> Bukkit.getOfflinePlayer(uuid).getName())
                        .<Component>map(Component::text)
                        .orElseGet(() -> line("unknown_leader"));
        return line(
                "record_line",
                unparsed("rank", Integer.toString(rank)),
                unparsed("time", duration(r.durationMs())),
                component("leader", leader),
                unparsed("count", Integer.toString(r.members().size())),
                unparsed("season", SeasonNames.shortName(api, r.season())),
                unparsed("date", DATE.format(r.clearedAt().atZone(api.time().zone()))));
    }

    static String duration(long ms) {
        long s = ms / 1000;
        return String.format(Locale.ROOT, "%d:%02d.%d", s / 60, s % 60, (ms % 1000) / 100);
    }
}

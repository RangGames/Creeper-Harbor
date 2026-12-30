package wiki.creeper.harbor.world.housing;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.SeaEventService;
import wiki.creeper.harbor.world.api.SeaEventType;

/** Main-thread commands; the gallery only stores a description of a personally caught fish. */
public final class CatchGallery {
    private static final String PERMISSION = "harbor.world.housing";
    private final WorldKit kit;
    private final SeaEventService sea;
    private final HousingManager housing;

    public CatchGallery(WorldKit kit, SeaEventService sea, HousingManager housing) {
        this.kit = kit;
        this.sea = sea;
        this.housing = housing;
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("어획전시")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender().hasPermission(PERMISSION))
                        .executes(
                                c -> {
                                    tour((Player) c.getSource().getSender(), false);
                                    return 1;
                                })
                        .then(
                                Commands.literal("내기록")
                                        .executes(
                                                c -> {
                                                    tour((Player) c.getSource().getSender(), true);
                                                    return 1;
                                                }))
                        .then(
                                Commands.literal("철회")
                                        .executes(
                                                c -> {
                                                    withdraw((Player) c.getSource().getSender());
                                                    return 1;
                                                }))
                        .then(
                                Commands.literal("등록")
                                        .executes(
                                                c -> {
                                                    prompt((Player) c.getSource().getSender());
                                                    return 1;
                                                })
                                        .then(
                                                Commands.argument(
                                                                "story",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                c -> {
                                                                    publish(
                                                                            (Player)
                                                                                    c.getSource()
                                                                                            .getSender(),
                                                                            StringArgumentType
                                                                                    .getString(
                                                                                            c,
                                                                                            "story")
                                                                                    .strip());
                                                                    return 1;
                                                                })))
                        .build(),
                "어획전시",
                List.of());
        commands.register(
                Commands.literal("대회기록")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender()
                                                        .hasPermission("harbor.world.chart"))
                        .executes(
                                c -> {
                                    personal((Player) c.getSource().getSender());
                                    return 1;
                                })
                        .build(),
                "대회기록",
                List.of());
    }

    private <T> void finish(Player p, CompletableFuture<T> future, Consumer<T> done) {
        var _ =
                future.thenAcceptAsync(
                                value -> {
                                    if (p.isOnline()) done.accept(value);
                                },
                                kit.tasks().main())
                        .exceptionallyAsync(
                                error -> {
                                    kit.log().warn("부두 전시와 대회 기록 처리 실패", error);
                                    if (p.isOnline()) kit.send(p, "fish_show.error");
                                    return null;
                                },
                                kit.tasks().main());
    }

    private boolean available(Player p) {
        return p.isOnline()
                && !p.isDead()
                && p.hasPermission(PERMISSION)
                && !kit.api().players().frozen(p.getUniqueId());
    }

    static boolean validStory(String story) {
        return !story.isBlank()
                && story.codePointCount(0, story.length()) <= 60
                && story.codePoints().noneMatch(Character::isISOControl);
    }

    private HarborItem.@Nullable Fish held(Player p) {
        var stack = p.getInventory().getItemInMainHand();
        if (stack.isEmpty()
                || !(kit.api().items().read(stack).orElse(null) instanceof HarborItem.Fish fish)
                || !kit.api().content().snapshot().has(FishDef.TYPE.name(), fish.species().id())
                || !fish.catcher().uuid().equals(p.getUniqueId())) return null;
        return fish;
    }

    private String species(HarborId id) {
        return kit.api()
                .content()
                .snapshot()
                .get(FishDef.TYPE, id)
                .map(FishDef::name)
                .orElseGet(() -> ContentNames.plain(id));
    }

    private void prompt(Player p) {
        if (!available(p)) return;
        var fish = held(p);
        if (fish == null) {
            tour(p, true, "fish_show.invalid");
            return;
        }
        var msg = kit.api().messages();
        var info =
                msg.get(
                        "world_menu.publish_tip",
                        Placeholder.unparsed("fish", species(fish.species().id())),
                        Placeholder.unparsed(
                                "size", String.format(Locale.ROOT, "%.1f", fish.sizeCm())),
                        Placeholder.unparsed("quality", Integer.toString(fish.quality().stars())));
        kit.api()
                .dialogs()
                .afterRegistration()
                .input(
                        p,
                        msg.get("world_menu.publish"),
                        List.of(info),
                        msg.get("world_menu.story"),
                        "",
                        60,
                        false,
                        msg.get("world_menu.submit"),
                        msg.get("world.housing.ask_cancel"),
                        raw -> {
                            if (!available(p)) return;
                            String story = raw.strip();
                            if (!validStory(story) || !fish.equals(held(p))) {
                                tour(p, true, "fish_show.invalid");
                                return;
                            }
                            publish(p, story, fish, true);
                        },
                        () -> tour(p, true));
    }

    private void publish(Player p, String story) {
        if (!available(p)) return;
        var fish = held(p);
        if (fish == null || !validStory(story)) {
            kit.send(p, "fish_show.invalid");
            return;
        }
        publish(p, story, fish, false);
    }

    private void publish(Player p, String story, HarborItem.Fish fish, boolean fromMenu) {
        var id = p.getUniqueId();
        var exhibit =
                new GalleryRecords.Exhibit(
                        fish.species().id().toString(),
                        fish.sizeCm(),
                        fish.quality().stars(),
                        story);
        var current = fromMenu ? kit.api().dialogs().reserve(p) : null;
        finish(
                p,
                kit.api().database().async(c -> GalleryRecords.publish(c, id, exhibit)),
                ok -> {
                    if (ok) kit.journey(p, "gallery");
                    String result = ok ? "fish_show.saved" : "fish_show.no_plot";
                    if (current == null) kit.send(p, result);
                    else if (current.getAsBoolean()) tour(p, true, result);
                });
    }

    private void withdraw(Player p) {
        if (!available(p)) return;
        var id = p.getUniqueId();
        finish(
                p,
                kit.api().database().async(c -> GalleryRecords.publish(c, id, null)),
                ok -> kit.send(p, ok ? "fish_show.removed" : "fish_show.none"));
    }

    private void confirmWithdrawal(Player p, GalleryRecords.Exhibit exhibit, Component line) {
        var msg = kit.api().messages();
        var id = p.getUniqueId();
        var title = msg.get("world_menu.withdraw");
        kit.api()
                .dialogs()
                .afterRegistration()
                .confirm(
                        p,
                        title,
                        List.of(line, msg.get("world_menu.withdraw_tip")),
                        title,
                        msg.get("world.housing.ask_cancel"),
                        answer -> {
                            if (!available(p)) return;
                            if (!answer) {
                                tour(p, true);
                                return;
                            }
                            var current = kit.api().dialogs().reserve(p);
                            finish(
                                    p,
                                    kit.api()
                                            .database()
                                            .async(c -> GalleryRecords.withdraw(c, id, exhibit)),
                                    ok -> {
                                        if (current.getAsBoolean())
                                            tour(
                                                    p,
                                                    true,
                                                    ok
                                                            ? "fish_show.removed"
                                                            : "world_menu.changed");
                                    });
                        });
    }

    private void tour(Player p, boolean mine) {
        tour(p, mine, null);
    }

    private void tour(Player p, boolean mine, @Nullable String result) {
        if (!available(p)) return;
        var id = p.getUniqueId();
        var current = kit.api().dialogs().reserve(p);
        var start = kit.api().time().nextWeeklyReset().minusWeeks(1).toLocalDate();
        finish(
                p,
                kit.api().database().async(c -> GalleryRecords.tour(c, id, start, mine)),
                entries -> {
                    if (!current.getAsBoolean() || !available(p)) return;
                    var snapshot = kit.api().content().snapshot();
                    kit.journey(p, "gallery");
                    var stops =
                            entries.stream()
                                    .filter(
                                            stop ->
                                                    snapshot.has(
                                                            FishDef.TYPE.name(),
                                                            HarborId.parse(stop.entry().fish())))
                                    .toList();
                    showTour(p, mine, stops, result);
                });
    }

    private void showTour(
            Player p, boolean mine, List<GalleryRecords.Stop> stops, @Nullable String result) {
        var msg = kit.api().messages();
        var menu = new DialogMenu(kit.api(), p, PERMISSION).guide(GuideTopic.EXHIBIT);
        List<Component> body = new ArrayList<>();
        if (result != null) body.add(msg.get(result));
        if (stops.isEmpty()) body.add(msg.get(mine ? "fish_show.none" : "fish_show.empty"));
        else if (!mine)
            body.add(
                    msg.get(
                            "fish_show.tour",
                            Placeholder.unparsed(
                                    "visited",
                                    Long.toString(
                                            stops.stream()
                                                    .filter(GalleryRecords.Stop::visited)
                                                    .count())),
                            Placeholder.unparsed("total", Integer.toString(stops.size()))));
        for (var stop : stops) {
            var e = stop.entry();
            var status =
                    Placeholder.component(
                            "status",
                            msg.get(stop.visited() ? "fish_show.visited" : "fish_show.waiting"));
            var owner = Placeholder.unparsed("owner", stop.owner());
            var line =
                    msg.get(
                            "fish_show.stop",
                            status,
                            owner,
                            Placeholder.unparsed("fish", species(HarborId.parse(e.fish()))),
                            Placeholder.unparsed(
                                    "size", String.format(Locale.ROOT, "%.1f", e.size())),
                            Placeholder.unparsed("quality", Integer.toString(e.quality())),
                            Placeholder.unparsed("story", e.story()));
            body.add(line);
            if (mine)
                menu.add(msg.get("world_menu.withdraw"), line, () -> confirmWithdrawal(p, e, line));
            else
                menu.add(
                        msg.get("world_menu.visit", status, owner),
                        line,
                        () -> housing.visitExhibit(p, stop));
        }
        if (mine) {
            body.add(msg.get("world_menu.exhibit_help"));
            menu.add(msg.get("world_menu.publish"), () -> prompt(p));
            menu.add(msg.get("world_menu.list"), () -> tour(p, false));
        } else {
            menu.add(msg.get("world_menu.mine"), () -> tour(p, true));
            menu.add(msg.get("world_menu.refresh"), () -> tour(p, false));
        }
        menu.show(msg.get(mine ? "fish_show.yours" : "world_menu.gallery"), body, 2);
    }

    private void personal(Player p) {
        var id = p.getUniqueId();
        int season = kit.season();
        String run =
                sea.active().stream()
                        .filter(e -> e.type() == SeaEventType.TOURNAMENT)
                        .map(e -> e.runId())
                        .findFirst()
                        .orElse("");
        finish(
                p,
                kit.api().database().async(c -> GalleryRecords.personal(c, id, season, run)),
                record -> {
                    kit.send(
                            p,
                            "fish_show.score",
                            Placeholder.unparsed("runs", Integer.toString(record.runs())),
                            Placeholder.unparsed("best", Integer.toString(record.best())),
                            Placeholder.unparsed("most", Integer.toString(record.most())));
                    if (!run.isEmpty())
                        kit.send(
                                p,
                                "fish_show.now",
                                Placeholder.unparsed("score", Integer.toString(record.score())),
                                Placeholder.unparsed("count", Integer.toString(record.catches())));
                    if (record.beaten()) kit.send(p, "fish_show.record");
                    else if (record.runs() == 0) kit.send(p, "fish_show.first");
                    else
                        kit.send(
                                p,
                                "fish_show.goal",
                                Placeholder.unparsed("points", Long.toString(record.scoreTarget())),
                                Placeholder.unparsed("fish", Long.toString(record.catchTarget())));
                    if (run.isEmpty()) kit.send(p, "fish_show.soon");
                    kit.api().guide(p, GuideTopic.CONTEST);
                });
    }
}

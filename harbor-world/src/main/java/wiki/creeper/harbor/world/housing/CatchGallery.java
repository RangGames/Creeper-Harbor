package wiki.creeper.harbor.world.housing;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.SeaEventService;
import wiki.creeper.harbor.world.api.SeaEventType;

/** Main-thread commands; the gallery only stores a description of a personally caught fish. */
public final class CatchGallery {
    private final WorldKit kit;
    private final SeaEventService sea;

    public CatchGallery(WorldKit kit, SeaEventService sea) {
        this.kit = kit;
        this.sea = sea;
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("어획전시")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender()
                                                        .hasPermission("harbor.world.housing"))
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

    private void publish(Player p, String story) {
        var id = p.getUniqueId();
        var held = p.getInventory().getItemInMainHand();
        if (story.isBlank()
                || story.codePointCount(0, story.length()) > 60
                || story.codePoints().anyMatch(Character::isISOControl)
                || held.isEmpty()
                || !(kit.api().items().read(held).orElse(null) instanceof HarborItem.Fish fish)
                || !kit.api().content().snapshot().has(FishDef.TYPE.name(), fish.species().id())
                || !fish.catcher().uuid().equals(id)) {
            kit.send(p, "fish_show.invalid");
            return;
        }
        var exhibit =
                new GalleryRecords.Exhibit(
                        fish.species().id().toString(),
                        fish.sizeCm(),
                        fish.quality().stars(),
                        story);
        finish(
                p,
                kit.api().database().async(c -> GalleryRecords.publish(c, id, exhibit)),
                ok -> {
                    kit.send(p, ok ? "fish_show.saved" : "fish_show.no_plot");
                    if (ok) kit.journey(p, "gallery");
                });
    }

    private void withdraw(Player p) {
        var id = p.getUniqueId();
        finish(
                p,
                kit.api().database().async(c -> GalleryRecords.publish(c, id, null)),
                ok -> kit.send(p, ok ? "fish_show.removed" : "fish_show.none"));
    }

    private void tour(Player p, boolean mine) {
        var id = p.getUniqueId();
        var start = kit.api().time().nextWeeklyReset().minusWeeks(1).toLocalDate();
        finish(
                p,
                kit.api().database().async(c -> GalleryRecords.tour(c, id, start, mine)),
                entries -> {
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
                    if (stops.isEmpty()) kit.send(p, mine ? "fish_show.none" : "fish_show.empty");
                    else if (mine) kit.send(p, "fish_show.yours");
                    else
                        kit.send(
                                p,
                                "fish_show.tour",
                                Placeholder.unparsed(
                                        "visited",
                                        Long.toString(
                                                stops.stream()
                                                        .filter(GalleryRecords.Stop::visited)
                                                        .count())),
                                Placeholder.unparsed("total", Integer.toString(stops.size())));
                    for (var stop : stops) {
                        var e = stop.entry();
                        String species =
                                kit.api()
                                        .content()
                                        .snapshot()
                                        .get(FishDef.TYPE, HarborId.parse(e.fish()))
                                        .map(FishDef::name)
                                        .orElseGet(
                                                () -> ContentNames.plain(HarborId.parse(e.fish())));
                        var line =
                                kit.api()
                                        .messages()
                                        .get(
                                                "fish_show.stop",
                                                Placeholder.component(
                                                        "status",
                                                        kit.api()
                                                                .messages()
                                                                .get(
                                                                        stop.visited()
                                                                                ? "fish_show.visited"
                                                                                : "fish_show.waiting")),
                                                Placeholder.unparsed("owner", stop.owner()),
                                                Placeholder.unparsed("fish", species),
                                                Placeholder.unparsed(
                                                        "size",
                                                        String.format(
                                                                Locale.ROOT, "%.1f", e.size())),
                                                Placeholder.unparsed(
                                                        "quality", Integer.toString(e.quality())),
                                                Placeholder.unparsed("story", e.story()));
                        p.sendMessage(
                                mine
                                        ? line
                                        : line.clickEvent(
                                                CommandClicks.run("/부두 방문 " + stop.owner())));
                    }
                    kit.send(p, "fish_show.help");
                });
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
                });
    }
}

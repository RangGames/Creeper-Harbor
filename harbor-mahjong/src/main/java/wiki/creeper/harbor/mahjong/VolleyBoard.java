package wiki.creeper.harbor.mahjong;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.event.FurnitureInteractEvent;
import wiki.creeper.harbor.mahjong.VolleyRecords.Match;
import wiki.creeper.harbor.mahjong.VolleyRecords.PlayerInfo;

/** The physical notice board outside the lobby court. All interaction goes through Core. */
final class VolleyBoard implements Listener {
    private static final HarborId BOARD = HarborId.parse("furniture/notice_board");
    private static final int X = -45, Y = 100, Z = -2;
    private final ModuleContext ctx;
    private final Predicate<Player> available;
    private final VolleyMenu menu;
    private @Nullable TextDisplay label;

    // Serialize the single court's commits. A click just after the final rally sees that result.
    private CompletableFuture<Void> written = CompletableFuture.completedFuture(null);

    VolleyBoard(ModuleContext ctx, Predicate<Player> available) {
        this.ctx = ctx;
        this.available = available;
        this.menu = new VolleyMenu(ctx.api());
        var _ = ctx.tasks().timer(1, 40, this::ensureLabel);
    }

    static boolean matches(HarborId id, String world, int x, int y, int z) {
        return BOARD.equals(id) && world.equals("world") && x == X && y == Y && z == Z;
    }

    private void ensureLabel() {
        var world = Bukkit.getWorld("world");
        if (world == null || !world.isChunkLoaded(X >> 4, Z >> 4)) {
            clearLabel();
            return;
        }
        var board =
                ctx.api()
                        .furniture()
                        .furnitureAt(new Location(world, X + .5, Y, Z + .5))
                        .filter(piece -> BOARD.equals(piece.id()))
                        .orElse(null);
        if (board == null) {
            clearLabel();
            return;
        }
        var anchor = board.location().add(0, 3, 0);
        if (label != null && label.isValid() && label.getLocation().equals(anchor)) return;
        clearLabel();
        // ClickHints turns the first right-click prompt into an icon. Keep the caption literal.
        String action =
                ctx.api()
                        .content()
                        .snapshot()
                        .single(Messages.TYPE)
                        .get("volley.board.action")
                        .orElse("");
        Component title =
                ctx.api().messages().get("volley.board.label", Placeholder.unparsed("use", action));
        label =
                world.spawn(
                        anchor,
                        TextDisplay.class,
                        t -> {
                            t.setPersistent(false);
                            t.text(title);
                            t.setAlignment(TextDisplay.TextAlignment.CENTER);
                            t.setDefaultBackground(false);
                            t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                            t.setShadowed(true);
                            t.setBillboard(Display.Billboard.FIXED);
                        });
    }

    void clearLabel() {
        if (label != null) label.remove();
        label = null;
    }

    @EventHandler(ignoreCancelled = true)
    public void click(FurnitureInteractEvent event) {
        if (event.pickup()) return;
        var at = event.location();
        var world = at.getWorld();
        if (world == null
                || !matches(
                        event.furniture(),
                        world.getName(),
                        at.getBlockX(),
                        at.getBlockY(),
                        at.getBlockZ())) return;
        event.setCancelled(true);
        Player p = event.player();
        if (!available.test(p)) return;
        var current = ctx.api().dialogs().reserve(p);
        var db = ctx.api().database();
        var _ =
                written.thenCompose(ignored -> db.async(VolleyRecords::recent))
                        .whenCompleteAsync(
                                (matches, error) -> {
                                    if (!current.getAsBoolean() || !available.test(p)) return;
                                    if (error != null || matches == null) {
                                        ctx.plugin()
                                                .getSLF4JLogger()
                                                .error("Could not load volleyball matches", error);
                                        ctx.api().messages().send(p, "volley.board.failed");
                                        return;
                                    }
                                    menu.list(p, matches);
                                },
                                ctx.tasks().main());
    }

    void record(VolleyRules rules, List<Player> roster, int leavingSlot) {
        if (Bukkit.isStopping()) return;
        var match =
                Match.finish(
                        ctx.api().time().now().toInstant().toEpochMilli(),
                        roster.stream().map(VolleyBoard::profile).toList(),
                        rules,
                        leavingSlot);
        var db = ctx.api().database();
        var log = ctx.plugin().getSLF4JLogger();
        written =
                written.thenCompose(ignored -> db.asyncVoid(c -> VolleyRecords.save(c, match)))
                        .exceptionally(
                                error -> {
                                    log.error("Could not record volleyball match", error);
                                    return null;
                                });
    }

    private static PlayerInfo profile(Player player) {
        // Snapshot the signed skin while the participants are still present.
        for (var property : ObjectContents.playerHead(player).profileProperties()) {
            if (property.name().equals("textures"))
                return new PlayerInfo(
                        player.getUniqueId(),
                        player.getName(),
                        property.value(),
                        property.signature());
        }
        return new PlayerInfo(player.getUniqueId(), player.getName(), null, null);
    }
}

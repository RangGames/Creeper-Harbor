package wiki.creeper.harbor.mahjong;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;

/**
 * Harbor-Mahjong (proposed, lobby): four-seat riichi mahjong against bots or friends, drawn by the
 * {@code mahjong:mahjong} post effect from a panel of blocks under a spectator camera, played
 * through a dialog of click areas. Shader, art, font and sounds are in the server's pack folder.
 */
public final class HarborMahjongPlugin extends HarborModule {

    private @Nullable Tables tables;
    private @Nullable TidePuzzle puzzle;
    private @Nullable Bakery bakery;

    @Override
    public String moduleId() {
        return "mahjong";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        Board board = new Board(this);
        var _ = board.world();
        MahjongDialog dialog =
                MahjongDialog.load(
                        getDataFolder().toPath().resolve("dialog.json"),
                        api.messages().get("mahjong.title"),
                        getSLF4JLogger());
        Seating seating = new Seating(this, board, api.fx());
        ctx.migrate();
        Records records = new Records(api.database(), getSLF4JLogger());
        RoomDialog room = new RoomDialog(api.messages(), ctx.tasks().main());
        Ranked ranked = new Ranked(api.messages(), records, ctx.tasks().main());
        Tables t = new Tables(api, board, seating, dialog, records, room, ranked);
        tables = t;
        TidePuzzle tide = new TidePuzzle(this, api.messages(), board, t, seating);
        puzzle = tide;
        Bakery shops = new Bakery(this, p -> tide.playing(p) || t.session(p.getUniqueId()) != null);
        bakery = shops;
        ctx.listen(shops);
        ctx.listen(tide);
        ctx.listen(new MahjongListener(this, t, seating));
        ctx.handoffBlocker(
                (Player p, String destination) ->
                        tide.playing(p)
                                ? new HandoffBlocker.Deny("busy")
                                : t.session(p.getUniqueId()) != null
                                        ? new HandoffBlocker.Deny("mahjong")
                                        : HandoffBlocker.ALLOW);
        MahjongMenu menu = new MahjongMenu(api, t, ctx.tasks().main());
        MahjongCommands commands = new MahjongCommands(t, menu, api.messages());
        ctx.adminCommand(commands.admin());
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> {
                            commands.register(event.registrar());
                            tide.register(event.registrar());
                            shops.register(event.registrar());
                        });
        var _ =
                ctx.tasks()
                        .timer(
                                1L,
                                1L,
                                () -> {
                                    t.tick();
                                    tide.tick();
                                    shops.tick();
                                });
    }

    @Override
    protected void disable() {
        if (bakery != null) bakery.shutdown();
        bakery = null;
        TidePuzzle tide = puzzle;
        if (tide != null) tide.shutdown();
        puzzle = null;
        Tables t = tables;
        if (t != null) {
            t.shutdown();
        }
        tables = null;
    }
}

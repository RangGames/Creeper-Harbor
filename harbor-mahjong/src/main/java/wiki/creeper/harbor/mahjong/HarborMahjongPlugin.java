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
    private @Nullable Rhythm rhythm;
    private @Nullable OxQuiz quiz;
    private @Nullable VolleyCourt volleyball;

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
        getServer()
                .getServicesManager()
                .register(
                        wiki.creeper.harbor.core.chat.ChatModes.Table.class,
                        new wiki.creeper.harbor.core.chat.ChatModes.Table() {
                            @Override
                            public int seat(java.util.UUID id) {
                                return t.chatTable(id);
                            }

                            @Override
                            public void send(
                                    Player player,
                                    int expected,
                                    net.kyori.adventure.text.Component message) {
                                t.tableChat(player, expected, message);
                            }
                        },
                        this,
                        org.bukkit.plugin.ServicePriority.Normal);
        TidePuzzle tide = new TidePuzzle(this, api.messages(), board, t, seating);
        puzzle = tide;
        var tracks =
                ctx.tasks()
                        .supplyAsync(RhythmTrack::load)
                        .exceptionally(
                                error -> {
                                    getSLF4JLogger().error("Could not load rhythm charts", error);
                                    return java.util.List.of();
                                });
        Rhythm beat = new Rhythm(this, api.messages(), board, t, seating, tracks);
        rhythm = beat;
        ctx.listen(beat);
        Bakery shops = new Bakery(this, board, t, seating, api.flags());
        bakery = shops;
        ctx.listen(shops);
        ctx.listen(tide);
        OxQuiz ox = new OxQuiz(ctx, t, seating);
        quiz = ox;
        ctx.listen(ox);
        VolleyCourt court =
                new VolleyCourt(
                        api,
                        p ->
                                ox.playing(p)
                                        || beat.playing(p)
                                        || tide.playing(p)
                                        || shops.playing(p)
                                        || t.seated(p.getUniqueId())
                                        || seating.pending(p));
        volleyball = court;
        ctx.listen(court);
        ctx.listen(new MahjongListener(this, t, seating));
        ctx.handoffBlocker(
                (Player p, String destination) ->
                        court.playing(p)
                                        || ox.playing(p)
                                        || beat.playing(p)
                                        || tide.playing(p)
                                        || shops.playing(p)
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
                            var registry = event.registrar();
                            MiniGames.register(
                                    registry,
                                    shops.register(registry),
                                    tide.register(registry),
                                    beat.register(registry),
                                    commands.register(registry),
                                    ox.register(registry),
                                    court.register(registry));
                        });
        var _ =
                ctx.tasks()
                        .timer(
                                1L,
                                1L,
                                () -> {
                                    t.tick();
                                    tide.tick();
                                    beat.tick();
                                    shops.tick();
                                    ox.tick();
                                    court.tick();
                                });
    }

    @Override
    protected void disable() {
        if (volleyball != null) volleyball.shutdown();
        volleyball = null;
        if (quiz != null) quiz.shutdown();
        quiz = null;
        if (rhythm != null) rhythm.shutdown();
        rhythm = null;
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

package wiki.creeper.harbor.npc.cutscene;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.api.CutsceneResult;
import wiki.creeper.harbor.npc.content.CutsceneDef;

/** Slots are permanent so old chat links never change meaning. Append new scenes at the end. */
public final class ReplayCommand {
    private static final String KEY = "npc.cutscene.replay.";
    static final List<String> SCENES =
            List.of(
                    "prologue_drift",
                    "green_night",
                    "job_advance",
                    "ice_egg",
                    "last_king",
                    "void_memory",
                    "climax_lighthouse");
    private final HarborApi api;
    private final CutsceneManager manager;
    private final Worlds worlds;

    public ReplayCommand(HarborApi api, CutsceneManager manager, Worlds worlds) {
        this.api = api;
        this.manager = manager;
        this.worlds = worlds;
    }

    public void register(Commands commands) {
        var root =
                Commands.literal("시네마틱")
                        .requires(src -> src.getExecutor() instanceof Player)
                        .executes(
                                ctx ->
                                        ctx.getSource().getExecutor() instanceof Player p
                                                ? list(p)
                                                : 0);
        // A numeric argument avoids revealing unseen titles in command suggestions.
        root.then(
                Commands.argument("번호", IntegerArgumentType.integer(1))
                        .executes(
                                ctx ->
                                        ctx.getSource().getExecutor() instanceof Player p
                                                ? play(p, IntegerArgumentType.getInteger(ctx, "번호"))
                                                : 0));
        commands.register(root.build(), "시청한 시네마틱 다시보기", List.of("컷씬", "시네마틱다시보기"));
    }

    static Optional<HarborId> visible(int number, java.util.function.Predicate<HarborId> seen) {
        if (number < 1 || number > SCENES.size()) return Optional.empty();
        return Optional.of(HarborId.parse("cutscene/" + SCENES.get(number - 1))).filter(seen);
    }

    private Optional<CutsceneDef> unlocked(Player p, int index) {
        return visible(index, key -> manager.hasSeen(p, key))
                .flatMap(key -> api.content().snapshot().get(CutsceneDef.TYPE, key));
    }

    private int list(Player p) {
        var messages = api.messages();
        boolean any = false;
        for (int i = 1; i <= SCENES.size(); i++) {
            var entry = unlocked(p, i);
            if (entry.isEmpty()) continue;
            if (!any) messages.send(p, KEY + "heading");
            any = true;
            var scene = entry.get();
            int seconds = (scene.duration() + 19) / 20;
            p.sendMessage(
                    messages.get(
                                    KEY + "row",
                                    Placeholder.unparsed("number", String.valueOf(i)),
                                    Placeholder.component(
                                            "title", messages.get(KEY + scene.id().name())),
                                    Placeholder.unparsed("seconds", String.valueOf(seconds)))
                            .clickEvent(ClickEvent.runCommand("/시네마틱 " + i)));
        }
        if (!any) messages.send(p, KEY + "empty");
        else
            messages.send(
                    p,
                    KEY
                            + (worlds.id(p.getWorld()).equals("harbor_main")
                                            && api.infra().role() == ServerRole.MAIN
                                    ? "hint"
                                    : "harbor"));
        return Command.SINGLE_SUCCESS;
    }

    private int play(Player p, int number) {
        var entry = unlocked(p, number);
        if (entry.isEmpty()) return reject(p, "locked");
        CutsceneDef scene = entry.get();
        if (api.infra().role() != ServerRole.MAIN || !worlds.id(p.getWorld()).equals(scene.world()))
            return reject(p, "harbor");
        if (!safe(p)) return reject(p, "busy");
        var _ =
                manager.replay(p, scene.id())
                        .thenAccept(
                                result -> {
                                    if (p.isOnline() && !result.completed())
                                        reject(
                                                p,
                                                result == CutsceneResult.BUSY ? "busy" : "failed");
                                });
        return Command.SINGLE_SUCCESS;
    }

    static boolean safe(Player p) {
        return p.isOnline()
                && !p.isDead()
                && !p.isInsideVehicle()
                && !p.isGliding()
                && p.getGameMode() != GameMode.SPECTATOR
                && p.getFireTicks() <= 0
                && p.getNoDamageTicks() <= 0
                && p.getFallDistance() <= 0;
    }

    private int reject(Player p, String key) {
        api.messages().send(p, KEY + key);
        return 0;
    }
}

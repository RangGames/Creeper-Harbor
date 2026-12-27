package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.EquipmentPayments;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.event.HarvestCompletedEvent;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.fishing.api.event.RedCrabDefeatedEvent;
import wiki.creeper.harbor.fishing.rod.RodParts;

public final class Forge implements Listener {
    final HarborApi api;
    final RodParts rods;
    final Tasks tasks;
    final Plugin plugin;
    final Map<UUID, ForgeStage> stages = new HashMap<>();
    private final Predicate<Player> busy;
    private final Map<UUID, List<Furnace.Source>> charging = new HashMap<>();
    private final org.slf4j.Logger log;

    public Forge(ModuleContext ctx, Predicate<Player> busy, RodParts rods) {
        plugin = ctx.plugin();
        api = ctx.api();
        tasks = ctx.tasks();
        this.rods = rods;
        this.busy = busy;
        log = ctx.plugin().getSLF4JLogger();
        ctx.playerComponent(ForgeStore.DATA);
        if (api.infra().role() != ServerRole.LOBBY) ctx.listen(this);
    }

    public void register(Commands commands) {
        ForgeSamples.register(commands, api, log);
        commands.register(
                Commands.literal("제련")
                        .requires(src -> src.getExecutor() instanceof Player)
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getExecutor() instanceof Player p) open(p);
                                    return 1;
                                })
                        .build(),
                "항구의 제련소",
                List.of("제련소"));
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        var stage = stages.remove(event.getPlayer().getUniqueId());
        if (stage != null) stage.remove();
    }

    @EventHandler
    public void disable(PluginDisableEvent event) {
        if (!event.getPlugin().equals(plugin)) return;
        stages.values().forEach(ForgeStage::remove);
        stages.clear();
    }

    Balance settings() {
        return api.content().snapshot().single(Balance.TYPE);
    }

    static Furnace draft(HarborPlayer hp) {
        return Furnace.read(hp.get(ForgeStore.DATA), hp.season().value());
    }

    @EventHandler
    public void caught(FishCaughtEvent event) {
        if (event.source() == CatchSource.ROD) reward(event.getPlayer(), Furnace.Source.FISH);
    }

    @EventHandler
    public void harvest(HarvestCompletedEvent event) {
        reward(event.getPlayer(), Furnace.Source.GATHER);
    }

    @EventHandler
    public void hunt(RedCrabDefeatedEvent event) {
        reward(event.getPlayer(), Furnace.Source.HUNT);
    }

    private void reward(Player p, Furnace.Source source) {
        if (api.players().frozen(p.getUniqueId())) return;
        if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) return;
        var waiting = charging.get(p.getUniqueId());
        if (waiting != null) {
            waiting.add(source);
            return;
        }
        var hp = api.players().get(p);
        Furnace f = draft(hp);
        boolean first = !f.unlocked;
        boolean drop = f.roll(settings(), source, ThreadLocalRandom.current().nextInt(10000));
        hp.set(
                ForgeStore.DATA,
                f.snapshot(hp.get(ForgeStore.DATA).revision() + 1, hp.season().value()));
        if (first) api.messages().send(p, "forge.invite");
        if (drop) {
            api.messages().send(p, "forge.drop");
            p.playSound(p.getEyeLocation(), "minecraft:entity.experience_orb.pickup", .7f, 1.3f);
        }
        if (first || drop) api.players().saveSoon(hp.uuid());
    }

    public static int style(HarborPlayer hp) {
        return draft(hp).style;
    }

    public void open(Player player) {
        if (ready(player)) new ForgeMenu(this, player).home();
    }

    boolean ready(Player player) {
        if (!player.isOnline() || api.players().frozen(player.getUniqueId())) return false;
        if (!api.service(EquipmentPayments.class).orElseThrow().available(player)
                || busy.test(player)
                || charging.containsKey(player.getUniqueId())
                || stages.containsKey(player.getUniqueId())) {
            api.messages().send(player, "forge.busy");
            return false;
        }
        return true;
    }

    CompletableFuture<Void> save(HarborPlayer hp, Furnace f) {
        UUID id = hp.uuid();
        hp.set(
                ForgeStore.DATA,
                f.snapshot(hp.get(ForgeStore.DATA).revision() + 1, hp.season().value()));
        var work = api.players().saveNow(id);
        api.players().holdSession(id, work);
        var _ =
                work.exceptionally(
                        error -> {
                            log.error("Forge save failed {}", id, error);
                            api.players().saveSoon(id);
                            return null;
                        });
        return work;
    }

    private boolean current(Player player, HarborPlayer hp) {
        return player.isOnline()
                && !api.players().frozen(hp.uuid())
                && hp.equals(api.players().get(hp.uuid()).orElse(null));
    }

    /** The animation is presentation only. Closing it must never drive settlement. */
    void settle(Player player, Menu menu, HarborPlayer hp, Furnace f, Runnable present) {
        var ticket = api.service(TradeGuard.class).orElseThrow().begin(hp.uuid()).orElseThrow();
        var _ =
                ticket.track(save(hp, f))
                        .whenCompleteAsync(
                                (ignored, error) -> {
                                    if (!current(player, hp)) return;
                                    if (error == null) present.run();
                                    else {
                                        api.messages().send(player, "equipment.pending");
                                        if (menu.showing(player)) player.closeInventory();
                                    }
                                },
                                tasks.main());
    }

    void hammer(Player player, Menu menu, Furnace f, Balance b) {
        var hp = api.players().get(player);
        int price = f.cost(b);
        if (price > hp.balance(Currency.GOLD)) {
            api.messages().send(player, "forge.poor");
            return;
        }
        int step = f.level();
        boolean won = f.hammer(b, ThreadLocalRandom.current().nextInt(100));
        UUID id = hp.uuid();
        if (price == 0) {
            settle(player, menu, hp, f, () -> show(player, menu, won, step));
            return;
        }
        var before = hp.get(ForgeStore.DATA);
        var season = hp.season();
        var next = f.snapshot(before.revision() + 1, season.value());
        var entry =
                new LedgerEntry(
                        id,
                        Currency.GOLD,
                        -price,
                        LedgerReason.FORGE,
                        "forge:" + season.value() + ":" + next.revision());
        var ticket = api.service(TradeGuard.class).orElseThrow().begin(id).orElseThrow();
        List<Furnace.Source> queued = new ArrayList<>();
        charging.put(id, queued);
        // Flush older inventory/material changes before advancing the ledger checkpoint.
        var charge =
                api.players()
                        .saveNow(id)
                        .thenComposeAsync(
                                ignored ->
                                        api.currency()
                                                .atomic(
                                                        List.of(entry),
                                                        c ->
                                                                ForgeStore.settle(
                                                                        c, id, before, next)),
                                tasks.main());
        var work =
                charge.handleAsync(
                                (result, error) -> {
                                    if (error != null)
                                        log.error("Forge settlement failed {}", id, error);
                                    return error == null && result.isOk();
                                },
                                tasks.main())
                        .thenCompose(
                                paid -> {
                                    charging.remove(id);
                                    if (!current(player, hp)) {
                                        if (queued.isEmpty())
                                            return CompletableFuture.<Void>completedFuture(null);
                                        var sources = List.copyOf(queued);
                                        return api.database()
                                                .asyncVoid(
                                                        c ->
                                                                ForgeStore.afterQuit(
                                                                        c, id, season, before, b,
                                                                        sources));
                                    }
                                    if (paid) hp.set(ForgeStore.DATA, next);
                                    queued.forEach(source -> reward(player, source));
                                    ticket.done();
                                    if (paid) show(player, menu, won, step);
                                    else {
                                        api.messages().send(player, "forge.failed");
                                        if (menu.showing(player)) open(player);
                                    }
                                    return CompletableFuture.<Void>completedFuture(null);
                                });
        var tracked = ticket.track(work);
        api.players().holdSession(id, tracked);
        var _ =
                tracked.exceptionally(
                        error -> {
                            log.error("Forge completion failed {}", id, error);
                            return null;
                        });
    }

    private void show(Player p, Menu menu, boolean won, int step) {
        Material before = ForgeMenu.icon(step);
        Material after = won ? ForgeMenu.icon(step + 1) : Material.FLINT;
        var frames = ForgeScene.hammer(step, before, after, won);
        var message =
                api.messages()
                        .get(
                                won ? "forge.win" : "forge.break",
                                Placeholder.unparsed("n", Integer.toString(step + 1)));
        new ForgeAnimation(
                        this,
                        p,
                        menu,
                        frames,
                        resume -> {
                            p.sendMessage(message);
                            if (resume) open(p);
                        })
                .strike(ForgeMenu.stack(before), ForgeMenu.stack(after), message);
    }
}

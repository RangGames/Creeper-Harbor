package wiki.creeper.harbor.shop.cosmetic;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.api.event.CosmeticEquipEvent;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings;

/**
 * Emotes (cosmetic emote, proposed). {@code /이모트} plays the equipped (main) emote ({@code /이모트
 * <이름>} an owned one); Shift+F opens the emote wheel ({@link EmoteWheelScreen}). The motions
 * themselves are in {@link EmoteMotions}. One emote at a time per player, with a cooldown; damage,
 * death and quitting end it, and sit/nap also end when the player stands up or moves. Main thread
 * only.
 */
public final class EmoteManager implements Listener {

    private final ShopRuntime rt;
    private final Map<UUID, Long> lastUse = new HashMap<>();
    private final Map<UUID, EmoteRun> running = new HashMap<>();

    /** The nap body wears the outfit looks, and they go back on the player after it. */
    private final OutfitManager outfits;

    public EmoteManager(ShopRuntime rt, OutfitManager outfits) {
        this.rt = rt;
        this.outfits = outfits;
    }

    public void stop() {
        running.keySet().stream().toList().forEach(this::end);
    }

    // ------------------------------------------------------------------ entry points

    /** {@code /이모트 [이름]}. */
    public LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("이모트")
                .requires(
                        src ->
                                src.getExecutor() instanceof Player
                                        && src.getSender().hasPermission("harbor.shop"))
                .executes(
                        ctx -> {
                            if (ctx.getSource().getExecutor() instanceof Player p) {
                                playEquipped(p);
                            }
                            return Command.SINGLE_SUCCESS;
                        })
                .then(
                        Commands.argument("emote", StringArgumentType.word())
                                .suggests(
                                        (c, b) -> {
                                            if (c.getSource().getExecutor() instanceof Player p) {
                                                for (HarborId id :
                                                        rt.profile(p.getUniqueId()).owned()) {
                                                    rt.cosmetic(id)
                                                            .filter(
                                                                    d ->
                                                                            d.category()
                                                                                    == CosmeticDef
                                                                                            .Category
                                                                                            .EMOTE)
                                                            .ifPresent(
                                                                    d -> b.suggest(shortName(d)));
                                                }
                                            }
                                            return b.buildFuture();
                                        })
                                .executes(
                                        ctx -> {
                                            if (ctx.getSource().getExecutor() instanceof Player p) {
                                                playNamed(
                                                        p,
                                                        StringArgumentType.getString(ctx, "emote"));
                                            }
                                            return Command.SINGLE_SUCCESS;
                                        }));
    }

    private static String shortName(CosmeticDef def) {
        String path = def.id().path();
        return path.startsWith(CosmeticDef.PREFIX)
                ? path.substring(CosmeticDef.PREFIX.length())
                : path;
    }

    private void playEquipped(Player player) {
        HarborId id = rt.profile(player.getUniqueId()).equipped().get(CosmeticDef.Category.EMOTE);
        CosmeticDef def = id == null ? null : rt.cosmetic(id).orElse(null);
        if (def == null) {
            rt.api().messages().send(player, "shop.emote.none");
            return;
        }
        play(player, def);
    }

    private void playNamed(Player player, String name) {
        String path = name.startsWith(CosmeticDef.PREFIX) ? name : CosmeticDef.PREFIX + name;
        CosmeticDef def =
                HarborId.tryParse(path)
                        .flatMap(rt::cosmetic)
                        .filter(d -> d.category() == CosmeticDef.Category.EMOTE)
                        .orElse(null);
        if (def == null || !rt.profile(player.getUniqueId()).owns(def.id())) {
            rt.api().messages().send(player, "shop.emote.not_owned");
            return;
        }
        play(player, def);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquip(CosmeticEquipEvent event) {
        HarborId current = event.current();
        if (event.slot() != CosmeticDef.Category.EMOTE || current == null) {
            return;
        }
        rt.cosmetic(current)
                .ifPresent(
                        d ->
                                rt.api()
                                        .messages()
                                        .send(
                                                event.getPlayer(),
                                                "shop.emote.equipped",
                                                Placeholder.unparsed("name", d.name())));
    }

    /** A crash mid-nap left the player invisible: visible again. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        NapBody.clearMarker(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        end(event.getPlayer().getUniqueId());
        lastUse.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        end(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ cancelling

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) {
            end(player.getUniqueId());
        }
    }

    /** shiver keeps the player fully frozen for the shake; it must not hurt. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFreeze(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FREEZE
                || !(event.getEntity() instanceof Player player)) {
            return;
        }
        EmoteRun run = running.get(player.getUniqueId());
        if (run != null && run.motion.equals("shiver")) {
            event.setCancelled(true);
        }
    }

    /** sit: Shift (or anything else) taking the player off the seat stands them up. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        EmoteRun run = running.get(player.getUniqueId());
        @Nullable ItemDisplay seat = run == null ? null : run.seat;
        if (seat != null && seat.equals(event.getDismounted())) {
            end(player.getUniqueId());
        }
    }

    // ------------------------------------------------------------------ playback

    /**
     * Plays an emote (checks the cooldown; replaces nothing while one is running). Playing again
     * while sitting or napping ends that instead.
     */
    public void play(Player player, CosmeticDef def) {
        playChecked(player, def, false);
    }

    private void playChecked(Player player, CosmeticDef def, boolean active) {
        String motion = def.emote();
        if (motion == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        EmoteRun current = running.get(uuid);
        if (current != null) {
            if (current.held()) {
                end(uuid);
            }
            return;
        }
        if (!EmoteMotions.canStart(player, motion)) {
            rt.api().messages().send(player, "shop.emote.need_ground");
            return;
        }
        long now = System.currentTimeMillis();
        long wait =
                rt.settings().emote().cooldownSeconds() * 1000L
                        - (now - lastUse.getOrDefault(uuid, 0L));
        if (wait > 0) {
            rt.api()
                    .messages()
                    .send(
                            player,
                            "shop.emote.cooldown",
                            Placeholder.unparsed("seconds", String.valueOf((wait + 999) / 1000)));
            return;
        }
        if (!active) {
            rt.activate(player, def.id(), () -> playChecked(player, def, true));
            return;
        }
        lastUse.put(uuid, now);
        ShopSettings.Emote cfg = rt.settings().emote();
        EmoteRun run =
                new EmoteRun(
                        player,
                        motion,
                        EmoteMotions.where(player),
                        EmoteMotions.length(motion, cfg));
        running.put(uuid, run);
        run.looks = outfits::looks;
        run.bodyItems = outfits::bodyItems;
        switch (motion) {
            case "big_catch" -> run.prop = EmoteMotions.spawnFish(player, cfg);
            case "think" -> {
                // The quest marker pictures (16 px glyphs), at the NPC markers' size
                run.mark =
                        EmoteMotions.spawnMark(
                                player,
                                rt.api().messages().get("shop.emote.mark_think"),
                                player.getHeight() + 0.45,
                                1f,
                                false);
                run.markNext = rt.api().messages().get("shop.emote.mark_idea");
            }
            case "nap" -> {
                run.mark =
                        EmoteMotions.spawnMark(
                                player,
                                rt.api().messages().get("shop.emote.mark_nap"),
                                1.0,
                                1f,
                                false);
                rt.api().messages().send(player, "shop.emote.nap_hint");
            }
            case "sit" -> rt.api().messages().send(player, "shop.emote.sit_hint");
            default -> {
                if (EmoteMotions.posed(motion)
                        && Bukkit.getPluginManager().isPluginEnabled("ModelEngine")
                        && EmoteMotions.canStart(player, "sit")) {
                    run.model =
                            EmoteBody.spawn(player, run.origin, motion, outfits.bodyItems(player));
                    if (run.model != null) {
                        NapBody.vanish(player);
                        // The body holds the items now: the invisible player's own client must
                        // not draw them in its hands too (third person view)
                        NapBody.hideHands(player);
                    }
                }
            }
        }
        run.task =
                rt.tasks()
                        .timer(
                                0,
                                1,
                                () -> {
                                    if (!player.isOnline()
                                            || player.isDead()
                                            || run.tick >= run.length
                                            || !EmoteMotions.tick(run)) {
                                        end(uuid);
                                        return;
                                    }
                                    run.tick++;
                                });
    }

    private void end(UUID uuid) {
        EmoteRun run = running.remove(uuid);
        if (run == null) {
            return;
        }
        BukkitTask task = run.task;
        if (task != null) {
            task.cancel();
        }
        ItemDisplay prop = run.prop;
        if (prop != null && prop.isValid()) {
            prop.remove();
        }
        TextDisplay mark = run.mark;
        if (mark != null && mark.isValid()) {
            mark.remove();
        }
        ItemDisplay seat = run.seat;
        if (seat != null && seat.isValid()) {
            // Ejects the player onto the seat's spot (the dismount comes back here as a no-op).
            seat.remove();
        }
        EmoteMotions.restore(run);
        Player player = run.player;
        if (EmoteMotions.posed(run.motion) && player.isOnline()) {
            outfits.refresh(player);
        }
        boolean nap = run.motion.equals("nap");
        if ((nap || run.motion.equals("sit")) && seat != null && player.isOnline()) {
            // Back on the ground where the emote began, once the dismount has placed the player:
            // a rider's feet sit inside the floor block, and a dismount from there drops through
            // a floor one block thick (nap's seat is sunk deeper still).
            Location origin = run.origin;
            rt.tasks()
                    .sync(
                            () -> {
                                if (!player.isOnline()) {
                                    return;
                                }
                                Location back = origin.clone();
                                Location now = EmoteMotions.where(player);
                                back.setYaw(now.getYaw());
                                back.setPitch(now.getPitch());
                                var _ = player.teleportAsync(back);
                                if (nap) {
                                    outfits.refresh(player);
                                }
                            });
        }
    }
}

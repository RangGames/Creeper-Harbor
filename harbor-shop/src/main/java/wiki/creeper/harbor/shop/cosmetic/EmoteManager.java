package wiki.creeper.harbor.shop.cosmetic;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.api.event.CosmeticEquipEvent;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings;

/**
 * Emotes (cosmetic emote, proposed). {@code /이모트} plays the equipped emote ({@code /이모트 <이름>} an
 * owned one), Shift+F (swap hands while sneaking, shop.yml emote.quick_key) the equipped one.
 * Motions are built from what a vanilla client shows: arm swings, particles, sounds and a temporary
 * item display (big_catch lifts the held Harbor fish, else shop.yml emote.fish_model). One emote at
 * a time per player, with a cooldown. Main thread only.
 */
public final class EmoteManager implements Listener {

    private static final int WAVE_TICKS = 30;
    private static final int CATCH_TICKS = 50;
    private static final int CHEER_TICKS = 30;

    private static final class Running {
        @Nullable BukkitTask task;
        @Nullable ItemDisplay prop;
        int tick;
    }

    private final ShopRuntime rt;
    private final Map<UUID, Long> lastUse = new HashMap<>();
    private final Map<UUID, Running> running = new HashMap<>();

    public EmoteManager(ShopRuntime rt) {
        this.rt = rt;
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

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!rt.settings().emote().quickKey() || !player.isSneaking()) {
            return;
        }
        HarborId id = rt.profile(player.getUniqueId()).equipped().get(CosmeticDef.Category.EMOTE);
        CosmeticDef def = id == null ? null : rt.cosmetic(id).orElse(null);
        if (def == null) {
            return;
        }
        event.setCancelled(true);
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

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        end(event.getPlayer().getUniqueId());
        lastUse.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        end(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ playback

    /** Plays an emote (checks the cooldown; replaces nothing while one is running). */
    public void play(Player player, CosmeticDef def) {
        String motion = def.emote();
        if (motion == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        if (running.containsKey(uuid)) {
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
        lastUse.put(uuid, now);
        Running run = new Running();
        running.put(uuid, run);
        int length =
                switch (motion) {
                    case "big_catch" -> CATCH_TICKS;
                    case "cheer" -> CHEER_TICKS;
                    default -> WAVE_TICKS;
                };
        if (motion.equals("big_catch")) {
            run.prop = spawnProp(player, rt.settings().emote());
        }
        run.task =
                rt.tasks()
                        .timer(
                                0,
                                1,
                                () -> {
                                    if (!player.isOnline() || run.tick >= length) {
                                        end(uuid);
                                        return;
                                    }
                                    switch (motion) {
                                        case "big_catch" -> bigCatch(player, run);
                                        case "cheer" -> cheer(player, run.tick);
                                        default -> wave(player, run.tick);
                                    }
                                    run.tick++;
                                });
    }

    private void end(UUID uuid) {
        Running run = running.remove(uuid);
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
    }

    /** A point in front of the player, offset to their right and up (blocks). */
    private static Location ahead(Player player, double forward, double right, double up) {
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().setY(0);
        if (dir.lengthSquared() < 1.0e-6) {
            dir = new Vector(0, 0, 1);
        }
        dir.normalize();
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        return eye.add(dir.multiply(forward)).add(side.multiply(right)).add(0, up, 0);
    }

    private static void wave(Player player, int t) {
        if (t % 6 == 0 && t <= 18) {
            if ((t / 6) % 2 == 0) {
                player.swingMainHand();
            } else {
                player.swingOffHand();
            }
        }
        if (t % 3 == 0) {
            double sweep = Math.sin(t * 0.35) * 0.5;
            player.getWorld()
                    .spawnParticle(
                            Particle.SPLASH, ahead(player, 0.5, sweep, 0.4), 6, 0.1, 0.1, 0.1, 0.0);
        }
        if (t == 0 || t == 12) {
            player.getWorld()
                    .playSound(
                            where(player),
                            Sound.BLOCK_NOTE_BLOCK_CHIME,
                            0.8f,
                            t == 0 ? 1.2f : 1.5f);
        }
        if (t == 6) {
            player.getWorld().playSound(where(player), Sound.ENTITY_PLAYER_SPLASH, 0.4f, 1.6f);
        }
    }

    private static void cheer(Player player, int t) {
        if (t % 8 == 0 && t <= 16) {
            player.swingMainHand();
            player.swingOffHand();
        }
        if (t % 4 == 0) {
            Location top = where(player).add(0, player.getHeight() + 0.4, 0);
            player.getWorld().spawnParticle(Particle.FIREWORK, top, 4, 0.3, 0.2, 0.3, 0.02);
        }
        if (t == 0) {
            player.getWorld().playSound(where(player), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
        }
        if (t == 10) {
            player.getWorld()
                    .playSound(where(player), Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 0.7f, 1.2f);
        }
    }

    private ItemDisplay spawnProp(Player player, ShopSettings.Emote cfg) {
        ItemStack held = player.getInventory().getItemInMainHand();
        @Nullable Key heldModel =
                held.isEmpty() ? null : held.getData(DataComponentTypes.ITEM_MODEL);
        ItemStack fish;
        if (heldModel != null
                && heldModel.namespace().equals("harbor")
                && heldModel.value().startsWith("fish/")) {
            fish = held.asOne();
        } else {
            fish = new ItemStack(Material.COD);
            ItemModels.apply(fish, cfg.fishModel());
        }
        Location at = where(player).add(0, player.getHeight() + 0.2, 0);
        return player.getWorld()
                .spawn(
                        at,
                        ItemDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setItemStack(fish);
                            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                            d.setBillboard(Display.Billboard.FIXED);
                            d.setTeleportDuration(1);
                            d.setInterpolationDuration(1);
                        });
    }

    private static void bigCatch(Player player, Running run) {
        int t = run.tick;
        ItemDisplay prop = run.prop;
        if (prop != null && prop.isValid()) {
            double lift = t < 10 ? 0.2 + 0.7 * t / 10.0 : 0.9 + 0.05 * Math.sin(t * 0.5);
            Location at = where(player).add(0, player.getHeight() + lift, 0);
            at.setYaw(where(player).getYaw() + 90);
            at.setPitch(0);
            prop.teleport(at);
            float wiggle = t < 10 ? 0f : (float) (0.35 * Math.sin(t * 0.8));
            prop.setInterpolationDelay(0);
            prop.setTransformation(
                    new Transformation(
                            new Vector3f(),
                            new Quaternionf(new AxisAngle4f(wiggle, 0, 0, 1)),
                            new Vector3f(1.2f, 1.2f, 1.2f),
                            new Quaternionf()));
        }
        if (t == 0 || t == 10) {
            player.swingMainHand();
            player.swingOffHand();
        }
        if (t == 0) {
            player.getWorld().playSound(where(player), Sound.ENTITY_PLAYER_SPLASH, 0.7f, 1.2f);
        }
        if (t == 10) {
            Location top = where(player).add(0, player.getHeight() + 0.9, 0);
            player.getWorld().spawnParticle(Particle.SPLASH, top, 30, 0.4, 0.2, 0.4, 0.0);
            player.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, top, 8, 0.5, 0.3, 0.5, 0.0);
            player.getWorld().playSound(where(player), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
        }
    }

    /** The player's location (never null for an online player). */
    private static Location where(Player player) {
        return java.util.Objects.requireNonNull(player.getLocation());
    }
}

package wiki.creeper.harbor.fishing.rpg;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RpgWeapon;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.api.RigOptions;
import wiki.creeper.harbor.core.api.StarterTools;
import wiki.creeper.harbor.fishing.session.FishingManager;
import wiki.creeper.harbor.jobs.api.JobsService;

/** World PDC stores centers only. Hitboxes, labels and rigs exist while players are nearby. */
public final class CrabAreas implements Listener {
    public static final int MOVE_TICKS = CrabMotion.PERIOD;
    private static final RigId MODEL = RigId.parse("rig/fish/red_crab");
    private final RpgHits hits;
    private final CrabLoot loot;
    private final JobsService jobs;
    private static final int RADIUS = 15;
    private final NamespacedKey key;
    private final HarborApi api;
    private final Map<World, List<Area>> worlds = new HashMap<>();
    private final Map<UUID, Crab> targets = new HashMap<>();
    private final Map<UUID, Integer> swings = new HashMap<>();
    private int seconds;

    private static final class Area {
        final Location center;
        int next;

        Area(Location center) {
            this.center = center;
        }
    }

    public CrabAreas(
            Plugin plugin,
            HarborApi api,
            JobsService jobs,
            FishingManager fishing,
            java.util.concurrent.Executor main) {
        loot = new CrabLoot(api, fishing, plugin.getSLF4JLogger(), main);
        this.jobs = jobs;
        key = new NamespacedKey(plugin, "crab_centers");
        this.api = api;
        hits = new RpgHits(plugin);
    }

    private List<Area> areas(World world) {
        return worlds.computeIfAbsent(
                world,
                w -> {
                    List<Area> result = new ArrayList<>();
                    List<Double> data =
                            w.getPersistentDataContainer()
                                    .getOrDefault(
                                            key, PersistentDataType.LIST.doubles(), List.of());
                    for (int i = 0; i + 2 < data.size(); i += 3) {
                        result.add(
                                new Area(
                                        new Location(
                                                w, data.get(i), data.get(i + 1), data.get(i + 2))));
                    }
                    return result;
                });
    }

    private void save(World world) {
        List<Double> data = new ArrayList<>();
        for (Area area : areas(world)) {
            Location l = area.center;
            data.add(l.getX());
            data.add(l.getY());
            data.add(l.getZ());
        }
        world.getPersistentDataContainer().set(key, PersistentDataType.LIST.doubles(), data);
    }

    public LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("rpg");
        for (String action : List.of("add", "list", "remove")) {
            root.then(
                    Commands.literal(action)
                            .requires(src -> src.getSender() instanceof Player)
                            .executes(ctx -> edit((Player) ctx.getSource().getSender(), action)));
        }
        return root;
    }

    private int edit(Player p, String action) {
        Location at = Objects.requireNonNull(p.getLocation());
        World world = p.getWorld();
        List<Area> entries = areas(world);
        var sorted =
                entries.stream()
                        .sorted(Comparator.comparingDouble(a -> a.center.distanceSquared(at)))
                        .toList();
        var msg = api.messages();
        if (action.equals("list")) {
            msg.send(
                    p,
                    "rpg.count",
                    Placeholder.unparsed("amount", Integer.toString(entries.size())));
            for (Area a : sorted) {
                Location l = a.center;
                msg.send(
                        p,
                        "rpg.position",
                        Placeholder.unparsed(
                                "coords",
                                l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ()),
                        Placeholder.unparsed(
                                "distance", Long.toString(Math.round(l.distance(at)))));
            }
            return 1;
        }
        double distance =
                sorted.isEmpty() ? Double.MAX_VALUE : sorted.getFirst().center.distanceSquared(at);
        if (action.equals("remove")) {
            if (distance > RADIUS * RADIUS) {
                msg.send(p, "rpg.missing");
                return 0;
            }
            Area nearest = sorted.getFirst();
            clear(nearest);
            entries.remove(nearest);
            save(world);
            msg.send(p, "rpg.removed");
            return 1;
        }
        if (distance < 4) {
            msg.send(p, "rpg.duplicate");
            return 0;
        }
        if (api.rigs().definition(MODEL).isEmpty()) {
            msg.send(p, "rpg.unavailable");
            return 0;
        }
        entries.add(new Area(at));
        save(world);
        msg.send(p, "rpg.added");
        return 1;
    }

    private int setting(String name, int fallback) {
        return Math.max(
                1, api.content().snapshot().single(Balance.TYPE).integer("rpg." + name, fallback));
    }

    public void move() {
        hits.tick();
        if (targets.isEmpty()) return;
        var settings = CrabMotion.Settings.read(api.content().snapshot().single(Balance.TYPE));
        for (Crab crab : List.copyOf(targets.values())) {
            if (crab.hp <= 0) {
                if (!crab.rig.isValid() || crab.rig.frame() >= crab.rig.frameCount() - 1)
                    crab.remove();
            } else if (crab.hit.isValid() && crab.rig.isValid() && crab.label.isValid()) {
                crab.motion.update(settings);
                if (crab.motion.state() == CrabGuard.State.RETURNING) {
                    crab.hp = crab.max;
                    crab.experience.reset();
                }
                if (crab.label.isValid())
                    crab.label.health(pixels(crab.hp, crab.max), crab.motion.state());
            }
        }
    }

    public void tick() {
        seconds++;
        for (Crab crab : List.copyOf(targets.values())) {
            if (!crab.rig.isValid()
                    || (crab.hp > 0 && (!crab.hit.isValid() || !crab.label.isValid())))
                crab.remove();
        }
        for (World world : Bukkit.getWorlds()) {
            for (Area area : areas(world)) {
                if (world.getNearbyPlayers(
                                area.center, 40, p -> p.getGameMode() != GameMode.SPECTATOR)
                        .isEmpty()) {
                    clear(area);
                    continue;
                }
                if (seconds < area.next
                        || targets.values().stream().filter(c -> c.area == area).count()
                                >= setting("area_limit", 3)) continue;
                if (api.rigs().definition(MODEL).isEmpty()) continue;
                Location at = site(world, area.center);
                if (at != null) {
                    Crab crab = new Crab(area, world, at);
                    targets.put(crab.hit.getUniqueId(), crab);
                    area.next = seconds + setting("spawn_seconds", 10);
                }
            }
        }
    }

    static boolean inside(double x, double y, double z) {
        return x * x + y * y + z * z <= RADIUS * RADIUS;
    }

    private @Nullable Location site(World world, Location center) {
        var random = ThreadLocalRandom.current();
        for (int i = 0; i < 32; i++) {
            int x = center.getBlockX() + random.nextInt(-RADIUS, RADIUS + 1);
            int z = center.getBlockZ() + random.nextInt(-RADIUS, RADIUS + 1);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            for (int dy : new int[] {0, 1, -1, 2, -2, 3, -3}) {
                int y = center.getBlockY() + dy;
                if (y <= world.getMinHeight()
                        || y + 1 >= world.getMaxHeight()
                        || !inside(
                                x + .5 - center.getX(), y - center.getY(), z + .5 - center.getZ()))
                    continue;
                if (!world.getBlockAt(x, y - 1, z).getType().isOccluding()
                        || !world.getBlockAt(x, y, z).getType().isAir()
                        || !world.getBlockAt(x, y + 1, z).getType().isAir()) continue;
                Location at = new Location(world, x + .5, y, z + .5, random.nextFloat() * 360, 0);
                if (world.getWorldBorder().isInside(at)
                        && world.getNearbyPlayers(at, 1.5).isEmpty()
                        && targets.values().stream()
                                .noneMatch(
                                        c ->
                                                c.hit.getWorld().equals(world)
                                                        && c.hit.getLocation().distanceSquared(at)
                                                                < 4)) return at;
            }
        }
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        Crab crab = targets.get(event.getAttacked().getUniqueId());
        if (crab == null || crab.hp <= 0) return;
        event.setCancelled(true);
        Player p = event.getPlayer();
        var held = p.getInventory().getItemInMainHand();
        var snapshot = api.content().snapshot();
        var balance = snapshot.single(Balance.TYPE);
        if (!(api.items().read(held).orElse(null) instanceof HarborItem.Plain item)) return;
        var stats =
                snapshot.get(ItemDef.TYPE, item.id().id())
                        .flatMap(def -> RpgWeapon.from(def, balance));
        if (stats.isEmpty()) return;
        RpgWeapon weapon =
                stats.get().forged(wiki.creeper.harbor.fishing.forge.ForgeRod.level(held));
        if (p.getGameMode() == GameMode.SPECTATOR || !p.hasLineOfSight(crab.hit)) return;
        int now = Bukkit.getCurrentTick();
        Integer last = swings.get(p.getUniqueId());
        if (last != null && now - last < weapon.hitTicks()) return;
        swings.put(p.getUniqueId(), now);
        if (!StarterTools.ready(api, p, item.id())) return;
        int damage =
                crab.motion.incoming(
                        p, CrabMotion.Settings.read(balance), crab.hp, weapon.attack());
        if (damage <= 0) return;
        damage = Math.min(damage, crab.hp);
        crab.hp -= damage;
        StarterTools.wear(api, p, item.id());
        crab.experience.record(p.getUniqueId(), damage);
        hits.show(p, crab.hit.getLocation().add(0, .35, 0), damage, crab.hp == 0);
        if (crab.hp <= 0) {
            crab.area.next = seconds + setting("spawn_seconds", 10);
            crab.hit.remove();
            crab.label.remove();
            crab.rig.setSpeed(1);
            if (!crab.rig.play("death", 2)) crab.remove();
            crab.experience.finish(
                    api, jobs, balance, crab.area.center, crab.max, loot, crab.hit.getUniqueId());
        } else {
            crab.label.health(pixels(crab.hp, crab.max), crab.motion.state());
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        swings.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void unload(WorldUnloadEvent event) {
        var entries = worlds.remove(event.getWorld());
        if (entries != null) entries.forEach(this::clear);
    }

    private void clear(Area area) {
        targets.values().stream().filter(c -> c.area == area).toList().forEach(Crab::remove);
    }

    public void close() {
        List.copyOf(targets.values()).forEach(Crab::remove);
        worlds.clear();
        swings.clear();
        hits.close();
    }

    static int pixels(int hp, int max) {
        return Math.clamp(Math.round(43.0 * hp / max), hp > 0 ? 1 : 0, 43);
    }

    private final class Crab {
        final Area area;
        final RigInstance rig;
        final Interaction hit;
        final CrabLabel label;
        final CrabMotion motion;
        final RpgExperience experience = new RpgExperience();
        final int max = setting("crab_health", 10);
        int hp = max;

        Crab(Area area, World world, Location at) {
            this.area = area;
            rig =
                    api.rigs()
                            .spawn(
                                    MODEL,
                                    at,
                                    RigOptions.publicRig()
                                            .withScale(1.5)
                                            .withAnimation("idle")
                                            .withPhase(-1));
            hit =
                    world.spawn(
                            at,
                            Interaction.class,
                            h -> {
                                h.setPersistent(false);
                                h.setInteractionWidth(1.15f);
                                h.setInteractionHeight(.65f);
                                h.setResponsive(true);
                            });
            label =
                    new CrabLabel(
                            world,
                            at,
                            api.messages().get("rpg.crab_level"),
                            api.messages().get("rpg.crab"),
                            api.messages().get("rpg.crab_returning"),
                            pixels(hp, max));
            motion =
                    new CrabMotion(
                            area.center,
                            rig,
                            hit,
                            label,
                            api.rigs().definition(MODEL).orElseThrow());
            rig.onRemove(
                    reason -> {
                        targets.remove(hit.getUniqueId());
                        hit.remove();
                        label.remove();
                    });
        }

        void remove() {
            if (rig.isValid()) rig.remove();
            else {
                targets.remove(hit.getUniqueId());
                hit.remove();
                label.remove();
            }
        }
    }
}

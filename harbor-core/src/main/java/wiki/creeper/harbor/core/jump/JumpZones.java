package wiki.creeper.harbor.core.jump;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.core.api.MessageService;

public final class JumpZones implements Listener {
    private static final String PERMISSION = "harbor.admin.jumpzone";
    private final NamespacedKey key;
    private final MessageService messages;
    private final Predicate<UUID> frozen;
    private final Map<UUID, List<JumpZone>> worlds = new HashMap<>();
    private final Map<UUID, JumpZone> occupied = new HashMap<>();
    private final Map<UUID, Integer> flights = new HashMap<>();
    private final JumpEffects effects = new JumpEffects();
    private final Plugin plugin;
    private int tick;

    public JumpZones(Plugin plugin, MessageService messages, Predicate<UUID> frozen) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "jumpzones_v1");
        this.messages = messages;
        this.frozen = frozen;
    }

    private List<JumpZone> zones(World w) {
        return worlds.computeIfAbsent(
                w.getUID(),
                ignored -> {
                    var list = new ArrayList<JumpZone>();
                    for (String row :
                            w.getPersistentDataContainer()
                                    .getOrDefault(
                                            key, PersistentDataType.LIST.strings(), List.of()))
                        list.add(JumpZone.decode(row));
                    return list;
                });
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("jumpzone")
                        .requires(
                                src ->
                                        src.getSender() instanceof Player p
                                                && p.hasPermission(PERMISSION))
                        .executes(
                                ctx -> {
                                    messages.send(ctx.getSource().getSender(), "jumpzone.help");
                                    return 1;
                                })
                        .then(
                                Commands.literal("delete")
                                        .executes(
                                                ctx ->
                                                        edit(
                                                                (Player)
                                                                        ctx.getSource().getSender(),
                                                                0,
                                                                0)))
                        .then(
                                Commands.argument(
                                                "height",
                                                DoubleArgumentType.doubleArg(
                                                        1, JumpZone.MAX_HEIGHT))
                                        .then(
                                                Commands.argument(
                                                                "forward",
                                                                DoubleArgumentType.doubleArg(
                                                                        0, JumpZone.MAX_FORWARD))
                                                        .executes(
                                                                ctx ->
                                                                        edit(
                                                                                (Player)
                                                                                        ctx.getSource()
                                                                                                .getSender(),
                                                                                DoubleArgumentType
                                                                                        .getDouble(
                                                                                                ctx,
                                                                                                "height"),
                                                                                DoubleArgumentType
                                                                                        .getDouble(
                                                                                                ctx,
                                                                                                "forward")))))
                        .build());
    }

    @SuppressWarnings("deprecation")
    private int edit(Player p, double height, double forward) {
        if (!p.hasPermission(PERMISSION) || frozen.test(p.getUniqueId())) return 0;
        Location loc = p.getLocation();
        if (loc == null) return 0;
        World w = p.getWorld();
        var list = zones(w);
        boolean water = p.isInWater();
        JumpZone old = JumpZone.nearest(list, loc.getX(), loc.getY(), loc.getZ(), water);
        if (height == 0) {
            if (old == null) {
                messages.send(p, "jumpzone.missing");
                return 0;
            }
            effects.remove(old);
            list.remove(old);
            occupied.values().removeIf(value -> value.equals(old));
            messages.send(p, "jumpzone.deleted");
        } else {
            if ((!p.isOnGround() && !water) || p.isFlying() || p.isInsideVehicle()) {
                messages.send(p, "jumpzone.ground");
                return 0;
            }
            JumpZone zone =
                    new JumpZone(
                            old == null ? loc.getX() : old.x(),
                            old == null ? placementY(w, loc, water) : old.y(),
                            old == null ? loc.getZ() : old.z(),
                            loc.getYaw(),
                            height,
                            forward);
            if (old == null && list.stream().anyMatch(z -> z.overlaps(zone))) {
                messages.send(p, "jumpzone.overlap");
                return 0;
            }
            if (old != null) effects.remove(old);
            list.remove(old);
            list.add(zone);
            occupied.put(p.getUniqueId(), zone);
            messages.send(
                    p,
                    "jumpzone.set",
                    Placeholder.unparsed("height", Double.toString(height)),
                    Placeholder.unparsed("forward", Double.toString(forward)));
        }
        w.getPersistentDataContainer()
                .set(
                        key,
                        PersistentDataType.LIST.strings(),
                        list.stream().map(JumpZone::encode).toList());
        return 1;
    }

    // Place the ring at the local waterline for swimmers and at feet level for deep dives.
    private static double placementY(World world, Location loc, boolean water) {
        if (!water) return loc.getY();
        int top = loc.getBlockY();
        while (top < world.getMaxHeight() && top - loc.getY() <= JumpZone.WATER_REACH) {
            Material type = world.getBlockAt(loc.getBlockX(), top, loc.getBlockZ()).getType();
            if (type != Material.WATER
                    && type != Material.BUBBLE_COLUMN
                    && type != Material.KELP
                    && type != Material.KELP_PLANT
                    && type != Material.SEAGRASS
                    && type != Material.TALL_SEAGRASS) break;
            top++;
        }
        return top - loc.getY() <= JumpZone.WATER_REACH ? Math.max(top, loc.getY()) : loc.getY();
    }

    public void tick() {
        tick++;
        effects.tick(tick);
        for (Player p : Bukkit.getOnlinePlayers()) {
            var list = zones(p.getWorld());
            if (!list.isEmpty() || flights.containsKey(p.getUniqueId())) update(p, list);
        }
    }

    @SuppressWarnings("deprecation")
    private void update(Player p, List<JumpZone> zones) {
        UUID id = p.getUniqueId();
        boolean ground = p.isOnGround();
        boolean water = p.isInWater();
        boolean skip =
                p.isFlying()
                        || p.isGliding()
                        || p.isInsideVehicle()
                        || p.isDead()
                        || p.getGameMode() == GameMode.SPECTATOR
                        || frozen.test(id);
        Integer launched = flights.get(id);
        if (launched != null
                && (skip || tick - launched > 160 || ((ground || water) && tick - launched > 5)))
            flights.remove(id);
        Location pos = p.getLocation();
        if (pos == null) return;
        double x = pos.getX(), y = pos.getY(), z = pos.getZ();
        JumpZone last = occupied.get(id);
        if (last != null && last.hasLeft(x, y, z, ground, water)) occupied.remove(id);
        if (tick % 20 == 0) {
            int drawn = 0;
            for (JumpZone pad : zones) {
                if (pad.distance2(x, z) + Math.pow(y - pad.y(), 2) <= 24 * 24) {
                    effects.show(p.getWorld(), pad, tick);
                    if (++drawn == 4) break;
                }
            }
        }
        if (skip || (!ground && !water) || flights.containsKey(id) || occupied.containsKey(id))
            return;
        JumpZone pad = JumpZone.nearest(zones, x, y, z, water);
        if (pad == null) return;
        occupied.put(id, pad);
        if (p.isSneaking() && p.hasPermission(PERMISSION)) return;
        JumpZone.Launch v = pad.launch(water, y);
        p.setFallDistance(0);
        p.setVelocity(new org.bukkit.util.Vector(v.x(), v.y(), v.z()));
        flights.put(id, tick);
        effects.pulse(pad);
    }

    @EventHandler
    public void disable(PluginDisableEvent e) {
        if (e.getPlugin().equals(plugin)) effects.clear();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL
                && e.getEntity() instanceof Player p
                && flights.remove(p.getUniqueId()) != null) e.setCancelled(true);
    }

    private void clear(Player p) {
        flights.remove(p.getUniqueId());
        occupied.remove(p.getUniqueId());
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        clear(e.getPlayer());
    }

    @EventHandler
    public void death(PlayerDeathEvent e) {
        clear(e.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
        clear(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void unload(WorldUnloadEvent e) {
        var removed = worlds.remove(e.getWorld().getUID());
        if (removed != null) removed.forEach(effects::remove);
    }
}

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
    private int tick;

    public JumpZones(Plugin plugin, MessageService messages, Predicate<UUID> frozen) {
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
        JumpZone old =
                list.stream()
                        .filter(z -> z.contains(loc.getX(), loc.getY(), loc.getZ()))
                        .findFirst()
                        .orElse(null);
        if (height == 0) {
            if (old == null) {
                messages.send(p, "jumpzone.missing");
                return 0;
            }
            list.remove(old);
            occupied.values().removeIf(value -> value.equals(old));
            messages.send(p, "jumpzone.deleted");
        } else {
            if (!p.isOnGround() || p.isFlying() || p.isInsideVehicle()) {
                messages.send(p, "jumpzone.ground");
                return 0;
            }
            JumpZone zone =
                    new JumpZone(
                            old == null ? loc.getX() : old.x(),
                            old == null ? loc.getY() : old.y(),
                            old == null ? loc.getZ() : old.z(),
                            loc.getYaw(),
                            height,
                            forward);
            if (list.stream().anyMatch(z -> !z.equals(old) && z.overlaps(zone))) {
                messages.send(p, "jumpzone.overlap");
                return 0;
            }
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

    public void tick() {
        tick++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            var list = zones(p.getWorld());
            if (!list.isEmpty() || flights.containsKey(p.getUniqueId())) update(p, list);
        }
    }

    @SuppressWarnings("deprecation")
    private void update(Player p, List<JumpZone> zones) {
        UUID id = p.getUniqueId();
        boolean ground = p.isOnGround();
        boolean skip =
                p.isFlying()
                        || p.isGliding()
                        || p.isInsideVehicle()
                        || p.isInWater()
                        || p.isDead()
                        || p.getGameMode() == GameMode.SPECTATOR
                        || frozen.test(id);
        Integer launched = flights.get(id);
        if (launched != null && (skip || tick - launched > 160 || (ground && tick - launched > 3)))
            flights.remove(id);
        Location pos = p.getLocation();
        if (pos == null) return;
        double x = pos.getX(), y = pos.getY(), z = pos.getZ();
        JumpZone last = occupied.get(id);
        if (last != null
                && (last.distance2(x, z) > 1.21 || (ground && Math.abs(y - last.y()) > .5)))
            occupied.remove(id);
        boolean paint = tick % 5 == 0;
        if (!paint && (!ground || skip)) return;
        int drawn = 0;
        for (JumpZone pad : zones) {
            double dist = pad.distance2(x, z);
            if (paint && drawn < 4 && dist + Math.pow(y - pad.y(), 2) <= 24 * 24) {
                JumpEffects.show(p, pad, tick);
                drawn++;
            }
            if (skip
                    || !ground
                    || !pad.contains(x, y, z)
                    || pad.equals(occupied.get(id))
                    || flights.containsKey(id)) continue;
            occupied.put(id, pad);
            if (p.isSneaking() && p.hasPermission(PERMISSION)) continue;
            JumpZone.Launch v = pad.launch();
            p.setFallDistance(0);
            p.setVelocity(new org.bukkit.util.Vector(v.x(), v.y(), v.z()));
            flights.put(id, tick);
            for (Player viewer : p.getWorld().getPlayers())
                if (pad.distance2(viewer.getX(), viewer.getZ())
                                + Math.pow(viewer.getY() - pad.y(), 2)
                        <= 24 * 24) JumpEffects.burst(viewer, pad);
        }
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
        worlds.remove(e.getWorld().getUID());
    }
}

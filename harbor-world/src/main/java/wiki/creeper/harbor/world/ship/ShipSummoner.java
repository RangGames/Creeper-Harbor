package wiki.creeper.harbor.world.ship;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Boat;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.donor.DonorTier;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.api.RigOptions;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.ShipSkinProvider;
import wiki.creeper.harbor.world.api.ShipState;
import wiki.creeper.harbor.world.api.event.ShipSummonEvent;
import wiki.creeper.harbor.world.content.ShipDef;

/**
 * Ship summoning. Handles the cooldown, finding nearby water, and spawning the boat entity and
 * decoration rig (including donor tier rigs). Main thread only.
 */
final class ShipSummoner {

    // Ship sounds ('15. sound' 4.4)
    private static final String BELL = "harbor:ship.bell";

    private final WorldKit kit;
    private final ShipFleet fleet;
    private final Map<UUID, Instant> cooldown = new HashMap<>();

    /**
     * The donor tier cache is kept in Redis by Shop. To avoid calling Redis on the main thread, the
     * value read at join is used.
     */
    private final Map<UUID, DonorTier> donors = new HashMap<>();

    ShipSummoner(WorldKit kit, ShipFleet fleet) {
        this.kit = kit;
        this.fleet = fleet;
    }

    void forgetCooldown(UUID uuid) {
        cooldown.remove(uuid);
    }

    void forgetDonor(UUID uuid) {
        donors.remove(uuid);
    }

    /**
     * Launches a ship. If shipId is 0 or less, the last ship that is not wrecked (the most recently
     * bought).
     *
     * @return true if launched
     */
    boolean summon(Player player, long shipId) {
        UUID uuid = player.getUniqueId();
        Instant now = Instant.now();
        Instant ready = cooldown.get(uuid);
        if (ready != null && now.isBefore(ready)) {
            kit.send(
                    player,
                    "world.ship.cooldown",
                    Placeholder.unparsed(
                            "seconds",
                            String.valueOf(ready.getEpochSecond() - now.getEpochSecond() + 1)));
            return false;
        }
        List<ShipRepository.Row> mine = fleet.rows(uuid);
        Optional<ShipRepository.Row> pick =
                shipId > 0
                        ? mine.stream().filter(r -> r.shipId() == shipId).findFirst()
                        : mine.stream()
                                .filter(r -> r.state() != ShipState.WRECKED)
                                .reduce((a, b) -> b);
        if (pick.isEmpty()) {
            kit.send(player, "world.ship.none");
            return false;
        }
        ShipRepository.Row row = pick.get();
        if (fleet.busy(row.shipId())) {
            kit.send(player, "world.pay.rejected");
            return false;
        }
        if (row.state() == ShipState.WRECKED) {
            kit.send(player, "world.ship.wrecked_cannot");
            return false;
        }
        Optional<ShipDef> def = fleet.def(row.type());
        if (def.isEmpty()) {
            kit.send(player, "world.ship.none");
            return false;
        }
        Location water = findWater(WorldKit.loc(player), kit.balance().summonWaterRadius());
        if (water == null) {
            kit.send(player, "world.ship.no_water");
            return false;
        }
        ShipSummonEvent summonEvent = new ShipSummonEvent(player, fleet.info(row));
        Bukkit.getPluginManager().callEvent(summonEvent);
        if (summonEvent.isCancelled()) {
            return false;
        }
        for (Afloat a : fleet.afloatList()) {
            if (a.row.owner().equals(uuid)) {
                var _ = fleet.recall(a, ShipState.STORED);
            }
        }
        water.setYaw(WorldKit.loc(player).getYaw());
        EntityType type;
        try {
            type = EntityType.valueOf(def.get().entityName());
        } catch (IllegalArgumentException e) {
            type = def.get().chest() ? EntityType.OAK_CHEST_BOAT : EntityType.OAK_BOAT;
        }
        World world = water.getWorld();
        RigId decor = decorId(player, def.get());
        boolean hide = decor != null && kit.balance().shipFx().hideBoat();
        Boat boat = spawnBoat(world, water, hide ? hiddenType(def.get()) : type, row.shipId());
        if (boat == null) {
            kit.send(player, "world.ship.no_water");
            return false;
        }
        RigInstance rig = decor == null ? null : spawnDecor(decor, boat);
        if (rig == null && hide) {
            // The hull model did not come up: show the vanilla boat after all
            boat.remove();
            boat = spawnBoat(world, water, type, row.shipId());
            if (boat == null) {
                kit.send(player, "world.ship.no_water");
                return false;
            }
        }
        if (rig != null) {
            rig.mount(boat);
        }
        Afloat a =
                new Afloat(
                        row.withDurability(row.durability(), ShipState.AFLOAT), boat, rig, false);
        fleet.launch(a);
        fleet.replace(a.row);
        cooldown.put(uuid, now.plusSeconds(kit.balance().summonCooldownSeconds()));
        var _ = fleet.saveState(a.row);
        HarborSounds.playAt(WorldKit.loc(boat), BELL); // Departure bell
        kit.send(player, "world.ship.summoned", Placeholder.unparsed("name", def.get().name()));
        return true;
    }

    private @Nullable Boat spawnBoat(
            @Nullable World world, Location at, EntityType type, long shipId) {
        if (world == null || !(world.spawnEntity(at, type) instanceof Boat boat)) {
            return null;
        }
        boat.setPersistent(false);
        boat.getPersistentDataContainer().set(kit.key("ship"), PersistentDataType.LONG, shipId);
        return boat;
    }

    /**
     * The bamboo raft of the same kind: the Harbor pack draws it transparent, so the decorated hull
     * model stands in for the vanilla boat. A raft, not a boat: a boat also draws a water mask
     * (vanilla hull sized) that cuts a see-through hole into the larger hull model, and it seats
     * its crew 0.3125 lower than a raft, below the hull floor once the hull sits on the water.
     */
    private static EntityType hiddenType(ShipDef def) {
        return def.chest() ? EntityType.BAMBOO_CHEST_RAFT : EntityType.BAMBOO_RAFT;
    }

    /**
     * The decoration rig of this launch (the donor fleet variant when it applies), or null with a
     * ship skin (Shop mounts it on boarding) or when the rig is not loaded.
     */
    private @Nullable RigId decorId(Player owner, ShipDef def) {
        ShipSkinProvider skins = Bukkit.getServicesManager().load(ShipSkinProvider.class);
        if (skins != null && skins.hasBoatSkin(owner.getUniqueId())) {
            return null;
        }
        RigId rigId = def.decor();
        RigId donor = def.decorDonor();
        if (donor != null && DonorTier.FLEET.equals(donorTier(owner))) {
            rigId = donor;
        }
        if (rigId == null || !kit.api().rigs().ids().contains(rigId)) {
            return null;
        }
        return rigId;
    }

    private @Nullable RigInstance spawnDecor(RigId rigId, Boat boat) {
        try {
            return kit.api()
                    .rigs()
                    .spawn(rigId, WorldKit.loc(boat), RigOptions.publicRig().withMoveTicks(2));
        } catch (RuntimeException e) {
            kit.log().warn("선박 장식 리그를 띄우지 못했습니다 {}: {}", rigId, String.valueOf(e));
            return null;
        }
    }

    @Nullable DonorTier donorTier(Player player) {
        UUID uuid = player.getUniqueId();
        DonorTier cached = donors.get(uuid);
        if (cached == null) {
            var _ =
                    kit.tasks()
                            .supplyAsync(() -> DonorTier.lookup(kit.api().redis(), uuid))
                            .thenAcceptAsync(t -> donors.put(uuid, t), kit.tasks().main());
        }
        return cached;
    }

    private static @Nullable Location findWater(Location center, double radius) {
        World world = center.getWorld();
        if (world == null) return null;
        int r = (int) Math.ceil(Math.clamp(radius, 0, 16));
        double best = radius * radius;
        Location result = null;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int x = center.getBlockX() + dx;
                int z = center.getBlockZ() + dz;
                double horizontal =
                        Math.pow(x + 0.5 - center.getX(), 2) + Math.pow(z + 0.5 - center.getZ(), 2);
                if (horizontal > best) continue;
                for (int dy = -2; dy <= 1; dy++) {
                    int y = center.getBlockY() + dy;
                    double distance = horizontal + Math.pow(y + 1 - center.getY(), 2);
                    if (distance > best || (result != null && distance == best)) continue;
                    if (clearBerth(world, x, y, z)) {
                        result = new Location(world, x + 0.5, y + 1.0, z + 0.5);
                        best = distance;
                    }
                }
            }
        }
        return result;
    }

    /** Keep the full hull and passenger volume clear. Never load a chunk to launch a ship. */
    private static boolean clearBerth(World world, int x, int y, int z) {
        if (y < world.getMinHeight() || y + 3 >= world.getMaxHeight()) return false;
        for (int i = x - 1; i <= x + 1; i++) {
            for (int j = z - 1; j <= z + 1; j++) {
                if (!world.isChunkLoaded(i >> 4, j >> 4)) return false;
                Block water = world.getBlockAt(i, y, j);
                if (water.getType() != Material.WATER
                        || !(water.getBlockData() instanceof org.bukkit.block.data.Levelled level)
                        || level.getLevel() != 0) return false;
                for (int height = 1; height <= 3; height++) {
                    if (!world.getBlockAt(i, y + height, j).getType().isAir()) return false;
                }
            }
        }
        return true;
    }
}

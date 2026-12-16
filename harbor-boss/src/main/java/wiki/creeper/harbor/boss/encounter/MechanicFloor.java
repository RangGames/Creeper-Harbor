package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.content.BossMechanic;

/**
 * The floor-changing signature mechanics (proposed): mud that piles up where mud lands, slows and
 * finally walls off a cell until scraped away, and ice that breaks into water until the mechanic
 * lays planks back. Changed blocks are remembered and also go back with the arena ({@link
 * TempDecks#edit}). Main thread only.
 */
final class MechanicFloor {

    private final Encounter e;
    private final SignatureMechanic mech;
    private final Map<Block, Integer> mud = new LinkedHashMap<>();
    private final Map<Block, BlockData> original = new HashMap<>();
    private final Map<Block, Integer> scrapes = new HashMap<>();
    private final List<Block> broken = new ArrayList<>();

    MechanicFloor(Encounter e, SignatureMechanic m) {
        this.e = e;
        this.mech = m;
    }

    /** Fight over: every changed block back. */
    void clear() {
        for (var en : original.entrySet()) {
            en.getKey().setBlockData(en.getValue(), false);
        }
        original.clear();
        mud.clear();
        broken.clear();
        scrapes.clear();
    }

    // ------------------------------------------------------------------ MUD

    private List<Block> floorCells(Telegraph t, int max) {
        List<Block> out = new ArrayList<>();
        int y = e.deckSpawn().getBlockY() - 1;
        double r = Math.min(4, Math.max(1, t.area.size()));
        int cx = (int) Math.floor(t.area.ox());
        int cz = (int) Math.floor(t.area.oz());
        int ri = (int) Math.ceil(r);
        for (int dx = -ri; dx <= ri && out.size() < max; dx++) {
            for (int dz = -ri; dz <= ri && out.size() < max; dz++) {
                if (!t.area.contains(cx + dx + 0.5, cz + dz + 0.5)) {
                    continue;
                }
                Block b = e.world.getBlockAt(cx + dx, y, cz + dz);
                if (b.getType().isSolid() && e.inArena(b.getLocation())) {
                    out.add(b);
                }
            }
        }
        return out;
    }

    private void set(Block b, BlockData data) {
        original.putIfAbsent(b, b.getBlockData());
        e.mgr.decks().edit(e, b, data);
    }

    private void restore(Block b) {
        BlockData o = original.remove(b);
        if (o != null) {
            b.setBlockData(o, false);
        }
    }

    void mudAt(Telegraph t) {
        int harden = e.bb.tuning().mudLayersToHarden();
        int hardened = 0;
        Location spawn = e.deckSpawn();
        List<Player> players = e.onlinePlayers();
        for (Block b : floorCells(t, 12)) {
            int layers = mud.getOrDefault(b, 0) + 1;
            mud.put(b, layers);
            if (layers == 1) {
                set(b, Material.MUD.createBlockData());
            }
            if (layers >= harden) {
                Block above = b.getRelative(0, 1, 0);
                // Keep the recovery area open and never place a wall through a player.
                if (Math.abs(b.getX() - spawn.getBlockX()) <= 1
                        && Math.abs(b.getZ() - spawn.getBlockZ()) <= 1) {
                    continue;
                }
                if (above.isPassable()
                        && !above.isLiquid()
                        && players.stream()
                                .noneMatch(
                                        p ->
                                                p.getWorld().equals(e.world)
                                                        && p.getBoundingBox()
                                                                .overlaps(
                                                                        org.bukkit.util.BoundingBox
                                                                                .of(above)))) {
                    set(above, Material.PACKED_MUD.createBlockData());
                    hardened++;
                }
            }
        }
        if (hardened > 0) {
            e.broadcast("boss.mechanic.mud_hardened");
        }
    }

    /** Right-click on mud (or with a repair kit near broken ice). True if consumed. */
    boolean click(Player p, @Nullable Block block, @Nullable ItemStack hand) {
        BossMechanic.Kind k = mech.kind();
        Member m = e.members.get(p.getUniqueId());
        if (k == null || m == null || !e.fight.state().fighting() || m.fallen(e.mgr.now())) {
            return false;
        }
        if (k == BossMechanic.Kind.MUD && block != null) {
            Block floor =
                    block.getType() == Material.PACKED_MUD ? block.getRelative(0, -1, 0) : block;
            if (!mud.containsKey(floor)) {
                return false;
            }
            int need = e.bb.tuning().mudClicks();
            int done = scrapes.merge(floor, 1, Integer::sum);
            p.getWorld().playSound(block.getLocation(), Sound.BLOCK_MUD_BREAK, 1f, 1f);
            if (done >= need) {
                scrapes.remove(floor);
                mud.remove(floor);
                restore(floor.getRelative(0, 1, 0));
                restore(floor);
                m.repair += 1;
                m.activity(e.mgr.now());
            }
            return true;
        }
        if (k == BossMechanic.Kind.ICE
                && !broken.isEmpty()
                && hand != null
                && e.mgr.items().isRepairKit(hand)) {
            Location at = BossItems.loc(p);
            Block best = null;
            double bestD = 9;
            for (Block b : broken) {
                double d = b.getLocation().add(0.5, 0, 0.5).distanceSquared(at);
                if (d < bestD) {
                    bestD = d;
                    best = b;
                }
            }
            if (best == null) {
                return false;
            }
            if (m.role != BossRole.MECHANIC
                    && e.members.values().stream()
                            .anyMatch(o -> o.present() && o.role == BossRole.MECHANIC)) {
                e.send(m.uuid, "boss.mechanic.ice_mechanic_only");
                return true;
            }
            hand.setAmount(hand.getAmount() - 1);
            p.getInventory().setItemInMainHand(hand.getAmount() <= 0 ? null : hand);
            // Relay a 3×3 patch around it
            List<Block> fixed = new ArrayList<>();
            for (Block b : broken) {
                if (Math.abs(b.getX() - best.getX()) <= 1
                        && Math.abs(b.getZ() - best.getZ()) <= 1) {
                    fixed.add(b);
                }
            }
            for (Block b : fixed) {
                broken.remove(b);
                set(b, Material.SPRUCE_PLANKS.createBlockData());
            }
            p.getWorld().playSound(at, Sound.BLOCK_WOOD_PLACE, 1f, 1f);
            m.repair += fixed.size();
            m.activity(e.mgr.now());
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ ICE

    void breakIce(Telegraph t) {
        int max = e.bb.tuning().iceMaxBroken();
        int count = 0;
        Location spawn = e.deckSpawn();
        for (Block b : floorCells(t, 9)) {
            if (broken.size() >= max) {
                break;
            }
            // Never break the spawn spot (players come back there)
            if (Math.abs(b.getX() - spawn.getBlockX()) <= 1
                    && Math.abs(b.getZ() - spawn.getBlockZ()) <= 1) {
                continue;
            }
            set(b, Material.WATER.createBlockData());
            broken.add(b);
            count++;
        }
        if (count > 0) {
            e.world.playSound(
                    new Location(e.world, t.area.ox(), spawn.getY(), t.area.oz()),
                    Sound.BLOCK_GLASS_BREAK,
                    1.5f,
                    0.6f);
            e.broadcast("boss.mechanic.ice_broken");
        }
    }

    void tickMud(long now) {
        if (now % 10 != 0 || mud.isEmpty()) {
            return;
        }
        for (Player p : e.onlinePlayers()) {
            Block under = BossItems.loc(p).subtract(0, 0.2, 0).getBlock();
            if (mud.containsKey(under)) {
                p.addPotionEffect(
                        new PotionEffect(
                                PotionEffectType.SLOWNESS,
                                (int) Math.round(mech.power(1) * 20),
                                1,
                                false,
                                false,
                                true));
            }
        }
    }
}

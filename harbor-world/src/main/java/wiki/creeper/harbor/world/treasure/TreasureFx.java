package wiki.creeper.harbor.world.treasure;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.npc.api.StoryFx;
import wiki.creeper.harbor.world.WorldKit;

/**
 * Shader presentation of treasure sites and hidden spots (shared page effect table): a faint light
 * pillar with drifting sparkles over a site when near (story kind {@link StoryFx#K_MARK}, rows
 * refreshed back to back), a dust pulse while digging and a light burst when the chest opens.
 * Colors and sizes are balance.yml {@code world.treasure.fx} (proposed). Every method returns false
 * for viewers with shader effects off, so the caller keeps its particles. Main thread only.
 *
 * <p>{@code StoryFx.K_MARK} is a compile-time constant (inlined), so this needs no Harbor-Npc at
 * runtime.
 */
public final class TreasureFx {

    /** Style of {@link StoryFx#K_MARK}: treasure site, hidden spot. */
    public static final int TREASURE = 0;

    public static final int HIDDEN = 1;

    private record Mark(long start, int period) {}

    private final WorldKit kit;
    private final Map<String, Mark> marks = new HashMap<>();

    public TreasureFx(WorldKit kit) {
        this.kit = kit;
    }

    private Balance balance() {
        return kit.api().content().snapshot().single(Balance.TYPE);
    }

    private double num(String key, double def) {
        return balance().number("world.treasure.fx." + key, def);
    }

    private int color(String key, int def) {
        String s = balance().string("world.treasure.fx." + key).orElse("");
        return s.matches("#[0-9a-fA-F]{6}") ? Integer.parseInt(s.substring(1), 16) : def;
    }

    /**
     * Keeps the light mark over a point for the player, called every {@code periodTicks}: a new row
     * starts as the last one ends (they crossfade).
     *
     * @param key the mark (one per player and point)
     * @return true when the shader draws it
     */
    public boolean mark(Player player, String key, Location at, int style, int periodTicks) {
        FxService.View v = kit.api().fx().view(player, FxOption.STORY);
        if (v == null) {
            return false;
        }
        long now = player.getWorld().getGameTime();
        String id = player.getUniqueId() + "|" + key;
        Mark m = marks.get(id);
        if (m == null || now - m.start() >= m.period() - 1 || now < m.start()) {
            boolean hidden = style == HIDDEN;
            v.effect(
                    new FxService.Effect(
                            StoryFx.K_MARK,
                            style,
                            at,
                            num(hidden ? "hidden_radius" : "pillar_radius", hidden ? 0.4 : 0.5),
                            num(hidden ? "hidden_height" : "pillar_height", hidden ? 3 : 7),
                            0,
                            periodTicks + 2,
                            hidden ? color("hidden_color", 0xB388FF) : color("color", 0xFFCA28)));
            marks.put(id, new Mark(now, periodTicks));
        }
        return true;
    }

    /** Forgets marks of players that left and marks not refreshed for a while. */
    public void prune() {
        for (Iterator<Map.Entry<String, Mark>> it = marks.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Mark> e = it.next();
            String uuid = e.getKey().substring(0, e.getKey().indexOf('|'));
            Player p = Bukkit.getPlayer(UUID.fromString(uuid));
            if (p == null || p.getWorld().getGameTime() - e.getValue().start() > 200) {
                it.remove();
            }
        }
    }

    /** One digging step (dust pulse growing with progress). */
    public void dig(Player player, Location site, double progress) {
        FxService.View v = kit.api().fx().view(player, FxOption.STORY);
        if (v == null) {
            return;
        }
        int c = color("color", 0xFFCA28);
        v.effect(new FxService.Effect(FxShared.K_SHOCK, 0, site, 1.2 + progress, 0, 0, 12, c));
        v.effect(new FxService.Effect(FxShared.K_GLOW, 0, site, 1.5 + progress * 2, 0, 0, 14, c));
    }

    /**
     * The chest opens: light pillar, streak burst, shock ring, sparkles and a glow.
     *
     * @return true when the shader draws it (skip the particle burst)
     */
    public boolean claim(Player player, Location site) {
        FxService.View v = kit.api().fx().view(player, FxOption.STORY);
        if (v == null) {
            return false;
        }
        int c = color("color", 0xFFCA28);
        Location mid = site.clone().add(0, 0.8, 0);
        double h = num("burst_height", 12);
        v.effect(new FxService.Effect(FxShared.K_PILLAR, 0, site, 0.8, h, 0, 50, c));
        v.effect(new FxService.Effect(FxShared.K_STREAKS, 0, mid, 1.5, 14, 0, 26, c));
        v.effect(new FxService.Effect(FxShared.K_SHOCK, 0, site, 5, 0, 0, 30, c));
        v.effect(new FxService.Effect(FxShared.K_SPARK, 0, mid, 2.2, 0, 0, 40, c));
        v.effect(new FxService.Effect(FxShared.K_GLOW, 0, mid, 6, 0, 0, 40, c));
        return true;
    }

    /** Personal treasure chest (BlockDisplay visible only to that player, 3 seconds). */
    void showChest(Player player, Location site) {
        World world = site.getWorld();
        if (world == null) {
            return;
        }
        BlockDisplay chest =
                world.spawn(
                        site.clone().add(-0.5, 0, -0.5),
                        BlockDisplay.class,
                        d -> {
                            d.setBlock(Material.CHEST.createBlockData());
                            d.setPersistent(false);
                            d.setVisibleByDefault(false);
                        });
        player.showEntity(kit.plugin(), chest);
        player.playSound(site, Sound.BLOCK_CHEST_OPEN, 1f, 1f);
        if (!claim(player, site)) {
            player.spawnParticle(
                    Particle.HAPPY_VILLAGER, site.clone().add(0, 1, 0), 20, 0.4, 0.4, 0.4, 0);
        }
        var _ = kit.tasks().later(60, chest::remove);
    }
}

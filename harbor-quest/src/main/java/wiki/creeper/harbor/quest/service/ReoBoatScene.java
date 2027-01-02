package wiki.creeper.harbor.quest.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.SoundStop;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.npc.api.DialogSession;

/** A close-up for the first page of Reo's offer. Never moves the shared dock furniture. */
final class ReoBoatScene {
    private static final QuestId QUEST = QuestId.parse("quest/region/reo_quick_menu");
    private static final String MODEL = "harbor:story/reo_paper_boat";
    private static final String PAPER = "harbor_cinema:paper";
    private static final int END = 68;
    private final QuestEngine engine;
    private final Map<UUID, Shot> shots = new HashMap<>();
    private @Nullable BukkitTask ticker;

    private record Shot(
            Player viewer,
            DialogSession page,
            ItemDisplay boat,
            int start,
            boolean reduced,
            boolean audible) {
        void remove() {
            boat.remove();
            if (audible && viewer.isOnline()) viewer.stopSound(SoundStop.named(Key.key(PAPER)));
        }
    }

    ReoBoatScene(QuestEngine engine) {
        this.engine = engine;
    }

    static boolean matches(NpcId npc, QuestId quest) {
        return ReoIntro.REO.equals(npc) && QUEST.equals(quest);
    }

    void show(Player viewer, NpcId npc, QuestId quest) {
        if (!matches(npc, quest) || !viewer.isOnline() || viewer.isDead()) return;
        DialogSession page = engine.deps.dialogs().session(viewer).orElse(null);
        if (page == null || !page.npc().equals(npc) || page.page() != 0) return;
        ItemStack item = new ItemStack(Material.PAPER);
        if (!ItemModels.apply(item, MODEL, engine.snapshot())) return;
        forget(viewer.getUniqueId());
        boolean reduced = !engine.api.fx().enabled(viewer);
        Location pivot = viewer.getEyeLocation();
        pivot.add(pivot.getDirection().multiply(.94));
        pivot.setYaw(0);
        pivot.setPitch(0);
        ItemDisplay boat =
                viewer.getWorld()
                        .spawn(
                                pivot,
                                ItemDisplay.class,
                                d -> {
                                    d.setVisibleByDefault(false);
                                    d.setPersistent(false);
                                    d.setGravity(false);
                                    d.setItemStack(item);
                                    d.setItemDisplayTransform(
                                            ItemDisplay.ItemDisplayTransform.NONE);
                                    d.setBrightness(new Display.Brightness(15, 15));
                                    d.setTransformation(
                                            pose(viewer.getEyeLocation(), reduced ? 36 : 0));
                                    d.setInterpolationDuration(2);
                                });
        boolean audible = HarborSounds.available(engine.snapshot(), PAPER);
        shots.put(
                viewer.getUniqueId(),
                new Shot(viewer, page, boat, Bukkit.getCurrentTick(), reduced, audible));
        viewer.showEntity(engine.plugin, boat);
        if (ticker == null) ticker = engine.tasks.timer(1, 1, this::advance);
    }

    private void advance() {
        int now = Bukkit.getCurrentTick();
        var entries = shots.values().iterator();
        while (entries.hasNext()) {
            Shot shot = entries.next();
            int tick = now - shot.start();
            Player viewer = shot.viewer();
            ItemDisplay boat = shot.boat();
            if (tick >= END
                    || !viewer.isOnline()
                    || viewer.isDead()
                    || !boat.isValid()
                    || !viewer.getWorld().equals(boat.getWorld())
                    || viewer.getEyeLocation().distanceSquared(boat.getLocation()) > 2.25
                    || engine.deps
                            .dialogs()
                            .session(viewer)
                            .filter(shot.page()::equals)
                            .isEmpty()) {
                entries.remove();
                shot.remove();
                continue;
            }
            if (tick == 7 && shot.audible())
                HarborSounds.play(viewer, PAPER, HarborSounds.Options.DEFAULT.withVolume(.62f));
            if (shot.reduced() || (tick & 1) != 0) continue;
            boat.setTransformation(pose(viewer.getEyeLocation(), tick));
            boat.setInterpolationDelay(0);
        }
        if (shots.isEmpty()) stop();
    }

    private static float ease(int tick, int from, int to) {
        float f = Math.clamp((tick - from) / (float) (to - from), 0f, 1f);
        return f * f * (3 - 2 * f);
    }

    // In view space +X points right and +Z faces the reader. Roll up from Reo's hand,
    // turn the hull towards the reader, hold the pencil mark steady, then lower it.
    static Transformation pose(Location eye, int tick) {
        float lift = ease(tick, 0, 10) * (1 - ease(tick, 54, END));
        float flip = ease(tick, 15, 32) * (1 - ease(tick, 54, 67));
        float arc = (float) Math.sin(flip * Math.PI);
        Quaternionf facing =
                new Quaternionf()
                        .rotationYXZ(
                                (float) Math.toRadians(180 - eye.getYaw()),
                                (float) Math.toRadians(-eye.getPitch()),
                                0);
        Vector3f offset =
                facing.transform(
                        new Vector3f(-.23f - .15f * lift, -.31f + .26f * lift + .05f * arc, 0));
        Quaternionf rotation =
                facing.rotateZ(-.09f * (1 - flip))
                        .rotateY(.20f + .18f * flip)
                        .rotateX(.20f - 1.825f * flip);
        float size = .01f + lift * (.30f + .09f * flip);
        return new Transformation(offset, rotation, new Vector3f(size), new Quaternionf());
    }

    void forget(UUID id) {
        Shot shot = shots.remove(id);
        if (shot != null) shot.remove();
    }

    void stop() {
        if (ticker != null) ticker.cancel();
        ticker = null;
        shots.values().forEach(Shot::remove);
        shots.clear();
    }
}

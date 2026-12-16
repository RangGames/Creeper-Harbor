package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings;

/**
 * Wardrobe preview (proposed; the HMCCosmetics wardrobe rebuilt on the 26.x Mannequin entity).
 * Right-clicking a cosmetic in the shop or wardrobe puts a mannequin with the viewer's own skin in
 * front of them, visible only to them. It really wears the chosen cosmetic over the viewer's
 * equipped hat, outfit and handheld (so players finally see their own outfit), holds a rod skin,
 * carries the backpack and balloon as displays, and slowly turns around. It goes away after
 * shop.yml wardrobe.preview_seconds or when the viewer leaves. Main thread only.
 */
public final class WardrobePreview implements Listener {

    private static final Set<CosmeticDef.Category> PREVIEWABLE =
            EnumSet.of(
                    CosmeticDef.Category.HAT,
                    CosmeticDef.Category.OUTFIT,
                    CosmeticDef.Category.HANDHELD,
                    CosmeticDef.Category.BACKPACK,
                    CosmeticDef.Category.BALLOON,
                    CosmeticDef.Category.ROD_SKIN);

    /** Worn categories put on the mannequin from what the viewer has equipped. */
    private static final List<CosmeticDef.Category> WORN =
            List.of(
                    CosmeticDef.Category.HAT,
                    CosmeticDef.Category.OUTFIT,
                    CosmeticDef.Category.HANDHELD,
                    CosmeticDef.Category.BACKPACK,
                    CosmeticDef.Category.BALLOON,
                    CosmeticDef.Category.ROD_SKIN);

    /** Distance the viewer may walk away from the mannequin before it goes. */
    private static final double LEAVE_DISTANCE = 12;

    private static final class Showing {
        final Mannequin body;
        final List<Entity> props = new ArrayList<>();
        @Nullable ItemDisplay backpack;
        @Nullable ItemDisplay balloon;
        @Nullable BalloonLead lead;
        @Nullable BukkitTask task;
        float yaw;
        int ticks;

        Showing(Mannequin body) {
            this.body = body;
        }
    }

    private final Plugin plugin;
    private final ShopRuntime rt;
    private final DyeManager dyes;
    private final Map<UUID, Showing> showing = new HashMap<>();

    public WardrobePreview(Plugin plugin, ShopRuntime rt, DyeManager dyes) {
        this.plugin = plugin;
        this.rt = rt;
        this.dyes = dyes;
    }

    /** Whether a cosmetic can be tried on the mannequin. */
    public static boolean previewable(CosmeticDef def) {
        return PREVIEWABLE.contains(def.category());
    }

    public void stop() {
        showing.keySet().stream().toList().forEach(this::end);
    }

    /** Shows the mannequin wearing {@code def} (over the viewer's equipped cosmetics). */
    public void show(Player viewer, CosmeticDef def) {
        show(viewer, def, null);
    }

    /**
     * Shows the mannequin wearing {@code def}, dyed {@code candidate} instead of the viewer's saved
     * color when given (trying a color in the dye menu). Every look carries the viewer's colors.
     */
    public void show(Player viewer, CosmeticDef def, @Nullable Color candidate) {
        if (!previewable(def)) {
            return;
        }
        end(viewer.getUniqueId());
        viewer.closeInventory();
        ShopSettings.Wardrobe cfg = rt.settings().wardrobe();
        Map<CosmeticDef.Category, CosmeticDef> look = new EnumMap<>(CosmeticDef.Category.class);
        for (CosmeticDef.Category category : WORN) {
            HarborId id = rt.profile(viewer.getUniqueId()).equipped().get(category);
            if (id != null) {
                rt.cosmetic(id).ifPresent(d -> look.put(category, d));
            }
        }
        look.put(def.category(), def);
        Map<CosmeticDef.Category, Color> colors = new EnumMap<>(CosmeticDef.Category.class);
        for (CosmeticDef d : look.values()) {
            Color color =
                    d.id().equals(def.id()) && candidate != null && d.dyeable()
                            ? candidate
                            : dyes.color(viewer.getUniqueId(), d);
            if (color != null) {
                colors.put(d.category(), color);
            }
        }

        Location eye = where(viewer);
        Vector dir = eye.getDirection().setY(0);
        if (dir.lengthSquared() < 1.0e-6) {
            dir = new Vector(0, 0, 1);
        }
        Location at = where(viewer).add(dir.normalize().multiply(cfg.distance()));
        float yaw = eye.getYaw() + 180;
        at.setYaw(yaw);
        at.setPitch(0);
        Mannequin body =
                at.getWorld()
                        .spawn(
                                at,
                                Mannequin.class,
                                m -> {
                                    m.setVisibleByDefault(false);
                                    m.setPersistent(false);
                                    m.setInvulnerable(true);
                                    m.setGravity(false);
                                    m.setSilent(true);
                                    m.setAI(false);
                                    m.setCollidable(false);
                                    m.setImmovable(true);
                                    m.setProfile(
                                            ResolvableProfile.resolvableProfile(
                                                    viewer.getPlayerProfile()));
                                    m.setDescription(
                                            rt.api()
                                                    .messages()
                                                    .get(
                                                            "shop.preview.label",
                                                            Placeholder.unparsed(
                                                                    "name", def.name())));
                                    dress(m.getEquipment(), look, colors);
                                });
        viewer.showEntity(plugin, body);
        Showing s = new Showing(body);
        s.yaw = yaw;
        CosmeticDef backpack = look.get(CosmeticDef.Category.BACKPACK);
        if (backpack != null && backpack.model() != null) {
            s.backpack = prop(viewer, s, backpack, colors.get(backpack.category()), at);
        }
        CosmeticDef balloon = look.get(CosmeticDef.Category.BALLOON);
        if (balloon != null && balloon.model() != null) {
            ItemDisplay display = prop(viewer, s, balloon, colors.get(balloon.category()), at);
            s.balloon = display;
            s.lead = new BalloonLead(display, balloon);
        }
        showing.put(viewer.getUniqueId(), s);
        placeProps(s, rt.settings().accessory());
        int life = cfg.previewSeconds() * 20;
        float turn = 360f / (cfg.turnSeconds() * 20f);
        s.task =
                rt.tasks()
                        .timer(
                                1,
                                1,
                                () -> {
                                    if (!viewer.isOnline()
                                            || !body.isValid()
                                            || !viewer.getWorld().equals(body.getWorld())
                                            || where(viewer).distanceSquared(body.getLocation())
                                                    > LEAVE_DISTANCE * LEAVE_DISTANCE
                                            || ++s.ticks > life) {
                                        end(viewer.getUniqueId());
                                        return;
                                    }
                                    s.yaw += turn;
                                    body.setRotation(s.yaw, 0);
                                    body.setBodyYaw(s.yaw);
                                    placeProps(s, rt.settings().accessory());
                                });
        rt.api()
                .messages()
                .send(
                        viewer,
                        "shop.preview.start",
                        Placeholder.unparsed("name", def.name()),
                        Placeholder.unparsed("seconds", String.valueOf(cfg.previewSeconds())));
    }

    private static void dress(
            EntityEquipment eq,
            Map<CosmeticDef.Category, CosmeticDef> look,
            Map<CosmeticDef.Category, Color> colors) {
        for (CosmeticDef def : look.values()) {
            CosmeticDef.Wear wear = def.wear();
            if (wear != null) {
                eq.setItem(
                        OutfitManager.slot(wear),
                        OutfitManager.look(def, wear, colors.get(def.category())));
            }
        }
        CosmeticDef rod = look.get(CosmeticDef.Category.ROD_SKIN);
        String rodModel = rod == null ? null : rod.model();
        if (rodModel != null) {
            ItemStack stack = new ItemStack(Material.FISHING_ROD);
            ItemModels.apply(stack, rodModel);
            eq.setItemInMainHand(stack);
        }
    }

    private ItemDisplay prop(
            Player viewer, Showing s, CosmeticDef def, @Nullable Color dye, Location at) {
        ItemDisplay display = AccessoryManager.spawnItem(at, def, dye, 1);
        display.setVisibleByDefault(false);
        viewer.showEntity(plugin, display);
        s.props.add(display);
        return display;
    }

    /** Backpack behind the mannequin's back, balloon over its right shoulder. */
    private static void placeProps(Showing s, ShopSettings.Accessory cfg) {
        Location base = s.body.getLocation();
        double rad = Math.toRadians(s.yaw);
        Vector forward = new Vector(-Math.sin(rad), 0, Math.cos(rad));
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        ItemDisplay backpack = s.backpack;
        if (backpack != null) {
            Location at =
                    base.clone()
                            .add(forward.clone().multiply(-cfg.backpackBack()))
                            .add(0, cfg.backpackHeight(), 0);
            at.setYaw(s.yaw + cfg.backpackYaw());
            at.setPitch(0);
            backpack.teleport(at);
        }
        ItemDisplay balloon = s.balloon;
        if (balloon != null) {
            Location at =
                    base.clone()
                            .add(right.clone().multiply(cfg.balloonSide()))
                            .add(0, cfg.balloonHeight() + 0.08 * Math.sin(s.ticks / 10.0), 0);
            at.setYaw(s.yaw);
            at.setPitch(0);
            balloon.teleport(at);
            if (s.lead != null) s.lead.update(s.body, balloon, at, balloon.getTransformation());
        }
    }

    private void end(UUID viewer) {
        Showing s = showing.remove(viewer);
        if (s == null) {
            return;
        }
        BukkitTask task = s.task;
        if (task != null) {
            task.cancel();
        }
        if (s.lead != null) s.lead.clear();
        for (Entity e : s.props) {
            if (e.isValid()) {
                e.remove();
            }
        }
        if (s.body.isValid()) {
            s.body.remove();
        }
    }

    /**
     * Preview mannequins never take damage (invulnerable alone still lets creative players hit
     * them, with the hurt flash and knockback).
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Mannequin m && isPreview(m)) {
            event.setCancelled(true);
        }
    }

    private boolean isPreview(Entity entity) {
        for (Showing s : showing.values()) {
            if (s.body.equals(entity)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        end(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        end(event.getPlayer().getUniqueId());
    }

    /** The player's location (never null for an online player). */
    private static Location where(Player player) {
        return java.util.Objects.requireNonNull(player.getLocation());
    }
}

package wiki.creeper.harbor.shop.cosmetic;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/** Pet name tags and per-player visibility of pet helper entities (proposed). Main thread only. */
final class PetTags {

    /** Name tag height above the rig root (blocks, proposed value). */
    private static final double NAME_HEIGHT = 0.45;

    private final Plugin plugin;

    PetTags(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Name tag: a text display riding the rig root, shown to the pet's viewers. */
    void apply(PetState.Pet pet, @Nullable String name) {
        TextDisplay tag = pet.nameTag;
        if (name == null) {
            if (tag != null) {
                tag.remove();
            }
            pet.nameTag = null;
            pet.nameShown.clear();
            return;
        }
        Component text = Component.text(name);
        if (tag != null && tag.isValid()) {
            tag.text(text);
            return;
        }
        TextDisplay spawned =
                pet.pos
                        .getWorld()
                        .spawn(
                                pet.pos,
                                TextDisplay.class,
                                t -> {
                                    t.setPersistent(false);
                                    t.setVisibleByDefault(false);
                                    t.setBillboard(Display.Billboard.CENTER);
                                    t.setShadowed(true);
                                    t.setTransformation(
                                            new Transformation(
                                                    new Vector3f(0f, (float) NAME_HEIGHT, 0f),
                                                    new Quaternionf(),
                                                    new Vector3f(0.7f, 0.7f, 0.7f),
                                                    new Quaternionf()));
                                    t.text(text);
                                });
        pet.rig.root().addPassenger(spawned);
        pet.nameTag = spawned;
        pet.nameShown.clear();
    }

    /** Shows a hidden-by-default entity to exactly {@code want}. */
    void syncShown(Entity entity, Set<UUID> shown, Set<UUID> want) {
        for (UUID id : want) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && shown.add(id)) {
                p.showEntity(plugin, entity);
            }
        }
        for (UUID id : List.copyOf(shown)) {
            if (!want.contains(id)) {
                shown.remove(id);
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.hideEntity(plugin, entity);
                }
            }
        }
    }

    /**
     * Shows the click hitbox to viewers, except while they hold a fishing rod: an Interaction in
     * front of the crosshair would eat the cast.
     */
    void syncHitbox(PetState.Pet pet) {
        Set<UUID> clickers = new HashSet<>();
        Set<UUID> all = new HashSet<>();
        for (Player p : pet.viewers) {
            all.add(p.getUniqueId());
            if (!holdsRod(p)) {
                clickers.add(p.getUniqueId());
            }
        }
        syncShown(pet.hitbox, pet.hitboxShown, clickers);
        TextDisplay tag = pet.nameTag;
        if (tag != null) {
            syncShown(tag, pet.nameShown, all);
        }
    }

    private static boolean holdsRod(Player player) {
        var inv = player.getInventory();
        return inv.getItemInMainHand().getType() == Material.FISHING_ROD
                || inv.getItemInOffHand().getType() == Material.FISHING_ROD;
    }
}

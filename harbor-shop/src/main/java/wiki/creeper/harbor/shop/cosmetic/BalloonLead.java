package wiki.creeper.harbor.shop.cosmetic;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Vector3f;
import wiki.creeper.harbor.shop.content.CosmeticDef;

/** A vanilla leash with a client-only endpoint. No server mob, leash physics or lead drops. */
final class BalloonLead {
    private final net.minecraft.world.entity.LivingEntity anchor;
    private final float knotY;
    private final Set<Player> viewers = new HashSet<>();

    BalloonLead(ItemDisplay display, CosmeticDef def) {
        // Fixed models are centered at pixel 8. Attach inside the bottom of knot_end.
        knotY =
                "harbor:cosmetic/balloon/jellyfish".equals(String.valueOf(def.model()))
                        ? -1.5f / 16
                        : -6.5f / 16;
        Chicken chicken = display.getWorld().createEntity(display.getLocation(), Chicken.class);
        chicken.setInvisible(true);
        chicken.setSilent(true);
        chicken.setGravity(false);
        chicken.setAI(false);
        anchor = (net.minecraft.world.entity.LivingEntity) ((CraftEntity) chicken).getHandle();
        Objects.requireNonNull(anchor.getAttribute(Attributes.SCALE)).setBaseValue(0.0625);
    }

    void update(Entity holder, ItemDisplay balloon, Location center, Transformation pose) {
        Vector3f offset = pose.getLeftRotation().transform(new Vector3f(0, knotY, 0));
        Vec3 at =
                new Vec3(
                        center.getX() + offset.x,
                        center.getY() + offset.y - 0.03,
                        center.getZ() + offset.z);
        Set<Player> tracked = holder.getTrackedBy();
        Set<Player> wanted = new HashSet<>(balloon.getTrackedBy());
        wanted.removeIf(v -> !holder.equals(v) && !tracked.contains(v));
        viewers.removeIf(
                v -> {
                    if (wanted.contains(v)) return false;
                    remove(v);
                    return true;
                });
        var move =
                new ClientboundEntityPositionSyncPacket(
                        anchor.getId(), PositionPath.of(at), 0, 0, 0, false);
        for (Player viewer : wanted) {
            if (viewers.add(viewer)) {
                int id = anchor.getId();
                send(
                        viewer,
                        new ClientboundBundlePacket(
                                List.of(
                                        new ClientboundAddEntityPacket(
                                                id,
                                                anchor.getUUID(),
                                                at.x,
                                                at.y,
                                                at.z,
                                                0,
                                                0,
                                                anchor.getType(),
                                                0,
                                                Vec3.ZERO,
                                                0),
                                        new ClientboundSetEntityDataPacket(
                                                id,
                                                Objects.requireNonNull(
                                                        anchor.getEntityData()
                                                                .getNonDefaultValues())),
                                        new ClientboundUpdateAttributesPacket(
                                                id,
                                                List.of(
                                                        Objects.requireNonNull(
                                                                anchor.getAttribute(
                                                                        Attributes.SCALE)))),
                                        new ClientboundSetEntityLinkPacket(
                                                anchor, ((CraftEntity) holder).getHandle()))));
            } else {
                send(viewer, move);
            }
        }
    }

    void hide(Player viewer) {
        if (viewers.remove(viewer)) remove(viewer);
    }

    void clear() {
        viewers.forEach(this::remove);
        viewers.clear();
    }

    private void remove(Player viewer) {
        if (viewer.isOnline()) send(viewer, new ClientboundRemoveEntitiesPacket(anchor.getId()));
    }

    private static void send(Player viewer, Packet<?> packet) {
        var connection = ((CraftPlayer) viewer).getHandle().connection;
        if (connection != null) connection.send(packet);
    }
}

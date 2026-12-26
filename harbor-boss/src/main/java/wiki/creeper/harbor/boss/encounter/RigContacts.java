package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.rig.Quat;
import wiki.creeper.harbor.common.rig.RigDef;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.core.api.RigInstance;

/** Keep combat bone IDs while following the adjacent display that actually renders each part. */
final class RigContacts {
    record Target(String display, Vec3 offset) {
        Vec3 center(Vec3 translation, Quat rotation, Vec3 scale, Quat facing) {
            return facing.rotate(translation.add(rotation.rotate(offset.mul(scale))));
        }
    }

    private record Contact(Interaction box, Display display, Target target) {}

    private final List<Contact> contacts = new ArrayList<>();

    // The imported pack bakes these fins into body_1 and leaves the long squid tentacle
    // models empty. Offsets are the centers of the visible cubes relative to (8,8,8), /16.
    static @Nullable Target target(String rig, String bone) {
        return switch (rig + "/" + bone) {
            case "rig/boss/trench_lord/fin_pectoral_right" ->
                    new Target("body_1", new Vec3(5, -2.75, 4.875).mul(1.0 / 16));
            case "rig/boss/trench_lord/fin_pectoral_left" ->
                    new Target("body_1", new Vec3(-5, -2.75, 4.875).mul(1.0 / 16));
            case "rig/boss/trench_giant_squid/tent_right_tip" ->
                    new Target("arm_0_tip", new Vec3(0, 0, 2.5 / 16));
            case "rig/boss/trench_giant_squid/tent_left_tip" ->
                    new Target("arm_1_tip", new Vec3(0, 0, 2.5 / 16));
            case "rig/boss/white_sturgeon/body_2" ->
                    new Target("body_3", new Vec3(0, -.25 / 16, .125 / 16));
            case "rig/boss/gnome/body_2" -> new Target("body_3", new Vec3(0, .25 / 16, .875 / 16));
            case "rig/boss/green_thunder_fish/body_1" ->
                    new Target("head", new Vec3(0, .75 / 16, 1.25 / 16));
            default -> null;
        };
    }

    void bind(RigDef def, RigInstance rig) {
        contacts.clear();
        // Core exposes root, parts and interactions in RigBaker order.
        Map<String, Display> displays = new HashMap<>();
        List<Interaction> boxes = new ArrayList<>();
        List<String> parts =
                def.bones().stream().filter(b -> b.part() != null).map(RigDef.Bone::name).toList();
        for (Entity entity : rig.entities()) {
            if (entity instanceof Interaction box) boxes.add(box);
            else if (entity instanceof Display display
                    && !display.equals(rig.root())
                    && displays.size() < parts.size()) {
                displays.put(parts.get(displays.size()), display);
            }
        }
        int index = 0;
        for (RigDef.Bone bone : def.bones()) {
            if (bone.hitbox() == null || index >= boxes.size()) continue;
            Interaction box = boxes.get(index++);
            Target anchor = target(def.id().id().path(), bone.name());
            if (anchor == null) continue;
            Display display = displays.get(anchor.display());
            if (display != null) contacts.add(new Contact(box, display, anchor));
        }
    }

    /** Move actual interactions so melee, projectile and impact effects share one hitbox. */
    void update(RigInstance rig) {
        if (contacts.isEmpty() || !rig.isValid()) return;
        Location root = rig.location();
        Quat heading = Quat.entity(root.getYaw(), root.getPitch());
        for (Contact contact : contacts) {
            Interaction box = contact.box();
            if (!box.isValid() || !contact.display().isValid()) continue;
            var transform = contact.display().getTransformation();
            var t = transform.getTranslation();
            var q = transform.getLeftRotation();
            var s = transform.getScale();
            Vec3 pos =
                    contact.target()
                            .center(
                                    new Vec3(t.x, t.y, t.z),
                                    new Quat(q.x, q.y, q.z, q.w),
                                    new Vec3(s.x, s.y, s.z),
                                    heading);
            Location at =
                    root.clone().add(pos.x(), pos.y() - box.getInteractionHeight() / 2, pos.z());
            if (box.getLocation().distanceSquared(at) > 1e-4) {
                var _ = box.teleport(at);
            }
        }
    }
}

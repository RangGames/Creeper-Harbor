package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.common.rig.RigDef;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.api.RigOptions;

/** Boss rig (Core RigService): spawn, respawn, roar, hitbox list and removal. Main thread only. */
final class BossRig {

    private final Encounter e;
    private @Nullable RigInstance rig;
    private final RigContacts contacts = new RigContacts();
    private final MorayRise rise = new MorayRise();

    void alignContacts() {
        RigInstance current = rig;
        if (current == null || hidden) return;
        if (current.isValid()
                && e.def.rig().id().path().equals("rig/boss/wreck_moray")
                && !e.fx.feedback.holding()
                && rise.advance(
                        e.mgr.now(),
                        e.fight.state() == EncounterState.COUNTER && e.combat.weakExposed())) {
            // Only the root moves. Core carries every part and its Interaction with it.
            Location at = current.location();
            at.setY(e.bossLocation().getY() + rise.offset());
            current.moveTo(at, MorayRise.PERIOD);
        }
        contacts.update(current);
    }

    boolean hidden() {
        return hidden;
    }

    String visibleBone(String bone) {
        RigContacts.Target target = RigContacts.target(e.def.rig().id().path(), bone);
        return target == null ? bone : target.display();
    }

    /** Rig hitbox bone names (Interaction order). */
    private final List<String> hitboxBones = new ArrayList<>();

    BossRig(Encounter e) {
        this.e = e;
    }

    private double radius = 1.5;

    @Nullable RigInstance instance() {
        return rig;
    }

    /**
     * Spawn (INTRO): spawns the rig, collects the hitbox bone names, then plays the intro animation
     * once.
     */
    void spawn() {
        var def = e.def;
        Location at = e.bossLocation();
        RigOptions options =
                def.isWorld() ? RigOptions.publicRig() : RigOptions.privateTo(e.onlinePlayers());
        options = options.withScale(def.rigScale()).withHitboxes(e.combat::onRigHit);
        if (e.catfish.enabled()) options = options.withBrightness(15, 15);
        try {
            RigInstance r = e.mgr.api().rigs().spawn(def.rig(), at, options);
            r.onRemove(reason -> rigRemoved());
            rig = r;
            if (e.catfish.enabled()) r.setPartGlow(RigInstance.ALL_PARTS, true);
            RigDef rigDef = e.mgr.api().rigs().definition(def.rig()).orElse(null);
            hitboxBones.clear();
            if (rigDef != null) {
                contacts.bind(rigDef, r);
                radius = Math.max(0.5, rigDef.length() * def.rigScale() / 2);
                for (RigDef.Bone bone : rigDef.bones()) {
                    if (bone.hitbox() != null) {
                        hitboxBones.add(bone.name());
                    }
                }
            }
            String intro = def.presentation().intro();
            if (intro != null) {
                r.playOnce(intro, null);
            }
        } catch (IllegalArgumentException ex) {
            e.mgr.log().warn("보스 리그를 띄우지 못했습니다 {}: {}", def.rig(), String.valueOf(ex.getMessage()));
        }
    }

    // ------------------------------------------------------------------ Swimming (proposed)

    /** Movement update interval (ticks); each step is interpolated over it on the client. */
    private static final int MOVE_PERIOD = 4;

    private @Nullable Location moveTarget;
    private long restUntil;

    /**
     * Swims between random points near the arena boss point (balance.yml boss.move), facing where
     * it goes. While a pattern telegraph is up it stops and faces the deck, so attacks still come
     * from the boss. Hitboxes move with the rig.
     */
    void tickMove(long now, boolean telegraphing) {
        RigInstance r = rig;
        var bb = e.bb;
        if (r == null
                || hidden
                || !r.isValid()
                || bb.moveSpeed() <= 0
                || now % MOVE_PERIOD != 0
                || e.fx.feedback.holding()) {
            return;
        }
        Location cur = r.location();
        Location deck = e.deckSpawn();
        if (telegraphing) {
            face(r, deck.toVector().subtract(cur.toVector()));
            moveTarget = null;
            restUntil = now + bb.moveRestTicks();
            return;
        }
        if (now < restUntil) {
            return;
        }
        Location target = moveTarget;
        if (target == null) {
            target = pickTarget(deck);
            moveTarget = target;
        }
        Vector d = target.toVector().subtract(cur.toVector()).setY(0);
        double len = d.length();
        double step = bb.moveSpeed() * MOVE_PERIOD / 20.0;
        if (len < 0.3) {
            moveTarget = null;
            restUntil = now + bb.moveRestTicks();
            return;
        }
        Location next =
                len <= step ? target.clone() : cur.clone().add(d.clone().multiply(step / len));
        next.setY(e.bossLocation().getY() + rise.offset());
        r.moveTo(next, MOVE_PERIOD);
        face(r, d);
    }

    private boolean hidden;

    /**
     * Dives out of sight (proposed, hide mechanic): the rig sinks under the water and stops
     * swimming; coming back it rises at its home point.
     */
    void hide(boolean on) {
        RigInstance r = rig;
        if (r == null || !r.isValid() || hidden == on) {
            return;
        }
        hidden = on;
        Location home = e.bossLocation();
        if (on) {
            r.moveTo(r.location().subtract(0, 8 + rise.offset(), 0), 10);
            rise.reset(e.mgr.now());
            restUntil = Long.MAX_VALUE;
        } else {
            Location below = home.clone().subtract(0, 8, 0);
            r.moveTo(below, 1);
            r.moveTo(home, 10);
            rise.reset(e.mgr.now() + 10);
            restUntil = e.mgr.now() + 20;
            moveTarget = null;
        }
    }

    private Location pickTarget(Location deck) {
        Location home = e.bossLocation();
        var bb = e.bb;
        for (int i = 0; i < 8; i++) {
            double angle = e.random.nextDouble() * Math.PI * 2;
            double dist = Math.sqrt(e.random.nextDouble()) * bb.moveRadius();
            Location c = home.clone().add(Math.cos(angle) * dist, 0, Math.sin(angle) * dist);
            double dx = c.getX() - deck.getX();
            double dz = c.getZ() - deck.getZ();
            if (dx * dx + dz * dz >= bb.moveMinDeckDistance() * bb.moveMinDeckDistance()) {
                return c;
            }
        }
        return home;
    }

    private static void face(RigInstance r, Vector dir) {
        if (dir.getX() * dir.getX() + dir.getZ() * dir.getZ() < 1e-6) {
            return;
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
        r.setHeading(yaw, 0);
    }

    /** Half the rig length in blocks (shader glow size). */
    double radius() {
        return radius;
    }

    /** Current boss position (rig if spawned, else the arena boss point). */
    Location location() {
        RigInstance r = rig;
        return r != null ? r.location() : e.bossLocation();
    }

    /**
     * Roar ('15. Sound' 4.3): played at the boss position at the sounds.yml volume (3 or more), and
     * sent directly to participants outside hearing range. Skipped if presentation.roar is absent.
     */
    void roar() {
        e.fx.roar();
        RigInstance r = rig;
        Location at = r != null ? r.location() : e.bossLocation();
        HarborSounds.playAt(
                at,
                e.def.presentation().roar(),
                HarborSounds.Options.DEFAULT.withSource(Sound.Source.HOSTILE),
                e.onlinePlayers());
    }

    private void rigRemoved() {
        rig = null;
        if (!e.finished() && e.fight.state().fighting()) {
            // If the rig disappears (e.g. chunk unload), respawn it in place (rare, since chunk
            // tickets are held)
            var _ = Bukkit.getScheduler().runTask(e.mgr.plugin(), this::respawn);
        }
    }

    private void respawn() {
        if (e.finished() || rig != null) {
            return;
        }
        var def = e.def;
        RigOptions options =
                def.isWorld() ? RigOptions.publicRig() : RigOptions.privateTo(e.onlinePlayers());
        if (e.catfish.enabled()) options = options.withBrightness(15, 15);
        try {
            RigInstance r =
                    e.mgr.api()
                            .rigs()
                            .spawn(
                                    def.rig(),
                                    e.bossLocation(),
                                    options.withScale(def.rigScale())
                                            .withHitboxes(e.combat::onRigHit));
            r.onRemove(reason -> rigRemoved());
            rig = r;
            rise.reset(e.mgr.now());
            e.mgr.api().rigs().definition(def.rig()).ifPresent(d -> contacts.bind(d, r));
            if (hidden) {
                hidden = false;
                hide(true);
            }
            if (e.catfish.enabled()) r.setPartGlow(RigInstance.ALL_PARTS, true);
            if (e.combat.weakExposed()) e.combat.setWeak(true);
        } catch (IllegalArgumentException ex) {
            e.mgr.log().warn("보스 리그 재생성 실패 {}", def.rig());
        }
    }

    /** Cleanup: clears the reference first, then removes the rig (so onRemove does not respawn). */
    void remove() {
        RigInstance r = rig;
        rig = null;
        if (r != null) {
            r.remove();
        }
    }

    /** Rig hitbox Interactions and bone names (for harpoon trajectory hits). */
    List<Map.Entry<Interaction, String>> hitboxes() {
        RigInstance r = rig;
        if (r == null || hidden || !r.isValid()) {
            return List.of();
        }
        List<Map.Entry<Interaction, String>> out = new ArrayList<>();
        int i = 0;
        for (Entity en : r.entities()) {
            if (en instanceof Interaction box && i < hitboxBones.size()) {
                out.add(Map.entry(box, hitboxBones.get(i++)));
            }
        }
        return out;
    }
}

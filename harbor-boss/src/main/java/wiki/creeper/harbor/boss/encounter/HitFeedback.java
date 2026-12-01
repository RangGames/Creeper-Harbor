package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.BossFeel;
import wiki.creeper.harbor.boss.logic.ComboMeter;
import wiki.creeper.harbor.boss.logic.FxBus;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.RigInstance;

/**
 * Harpoon hit feedback ("손맛", proposed; numbers in balance.yml {@code boss.feel}):
 *
 * <ul>
 *   <li>hit-stop: the boss rig freezes (animation speed 0) for a few ticks, longer on a weak point;
 *       one freeze is capped and followed by a short gap so a busy world boss keeps moving
 *   <li>flinch: the rig jolts away from the hitter, scaled by the damage, turns a few degrees away
 *       from the hit side, and glides back when the freeze ends (swimming waits meanwhile)
 *   <li>screen: a shake for the hitter only (normal / weak / small armor clang), the boss glow
 *       pulse for everyone, and a flash with sparks at the hit point in the world shader
 *   <li>combo: the hit sound rises in pitch with each chained hit; reaching a new combo rank plays
 *       a milestone sound and flashes the hitter's screen edge in the rank color; players without
 *       the shader HUD get the combo count in the action bar
 *   <li>damage numbers at the hit point ({@link DamageNumbers})
 * </ul>
 *
 * <p>Hooks for other systems: {@link #bigImpact} (a heavy blow anywhere on the boss) and {@link
 * #groggyStart} (the boss is knocked groggy: long freeze, big recoil, roar wave, stagger flash).
 * Shader layers follow the viewer's /설정 options (the camera option scales shakes and flashes, the
 * impact option gates the stagger's monochrome frames). Main thread only.
 */
final class HitFeedback {

    // Sound events (content/sounds.yml): the pack sound or its vanilla fallback
    private static final String HARPOON_HIT = "harbor:boss.harpoon_hit";
    private static final String HIT_FLESH = "harbor:boss.hit_flesh";
    private static final String HIT_ARMOR = "harbor:boss.hit_armor";
    private static final String COMBO_RANK = "harbor:boss.combo_rank";
    private static final String BIG_IMPACT = "harbor:boss.big_impact";
    private static final String STAGGER = "harbor:boss.stagger";

    /** Shake decay of the screen shader ({@code exp(-age / 5)} in fx_screen). */
    private static final double SHAKE_DECAY = 5.0;

    private final Encounter e;
    private final BossFx fx;
    // Built on first use: the encounter's balance is not set yet when this is constructed
    private @Nullable BossFeel feelCache;
    private @Nullable DamageNumbers numbersCache;
    private final Map<UUID, Personal> personal = new HashMap<>();
    private int nextImpact;

    // Hit-stop state
    private @Nullable RigInstance held;
    private @Nullable Location home;
    private float homeYaw;
    private float homePitch;
    private double heldSpeed = 1;
    private long holdStart;
    private long holdUntil;
    private long releasedAt = Long.MIN_VALUE / 2;

    /** One viewer's own shader values (overlaid on the shared page in BossFx). */
    private static final class Personal {
        int shakeStamp = FxBus.NEVER;
        double shake;
        long shakeAt;
        int comboStamp = FxBus.NEVER;
        int comboTier;
    }

    HitFeedback(Encounter e, BossFx fx) {
        this.e = e;
        this.fx = fx;
    }

    private BossFeel feel() {
        BossFeel f = feelCache;
        if (f == null) {
            f = new BossFeel(e.bb.balance());
            feelCache = f;
        }
        return f;
    }

    private DamageNumbers damageNumbers() {
        DamageNumbers n = numbersCache;
        if (n == null) {
            n = new DamageNumbers(e, feel());
            numbersCache = n;
        }
        return n;
    }

    // ------------------------------------------------------------------ Harpoon hits

    /**
     * A harpoon hit landed (after the damage and the HUD combo were counted).
     *
     * @param bone hit rig bone
     * @param dealt damage actually dealt
     */
    void hit(Player p, String bone, BossFeel.Kind kind, double dealt) {
        long gt = e.world.getGameTime();
        Location eye = BossItems.eye(p);
        Location at = hitPoint(eye, bone);
        Vector dir = at.toVector().subtract(eye.toVector()).setY(0);
        // Damage scale: 1 at the base harpoon damage, √ so weak points do not fly off
        double scale = Math.clamp(Math.sqrt(dealt / Math.max(1, e.bb.harpoonBaseDamage())), 0.5, 2);

        impact(at, dir, kind, scale / 2);
        freeze(
                feel().hitStopTicks(kind),
                Math.min(feel().flinchMaxBlocks(), feel().flinchBlocks(kind) * scale),
                feel().flinchDegrees(kind),
                0,
                dir,
                false);
        fx.bossHit(kind == BossFeel.Kind.WEAK);
        shakeFor(p.getUniqueId(), feel().shake(kind), gt);

        ComboMeter combo = fx.hud.combo(p.getUniqueId());
        int count = Math.max(1, combo.count());
        sounds(p, at, kind, count);
        if (combo.rankAt() == gt && combo.rank() >= feel().comboMilestoneRank()) {
            milestone(p, combo.rank(), gt);
        }
        particles(at, kind);
        actionBar(p, kind, dealt, count);
        numbers(p, at, kind, dealt);
    }

    private Location hitPoint(Location eye, String bone) {
        for (Map.Entry<Interaction, String> box : e.bossRig.hitboxes()) {
            if (!box.getValue().equals(bone)) {
                continue;
            }
            Interaction i = box.getKey();
            Location c = BossItems.loc(i).add(0, i.getInteractionHeight() / 2, 0);
            // Pull the point to the surface facing the hitter
            Vector toEye = eye.toVector().subtract(c.toVector());
            double len = toEye.length();
            if (len > 1e-3) {
                c.add(toEye.multiply(Math.min(i.getInteractionWidth() * 0.5, len) / len));
            }
            return c;
        }
        return e.bossRig.location().add(0, 0.6, 0);
    }

    private void sounds(Player p, Location at, BossFeel.Kind kind, int count) {
        float pitch =
                (float)
                        Math.min(
                                feel().pitchMax(),
                                feel().pitchBase() + feel().pitchStep() * (count - 1));
        String key = kind == BossFeel.Kind.ARMOR ? HIT_ARMOR : HIT_FLESH;
        HarborSounds.Options own = HarborSounds.Options.DEFAULT.withPitch(pitch);
        HarborSounds.play(p, key, own);
        HarborSounds.Options others = HarborSounds.Options.DEFAULT.withVolume(0.6f);
        for (Player o : e.viewers()) {
            if (!o.equals(p)) {
                HarborSounds.playAt(o, at, key, others);
            }
        }
        if (kind == BossFeel.Kind.WEAK) {
            // Weak point hit (shared): played at the hit spot so harpooners who threw from afar
            // hear it too
            HarborSounds.playAt(at, HARPOON_HIT, HarborSounds.Options.DEFAULT, List.of(p));
        }
    }

    private void milestone(Player p, int rank, long gt) {
        HarborSounds.play(
                p, COMBO_RANK, HarborSounds.Options.DEFAULT.withPitch(0.8f + 0.1f * rank));
        Personal me = personal(p.getUniqueId());
        me.comboStamp = FxBus.stamp(gt);
        me.comboTier = rank;
        shakeFor(p.getUniqueId(), feel().comboShake(), gt);
    }

    private void particles(Location at, BossFeel.Kind kind) {
        var w = e.world;
        switch (kind) {
            case WEAK -> {
                w.spawnParticle(Particle.CRIT, at, 24, 0.3, 0.3, 0.3, 0.6);
                w.spawnParticle(Particle.ENCHANTED_HIT, at, 10, 0.2, 0.2, 0.2, 0.4);
            }
            case ARMOR -> w.spawnParticle(Particle.ELECTRIC_SPARK, at, 10, 0.15, 0.15, 0.15, 0.3);
            default -> {
                w.spawnParticle(Particle.SPLASH, at, 12, 0.4, 0.4, 0.4, 0.1);
                w.spawnParticle(Particle.CRIT, at, 8, 0.2, 0.2, 0.2, 0.35);
            }
        }
    }

    private void actionBar(Player p, BossFeel.Kind kind, double dealt, int count) {
        String key =
                switch (kind) {
                    case WEAK -> "boss.hit.weak";
                    case ARMOR -> "boss.hit.armor";
                    default -> "boss.hit.normal";
                };
        Component bar =
                e.msg(key, Placeholder.unparsed("damage", String.valueOf(Math.round(dealt))));
        if (count >= 2 && !fx.hud.shows(p.getUniqueId())) {
            bar = bar.append(e.msg("boss.hit.combo", Placeholder.unparsed("count", "" + count)));
        }
        e.mgr.api().ui().actionBar(p, bar);
    }

    private void numbers(Player p, Location at, BossFeel.Kind kind, double dealt) {
        String key =
                switch (kind) {
                    case NORMAL -> "boss.hit.number.normal";
                    case ARMOR -> "boss.hit.number.armor";
                    case WEAK, BIG, GROGGY -> "boss.hit.number.weak";
                };
        Component text =
                e.msg(key, Placeholder.unparsed("damage", String.valueOf(Math.round(dealt))));
        float size =
                switch (kind) {
                    case WEAK -> 1.3f;
                    case ARMOR -> 0.75f;
                    default -> 1.0f;
                };
        long now = e.mgr.now();
        damageNumbers().spawn(at, text, size, List.of(p), now);
        if (feel().numbersForOthers()) {
            List<Player> others = new ArrayList<>(e.viewers());
            others.remove(p);
            damageNumbers().spawn(at, text, size * 0.6f, others, now);
        }
    }

    // ------------------------------------------------------------------ Hooks

    /**
     * A heavy blow on the boss (power 0..1): a big flash with sparks at the point, a long freeze
     * with recoil away from the deck, a shake for everyone and a heavy impact sound. For finishing
     * blows, groggy breaks and scripted hits.
     */
    void bigImpact(Location at, double power) {
        double pw = Math.clamp(power, 0, 1);
        Vector away = awayFromDeck();
        impact(at, away, BossFeel.Kind.BIG, pw);
        freeze(
                (int) Math.round(feel().hitStopTicks(BossFeel.Kind.BIG) * (0.5 + pw / 2)),
                feel().flinchBlocks(BossFeel.Kind.BIG) * pw,
                feel().flinchDegrees(BossFeel.Kind.BIG) * pw,
                0,
                away,
                false);
        fx.bossHit(true);
        fx.shake(feel().shake(BossFeel.Kind.BIG) * pw);
        HarborSounds.playAt(
                at,
                BIG_IMPACT,
                HarborSounds.Options.DEFAULT.withVolume((float) (0.6 + pw)),
                e.onlinePlayers());
        e.world.spawnParticle(Particle.EXPLOSION, at, 1, 0, 0, 0, 0);
        e.world.spawnParticle(Particle.CRIT, at, 30, 0.5, 0.5, 0.5, 0.8);
    }

    /**
     * The boss is knocked groggy (counter or break window opens): a heavy stagger. Big impact at
     * the body, a forced long freeze (balance boss.feel.hit_stop_ticks.groggy, ignoring the cap)
     * with a large recoil and a head-up tilt, the roar shock ring (stamp only, no roar sound), the
     * stagger screen flash / impact frame for everyone and a stunned sound. Only the moment of the
     * stagger: a groggy pose or animation for the rest of the window is up to the caller.
     */
    void groggyStart() {
        Location body = e.bossRig.location().add(0, 1.0, 0);
        bigImpact(body, 1.0);
        freeze(
                feel().hitStopTicks(BossFeel.Kind.GROGGY),
                feel().flinchBlocks(BossFeel.Kind.GROGGY),
                feel().flinchDegrees(BossFeel.Kind.GROGGY),
                feel().staggerPitch(),
                awayFromDeck(),
                true);
        fx.roar();
        fx.stagger();
        fx.shake(feel().shake(BossFeel.Kind.GROGGY));
        HarborSounds.playAt(
                body,
                STAGGER,
                HarborSounds.Options.DEFAULT.withSource(Sound.Source.HOSTILE),
                e.onlinePlayers());
    }

    private Vector awayFromDeck() {
        return e.bossRig.location().toVector().subtract(e.deckSpawn().toVector()).setY(0);
    }

    // ------------------------------------------------------------------ Shader hit points

    private void impact(Location at, Vector dir, BossFeel.Kind kind, double power) {
        int base = FxBus.IMPACT_BASE + nextImpact * FxBus.IMPACT_STRIDE;
        nextImpact = (nextImpact + 1) % FxBus.IMPACT_MAX;
        Location o = e.center;
        int hit =
                switch (kind) {
                    case WEAK -> FxBus.HIT_WEAK;
                    case ARMOR -> FxBus.HIT_ARMOR;
                    case BIG, GROGGY -> FxBus.HIT_BIG;
                    case NORMAL -> FxBus.HIT_NORMAL;
                };
        int pw = (int) Math.round(Math.clamp(power, 0, 1) * 255);
        fx.slot(base + FxBus.IM_X, FxBus.pos(at.getX() - o.getBlockX()));
        fx.slot(base + FxBus.IM_Y, FxBus.pos(at.getY() - o.getBlockY()));
        fx.slot(base + FxBus.IM_Z, FxBus.pos(at.getZ() - o.getBlockZ()));
        fx.slot(base + FxBus.IM_KIND, hit | (pw << 8));
        fx.slot(base + FxBus.IM_DIR, FxBus.angle(Math.atan2(dir.getX(), dir.getZ())));
        fx.slot(base + FxBus.IM_START, FxBus.stamp(e.world.getGameTime()));
    }

    // ------------------------------------------------------------------ Hit-stop and flinch

    /**
     * Freezes the rig for ticks and jolts it dist blocks along dir (horizontal), turned by degrees
     * away from the hit side and tilted by pitch. A hit during a freeze lengthens it up to the cap
     * (force ignores the cap and the gap after a freeze).
     */
    private void freeze(
            int ticks, double dist, double degrees, double pitch, Vector dir, boolean force) {
        RigInstance r = e.bossRig.instance();
        long now = e.mgr.now();
        if (r == null || !r.isValid() || ticks <= 0) {
            return;
        }
        if (!Objects.equals(held, r)) {
            if (held != null) {
                release(now);
            }
            if (!force && now - releasedAt < feel().hitStopGapTicks()) {
                return;
            }
            held = r;
            home = r.location();
            homeYaw = r.yaw();
            homePitch = r.pitch();
            heldSpeed = r.speed();
            holdStart = now;
            holdUntil = now;
            r.setSpeed(0);
        }
        long want = now + ticks;
        if (!force) {
            want = Math.min(want, holdStart + feel().hitStopMaxTicks());
        }
        holdUntil = Math.max(holdUntil, want);
        Location h = home;
        double len = Math.hypot(dir.getX(), dir.getZ());
        if (h == null || len < 1e-6) {
            return;
        }
        double dx = dir.getX() / len;
        double dz = dir.getZ() / len;
        if (dist > 0) {
            r.moveTo(h.clone().add(dx * dist, 0, dz * dist), 1);
        }
        // Minecraft yaw: forward = (-sin, cos). Turn away from the side the hit came from.
        double yaw = Math.toRadians(homeYaw);
        double side = -Math.sin(yaw) * dz - Math.cos(yaw) * dx;
        float twist = (float) (Math.signum(side) * degrees);
        r.setHeading(homeYaw + twist, (float) (homePitch - pitch));
    }

    /** Whether the rig is frozen by a hit (BossRig holds its swimming meanwhile). */
    boolean holding() {
        return held != null;
    }

    private void release(long now) {
        RigInstance r = held;
        Location h = home;
        held = null;
        home = null;
        releasedAt = now;
        if (r == null || !r.isValid() || !r.equals(e.bossRig.instance())) {
            return;
        }
        r.setSpeed(heldSpeed);
        if (h != null) {
            r.moveTo(h, feel().flinchReturnTicks());
        }
        r.setHeading(homeYaw, homePitch);
    }

    // ------------------------------------------------------------------ Per viewer

    private Personal personal(UUID id) {
        return personal.computeIfAbsent(id, u -> new Personal());
    }

    private void shakeFor(UUID id, double power, long gt) {
        if (power <= 0) {
            return;
        }
        Personal me = personal(id);
        // Keep a stronger shake that is still running
        if (me.shakeStamp != FxBus.NEVER
                && me.shake * Math.exp(-(gt - me.shakeAt) / SHAKE_DECAY) > power) {
            return;
        }
        me.shakeStamp = FxBus.stamp(gt);
        me.shake = power;
        me.shakeAt = gt;
    }

    /**
     * Overlays this viewer's own hit shake on their globals while it is stronger than the shared
     * shake.
     */
    void personalize(UUID id, int[] globals, long gt) {
        Personal me = personal.get(id);
        if (me == null || me.shakeStamp == FxBus.NEVER) {
            return;
        }
        double mine = me.shake * Math.exp(-(gt - me.shakeAt) / SHAKE_DECAY);
        int stamp = globals[FxBus.ST_SHAKE];
        double shared = 0;
        if (stamp != FxBus.NEVER) {
            long age = Math.floorMod(FxBus.stamp(gt) - stamp, 24000);
            shared = globals[FxBus.SHAKE] / 65535.0 * Math.exp(-age / SHAKE_DECAY);
        }
        if (mine > shared && mine > 0.005) {
            globals[FxBus.ST_SHAKE] = me.shakeStamp;
            globals[FxBus.SHAKE] = FxBus.ratio(me.shake);
        }
    }

    /** Changes whenever this viewer's own effect slots change (BossFx resends their effects). */
    int personalKey(UUID id) {
        Personal me = personal.get(id);
        return me == null ? 0 : (me.comboStamp << 3) | (me.comboTier & 7);
    }

    /** The shared effects text with this viewer's own slots (combo rank flash) appended. */
    Component withPersonal(UUID id, Component shared) {
        Personal me = personal.get(id);
        int stamp = me == null ? FxBus.NEVER : me.comboStamp;
        int tier = me == null ? 0 : me.comboTier;
        return shared.append(glyph(FxBus.ST_COMBO, stamp)).append(glyph(FxBus.COMBO_TIER, tier));
    }

    private static Component glyph(int slot, int value) {
        return Component.text(BossFx.GLYPH, TextColor.color(FxBus.glyph(slot, value)));
    }

    // ------------------------------------------------------------------ Lifecycle

    /** Every tick (from BossFx): ends freezes, animates damage numbers. */
    void tick(long now) {
        if (held != null && now >= holdUntil) {
            release(now);
        }
        damageNumbers().tick(now);
    }

    /** Encounter end: lets the rig go and removes every damage number. */
    void close() {
        release(e.mgr.now());
        damageNumbers().close();
        personal.clear();
    }

    int entityCount() {
        return damageNumbers().entityCount();
    }
}

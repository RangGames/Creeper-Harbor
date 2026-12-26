package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.logic.TugOfWar;

/**
 * The final tug-of-war (proposed, replaces the key-sequence QTE): the rope marker swings between
 * the boss and the boat. Anchors reel with Shift while the boss rests and ease off while it pulls,
 * the captain steers against its pull, harpooners stab it when it thrashes or leaps, the mechanic
 * ties a fraying line and the quartermaster cheers the crew on. Party fights watch it from a side
 * camera ({@link BossCamera}); world bosses and players who turned the camera off play it in first
 * person. Rules live in the pure logic {@link TugOfWar}. Main thread only.
 */
final class TugMinigame {

    private static final Particle.DustOptions ROPE =
            new Particle.DustOptions(Color.fromRGB(0xC8A26B), 0.8f);
    private static final Particle.DustOptions FLAG =
            new Particle.DustOptions(Color.fromRGB(0xFF4040), 1.8f);

    private final Encounter e;
    private @Nullable TugOfWar tug;
    private long startAt = -1;
    private long caughtAt = -1;
    private boolean escaped;
    private final Map<UUID, Boolean> lastJump = new HashMap<>();
    private final Map<UUID, Boolean> lastSneak = new HashMap<>();

    TugMinigame(Encounter e) {
        this.e = e;
    }

    /** Entering FINAL_TUG: camera up, the tug starts after the usual gap. */
    void arm(long now) {
        tug = null;
        lastJump.clear();
        lastSneak.clear();
        caughtAt = -1;
        escaped = false;
        startAt = now + e.bb.qteGapTicks();
        e.camera.hold();
        e.hud.titleAll("boss.tug.title", "boss.tug.subtitle");
    }

    /** 0..1 rope progress for the HUD (the heat bar). */
    double heat(long now) {
        TugOfWar t = tug;
        return t == null ? 0 : Math.clamp((t.marker() + 1) / 2, 0, 1);
    }

    void tick(long now) {
        if (startAt >= 0 && now >= startAt && tug == null) {
            tug = new TugOfWar(e.bb.tuning().tugRules(), e.random.split(), now);
            startAt = -1;
            e.broadcast("boss.tug.start");
        }
        TugOfWar t = tug;
        if (t == null) {
            return;
        }
        if (caughtAt >= 0) {
            if (now >= caughtAt + 40) {
                caughtAt = -1;
                resolve(true);
            }
            return;
        }
        if (escaped) {
            return;
        }
        Set<TugOfWar.Event> events = t.tick(now, inputs(now));
        rope(t);
        for (TugOfWar.Event ev : events) {
            react(t, ev, now);
        }
        if (tug == t && !t.over() && now % 5 == 0) {
            prompts(t, now);
        }
    }

    private TugOfWar.Inputs inputs(long now) {
        int anchors = 0;
        int reeling = 0;
        int steer = 0;
        boolean captain = false;
        boolean harpooners = false;
        boolean mechanic = false;
        boolean quartermaster = false;
        for (Member m : e.members.values()) {
            if (m.canAct(now)) {
                switch (m.role) {
                    case ANCHOR -> anchors++;
                    case CAPTAIN -> captain = true;
                    case HARPOONER -> harpooners = true;
                    case MECHANIC -> mechanic = true;
                    case QUARTERMASTER -> quartermaster = true;
                }
            }
        }
        boolean stab = false;
        boolean tie = false;
        boolean cheer = false;
        for (Member m : e.members.values()) {
            if (!m.canAct(now)) {
                continue;
            }
            var in = m.input;
            boolean jumpPressed = in.jump() && !lastJump.getOrDefault(m.uuid, false);
            boolean sneakPressed = in.sneak() && !lastSneak.getOrDefault(m.uuid, false);
            lastJump.put(m.uuid, in.jump());
            lastSneak.put(m.uuid, in.sneak());
            boolean reeler = m.role == BossRole.ANCHOR || anchors == 0;
            if (reeler && in.sneak()) {
                reeling++;
                m.tensionTicks++;
                m.activity(now);
                e.worldBoss.activity(m.uuid, now);
            }
            if (m.role == BossRole.CAPTAIN) {
                steer = in.left() ? -1 : in.right() ? 1 : 0;
            }
            if (jumpPressed && (m.role == BossRole.HARPOONER || !harpooners)) {
                stab = true;
            }
            if (sneakPressed && (m.role == BossRole.MECHANIC || (!mechanic && !reeler))) {
                tie = true;
            }
            if (jumpPressed && m.role == BossRole.QUARTERMASTER) {
                cheer = true;
            }
        }
        return new TugOfWar.Inputs(
                reeling,
                anchors,
                steer,
                captain,
                stab,
                tie,
                mechanic || e.def.isWorld(),
                cheer && quartermaster);
    }

    private void react(TugOfWar t, TugOfWar.Event ev, long now) {
        Location boss = e.bossRig.location();
        switch (ev) {
            case TELL -> {
                if (t.nextMood() == TugOfWar.Mood.PULL) {
                    titleAll(
                            "boss.tug.tell_pull",
                            Placeholder.unparsed("side", t.nextSide() < 0 ? "←" : "→"));
                    e.world.playSound(boss, Sound.ENTITY_GUARDIAN_ATTACK, 1.5f, 0.6f);
                } else {
                    titleAll("boss.tug.tell_rest");
                }
            }
            case MOOD -> {
                if (t.mood() == TugOfWar.Mood.PULL) {
                    e.bossRig.roar();
                    e.fx.shake(0.4);
                    e.ship.tilt(t.side() * 6.0, 30);
                } else {
                    e.ship.tilt(0, 20);
                }
            }
            case SNAP -> {
                e.broadcast("boss.tug.snap");
                e.fx.shake(0.8);
                e.world.playSound(boss, Sound.ENTITY_ITEM_BREAK, 2f, 0.7f);
            }
            case FRAY -> titleAll("boss.tug.fray");
            case FRAY_FIXED -> e.broadcast("boss.tug.fray_fixed");
            case FRAY_MISSED -> e.broadcast("boss.tug.fray_missed");
            case THRASH -> {
                titleAll("boss.tug.thrash");
                e.world.spawnParticle(Particle.SPLASH, boss, 40, 1, 0.5, 1, 0.2);
            }
            case THRASH_HIT -> {
                e.fx.feedback.bigImpact(boss, 0.4);
                e.broadcast("boss.tug.thrash_hit");
            }
            case CHEER -> {
                e.broadcast("boss.tug.cheer");
                e.world.playSound(e.deckSpawn(), Sound.EVENT_RAID_HORN, 1f, 1.4f);
            }
            case LEAP -> {
                titleAll("boss.tug.leap");
                e.bossRig.roar();
                e.ship.jolt(0.4);
            }
            case LEAP_MISSED -> e.broadcast("boss.tug.leap_missed");
            case CAUGHT -> {
                caughtAt = now;
                e.fx.feedback.bigImpact(boss, 1.0);
                e.fx.shake(1.0);
                titleAll("boss.tug.caught");
            }
            case ESCAPED -> {
                escaped = true;
                resolve(false);
            }
        }
    }

    private void resolve(boolean caught) {
        if (!e.finished()) e.handle(e.fight.tugResult(caught));
    }

    /** Rope particles from the deck to the boss with the marker as a red flag. */
    private void rope(TugOfWar t) {
        Location from = e.deckSpawn().add(0, 0.8, 0);
        Location to = e.bossRig.location().add(0, 0.6, 0);
        Vector d = to.toVector().subtract(from.toVector());
        double len = d.length();
        if (len < 1e-3 || e.mgr.now() % 2 != 0) {
            return;
        }
        for (double s = 0; s <= len; s += 0.8) {
            Location at = from.clone().add(d.clone().multiply(s / len));
            e.world.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, ROPE);
        }
        double share = (1 - t.marker()) / 2;
        Location flag = from.clone().add(d.clone().multiply(share));
        e.world.spawnParticle(Particle.DUST, flag, 3, 0.05, 0.05, 0.05, 0, FLAG);
    }

    /** What each role should do now (action bar). */
    private void prompts(TugOfWar t, long now) {
        boolean pull = t.mood() == TugOfWar.Mood.PULL;
        boolean needStab = t.thrashing() || t.mood() == TugOfWar.Mood.LEAP;
        boolean fallbackStab =
                needStab
                        && e.members.values().stream()
                                .noneMatch(m -> m.canAct(now) && m.role == BossRole.HARPOONER);
        boolean fallbackReel =
                e.members.values().stream()
                        .noneMatch(m -> m.canAct(now) && m.role == BossRole.ANCHOR);
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !m.canAct(now)) {
                continue;
            }
            // Guide a short-handed crew to the same fallback controls accepted by inputs().
            BossRole duty = m.role;
            if (fallbackStab) duty = BossRole.HARPOONER;
            else if (fallbackReel && !pull && !(needStab && m.role == BossRole.HARPOONER)) {
                duty = BossRole.ANCHOR;
            }
            String key =
                    switch (duty) {
                        case ANCHOR ->
                                pull ? "boss.tug.hint.anchor_ease" : "boss.tug.hint.anchor_reel";
                        case CAPTAIN ->
                                pull ? "boss.tug.hint.captain_pull" : "boss.tug.hint.captain_rest";
                        case HARPOONER ->
                                needStab
                                        ? "boss.tug.hint.harpooner_now"
                                        : "boss.tug.hint.harpooner_wait";
                        case MECHANIC ->
                                t.fraying()
                                        ? "boss.tug.hint.mechanic_now"
                                        : "boss.tug.hint.mechanic_wait";
                        case QUARTERMASTER ->
                                t.cheerReady(now)
                                        ? "boss.tug.hint.quartermaster_ready"
                                        : "boss.tug.hint.quartermaster_wait";
                    };
            int pos = (int) Math.round((t.marker() + 1) / 2 * 20);
            String bar =
                    "■".repeat(Math.clamp(pos, 0, 20)) + "□".repeat(Math.clamp(20 - pos, 0, 20));
            e.mgr.api()
                    .ui()
                    .actionBar(
                            p,
                            e.msg(
                                    key,
                                    Placeholder.unparsed("bar", bar),
                                    Placeholder.unparsed("side", t.side() < 0 ? "→" : "←")));
        }
    }

    private void titleAll(
            String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... r) {
        Component title = e.msg(key, r);
        for (Player p : e.onlinePlayers()) {
            p.showTitle(
                    net.kyori.adventure.title.Title.title(
                            Component.empty(),
                            title,
                            net.kyori.adventure.title.Title.Times.times(
                                    Duration.ZERO,
                                    Duration.ofMillis(900),
                                    Duration.ofMillis(200))));
        }
    }

    /** Fight ended or went back to the counter phase. */
    void end() {
        tug = null;
        startAt = -1;
        caughtAt = -1;
        lastJump.clear();
        lastSneak.clear();
        e.camera.releaseAll();
    }
}

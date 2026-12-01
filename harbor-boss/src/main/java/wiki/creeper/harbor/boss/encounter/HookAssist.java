package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.content.HookAssistDef;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.boss.logic.FxBus;
import wiki.creeper.harbor.boss.logic.HookDuties;
import wiki.creeper.harbor.boss.logic.Qte;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.fishing.api.TensionSession;

/**
 * Crew duties of the hook phase (proposed, hook phase {@code assist} in the boss YAML): everyone
 * but the anchors gets a job that helps the lines.
 *
 * <ul>
 *   <li>Snags: the boss throws a mud clump on an anchor's line; anyone right-clicks it or hits it
 *       with a harpoon before the window ends, or that line gets a tension jolt.
 *   <li>Harpoons: a hit on the boss makes it flinch and adds a little hook gauge.
 *   <li>Pulls: the boss drags the ship to one side; the captain at the helm presses the same side
 *       (A/D) to ease every line and add gauge, or the lines jolt.
 * </ul>
 *
 * Timing lives in the pure {@link HookDuties}; nothing is thrown at a crew that cannot answer it,
 * so a solo anchor plays the plain hook phase. Main thread only.
 */
final class HookAssist {

    /** An open pull waiting for the captain. */
    private record Pull(Qte.Key side, long end) {}

    private final Encounter e;
    private final Map<Integer, Snag> snags = new LinkedHashMap<>();
    private @Nullable HookDuties duties;
    private @Nullable Pull pull;
    private boolean resolved;
    private int nextId;
    private Material block = Material.MUDDY_MANGROVE_ROOTS;
    private @Nullable String animation;

    HookAssist(Encounter e) {
        this.e = e;
    }

    /** Duties of this boss (null if its hook phase has no assist block). */
    private @Nullable HookDuties duties() {
        if (!resolved) {
            resolved = true;
            HookAssistDef def =
                    e.def.phase(BossDef.PhaseKind.HOOK).map(BossDef.PhaseDef::assist).orElse(null);
            if (def != null) {
                duties = new HookDuties(def.resolve(e.bb));
                Material m = Material.matchMaterial(def.block(e.bb));
                if (m != null && m.isBlock()) {
                    block = m;
                }
                animation = def.animation();
            }
        }
        return duties;
    }

    // ------------------------------------------------------------------ Tick

    void tick(long now) {
        if (e.fight.state() != EncounterState.HOOK) {
            if (!snags.isEmpty() || pull != null) {
                clear();
            }
            return;
        }
        HookDuties d = duties();
        if (d == null) {
            return;
        }
        if (!d.started()) {
            d.start(now);
        }
        List<Member> holding = new ArrayList<>();
        int helpers = 0;
        for (Member m : e.members.values()) {
            if (!m.present() || m.fallen(now) || Bukkit.getPlayer(m.uuid) == null) {
                continue;
            }
            TensionSession s = m.session;
            if (s == null) {
                helpers++;
            } else if (s.isActive() && !s.paused()) {
                holding.add(m);
            }
        }
        if (d.snagDue(now, helpers, holding.size(), snags.size())) {
            throwSnag(holding.get(e.random.nextInt(holding.size())), now, d.rules());
        }
        if (d.pullDue(now, helmReady(now), holding.size(), pull != null)) {
            startPull(now, d.rules());
        }
        updateSnags(now, d.rules());
        updatePull(now, d.rules());
        if (now % 20 == 0) {
            hints(now);
        }
    }

    // ------------------------------------------------------------------ Snags

    private void throwSnag(Member anchor, long now, HookDuties.Rules r) {
        Player ap = Bukkit.getPlayer(anchor.uuid);
        if (ap == null) {
            return;
        }
        Location from = BossItems.loc(ap);
        Location boss = e.bossRig.location();
        Vector dir = boss.toVector().subtract(from.toVector()).setY(0);
        double len = dir.length();
        if (len < 1e-3) {
            return;
        }
        dir.multiply(1 / len);
        double dist = Math.min(r.snagDistance(), Math.max(1.5, len - 2));
        // A little to the side so two snags on one line do not overlap
        Vector side = new Vector(-dir.getZ(), 0, dir.getX()).multiply(e.random.nextDouble(-1, 1));
        Location at = from.clone().add(dir.clone().multiply(dist)).add(side);
        at.setY(e.deckSpawn().getY() - 0.1);
        int id = nextId++;
        List<Player> viewers = e.viewers();
        Snag s =
                new Snag(
                        e.mgr.plugin(),
                        id,
                        anchor,
                        at,
                        now,
                        now + r.snagWindowTicks() + (e.latencySlow ? e.bb.latencyExtraTicks() : 0),
                        r.snagClicks(),
                        block,
                        e.def.fx().warning(),
                        e.def.isWorld(),
                        viewers);
        snags.put(id, s);
        e.mgr.bindClick(s.hitbox(), e, Encounter.ClickKind.SNAG, id);
        Snag.throwArc(boss, at, e.def.fx().warning(), viewers);
        e.world.playSound(at, Sound.BLOCK_MUD_PLACE, 1.2f, 0.7f);
        RigInstance rig = e.bossRig.instance();
        String anim = animation;
        if (rig != null && anim != null) {
            rig.playOnce(anim, null);
        }
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !m.present()) {
                continue;
            }
            if (m.uuid.equals(anchor.uuid)) {
                // The anchor gauge redraws the action bar, so the anchor reads it as a subtitle
                subtitle(p, e.msg("boss.assist.snag.thrown_anchor"), s.end - now, 0);
            } else {
                e.mgr.api().ui().actionBar(p, snagMessage(s, now));
            }
        }
    }

    private void updateSnags(long now, HookDuties.Rules r) {
        if (snags.isEmpty()) {
            return;
        }
        List<Player> viewers = e.viewers();
        for (Snag s : List.copyOf(snags.values())) {
            if (now >= s.end) {
                remove(s);
                snap(s, r);
                if (e.finished()) {
                    return;
                }
                continue;
            }
            if ((now - s.start) % 2 == 0) {
                Player ap = Bukkit.getPlayer(s.anchor);
                s.particles(now, viewers, ap == null ? s.at : BossItems.loc(ap));
            }
        }
    }

    /** The window ran out: the snag jerks its anchor's line. */
    private void snap(Snag s, HookDuties.Rules r) {
        e.world.spawnParticle(Particle.SPLASH, s.at, 30, 0.5, 0.3, 0.5, 0.2);
        e.world.playSound(s.at, Sound.BLOCK_MUD_BREAK, 1.2f, 0.6f);
        Member m = e.members.get(s.anchor);
        TensionSession session = m == null ? null : m.session;
        // A lowered line is not pulled (same rule as pattern jolts)
        if (session == null || !session.isActive() || session.paused()) {
            return;
        }
        session.addTension(r.snagTension());
        e.fx.shake(0.3);
        Component bar =
                e.msg("boss.assist.snag.snapped", Placeholder.unparsed("player", s.anchorName));
        for (Member o : e.members.values()) {
            Player p = Bukkit.getPlayer(o.uuid);
            if (p == null || !o.present()) {
                continue;
            }
            if (o.session != null) {
                subtitle(
                        p,
                        o.uuid.equals(s.anchor)
                                ? e.msg("boss.assist.snag.snapped_anchor")
                                : e.msg("boss.assist.snag.snapped_other"),
                        30,
                        o.uuid.equals(s.anchor) ? 1 : 2);
            } else {
                e.mgr.api().ui().actionBar(p, bar);
            }
        }
    }

    /** Right-click on a snag (anyone present; a harpoon hit clears it at once). */
    void click(Player p, Member m, int id) {
        Snag s = snags.get(id);
        HookDuties d = duties;
        long now = e.mgr.now();
        if (s == null || d == null || m.fallen(now)) {
            return;
        }
        s.clicksLeft--;
        e.world.spawnParticle(Particle.SPLASH, s.at, 8, 0.3, 0.2, 0.3, 0.1);
        e.world.playSound(s.at, Sound.BLOCK_MUD_HIT, 1f, 1f);
        if (s.clicksLeft > 0) {
            e.mgr.api()
                    .ui()
                    .actionBar(
                            p,
                            e.msg(
                                    "boss.assist.snag.progress",
                                    Placeholder.unparsed("left", String.valueOf(s.clicksLeft))));
            return;
        }
        cleared(s, m, d.rules());
    }

    /**
     * Harpoon segment check for the tracker: the nearest snag the segment from → to passes through.
     */
    @Nullable SnagHit snagHit(Location from, Location to) {
        SnagHit best = null;
        for (Snag s : snags.values()) {
            double t = s.intersect(from, to);
            if (t >= 0 && (best == null || t < best.t())) {
                best = new SnagHit(s.id, t);
            }
        }
        return best;
    }

    /** A harpoon segment crossing a snag hitbox. */
    record SnagHit(int id, double t) {}

    /** A thrown harpoon hit a snag: cleared at once. */
    void harpoonSnag(Player p, int id) {
        Snag s = snags.get(id);
        Member m = e.members.get(p.getUniqueId());
        HookDuties d = duties;
        if (s != null && m != null && d != null && m.present()) {
            e.world.spawnParticle(Particle.CRIT, s.at, 12, 0.3, 0.3, 0.3, 0.2);
            cleared(s, m, d.rules());
        }
    }

    private void cleared(Snag s, Member m, HookDuties.Rules r) {
        long now = e.mgr.now();
        remove(s);
        e.world.spawnParticle(Particle.SPLASH, s.at, 24, 0.5, 0.3, 0.5, 0.2);
        e.world.playSound(s.at, Sound.BLOCK_MUD_BREAK, 1.2f, 1.2f);
        credit(m, now, r);
        double gain = boost(r.snagGauge());
        e.hud.broadcastBar(
                "boss.assist.snag.cleared",
                Placeholder.unparsed("player", m.name),
                Placeholder.unparsed("gain", percent(gain)));
    }

    private void remove(Snag s) {
        snags.remove(s.id);
        e.fx.prompts.clear(s.anchor, FxBus.P_SNAG);
        Interaction hit = s.hitbox();
        e.mgr.unbindClick(hit);
        s.remove();
    }

    // ------------------------------------------------------------------ Harpoon

    /**
     * Harpoon hit on the boss during the hook phase.
     *
     * @return false if this boss has no hook duties (the caller shows its usual message)
     */
    boolean harpoonHit(Player p, Member m) {
        HookDuties d = duties();
        if (d == null || !d.rules().harpoons()) {
            return false;
        }
        long now = e.mgr.now();
        if (!d.harpoonReady(m.uuid, now)) {
            e.mgr.api().ui().actionBar(p, e.msg("boss.assist.harpoon.cooldown"));
            return true;
        }
        double gain = boost(d.rules().harpoonGauge());
        if (gain <= 0) {
            e.mgr.api().ui().actionBar(p, e.msg("boss.assist.harpoon.no_line"));
            return true;
        }
        credit(m, now, d.rules());
        Location at = e.bossRig.location();
        e.world.spawnParticle(Particle.SPLASH, at, 16, 0.6, 0.6, 0.6, 0.1);
        e.fx.bossHit(false);
        e.mgr.api()
                .ui()
                .actionBar(
                        p,
                        e.msg(
                                "boss.assist.harpoon.hit",
                                Placeholder.unparsed("gain", percent(gain))));
        return true;
    }

    // ------------------------------------------------------------------ Pull (captain)

    private boolean helmReady(long now) {
        UUID h = e.stations.helm();
        Member m = h == null ? null : e.members.get(h);
        return m != null
                && m.present()
                && !m.fallen(now)
                && m.session == null
                && Bukkit.getPlayer(m.uuid) != null;
    }

    private void startPull(long now, HookDuties.Rules r) {
        Qte.Key side = e.random.nextBoolean() ? Qte.Key.LEFT : Qte.Key.RIGHT;
        int window = r.pullWindowTicks() + (e.latencySlow ? e.bb.latencyExtraTicks() : 0);
        pull = new Pull(side, now + window);
        UUID helm = e.stations.helm();
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !m.present() || m.session != null) {
                continue;
            }
            if (m.uuid.equals(helm)
                    && e.fx.prompts.show(p, FxBus.P_PULL, PatternTelegraphs.keyArg(side), window)) {
                continue;
            }
            if (m.uuid.equals(helm)) {
                e.mgr.api()
                        .ui()
                        .title(
                                p,
                                e.msg("boss.assist.pull.title"),
                                EncounterHud.subtitle(e.msg("boss.assist.pull." + side.key())),
                                Duration.ZERO,
                                Duration.ofMillis(window * 50L),
                                Duration.ofMillis(100));
            } else {
                e.mgr.api().ui().actionBar(p, e.msg("boss.assist.pull.warn"));
            }
        }
        e.world.playSound(e.bossRig.location(), Sound.ENTITY_GENERIC_SPLASH, 1.5f, 0.6f);
    }

    private void updatePull(long now, HookDuties.Rules r) {
        Pull open = pull;
        if (open == null) {
            return;
        }
        if (now >= open.end()) {
            pull = null;
            pullMissed(r);
            return;
        }
        if (now % 2 == 0) {
            wake(open.side());
        }
    }

    /** Wake on the side the boss pulls toward (seen from the deck facing the boss). */
    private void wake(Qte.Key side) {
        Location boss = e.bossRig.location();
        Location deck = e.deckSpawn();
        Vector f = boss.toVector().subtract(deck.toVector()).setY(0);
        if (f.lengthSquared() < 1e-6) {
            return;
        }
        f.normalize();
        Vector left = new Vector(f.getZ(), 0, -f.getX());
        Vector dir = side == Qte.Key.LEFT ? left : left.multiply(-1);
        for (int i = 1; i <= 4; i++) {
            Location at = boss.clone().add(dir.clone().multiply(i * 1.2));
            at.setY(deck.getY() - 0.1);
            for (Player p : e.viewers()) {
                p.spawnParticle(Particle.SPLASH, at, 6, 0.3, 0.1, 0.3, 0.1);
                p.spawnParticle(Particle.CLOUD, at, 1, 0.2, 0.05, 0.2, 0.01);
            }
        }
    }

    /** Input from the player at the helm (A/D): the same side as the pull follows it. */
    void steer(Player p, Member m, Set<Qte.Key> pressed) {
        Pull open = pull;
        HookDuties d = duties;
        if (open == null || d == null || !m.uuid.equals(e.stations.helm())) {
            return;
        }
        Qte.Key side = open.side();
        Qte.Key other = side.inverted();
        if (!pressed.contains(side) && !pressed.contains(other)) {
            return;
        }
        Interaction w = e.stations.wheel();
        if (w != null && BossItems.loc(w).distanceSquared(BossItems.loc(p)) > 16) {
            e.send(m.uuid, "boss.wheel.too_far");
            return;
        }
        pull = null;
        e.fx.prompts.judge(m.uuid, FxBus.P_PULL, pressed.contains(side));
        if (pressed.contains(side)) {
            HookDuties.Rules r = d.rules();
            for (TensionSession s : holdingSessions()) {
                s.addTension(-r.pullRelief());
            }
            m.evasion += 1;
            m.activity(e.mgr.now());
            e.worldBoss.activity(m.uuid, e.mgr.now());
            double gain = boost(r.pullGauge());
            e.hud.broadcastBar(
                    "boss.assist.pull.ok",
                    Placeholder.unparsed("player", m.name),
                    Placeholder.unparsed("gain", percent(gain)));
        } else {
            e.mgr.api().ui().actionBar(p, e.msg("boss.assist.pull.wrong"));
            pullMissed(d.rules());
        }
    }

    private void pullMissed(HookDuties.Rules r) {
        for (TensionSession s : holdingSessions()) {
            s.addTension(r.pullJolt());
        }
        e.fx.shake(0.25);
        e.hud.broadcastBar("boss.assist.pull.missed");
    }

    private List<TensionSession> holdingSessions() {
        List<TensionSession> out = new ArrayList<>();
        for (Member m : e.members.values()) {
            TensionSession s = m.session;
            if (s != null && s.isActive() && !s.paused()) {
                out.add(s);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ Hints

    /**
     * Hook-phase role hints for members without a line (the counter phase has its own in {@link
     * EncounterHud}). An open snag or pull, or a pattern warning, takes the action bar instead.
     */
    private void hints(long now) {
        if (e.patterns.telegraphing() || pull != null) {
            return;
        }
        Snag first = snags.isEmpty() ? null : snags.values().iterator().next();
        UUID helm = e.stations.helm();
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !m.present() || m.session != null || m.fallen(now)) {
                continue;
            }
            Component c;
            if (first != null) {
                c = snagMessage(first, now);
            } else {
                String key =
                        switch (m.role) {
                            case HARPOONER -> "boss.assist.hint.harpooner";
                            case CAPTAIN ->
                                    m.uuid.equals(helm)
                                            ? "boss.assist.hint.captain_helm"
                                            : "boss.assist.hint.captain";
                            case MECHANIC -> "boss.assist.hint.mechanic";
                            case QUARTERMASTER -> "boss.assist.hint.quartermaster";
                            case ANCHOR -> "boss.hint.anchor";
                        };
                c =
                        e.msg(
                                key,
                                Placeholder.unparsed("hull", String.valueOf(e.fight.hull())),
                                Placeholder.unparsed("max", String.valueOf(e.fight.hullMax())));
            }
            e.mgr.api().ui().actionBar(p, c);
        }
    }

    // ------------------------------------------------------------------ Shared

    /** Adds hook gauge and applies a resulting transition (hooked → counter). */
    private double boost(double amount) {
        List<Fight.Transition> out = new ArrayList<>();
        double gain = e.fight.assistHook(amount, out);
        e.handle(out);
        return gain;
    }

    /** Helping counts as line-hold time for the contribution score. */
    private void credit(Member m, long now, HookDuties.Rules r) {
        m.tensionTicks += r.creditTicks();
        m.activity(now);
        e.worldBoss.activity(m.uuid, now);
    }

    /** Mud prompt on the shader HUD, or the subtitle without it (argument: FxBus.P_SNAG). */
    private void subtitle(Player p, Component text, long ticks, int snag) {
        if (e.fx.prompts.show(p, FxBus.P_SNAG, snag, ticks)) {
            return;
        }
        e.mgr.api()
                .ui()
                .title(
                        p,
                        Component.empty(),
                        EncounterHud.subtitle(text),
                        Duration.ZERO,
                        Duration.ofMillis(Math.max(20, ticks) * 50L),
                        Duration.ofMillis(100));
    }

    private Component snagMessage(Snag s, long now) {
        long seconds = Math.max(1, (s.end - now + 19) / 20);
        return e.msg(
                "boss.assist.snag.thrown",
                Placeholder.unparsed("player", s.anchorName),
                Placeholder.unparsed("seconds", String.valueOf(seconds)));
    }

    private static String percent(double gain) {
        return String.valueOf(Math.round(gain * 100));
    }

    /** Removes every snag and the open pull (phase change, encounter end). */
    void clear() {
        for (Snag s : List.copyOf(snags.values())) {
            remove(s);
        }
        pull = null;
    }
}

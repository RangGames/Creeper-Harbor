package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.ArrayList;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.logic.CatfishHunt.Beat;
import wiki.creeper.harbor.boss.logic.CatfishHunt.Pose;
import wiki.creeper.harbor.boss.logic.CatfishHunt;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.boss.logic.Qte;
import wiki.creeper.harbor.boss.logic.TugOfWar;

/** The raft hunt. All state belongs to this encounter, including the timing of the current cast. */
final class SwampCatfish {
    private final Encounter e;
    private long swimTicks;
    private long start;
    private long end;
    private long lastStun = -1;
    private long leap = -100;
    private long tugLeap = -100;
    private boolean dive;
    private boolean missed;
    private int side = 1;
    private boolean angry;
    private boolean charging;
    private boolean taught;
    private boolean perfectShot;

    SwampCatfish(Encounter e) {
        this.e = e;
    }

    boolean enabled() {
        return e.def.id().id().path().equals("boss/swamp_catfish");
    }

    void prepare(Telegraph t) {
        start = t.start;
        end = t.end;
        angry = e.patterns.stages.enraged();
        dive = t.pattern.id().equals("swamp_dive");
        charging = t.chargeSide != null;
        side = charging ? (t.chargeSide == Qte.Key.LEFT ? -1 : 1) : -side;
        missed = false;
        perfectShot = false;
        sound(Sound.ENTITY_FISHING_BOBBER_SPLASH, .65f);
    }

    void clear() {
        end = 0;
    }

    private boolean holding(Member m) {
        var line = m.session;
        return line != null && line.isActive() && !line.paused();
    }

    private Beat beat(long now) {
        return CatfishHunt.beat(end - now, angry);
    }

    /** One timed head shot per cast; the regular pattern interrupt still counts this hit. */
    boolean headShot(long now) {
        if (!enabled()
                || dive
                || perfectShot
                || beat(now) != Beat.PERFECT
                || e.fight.state() != EncounterState.COUNTER) return false;
        perfectShot = true;
        sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.6f);
        return true;
    }

    void yank(Member m, long now) {
        if (!enabled()
                || dive
                || missed
                || !m.present()
                || m.fallen(now)
                || !holding(m)
                || e.fight.state() != EncounterState.COUNTER
                || e.stagger.groggy()) return;
        Beat b = beat(now);
        if (b == Beat.CLOSED) return;
        if (b == Beat.WAIT) {
            missed = true;
            sound(Sound.BLOCK_NOTE_BLOCK_BASS, .75f);
            cue(m, "너무 빨라요 · 다음엔 초록 신호에!", NamedTextColor.RED, 24);
            return;
        }
        boolean perfect = b == Beat.PERFECT;
        e.stagger.mechanicGroggy(now, perfect ? 70 : 45, "boss.mechanic.dragged_out", m);
        var out = new ArrayList<Fight.Transition>();
        double dealt = e.fight.damage(e.fight.maxHp() * (perfect ? .065 : .035), out);
        m.damage += dealt;
        e.fx.hud.hit(m.uuid, dealt);
        e.anchors.mirror();
        splash(true);
        sound(Sound.ENTITY_FISHING_BOBBER_RETRIEVE, perfect ? 1.6f : 1f);
        for (Player p : e.onlinePlayers()) {
            show(
                    p,
                    (perfect ? "완벽한 챔질!" : "끌어냈다!") + "  −" + Math.round(dealt),
                    NamedTextColor.GOLD,
                    18);
        }
        e.handle(out);
    }

    void tick(long now) {
        if (e.fight.state() == EncounterState.HOOK) {
            if (!taught) {
                taught = true;
                for (Member m : e.members.values()) {
                    cue(
                            m,
                            m.session != null ? "Shift를 끊어 눌러 초록 칸 유지" : "작살로 메기의 머리를 맞히세요",
                            NamedTextColor.AQUA,
                            65);
                }
            }
        } else if (e.fight.state() != EncounterState.COUNTER) return;
        if (e.stagger.groggy()) {
            if (lastStun != e.stagger.groggyUntil()) {
                lastStun = e.stagger.groggyUntil();
                leap = now;
            }
            long age = now - leap;
            if (age == 18 && lastStun - now > 10) {
                for (Member m : e.members.values()) {
                    cue(
                            m,
                            holding(m) ? "초록 칸 유지 · 줄 피해 3배" : "지금 머리에 작살!",
                            NamedTextColor.GOLD,
                            (int) (lastStun - now));
                }
            }
            if (age == 30) splash(true);
            move(
                    now,
                    new Pose(
                            side * 3.5,
                            1.4 + 2.2 * Math.sin(Math.PI * Math.clamp((age - 10) / 20.0, 0, 1)),
                            10.5));
            return;
        }
        if (now == end && !dive) splash(true);
        if (now < end) {
            long left = end - now;
            if (now == start || left == CatfishHunt.window(angry) || left == 6) signal(now);
            double u = (double) (now - start) / (end - start);
            move(now, dive ? new Pose(0, 0, 12) : CatfishHunt.rush(u, side));
            return;
        }
        move(now, CatfishHunt.swim(swimTicks++, e.patterns.stages.enraged()));
    }

    private void signal(long now) {
        Beat b = beat(now);
        if (!dive && !missed && b != Beat.WAIT)
            sound(Sound.BLOCK_NOTE_BLOCK_PLING, b == Beat.PERFECT ? 1.8f : 1.2f);
        for (Member m : e.members.values()) {
            if (charging && m.uuid.equals(e.stations.helm())) continue;
            if (!holding(m)) {
                if (now == start)
                    cue(
                            m,
                            dive ? "잠수!  뗏목 중앙으로" : "바닥을 피해 머리를 노리세요",
                            NamedTextColor.YELLOW,
                            (int) (end - now));
                if (!dive && b == Beat.STRIKE)
                    cue(m, "머리에 작살!  마지막 순간은 치명타", NamedTextColor.GREEN, (int) (end - now));
            } else if (dive) {
                if (now == start)
                    cue(m, "잠수!  Shift로 초록 칸 유지", NamedTextColor.AQUA, (int) (end - now));
            } else if (!missed) {
                switch (b) {
                    case WAIT ->
                            cue(m, "다가온다…  초록 신호를 기다리세요", NamedTextColor.YELLOW, (int) (end - now));
                    case STRIKE ->
                            cue(m, "지금!  [Space] 챔질", NamedTextColor.GREEN, (int) (end - now));
                    case PERFECT -> cue(m, "★  [Space] 챔질!", NamedTextColor.GOLD, 6);
                    default -> {}
                }
            }
        }
    }

    void tug(long now, TugOfWar t, boolean jumping) {
        if (!enabled()) return;
        if (jumping) {
            tugLeap = now;
            splash(true);
        }
        Pose target = CatfishHunt.tug(t.marker(), t.side(), t.mood() == TugOfWar.Mood.PULL, now);
        double arc = Math.sin(Math.PI * Math.clamp((now - tugLeap) / 20.0, 0, 1));
        move(now, new Pose(target.x(), target.height() + arc * 2.7, target.depth()));
        if (now - tugLeap == 20) splash(true);
    }

    private void move(long now, Pose target) {
        var r = e.bossRig.instance();
        if (now % 2 != 0 || r == null || !r.isValid() || e.fx.feedback.holding()) return;
        Location pos = r.location();
        Location home = e.bossLocation();
        Location goal = home.clone().add(target.x(), target.height(), 12 - target.depth());
        var delta = goal.toVector().subtract(pos.toVector());
        double distance = delta.length();
        delta.multiply(Math.min(.38, 1.1 / Math.max(.01, distance)));
        Location next = pos.clone().add(delta);
        var face = e.deckSpawn().toVector().subtract(next.toVector());
        face.setX(face.getX() + delta.getX() * 14);
        float yaw = (float) Math.toDegrees(Math.atan2(-face.getX(), face.getZ()));
        r.moveTo(next, 2);
        float turn = (float) Math.IEEEremainder(yaw - r.yaw(), 360);
        r.setHeading(r.yaw() + Math.clamp(turn, -12f, 12f), (float) (-delta.getY() * 22));
        if (now % 4 == 0) splash(false);
    }

    private void splash(boolean big) {
        Location at = e.bossRig.location();
        at.setY(e.bossLocation().getY() + .6);
        for (Player p : e.onlinePlayers()) {
            p.spawnParticle(
                    Particle.SPLASH, at, big ? 50 : 5, big ? 1.4 : .5, .12, .5, big ? .32 : .04);
        }
        if (big) sound(Sound.ENTITY_GENERIC_SPLASH, .8f);
    }

    private void sound(Sound sound, float pitch) {
        Location at = e.bossRig.location();
        for (Player p : e.onlinePlayers()) p.playSound(at, sound, 1.3f, pitch);
    }

    private void cue(Member m, String text, NamedTextColor color, int ticks) {
        Player p = org.bukkit.Bukkit.getPlayer(m.uuid);
        if (p != null && m.present()) show(p, text, color, ticks);
    }

    private void show(Player p, String text, NamedTextColor color, int ticks) {
        e.mgr.api()
                .ui()
                .title(
                        p,
                        Component.empty(),
                        EncounterHud.subtitle(Component.text(text, color)),
                        Duration.ZERO,
                        Duration.ofMillis(ticks * 50L),
                        Duration.ofMillis(100));
    }
}

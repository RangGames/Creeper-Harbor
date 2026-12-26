package wiki.creeper.harbor.boss.encounter;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.logic.ContributionCalc;
import wiki.creeper.harbor.boss.logic.Qte;
import wiki.creeper.harbor.fishing.api.TensionSession;

/** Runtime state of one encounter participant (main thread only). */
final class Member {

    final UUID uuid;
    final String name;
    BossRole role;

    /** Whether the role was picked explicitly (preparation stage). */
    boolean chose;

    /** The leader may have a second prompt after choosing a role. */
    boolean choosingDifficulty;

    boolean difficultyChosen;

    boolean ready() {
        return chose && !choosingDifficulty;
    }

    /** Whether they took part from the start (fastest record candidate condition). */
    final boolean fromStart;

    final java.util.Set<String> observed = new java.util.LinkedHashSet<>();
    int savedCrew;
    int braces;
    int countersLanded;
    int poolsCleared;
    int repairsMade;

    // Raw contribution data
    double damage;
    long tensionTicks;
    double repair;
    double evasion;
    long activeTicks;
    long lastActivity = Long.MIN_VALUE / 2;

    /**
     * Connection IP seen on entry (for same-IP multi-account checks; kept even if the player leaves
     * before the kill).
     */
    @Nullable String ip;

    /** Came in with a remembered or party role (kept by fillAnchors like a choice). */
    boolean preset;

    // State
    /** Tick when being outside the arena or disconnected started (−1 if present). */
    long absentSince = -1;

    /** Released the slot and left the encounter (contribution is kept). */
    boolean dropped;

    /** A real death bypassed lethal damage interception. Restore only this encounter's deaths. */
    boolean awaitingRespawn;

    /**
     * Tick a knocked-down player gets up by themselves (−1 if standing; proposed: telegraph cores
     * and falls into the water knock down, a crewmate picks them up sooner).
     */
    long fallenUntil = -1;

    /** Ticks a crewmate has held Shift next to this downed player. */
    int rescueTicks;

    /** Times knocked down this fight (clear rank). */
    int downs;

    /** Tick the role action cools down (gun, lure, broadside; proposed). */
    long actionReadyAt;

    /** Tick when the control reversal debuff ends. */
    long invertedUntil = -1;

    long lastStab = Long.MIN_VALUE / 2;
    Qte.InputState input = Qte.InputState.NONE;

    // Anchor
    @Nullable TensionSession session;

    /** Got the anchor guide this fight (later re-hooks only show an action bar). */
    boolean anchorGuided;

    /** Closing intentionally (so onEnd is not treated as a line snap). */
    boolean closingSession;

    long reopenAt = -1;

    Qte.@Nullable Track track;
    @Nullable BossBar bar;

    Member(UUID uuid, String name, BossRole role, boolean fromStart) {
        this.uuid = uuid;
        this.name = name;
        this.role = role;
        this.fromStart = fromStart;
    }

    /** Remembers the connection IP (keeps the previous value if unknown). */
    void rememberIp(Player p) {
        InetSocketAddress addr = p.getAddress();
        InetAddress host = addr == null ? null : addr.getAddress();
        if (host != null) {
            ip = host.getHostAddress();
        }
    }

    boolean present() {
        return absentSince < 0 && !dropped && !awaitingRespawn;
    }

    boolean fallen(long now) {
        return fallenUntil >= 0 && now < fallenUntil;
    }

    boolean canAct(long now) {
        return present() && !fallen(now);
    }

    void activity(long now) {
        lastActivity = now;
    }

    ContributionCalc.Stats stats() {
        return new ContributionCalc.Stats(
                uuid, damage, tensionTicks / 20.0, repair, evasion, activeTicks);
    }
}

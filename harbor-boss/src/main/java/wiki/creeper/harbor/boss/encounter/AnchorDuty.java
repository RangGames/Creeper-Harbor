package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.content.BossDef;

/** Matches the fishing engine's rod-in-hand rule. No inventory contents are moved or created. */
public final class AnchorDuty {

    private final Encounter e;
    private long missingSince = -1;
    private long idleSince = -1;

    AnchorDuty(Encounter e) {
        this.e = e;
    }

    /** Dungeon rooms, field bosses and raids share HOOK. The raft hunt skips HOOK entirely. */
    public static boolean requiresRod(BossDef def) {
        return !def.isWorld() && !def.id().id().path().equals("boss/swamp_catfish");
    }

    public static boolean hasRod(Player player) {
        return rod(player) != Rod.NONE;
    }

    /** A single line can complete HOOK, including a raid with two recommended anchors. */
    public static boolean hasRod(Iterable<? extends Player> party) {
        for (Player player : party) {
            if (player.isOnline() && !player.isDead() && hasRod(player)) return true;
        }
        return false;
    }

    enum Rod {
        HELD,
        STORED,
        NONE
    }

    private static Rod rod(Player p) {
        var inv = p.getInventory();
        if (inv.getItemInMainHand().getType() == Material.FISHING_ROD) return Rod.HELD;
        return inv.getItemInOffHand().getType() == Material.FISHING_ROD
                        || inv.contains(Material.FISHING_ROD)
                ? Rod.STORED
                : Rod.NONE;
    }

    record Candidate(Member member, Rod rod) {}

    private List<Candidate> crew() {
        List<Candidate> crew = new ArrayList<>();
        for (Member m : e.members.values()) {
            if (!m.present()) continue;
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !p.isOnline() || p.isDead()) continue;
            crew.add(new Candidate(m, rod(p)));
        }
        return crew;
    }

    /** Stable order within each priority. Preserve valid volunteers and remembered roles. */
    static List<Member> lineup(List<Candidate> crew, int requested) {
        List<Member> selected = new ArrayList<>();
        List<Candidate> others = new ArrayList<>();
        for (Candidate c : crew) {
            if (c.rod() == Rod.NONE) continue;
            if (c.member().role == BossRole.ANCHOR) selected.add(c.member());
            else others.add(c);
        }
        others.sort(
                Comparator.comparing(Candidate::rod)
                        .thenComparing(c -> c.member().chose || c.member().preset));
        for (Candidate c : others) {
            if (selected.size() >= Math.max(1, requested)) break;
            selected.add(c.member());
        }
        return selected;
    }

    /** Check again after preparation, before consuming the summoner's bait. */
    boolean prepare() {
        if (!requiresRod(e.def)) return true;
        List<Candidate> crew = crew();
        List<Member> selected = lineup(crew, e.bb.anchorsMin(e.def.type()));
        if (selected.isEmpty()) return false;
        for (Member m : selected) {
            if (m.role != BossRole.ANCHOR) {
                assign(m, unarmed(crew), false, e.mgr.now());
            }
        }
        for (Candidate c : crew) {
            if (c.rod() == Rod.NONE && c.member().role == BossRole.ANCHOR) {
                changeRole(c.member(), BossRole.HARPOONER);
            }
        }
        return true;
    }

    private static @Nullable Member unarmed(List<Candidate> crew) {
        for (Candidate c : crew) {
            if (c.rod() == Rod.NONE && c.member().role == BossRole.ANCHOR) return c.member();
        }
        return null;
    }

    private void changeRole(Member m, BossRole role) {
        e.anchors.close(m);
        m.role = role;
        e.send(
                m.uuid,
                "boss.anchor.reassigned",
                Placeholder.component("role", e.msg("boss.role." + role.key())));
    }

    private void assign(Member m, @Nullable Member displaced, boolean handover, long now) {
        if (displaced != null) changeRole(displaced, m.role);
        m.role = BossRole.ANCHOR;
        if (!handover) {
            e.send(m.uuid, "boss.prepare.assigned_anchor");
            return;
        }
        e.anchorGraceUntil = now + e.bb.anchorGraceTicks();
        m.reopenAt = e.anchorGraceUntil;
        e.broadcast("boss.anchor.handover", Placeholder.unparsed("player", m.name));
    }

    /** Called after presence updates, including returns after the entire crew was absent. */
    void check(long now) {
        EncounterState state = e.fight.state();
        if (!requiresRod(e.def)
                || (state != EncounterState.HOOK && state != EncounterState.COUNTER)) return;
        List<Candidate> crew = crew();
        if (crew.isEmpty()) {
            // The normal all-absent timer owns the empty arena.
            missingSince = idleSince = -1;
            return;
        }
        for (Candidate c : crew) {
            Member m = c.member();
            if (m.role != BossRole.ANCHOR) continue;
            if (c.rod() == Rod.NONE) {
                if (m.session != null) e.anchors.close(m);
            } else if (m.canAct(now) && m.session == null && m.reopenAt < 0) {
                m.reopenAt = now;
            }
        }
        boolean equipped = crew.stream().anyMatch(c -> c.rod() != Rod.NONE);
        if (!equipped && state == EncounterState.HOOK) {
            idleSince = -1;
            if (missingSince < 0) {
                missingSince = now;
                e.broadcast(
                        "boss.anchor.missing",
                        Placeholder.unparsed(
                                "seconds", String.valueOf((e.bb.slotHoldTicks() + 19) / 20)));
            } else if (now - missingSince >= e.bb.slotHoldTicks()) {
                e.broadcast("boss.anchor.missing_end");
                e.handle(e.fight.end(EncounterState.FAILED, "no_rod"));
            }
            return;
        }
        missingSince = -1;
        Member waiting = null;
        for (Candidate c : crew) {
            if (c.member().role != BossRole.ANCHOR || c.rod() == Rod.NONE) continue;
            if (c.rod() == Rod.HELD || state == EncounterState.COUNTER || !c.member().canAct(now)) {
                idleSince = -1;
                return;
            }
            waiting = c.member();
        }
        if (waiting != null) {
            // Switching briefly to a harpoon or a repair kit must not steal someone's role.
            if (idleSince < 0) idleSince = now;
            if (now - idleSince < e.bb.anchorGraceTicks()) return;
        }
        Member next = substitute(crew, now, waiting != null);
        if (next != null) {
            assign(next, waiting != null ? waiting : unarmed(crew), true, now);
            idleSince = -1;
        }
    }

    static @Nullable Member substitute(List<Candidate> crew, long now, boolean heldOnly) {
        Member stored = null;
        for (Candidate c : crew) {
            Member m = c.member();
            if (m.role == BossRole.ANCHOR || !m.canAct(now)) continue;
            if (c.rod() == Rod.HELD) return m;
            if (!heldOnly && stored == null && c.rod() == Rod.STORED) stored = m;
        }
        return stored;
    }
}

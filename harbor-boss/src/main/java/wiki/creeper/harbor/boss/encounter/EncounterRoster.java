package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.logic.FxBus;
import wiki.creeper.harbor.boss.logic.Qte;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.api.WorldBorderService;

/**
 * Participant presence and roles: role selection and anchor filling during preparation, entry
 * display, absence, anchor swaps and slot release, rejoin and falling into water. Main thread only.
 */
final class EncounterRoster {

    private final Encounter e;

    EncounterRoster(Encounter e) {
        this.e = e;
    }

    // ------------------------------------------------------------------ Roles

    void askRole(Player p) {
        if (e.catfish.enabled()) {
            UUID id = p.getUniqueId();
            if (id.equals(e.leader)
                    && !e.def.story()
                    && e.mgr.api().flags().hasPlayer(id, "boss_clear/swamp_catfish")) askHard(id);
            else e.member(id).ifPresent(member -> member.chose = true);
            return;
        }
        List<Dialogs.Choice> choices = new ArrayList<>();
        for (BossRole r : BossRole.values()) {
            choices.add(
                    new Dialogs.Choice(
                            e.msg("boss.role." + r.key()), e.msg("boss.role.desc." + r.key())));
        }
        UUID uuid = p.getUniqueId();
        e.mgr.api()
                .dialogs()
                .choose(
                        p,
                        e.msg("boss.prepare.title", Placeholder.component("boss", e.bossName())),
                        List.of(e.msg("boss.prepare.body")),
                        choices,
                        3,
                        idx -> {
                            chooseRole(uuid, List.of(BossRole.values()).get(Math.clamp(idx, 0, 4)));
                            askHard(uuid);
                        });
    }

    /**
     * Hard mode (proposed): the leader of a party that already cleared this boss picks the
     * difficulty after their role.
     */
    private void askHard(UUID uuid) {
        Player p = Bukkit.getPlayer(uuid);
        if (p == null
                || !uuid.equals(e.leader)
                || e.def.isWorld()
                || e.def.story()
                || e.fight.state() != EncounterState.PREPARING
                || !e.mgr.api().flags().hasPlayer(uuid, "boss_clear/" + e.def.id().id().name())) {
            return;
        }
        e.mgr.api()
                .dialogs()
                .choose(
                        p,
                        e.msg("boss.hard.title", Placeholder.component("boss", e.bossName())),
                        List.of(e.msg("boss.hard.body")),
                        List.of(
                                new Dialogs.Choice(
                                        e.msg("boss.hard.normal"), e.msg("boss.hard.normal_desc")),
                                new Dialogs.Choice(
                                        e.msg("boss.hard.hard"), e.msg("boss.hard.hard_desc"))),
                        2,
                        idx -> {
                            if (e.fight.state() != EncounterState.PREPARING || e.launching) {
                                return;
                            }
                            e.hard = idx == 1;
                            if (e.catfish.enabled())
                                e.member(uuid).ifPresent(member -> member.chose = true);
                            e.broadcast(e.hard ? "boss.hard.on" : "boss.hard.off");
                        });
    }

    /** Role selection during preparation (Dialog or /boss role). */
    boolean chooseRole(UUID player, BossRole role) {
        if (e.catfish.enabled()) return false;
        Member m = e.members.get(player);
        if (m == null || e.fight.state() != EncounterState.PREPARING || e.launching) {
            return false;
        }
        m.role = role;
        m.chose = true;
        e.mgr.rememberRole(player, role);
        e.broadcast(
                "boss.prepare.chose",
                Placeholder.unparsed("player", m.name),
                Placeholder.component("role", e.msg("boss.role." + role.key())));
        return true;
    }

    boolean allChose() {
        for (Member m : e.members.values()) {
            if (m.present() && !m.chose) {
                return false;
            }
        }
        return true;
    }

    /**
     * Players who did not pick keep their recommended role; if anchors are short, players who did
     * not pick are switched to anchor first.
     */
    void fillAnchors() {
        int need = e.def.isWorld() ? 0 : e.bb.anchorsMin(e.def.type());
        int have = 0;
        for (Member m : e.members.values()) {
            if (m.role == BossRole.ANCHOR && m.present()) {
                have++;
            }
        }
        for (int pass = 0; pass < 2 && have < need; pass++) {
            for (Member m : e.members.values()) {
                if (have >= need) {
                    break;
                }
                boolean candidate = pass == 0 ? !m.chose && !m.preset : true;
                if (candidate && m.role != BossRole.ANCHOR && m.present()) {
                    m.role = BossRole.ANCHOR;
                    have++;
                    e.send(m.uuid, "boss.prepare.assigned_anchor");
                }
            }
        }
    }

    // ------------------------------------------------------------------ Entry and exit display

    /** Prepares a player entering the arena (boundary, boss bar, display). */
    void enter(Player p, Member m, boolean teleport) {
        m.rememberIp(p);
        if (teleport && !e.def.isWorld()) {
            Location landing = e.ground.landing();
            if (e.catfish.enabled()) {
                // The deck has just loaded this chunk. Complete entry before the camera starts.
                if (p.isInsideVehicle()) p.leaveVehicle();
                var _ = p.teleport(landing);
            } else BossItems.teleport(p, landing);
        }
        if (!e.def.isWorld()) {
            e.mgr.api()
                    .worldBorders()
                    .request(
                            p,
                            WorldBorderService.Priority.BOSS_ARENA,
                            new WorldBorderService.Border(e.center, e.radius * 2, 2));
        }
        BossBar bar = m.bar;
        if (bar == null) {
            bar = BossBar.bossBar(e.bossName(), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
            m.bar = bar;
        }
        p.showBossBar(bar);
        RigInstance r = e.bossRig.instance();
        if (r != null && !r.isPublic()) {
            r.addViewer(p);
        }
        e.stations.show(p);
        if (e.catfish.enabled()) {
            e.ship.showRaft(p);
            e.catfish.show(p);
        }
        e.patterns.show(p);
    }

    void leaveVisuals(Player p, Member m) {
        e.mgr.api().worldBorders().clear(p, WorldBorderService.Priority.BOSS_ARENA);
        BossBar bar = m.bar;
        if (bar != null) {
            p.hideBossBar(bar);
        }
        RigInstance r = e.bossRig.instance();
        if (r != null && !r.isPublic()) {
            r.removeViewer(p);
        }
        p.clearTitle();
    }

    // ------------------------------------------------------------------ Absence

    /** Every 10 ticks: inside the arena and online, slot hold time, anchor swaps. */
    void updatePresence(long now) {
        boolean slow = false;
        for (Member m : e.members.values()) {
            if (m.dropped) {
                continue;
            }
            Player p = Bukkit.getPlayer(m.uuid);
            // A player watching a camera shot stays where their stand-in is
            boolean watching = e.camera.watching(m.uuid);
            boolean here = p != null && p.isOnline() && (watching || e.inArena(BossItems.loc(p)));
            if (p != null && p.getPing() >= e.bb.latencyPingMs()) {
                slow = true;
            }
            if (here) {
                if (m.absentSince >= 0) {
                    m.absentSince = -1;
                    // Leaving closed this anchor's line (onAbsent): hook it again on return
                    if (m.role == BossRole.ANCHOR && m.session == null && m.reopenAt < 0) {
                        m.reopenAt = now + 20;
                    }
                }
                if (p != null && !e.def.isWorld() && e.fight.state().fighting()) {
                    if (!watching && !m.fallen(now) && e.ground.fallen(p)) {
                        fall(m, p);
                    }
                }
                continue;
            }
            if (m.absentSince < 0) {
                m.absentSince = now;
                onAbsent(m, now);
            } else if (now - m.absentSince >= e.bb.slotHoldTicks()) {
                drop(m);
            }
        }
        e.latencySlow = slow;
    }

    /** Player left their spot: if an anchor, hand over to the next candidate (5s grace). */
    private void onAbsent(Member m, long now) {
        if (e.catfish.enabled()) e.catfish.crewHud.clear();
        if (m.role != BossRole.ANCHOR) {
            return;
        }
        e.anchors.close(m);
        if (e.def.isWorld()) {
            return;
        }
        boolean otherAnchor =
                e.members.values().stream()
                        .anyMatch(o -> o != m && o.present() && o.role == BossRole.ANCHOR);
        if (otherAnchor) {
            return;
        }
        for (Member c : e.members.values()) {
            if (c != m && c.present() && c.role != BossRole.ANCHOR) {
                c.role = BossRole.ANCHOR;
                e.anchorGraceUntil = now + e.bb.anchorGraceTicks();
                c.reopenAt = e.anchorGraceUntil;
                e.broadcast("boss.anchor.handover", Placeholder.unparsed("player", c.name));
                return;
            }
        }
        e.broadcast("boss.anchor.none");
    }

    /** Releases the slot (contribution is kept). */
    void drop(Member m) {
        if (m.dropped) {
            return;
        }
        m.dropped = true;
        e.anchors.close(m);
        Player p = Bukkit.getPlayer(m.uuid);
        if (p != null) {
            leaveVisuals(p, m);
        }
        e.mgr.unbind(m.uuid, e);
    }

    // --------------------------------------------------------- Leaving, rejoin, falling into water

    /** Rejoin (within the slot hold time). field encounters send the player back to the deck. */
    void rejoin(Player p) {
        Member m = e.members.get(p.getUniqueId());
        if (m == null || m.dropped) {
            return;
        }
        m.absentSince = -1;
        m.input = Qte.InputState.NONE;
        enter(p, m, true);
        e.send(m.uuid, "boss.rejoin");
        if (m.role == BossRole.ANCHOR) {
            m.reopenAt = e.mgr.now() + 20;
        }
    }

    void quit(Player p) {
        Member m = e.members.get(p.getUniqueId());
        if (m == null || m.dropped) {
            return;
        }
        if (m.absentSince < 0) {
            m.absentSince = e.mgr.now();
            onAbsent(m, e.mgr.now());
        }
    }

    /**
     * 'Falling into the water' instead of dying in the arena (items kept, back on deck after 5s).
     */
    void fall(Member m, Player p) {
        var bb = e.bb;
        long now = e.mgr.now();
        if (m.fallen(now)) {
            return;
        }
        if (!e.def.isWorld()) {
            // Party arenas (proposed): back on the deck at once, lying down until picked up
            BossItems.teleport(p, e.ground.landing());
            p.setFallDistance(0);
            e.downs.knockDown(m, p);
            Qte.Track track = m.track;
            if (track != null) {
                track.setExcluded(true);
            }
            return;
        }
        m.fallenUntil = now + bb.fallTicks();
        p.setHealth(Math.max(1.0, p.getHealth()));
        p.setFireTicks(0);
        p.addPotionEffect(
                new PotionEffect(
                        PotionEffectType.BLINDNESS, bb.fallTicks(), 0, false, false, false));
        if (!e.fx.prompts.show(p, FxBus.P_FALL, 0, bb.fallTicks())) {
            fallTitle(p);
        }
        Qte.Track track = m.track;
        if (track != null) {
            track.setExcluded(true);
        }
    }

    private void fallTitle(Player p) {
        var bb = e.bb;
        e.mgr.api()
                .ui()
                .title(
                        p,
                        e.msg("boss.fall.title"),
                        EncounterHud.subtitle(
                                e.msg(
                                        "boss.fall.subtitle",
                                        Placeholder.unparsed(
                                                "seconds", String.valueOf(bb.fallTicks() / 20)))),
                        Duration.ZERO,
                        Duration.ofMillis(bb.fallTicks() * 50L),
                        Duration.ofMillis(200));
    }

    /** The party at the start (constructor): members with their remembered or recommended role. */
    void seed(List<Player> players, java.util.Map<UUID, BossRole> presetRoles) {
        for (Player p : players) {
            BossRole preset = presetRoles.get(p.getUniqueId());
            BossRole role =
                    preset != null
                            ? preset
                            : BossRole.recommended(e.mgr.api().players().get(p).jobLine());
            if (e.catfish.enabled()) role = BossRole.HARPOONER;
            Member m = new Member(p.getUniqueId(), p.getName(), role, true);
            // A remembered or party role is only the default: the Dialog still asks. Counting it
            // as chosen launched at once when everyone had one, skipping the Dialog
            m.preset = preset != null;
            m.rememberIp(p);
            e.members.put(p.getUniqueId(), m);
        }
    }

    /** Who sees markers and the rig (party members; world bosses: players within the radius). */
    List<Player> viewers() {
        if (!e.def.isWorld()) {
            return onlinePlayers();
        }
        List<Player> out = new ArrayList<>();
        double r2 = e.bb.worldRadius() * e.bb.worldRadius();
        for (Player p : e.world.getPlayers()) {
            if (BossItems.loc(p).distanceSquared(e.center) <= r2) {
                out.add(p);
            }
        }
        return out;
    }

    List<Player> onlinePlayers() {
        List<Player> out = new ArrayList<>();
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p != null && !m.dropped) {
                out.add(p);
            }
        }
        return out;
    }
}

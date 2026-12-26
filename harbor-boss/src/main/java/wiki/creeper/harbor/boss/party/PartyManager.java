package wiki.creeper.harbor.boss.party;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.core.api.PartyService;

/**
 * Parties (docs 20 0.1, 10.2). Parties are owned by Boss and registered with the ServicesManager as
 * the Core api {@link PartyService} implementation, used by Jobs capstones, banquet food and Core
 * party chat. Up to 10 members. Parties live only in server memory (on server moves they carry over
 * via the member list in the instance assignment request). Main thread only.
 *
 * <p>Network-wide parties (proposed, planning tab 18 7장 option A): every Boss server keeps a copy
 * of every party. A local change bumps the party's version and tells the {@link Replicator} ({@link
 * PartySync}), which publishes the whole party over Redis; other servers apply it with {@link
 * #applyRemote} when it is newer (higher version, ties broken by the writing server ID). Removed
 * parties leave a short-lived tombstone so late states cannot bring them back.
 *
 * <p>This class holds the party state and rules only (results are {@link PartyService.Result}). The
 * service registered with the ServicesManager is {@link PartyActions}, which wraps these changes
 * with the chat notices.
 */
public final class PartyManager implements PartyService {

    /** One invite. */
    public record Invite(UUID party, UUID from, long expiresAt) {
        /** Bind a recruitment button to the original invitation, even after a re-invite. */
        public String token() {
            return party + "_" + expiresAt;
        }
    }

    /** One member of a shared party, in join order (role = BossRole key, null if unset). */
    public record SharedMember(UUID player, @Nullable String role, @Nullable String name) {}

    /** A whole party as sent between servers. */
    public record Shared(
            UUID id, long version, String writer, UUID leader, List<SharedMember> members) {

        public Shared {
            members = List.copyOf(members);
        }
    }

    /** A removed party as sent between servers. */
    public record Removed(UUID id, long version, String writer) {}

    /** Receives local changes to send to the other servers. */
    public interface Replicator {
        /** The party changed or was removed (see {@link #shared}/{@link #removed}). */
        void changed(UUID party);

        void invited(UUID target, UUID party, UUID from, long expiresAt);
    }

    private record Tomb(long version, String writer, long at) {}

    /** How long tombstones of removed parties are kept (proposed value). */
    private static final long TOMB_MILLIS = 10 * 60_000L;

    /**
     * One party (mutable, internal). members are in join order = the basis for role selection
     * order.
     */
    private static final class Group {
        final UUID id;
        UUID leader;
        final LinkedHashMap<UUID, @Nullable BossRole> members = new LinkedHashMap<>();
        long version;
        String writer = "";

        Group(UUID id, UUID leader) {
            this.id = id;
            this.leader = leader;
            members.put(leader, null);
        }

        Party snapshot() {
            List<Member> list = new ArrayList<>();
            list.add(new Member(leader, Role.LEADER));
            members.forEach(
                    (uuid, role) -> {
                        if (!uuid.equals(leader)) {
                            list.add(
                                    new Member(
                                            uuid, role == null ? Role.MEMBER : role.partyRole()));
                        }
                    });
            return new Party(id, leader, list);
        }
    }

    private final Map<UUID, Group> byPlayer = new HashMap<>();
    private final Map<UUID, Group> byId = new HashMap<>();
    private final Map<UUID, Invite> invites = new HashMap<>();
    private final Map<UUID, Tomb> tombs = new HashMap<>();
    private final Predicate<UUID> busy;
    private String serverId = "";
    private @Nullable Replicator replicator;

    /**
     * @param busy players in a boss fight (party changes are not allowed meanwhile)
     */
    public PartyManager(Predicate<UUID> busy) {
        this.busy = busy;
    }

    /** Includes pending dungeon entries, so they cannot overlap a raid transfer. */
    public boolean busy(UUID player) {
        return busy.test(player);
    }

    /** A member can be in a fight even when the party leader is not. */
    private boolean locked(Group group) {
        return group.members.keySet().stream().anyMatch(busy);
    }

    /** Turns on network sharing (called once at startup by {@link PartySync}). */
    public void replicate(String serverId, Replicator replicator) {
        this.serverId = serverId;
        this.replicator = replicator;
    }

    // ------------------------------------------------------------------ PartyService

    @Override
    public Optional<Party> partyOf(UUID player) {
        Group g = byPlayer.get(player);
        return g == null ? Optional.empty() : Optional.of(g.snapshot());
    }

    // ------------------------------------------------------------------ Management

    @Override
    public Result create(UUID leader) {
        if (byPlayer.containsKey(leader)) {
            return Result.ALREADY_IN_PARTY;
        }
        if (busy.test(leader)) return Result.BUSY;
        invites.remove(leader);
        Group g = new Group(UUID.randomUUID(), leader);
        byPlayer.put(leader, g);
        byId.put(g.id, g);
        touch(g);
        return Result.OK;
    }

    /** Invite (creates a party first if there is none). */
    public Result invite(UUID leader, UUID target, long now, long ttlMillis) {
        if (leader.equals(target)) {
            return Result.SELF;
        }
        if (busy.test(leader) || busy.test(target)) return Result.BUSY;
        if (byPlayer.containsKey(target)) {
            return Result.TARGET_IN_PARTY;
        }
        if (inviter(target, now).isPresent()) return Result.INVITE_PENDING;
        Group g = byPlayer.get(leader);
        if (g == null) {
            create(leader);
            g = byPlayer.get(leader);
        }
        if (g == null) {
            return Result.NOT_IN_PARTY;
        }
        if (!g.leader.equals(leader)) {
            return Result.NOT_LEADER;
        }
        if (locked(g)) return Result.BUSY;
        if (g.members.size() >= MAX_MEMBERS) {
            return Result.FULL;
        }
        invites.put(target, new Invite(g.id, leader, now + ttlMillis));
        Replicator r = replicator;
        if (r != null) {
            r.invited(target, g.id, leader, now + ttlMillis);
        }
        return Result.OK;
    }

    /** Accepts a received invite. */
    public Result join(UUID player, long now) {
        if (byPlayer.containsKey(player)) {
            return Result.ALREADY_IN_PARTY;
        }
        if (inviter(player, now).isEmpty()) return Result.NO_INVITE;
        Invite invite = invites.get(player);
        if (invite == null) return Result.NO_INVITE;
        Group g = byId.get(invite.party());
        if (g == null || !g.leader.equals(invite.from())) return Result.NO_INVITE;
        if (busy.test(player) || locked(g)) {
            return Result.BUSY;
        }
        if (g.members.size() >= MAX_MEMBERS) {
            return Result.FULL;
        }
        invites.remove(player);
        g.members.put(player, null);
        byPlayer.put(player, g);
        if (g.members.size() == MAX_MEMBERS) clearInvites(g.id);
        touch(g);
        return Result.OK;
    }

    /** Who sent the invite (for display). */
    public Optional<UUID> inviter(UUID player, long now) {
        return invitation(player, now).map(Invite::from);
    }

    public Optional<Invite> invitation(UUID player, long now) {
        Invite invite = invites.get(player);
        if (invite == null) return Optional.empty();
        Group g = byId.get(invite.party());
        if (invite.expiresAt() <= now
                || byPlayer.containsKey(player)
                || tombs.containsKey(invite.party())
                || (g != null && !g.leader.equals(invite.from()))) {
            invites.remove(player);
            return Optional.empty();
        }
        return Optional.of(invite);
    }

    @Override
    public Result leave(UUID player) {
        Group g = byPlayer.get(player);
        if (g == null) {
            return Result.NOT_IN_PARTY;
        }
        if (locked(g)) {
            return Result.BUSY;
        }
        remove(g, player, true);
        return Result.OK;
    }

    @Override
    public Result kick(UUID leader, UUID target) {
        Group g = byPlayer.get(leader);
        if (g == null) {
            return Result.NOT_IN_PARTY;
        }
        if (!g.leader.equals(leader)) {
            return Result.NOT_LEADER;
        }
        if (leader.equals(target)) {
            return Result.SELF;
        }
        if (!g.members.containsKey(target)) {
            return Result.NOT_IN_PARTY;
        }
        if (locked(g)) {
            return Result.BUSY;
        }
        remove(g, target, true);
        return Result.OK;
    }

    @Override
    public Result disband(UUID leader) {
        Group g = byPlayer.get(leader);
        if (g == null) {
            return Result.NOT_IN_PARTY;
        }
        if (!g.leader.equals(leader)) {
            return Result.NOT_LEADER;
        }
        if (locked(g)) {
            return Result.BUSY;
        }
        dissolve(g, true);
        return Result.OK;
    }

    /** Sets a boss fight role (one's own role; the party leader can set others' roles too). */
    public Result role(UUID actor, UUID target, BossRole role) {
        Group g = byPlayer.get(actor);
        if (g == null || !g.members.containsKey(target)) {
            return Result.NOT_IN_PARTY;
        }
        if (!actor.equals(target) && !g.leader.equals(actor)) {
            return Result.NOT_LEADER;
        }
        if (locked(g)) return Result.BUSY;
        g.members.put(target, role);
        touch(g);
        return Result.OK;
    }

    /** Transfers party leadership. */
    @Override
    public Result promote(UUID leader, UUID target) {

        Group g = byPlayer.get(leader);
        if (g == null || !g.members.containsKey(target)) {
            return Result.NOT_IN_PARTY;
        }
        if (!g.leader.equals(leader)) {
            return Result.NOT_LEADER;
        }
        if (leader.equals(target)) return Result.SELF;
        if (locked(g)) return Result.BUSY;
        clearInvites(g.id);
        g.leader = target;
        touch(g);
        return Result.OK;
    }

    /** Boss fight role set in the party (empty if not set). */
    public Optional<BossRole> roleOf(UUID player) {
        Group g = byPlayer.get(player);
        return g == null ? Optional.empty() : Optional.ofNullable(g.members.get(player));
    }

    /** Member order (party leader first, then join order). */
    public List<UUID> ordered(UUID player) {
        Group g = byPlayer.get(player);
        if (g == null) {
            return List.of(player);
        }
        List<UUID> out = new ArrayList<>();
        out.add(g.leader);
        for (UUID m : g.members.keySet()) {
            if (!m.equals(g.leader)) {
                out.add(m);
            }
        }
        return out;
    }

    public boolean isLeader(UUID player) {
        Group g = byPlayer.get(player);
        return g == null || g.leader.equals(player);
    }

    /** Removes members who have been offline too long (time limit after quitting has passed). */
    public void dropOffline(UUID player) {
        Group g = byPlayer.get(player);
        if (g != null && !busy.test(player)) {
            remove(g, player, true);
        }
        invites.remove(player);
    }

    /** Removes expired invites. */
    public void purgeInvites(long now) {
        invites.values().removeIf(i -> i.expiresAt() < now);
        tombs.values().removeIf(t -> t.at() + TOMB_MILLIS < now);
    }

    // ------------------------------------------------------------------ Network sharing

    /** The party as sent to the other servers (empty if it no longer exists). */
    public Optional<Shared> shared(UUID party) {
        Group g = byId.get(party);
        if (g == null) {
            return Optional.empty();
        }
        List<SharedMember> list = new ArrayList<>();
        g.members.forEach(
                (uuid, role) ->
                        list.add(new SharedMember(uuid, role == null ? null : role.key(), null)));
        return Optional.of(new Shared(g.id, g.version, g.writer, g.leader, list));
    }

    /** The removal as sent to the other servers (empty if the party was not removed here). */
    public Optional<Removed> removed(UUID party) {
        Tomb t = tombs.get(party);
        return t == null
                ? Optional.empty()
                : Optional.of(new Removed(party, t.version(), t.writer()));
    }

    /** Parties that have a member matching the filter (for refreshing the stored copies). */
    public List<UUID> partiesWith(Predicate<UUID> member) {
        List<UUID> out = new ArrayList<>();
        for (Group g : byId.values()) {
            if (g.members.keySet().stream().anyMatch(member)) {
                out.add(g.id);
            }
        }
        return out;
    }

    /** Applies a party sent by another server if it is newer than the local copy. */
    public boolean applyRemote(Shared s) {
        Tomb t = tombs.get(s.id());
        if (t != null && !newer(s.version(), s.writer(), t.version(), t.writer())) {
            return false;
        }
        Group g = byId.get(s.id());
        if (g != null && !newer(s.version(), s.writer(), g.version, g.writer)) {
            return false;
        }
        if (s.members().isEmpty()) {
            return false;
        }
        if (g == null) {
            g = new Group(s.id(), s.leader());
        } else {
            for (UUID m : g.members.keySet()) {
                byPlayer.remove(m);
            }
        }
        g.members.clear();
        if (!g.leader.equals(s.leader())) clearInvites(g.id);
        g.leader = s.leader();
        for (SharedMember m : s.members()) {
            Group other = byPlayer.get(m.player());
            if (other != null && other != g) {
                remove(other, m.player(), false);
            }
            String role = m.role();
            g.members.put(
                    m.player(),
                    role == null ? null : Keyed.fromKey(BossRole.class, role).orElse(null));
            invites.remove(m.player());
            byPlayer.put(m.player(), g);
        }
        if (!g.members.containsKey(g.leader)) {
            g.leader = g.members.keySet().iterator().next();
        }
        if (g.members.size() >= MAX_MEMBERS) clearInvites(g.id);
        g.version = s.version();
        g.writer = s.writer();
        byId.put(g.id, g);
        tombs.remove(g.id);
        return true;
    }

    /** Applies a removal sent by another server if it is newer than the local copy. */
    public boolean applyRemoved(Removed r, long now) {
        Group g = byId.get(r.id());
        if (g != null && !newer(r.version(), r.writer(), g.version, g.writer)) {
            return false;
        }
        Tomb t = tombs.get(r.id());
        if (t != null && !newer(r.version(), r.writer(), t.version(), t.writer())) {
            return false;
        }
        if (g != null) {
            for (UUID m : g.members.keySet()) {
                byPlayer.remove(m);
            }
            clearInvites(g.id);
            byId.remove(g.id);
        }
        tombs.put(r.id(), new Tomb(r.version(), r.writer(), now));
        return g != null;
    }

    /** Applies an invite sent by another server. */
    public void applyInvite(UUID target, UUID party, UUID from, long expiresAt) {
        if (tombs.containsKey(party) || byPlayer.containsKey(target)) return;
        Group g = byId.get(party);
        if (g != null && (!g.leader.equals(from) || g.members.size() >= MAX_MEMBERS)) return;
        Invite existing = invites.get(target);
        if (existing == null || existing.expiresAt() < System.currentTimeMillis())
            invites.put(target, new Invite(party, from, expiresAt));
    }

    private static boolean newer(long version, String writer, long thanVersion, String thanWriter) {
        return version > thanVersion
                || (version == thanVersion && writer.compareTo(thanWriter) > 0);
    }

    // ------------------------------------------------------------------ Internals

    /** A local change: bump the version and tell the other servers. */
    private void touch(Group g) {
        g.version++;
        g.writer = serverId;
        Replicator r = replicator;
        if (r != null) {
            r.changed(g.id);
        }
    }

    private void clearInvites(UUID id) {
        invites.values().removeIf(i -> i.party().equals(id));
    }

    public long decline(UUID target, UUID leader) {
        Invite invite = invites.get(target);
        if (invite == null || !invite.from().equals(leader)) return -1;
        invites.remove(target);
        return invite.expiresAt();
    }

    void declined(UUID target, UUID leader, long expiry) {
        Invite i = invites.get(target);
        if (i != null && i.expiresAt() == expiry && i.from().equals(leader)) invites.remove(target);
    }

    private void dissolve(Group g, boolean local) {
        clearInvites(g.id);
        for (UUID m : List.copyOf(g.members.keySet())) {
            byPlayer.remove(m);
        }
        g.members.clear();
        byId.remove(g.id);
        if (local) {
            tombs.put(g.id, new Tomb(g.version + 1, serverId, System.currentTimeMillis()));
            Replicator r = replicator;
            if (r != null) {
                r.changed(g.id);
            }
        }
    }

    /**
     * @param local a change made here (sent to the other servers); false while applying another
     *     server's party, whose own update covers this one
     */
    private void remove(Group g, UUID player, boolean local) {
        g.members.remove(player);
        byPlayer.remove(player);
        if (g.members.isEmpty()) {
            dissolve(g, local);
            return;
        }
        if (g.leader.equals(player)) {
            clearInvites(g.id);
            g.leader = g.members.keySet().iterator().next();
        }
        if (g.members.size() == 1) {
            // A party with only one member left is disbanded (it can be created again)
            dissolve(g, local);
            return;
        }
        if (local) {
            touch(g);
        }
    }
}

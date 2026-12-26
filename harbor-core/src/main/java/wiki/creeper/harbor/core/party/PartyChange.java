package wiki.creeper.harbor.core.party;

import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.PartyService.Result;
import wiki.creeper.harbor.core.api.PartyService.Role;
import wiki.creeper.harbor.core.party.PartyManager.Invite;
import wiki.creeper.harbor.core.party.PartyManager.Removed;
import wiki.creeper.harbor.core.party.PartyManager.Shared;
import wiki.creeper.harbor.core.party.PartyManager.SharedMember;

/** Stages a change in a private copy. Only the winning commit is visible to readers and chat. */
record PartyChange(
        Kind kind,
        UUID actor,
        String name,
        UUID target,
        String targetName,
        @Nullable Role role,
        String token) {
    enum Kind {
        CREATE,
        INVITE,
        ACCEPT,
        DECLINE,
        CANCEL,
        LEAVE,
        DISBAND,
        KICK,
        PROMOTE,
        ROLE,
        EXPEDITION,
        DROP
    }

    record Delta(List<PartyRoom> rooms, List<Removed> removed) {
        void apply(PartyManager state) {
            long now = System.currentTimeMillis();
            removed.forEach(r -> state.applyRemoved(r, now));
            rooms.forEach(r -> r.apply(state));
        }
    }

    record Plan(Result result, Delta delta, Set<UUID> protectedPlayers, long validUntil) {}

    boolean needsContact() {
        return kind == Kind.INVITE || kind == Kind.ACCEPT || kind == Kind.EXPEDITION;
    }

    boolean onlineTarget() {
        return kind == Kind.INVITE || kind == Kind.EXPEDITION;
    }

    /** Role and membership are checked again for each retry after a racing command. */
    Result execute(PartyManager group, long now, long ttl) {
        return switch (kind) {
            case CREATE -> group.create(actor);
            case INVITE -> group.invite(actor, target, now, ttl);
            case ACCEPT, DECLINE, CANCEL -> {
                boolean cancel = kind == Kind.CANCEL;
                UUID guest = cancel ? target : actor;
                UUID host = cancel ? actor : target;
                var invite = group.invitation(guest, now);
                if (invite.isEmpty()
                        || !host.equals(invite.get().from())
                        || !token.equals(invite.get().token())) yield Result.NO_INVITE;
                if (kind == Kind.ACCEPT) yield group.join(guest, now);
                yield group.decline(guest, host) < 0 ? Result.NO_INVITE : Result.OK;
            }
            case EXPEDITION -> {
                // One atomic admission, never a stray invite or an acceptance of some other party.
                var pending = group.inviter(actor, now);
                if (pending.isPresent() && !pending.get().equals(target))
                    yield Result.INVITE_PENDING;
                if (pending.isEmpty()) {
                    var sent = group.invite(target, actor, now, ttl);
                    if (sent != Result.OK) yield sent;
                }
                yield group.join(actor, now);
            }
            case LEAVE -> group.leave(actor);
            case DROP ->
                    group.partyOf(actor)
                                    .filter(team -> token.equals(team.id().toString()))
                                    .isPresent()
                            ? group.leave(actor)
                            : Result.NOT_IN_PARTY;
            case DISBAND -> group.disband(actor);
            case KICK -> group.kick(actor, target);
            case PROMOTE -> group.promote(actor, target);
            case ROLE -> role == null ? Result.INVALID_ROLE : group.role(actor, target, role);
        };
    }

    Plan plan(List<PartyRoom> before, String server, long now, long ttl) {
        PartyManager group = new PartyManager(id -> false);
        Map<UUID, PartyRoom> previous = new LinkedHashMap<>();
        Map<UUID, String> names = new HashMap<>();
        for (PartyRoom r : before) {
            r.apply(group);
            previous.put(r.id(), r);
            for (SharedMember m : r.party().members())
                if (m.name() != null) names.put(m.player(), Objects.requireNonNull(m.name()));
        }
        group.purgeInvites(now);
        names.put(actor, name);
        names.put(target, targetName);
        Set<UUID> busy = new LinkedHashSet<>();
        if (kind != Kind.DECLINE && kind != Kind.CANCEL) {
            busy.addAll(group.membersOf(actor));
            busy.addAll(group.membersOf(target));
        }
        long until =
                switch (kind) {
                    case ACCEPT, DECLINE ->
                            group.invitation(actor, now).map(Invite::expiresAt).orElse(0L);
                    case CANCEL -> group.invitation(target, now).map(Invite::expiresAt).orElse(0L);
                    default -> 0L;
                };
        Result result = execute(group, now, ttl);
        List<PartyRoom> writes = new ArrayList<>();
        List<Removed> deletes = new ArrayList<>();
        if (result == Result.OK) {
            for (UUID id : previous.keySet()) {
                group.removed(id).ifPresent(r -> deletes.add(new Removed(id, r.version(), server)));
            }
            for (UUID id : group.partiesWith(u -> true)) {
                var shared = group.shared(id).orElseThrow();
                var offers = group.invitations(id);
                if (kind == Kind.INVITE && offers.containsKey(target)) {
                    var named = new HashMap<>(offers);
                    named.put(target, offers.get(target).named(targetName));
                    offers = Map.copyOf(named);
                }
                PartyRoom old = previous.get(id);
                if (old != null
                        && old.party().version() == shared.version()
                        && old.offers().equals(offers)) continue;
                long version = old == null ? 1L : old.party().version() + 1L;
                List<SharedMember> members =
                        shared.members().stream()
                                .map(
                                        m ->
                                                new SharedMember(
                                                        m.player(),
                                                        m.role(),
                                                        names.get(m.player())))
                                .toList();
                writes.add(
                        new PartyRoom(
                                new Shared(id, version, server, shared.leader(), members),
                                now,
                                offers));
            }
        }
        return new Plan(
                result,
                new Delta(List.copyOf(writes), List.copyOf(deletes)),
                Set.copyOf(busy),
                until);
    }
}

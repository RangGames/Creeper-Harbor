package wiki.creeper.harbor.core.party;

import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.party.PartyManager.Invite;
import wiki.creeper.harbor.core.party.PartyManager.Shared;

/** Stored with the original party + updatedAt fields so existing rosters survive the upgrade. */
record PartyRoom(Shared party, long updatedAt, Map<UUID, Invite> offers) {
    PartyRoom {
        // Older snapshots have no offers.
        offers = offers == null ? Map.of() : Map.copyOf(offers);
    }

    UUID id() {
        return party.id();
    }

    List<UUID> players() {
        return party.members().stream().map(PartyManager.SharedMember::player).toList();
    }

    boolean validSnapshot(String key) {
        List<UUID> roster = players();
        return id().toString().equals(key)
                && party.writer() != null
                && !roster.contains(null)
                && roster.contains(party.leader())
                && roster.size() <= wiki.creeper.harbor.core.api.PartyService.MAX_MEMBERS
                && roster.stream().distinct().count() == roster.size()
                && offers.values().stream()
                        .allMatch(o -> id().equals(o.party()) && party.leader().equals(o.from()));
    }

    Set<UUID> indexed() {
        Set<UUID> ids = new HashSet<>(players());
        ids.addAll(offers.keySet());
        return ids;
    }

    boolean apply(PartyManager state) {
        if (!state.applyRemote(party)) return false;
        state.replaceOffers(id(), offers);
        return true;
    }

    static List<PartyRoom> unique(@Nullable PartyRoom first, @Nullable PartyRoom second) {
        if (first == null) return second == null ? List.of() : List.of(second);
        return second == null || first.id().equals(second.id())
                ? List.of(first)
                : List.of(first, second);
    }
}

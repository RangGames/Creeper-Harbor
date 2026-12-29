package wiki.creeper.harbor.core.party;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The room displayed to a player. Check it on every compare-and-swap retry, including when the
 * player left and created another party with exactly the same members. Invitations already carry
 * their own, finer-grained nonce and are checked by PartyChange.
 */
record PartySelection(@Nullable UUID room, long version) {
    static PartySelection of(PartyManager state, UUID player) {
        return state.partyOf(player)
                .flatMap(team -> state.shared(team.id()))
                .map(team -> new PartySelection(team.id(), team.version()))
                .orElse(new PartySelection(null, 0));
    }

    boolean matches(UUID player, List<PartyRoom> rooms, long now) {
        for (var current : rooms) {
            if (current.players().contains(player)) {
                return current.id().equals(room) && current.party().version() == version;
            }
            // Creating a new party also discards an outstanding invitation. Require a fresh
            // choice if an invitation arrived after opening the solo menu.
            var invitation = current.offers().get(player);
            if (invitation != null && invitation.expiresAt() > now) return false;
        }
        return room == null;
    }
}

package wiki.creeper.harbor.boss.party;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.core.api.PartyNetwork;

/** Combat view of the committed network roster, including the leader's combat preference. */
public record PartyManager(PartyNetwork network, Predicate<UUID> inActivity) {
    // Admission revalidates the roster during its own transfer. A transfer freezes roster
    // edits in Core but must not make its own destination check reject the participants.
    public boolean busy(UUID id) {
        return inActivity.test(id);
    }

    public boolean isLeader(UUID id) {
        return network.partyOf(id).map(team -> team.leader().equals(id)).orElse(true);
    }

    public List<UUID> ordered(UUID id) {
        return network.membersOf(id);
    }

    public Optional<BossRole> roleOf(UUID id) {
        return network.combatRole(id).flatMap(BossRole::fromPartyRole);
    }
}

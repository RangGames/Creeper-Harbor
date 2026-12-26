package wiki.creeper.harbor.core.party;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.PartyService;
import wiki.creeper.harbor.core.api.PartyService.Role;

/** Network-wide parties: two servers' PartyManagers kept in step by passing their changes. */
class PartySharingTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();

    /** One server: its manager plus the changes it would publish. */
    private static final class Server implements PartyManager.Replicator {
        final PartyManager parties = new PartyManager(u -> false);
        final List<Object> out = new ArrayList<>();

        Server(String id) {
            parties.replicate(id, this);
        }

        @Override
        public void changed(UUID party) {
            parties.shared(party)
                    .ifPresentOrElse(out::add, () -> parties.removed(party).ifPresent(out::add));
        }

        @Override
        public void invited(UUID target, UUID party, UUID from, long expiresAt) {
            out.add(new Object[] {target, party, from, expiresAt});
        }

        /** Delivers this server's pending changes to the other one. */
        void sendTo(Server other) {
            for (Object o : out) {
                if (o instanceof PartyManager.Shared s) {
                    other.parties.applyRemote(s);
                } else if (o instanceof PartyManager.Removed r) {
                    other.parties.applyRemoved(r, 0);
                } else if (o instanceof Object[] i) {
                    other.parties.applyInvite((UUID) i[0], (UUID) i[1], (UUID) i[2], (long) i[3]);
                }
            }
            out.clear();
        }
    }

    @Test
    void inviteOnOneServerAcceptOnAnother() {
        Server main = new Server("main-1");
        Server other = new Server("main-2");
        assertEquals(PartyService.Result.OK, main.parties.invite(A, B, 0, 60_000));
        main.sendTo(other);
        // B is on the other server and accepts there
        assertEquals(PartyService.Result.OK, other.parties.join(B, 1));
        other.sendTo(main);
        assertEquals(List.of(A, B), main.parties.partyOf(A).orElseThrow().players());
        assertEquals(List.of(A, B), other.parties.partyOf(B).orElseThrow().players());
    }

    @Test
    void olderStatesAreIgnored() {
        Server main = new Server("main-1");
        Server other = new Server("main-2");
        main.parties.invite(A, B, 0, 60_000);
        main.parties.join(B, 1);
        main.parties.invite(A, C, 0, 60_000);
        main.parties.join(C, 1);
        // Deliver in reverse order: the older states arrive last and must not win
        List<Object> sent = new ArrayList<>(main.out);
        main.out.clear();
        for (int i = sent.size() - 1; i >= 0; i--) {
            if (sent.get(i) instanceof PartyManager.Shared s) {
                other.parties.applyRemote(s);
            }
        }
        assertEquals(3, other.parties.partyOf(A).orElseThrow().members().size());
    }

    @Test
    void removalBeatsLateStatesAndLeavesNoParty() {
        Server main = new Server("main-1");
        Server other = new Server("main-2");
        main.parties.invite(A, B, 0, 60_000);
        main.parties.join(B, 1);
        PartyManager.Shared before =
                main.parties.shared(main.parties.partyOf(A).orElseThrow().id()).orElseThrow();
        main.sendTo(other);
        assertEquals(PartyService.Result.OK, main.parties.leave(B));
        main.sendTo(other);
        assertTrue(other.parties.partyOf(A).isEmpty());
        assertTrue(other.parties.partyOf(B).isEmpty());
        // A delayed copy of the old state cannot bring the party back
        assertFalse(other.parties.applyRemote(before));
        assertTrue(other.parties.partyOf(A).isEmpty());
    }

    @Test
    void sameVersionTieGoesToTheHigherServerId() {
        Server main = new Server("main-1");
        Server other = new Server("main-2");
        main.parties.invite(A, B, 0, 60_000);
        main.parties.join(B, 1);
        main.sendTo(other);
        UUID id = main.parties.partyOf(A).orElseThrow().id();
        // Both change the party at once
        main.parties.promote(A, B);
        other.parties.role(A, A, Role.CAPTAIN);
        List<Object> fromMain = new ArrayList<>(main.out);
        main.sendTo(other);
        other.sendTo(main);
        // main-2 > main-1, so main-2's version wins on both servers
        assertEquals(A, main.parties.shared(id).orElseThrow().leader());
        assertEquals(A, other.parties.shared(id).orElseThrow().leader());
        assertEquals(1, fromMain.size());
    }
}

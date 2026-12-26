package wiki.creeper.harbor.world.treasure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.FlagService;

class TreasureJournalTest {
    @Test
    void onlyTheFirstCommittedMapCountsEvenWhenTheRecipientHasLeft() {
        var flags = new Flags();
        var id = new UUID(2, 3);
        TreasureJournal.record(flags, id, false, "old_pier_sand", "common").join();
        TreasureJournal.record(flags, id, true, "floating_barrel", "common").join();
        TreasureJournal.record(flags, id, true, "other", "floating").join();
        assertEquals(0, flags.writes);
        TreasureJournal.record(flags, id, true, "old_pier_sand", "common").join();
        TreasureJournal.record(flags, id, false, "old_pier_sand", "common").join();
        TreasureJournal.record(flags, id, true, "bay_shoal", "ghost").join();
        assertEquals(1, flags.writes);
    }

    private static final class Flags implements FlagService {
        int writes;

        @Override
        public boolean hasPlayer(UUID player, String flag) {
            assertEquals("journey/dig", flag);
            return writes > 0;
        }

        @Override
        public CompletableFuture<Void> setPlayer(
                UUID player, Scope scope, String flag, String value) {
            assertEquals(Scope.SEASON, scope);
            assertEquals("journey/dig", flag);
            assertEquals("1", value);
            writes++;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public Optional<String> playerValue(UUID player, String flag) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> unsetPlayer(UUID player, String flag) {
            throw new AssertionError();
        }

        @Override
        public boolean hasServer(String flag) {
            throw new AssertionError();
        }

        @Override
        public Optional<String> serverValue(String flag) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> setServer(String flag, String value, boolean seasonal) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> unsetServer(String flag) {
            throw new AssertionError();
        }
    }
}

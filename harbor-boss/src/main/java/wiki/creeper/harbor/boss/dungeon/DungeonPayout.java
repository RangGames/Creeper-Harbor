package wiki.creeper.harbor.boss.dungeon;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import wiki.creeper.harbor.boss.data.BossRepository;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.data.PendingReward;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.FlagService;

/** An immutable clear snapshot. All members' payouts and the run transition commit together. */
record DungeonPayout(UUID run, String dungeon, int season, long duration, List<Prize> prizes) {
    record Prize(PendingReward pending, long gold) {
        long itemCount() {
            return pending.entries().stream().mapToLong(PendingReward.Entry::count).sum();
        }
    }

    DungeonPayout {
        prizes = List.copyOf(prizes);
        if (prizes.isEmpty()) throw new IllegalArgumentException("Empty clear roster");
    }

    List<LedgerEntry> ledger() {
        return prizes.stream()
                .filter(p -> p.gold > 0)
                .map(
                        p ->
                                new LedgerEntry(
                                        p.pending.player(),
                                        Currency.GOLD,
                                        p.gold,
                                        LedgerReason.DUNGEON_REWARD,
                                        "dungeon:" + run))
                .toList();
    }

    String clearFlag() {
        return FlagService.requireName("dungeon_clear/" + dungeon);
    }

    /** Called inside the ledger transaction. Throwing here also rolls back the gold changes. */
    void commit(Connection c) throws SQLException {
        if (!DungeonRepository.endRun(c, run, "CLEARED", duration))
            throw new LedgerException(LedgerError.REJECTED, "closed dungeon run");
        for (Prize prize : prizes) {
            var pending = prize.pending;
            UUID player = pending.player();
            if (!pending.encounter().equals(run) || !DungeonRepository.markRewarded(c, run, player))
                throw new LedgerException(
                        LedgerError.REJECTED, "invalid or already rewarded member");
            if (!pending.entries().isEmpty() && !BossRepository.insertPendingIgnore(c, pending))
                throw new LedgerException(LedgerError.REJECTED, "duplicate pending dungeon loot");
            DungeonRepository.recordClear(c, dungeon, player, season, duration);
            // Core V2__flags uses season zero for PERM. A reconnect can load the flag as soon
            // as the gold is visible, even if the server stops before the cache notification.
            try (var ps =
                    c.prepareStatement(
                            "INSERT INTO player_flags (uuid, season, flag, value) VALUES (?, 0, ?, '1')"
                                    + " ON DUPLICATE KEY UPDATE value = VALUES(value), set_at = CURRENT_TIMESTAMP(3)")) {
                ps.setString(1, player.toString());
                ps.setString(2, clearFlag());
                ps.executeUpdate();
            }
        }
    }
}

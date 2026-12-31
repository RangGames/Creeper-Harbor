package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.quest.content.BoardRules;

class GuildBoardClickTest {
    @Test
    void acceptsOnlyTheConfiguredFurnitureBase() {
        var at = new BoardRules.Location("harbor_main", -9.361, 52, -39.604, -90, true);
        assertTrue(BoardManager.atBoard(at, -9.5, 52, -39.5));
        assertFalse(BoardManager.atBoard(at, -6.5, 52, -44.5));
        assertFalse(BoardManager.atBoard(at, -8.5, 52, -39.5));
        assertFalse(BoardManager.atBoard(at, -9.5, 53, -39.5));
        assertFalse(BoardManager.atBoard(at, -9.5, 52, -40.5));
    }
}

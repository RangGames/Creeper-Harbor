package wiki.creeper.harbor.season.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SeasonNamesTest {
    @Test
    void closedBetaIsSeparateFromNumberedSeasons() {
        assertEquals(2, SeasonNames.storageId(1));
        assertEquals(1, SeasonNames.publicNumber(2));
        assertEquals(2, SeasonNames.publicNumber(3));
        assertEquals("클로즈 베타", SeasonNames.compact("클로즈 베타"));
        assertEquals("시즌 1", SeasonNames.compact("시즌 1 · 등대의 항구"));
        assertEquals("기념 시즌", SeasonNames.compact("기념 시즌"));
    }
}

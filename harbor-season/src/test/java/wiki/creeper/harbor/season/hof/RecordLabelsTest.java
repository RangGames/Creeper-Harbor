package wiki.creeper.harbor.season.hof;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RecordLabelsTest {
    private static final String ID = "abcdaaaa-1234-4356-8910-112233445566";

    @Test
    void hidesPrivateDetailsAndMalformedCounts() {
        assertEquals("", RecordLabels.detail("encounter", ID));
        assertEquals("", RecordLabels.detail("unknown", "1"));
        assertEquals("", RecordLabels.detail("level", "boss/swamp_catfish"));
        assertEquals("", RecordLabels.detail("members", ID));
        assertEquals("", RecordLabels.detail("members", "[]"));
    }

    @Test
    void showsOnlyCountsForBothRecordFormats() {
        assertEquals(
                "2", RecordLabels.detail("members", "[\"" + ID + "\",{\"uuid\":\"" + ID + "\"}]"));
        assertEquals("3", RecordLabels.detail("members", "3"));
        assertEquals("145", RecordLabels.detail("species", "145"));
        assertEquals("70", RecordLabels.detail("level", "70"));
    }
}

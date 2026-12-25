package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RhythmSeatTest {
    @Test
    void eachSeatCarriesOnlyItsOwnViewer() {
        var first = RhythmSeat.passengers(16384, 173);
        var second = RhythmSeat.passengers(16385, 45391);
        assertEquals(16384, first.getVehicle());
        assertArrayEquals(new int[] {173}, first.getPassengers());
        assertEquals(16385, second.getVehicle());
        assertArrayEquals(new int[] {45391}, second.getPassengers());
    }
}

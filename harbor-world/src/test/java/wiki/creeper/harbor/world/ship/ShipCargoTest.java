package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ShipCargoTest {
    @Test
    void acceptsPaperV1EmptySlotsAndSerializedItems() {
        for (int slots = 9; slots <= 54; slots += 9) {
            byte[] empty = ByteBuffer.allocate(5 + 4 * slots).put((byte) 1).putInt(slots).array();
            assertDoesNotThrow(() -> ShipCargo.validateCargo(empty));
        }
        byte[] data =
                ByteBuffer.allocate(16)
                        .put((byte) 1)
                        .putInt(2)
                        .putInt(0)
                        .putInt(3)
                        .put(new byte[] {1, 2, 3})
                        .array();
        assertDoesNotThrow(() -> ShipCargo.validateCargo(data));
        for (int n = 0; n < data.length; n++) reject(Arrays.copyOf(data, n));
        reject(Arrays.copyOf(data, data.length + 1));
    }

    @Test
    void rejectsUnknownVersionsAndUntrustedLengthsBeforeAllocation() {
        reject(ByteBuffer.allocate(9).put((byte) 2).putInt(1).putInt(0).array());
        for (int count : new int[] {-1, 0, 55, Integer.MAX_VALUE}) {
            reject(ByteBuffer.allocate(5).put((byte) 1).putInt(count).array());
        }
        for (int length : new int[] {-1, 1, Integer.MAX_VALUE}) {
            reject(ByteBuffer.allocate(9).put((byte) 1).putInt(1).putInt(length).array());
        }
    }

    private static void reject(byte[] bytes) {
        assertThrows(IllegalArgumentException.class, () -> ShipCargo.validateCargo(bytes));
    }
}

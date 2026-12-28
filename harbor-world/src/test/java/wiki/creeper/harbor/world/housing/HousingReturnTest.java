package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class HousingReturnTest {
    private static final String PLAY =
            """
            {"server":"play","world":"world","x":2,"y":52,"z":3,"yaw":15}
            """;

    @Test
    void noPlayDestinationForUnknownOrLobbyTrips() {
        assertNull(HousingReturn.remembered(Optional.empty(), "island", "harbor_islands", true));
        for (String raw :
                List.of(
                        "lobby",
                        "{",
                        "{}",
                        PLAY.replace("play", "island"),
                        PLAY.replace("play", "lobby"),
                        PLAY.replace(":2,", ":1e999,"),
                        PLAY.replace(":\"world\"", ":\"island_port\""),
                        PLAY.replace(":\"world\"", ":\"harbor_islands\""))) {
            assertNull(
                    HousingReturn.remembered(Optional.of(raw), "island", "harbor_islands", true),
                    raw);
        }
    }

    @Test
    void preserveActualDeparturePoint() {
        var point = HousingReturn.remembered(Optional.of(PLAY), "island", "harbor_islands", true);
        assertNotNull(point);
        assertEquals("play", point.server());
        assertEquals(15, point.to().yaw());
        assertEquals(
                point,
                HousingReturn.remembered(Optional.of(PLAY), "play", "harbor_islands", false));
    }
}

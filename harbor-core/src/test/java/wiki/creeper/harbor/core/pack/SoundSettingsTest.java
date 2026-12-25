package wiki.creeper.harbor.core.pack;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.HashSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.redis.Channels;
import wiki.creeper.harbor.core.api.SoundPreferences;
import wiki.creeper.harbor.core.gui.SettingsMenu;

class SoundSettingsTest {
    @Test
    void allCombinationsPersistAndRestore() {
        for (int bits = 0; bits < 16; bits++) {
            var prefs = SoundPreferences.read(Integer.toString(bits));
            assertEquals(bits, prefs.muted());
            assertEquals((bits & 9) == 0, prefs.audible(SoundPreferences.NPC));
            assertEquals((bits & 1) == 0, prefs.accepts("minecraft:block.bell.use"));
            assertEquals((bits & 3) == 0, prefs.accepts("harbor:ship.engine_loop"));
            assertEquals((bits & 3) == 0, prefs.accepts("minecraft:entity.boat.paddle_water"));
            assertEquals((bits & 5) == 0, prefs.accepts("harbor:catch.new_record"));
            assertEquals(prefs, prefs.toggle(1).toggle(1));
        }
        assertEquals(SoundPreferences.DEFAULT, SoundPreferences.read(null));
        assertEquals(SoundPreferences.DEFAULT, SoundPreferences.read("invalid"));
    }

    @Test
    void mutedArrivalPreservesChatAndOtherAnnouncements() {
        var muted = SoundPreferences.DEFAULT.toggle(SoundPreferences.NPC);
        var arrival = new Channels.Announcement("market", false, null, true);
        var gson = new com.google.gson.Gson();
        var copy = gson.fromJson(gson.toJson(arrival), Channels.Announcement.class);
        assertEquals(arrival, copy);
        assertFalse(muted.audible(SoundCues.group(copy)));
        assertTrue(SoundPreferences.DEFAULT.audible(SoundCues.group(copy)));
        var old = gson.fromJson("{\"message\":\"market\"}", Channels.Announcement.class);
        assertEquals(SoundPreferences.ALL, SoundCues.group(old));
        assertTrue(muted.audible(SoundCues.group(old)));
        assertTrue(muted.accepts("harbor:event.announce"));
        assertEquals(
                SoundPreferences.RECORD,
                SoundCues.group(new Channels.Announcement("record", true, "id")));
        assertEquals(SoundPreferences.DEFAULT, SoundPreferences.read("16"));
    }

    @Test
    void individualListeners() {
        var id = UUID.randomUUID();
        try {
            SoundPreferences.update(id, new SoundPreferences(2));
            assertFalse(SoundPreferences.current(id).accepts("harbor:ship.icebreaker_loop"));
            assertTrue(
                    SoundPreferences.current(UUID.randomUUID())
                            .accepts("harbor:ship.icebreaker_loop"));
            assertTrue(SoundPreferences.current(id).accepts("harbor:catch.new_record"));
        } finally {
            SoundPreferences.update(id, SoundPreferences.DEFAULT);
        }
    }

    @Test
    void onlyFirstPlaceIsQuieterAndOneFishGetsOneCue() {
        var id = UUID.randomUUID();
        var board = Channels.Announcement.fish("board", id, "fish/test", Instant.EPOCH);
        var hall = Channels.Announcement.fish("hall", id, "fish/test", Instant.EPOCH);
        var normal = new Channels.Announcement("boss");
        assertEquals(1f, SoundCues.volume(normal));
        assertEquals(1f / 3, SoundCues.volume(hall));
        assertEquals(1f / 3, SoundCues.volume(new Channels.Announcement("boss rank", true, null)));
        assertEquals(1f, SoundCues.volume(new Channels.Announcement("second", false, null)));
        var cues = new SoundCues(null, null);
        assertTrue(cues.shouldPlay(board, 1000));
        assertFalse(cues.shouldPlay(hall, 1005));
        assertTrue(cues.shouldPlay(normal, 1006));
        assertTrue(cues.shouldPlay(normal, 1007));
        assertTrue(
                cues.shouldPlay(
                        Channels.Announcement.fish("other", id, "fish/other", Instant.EPOCH),
                        1010));
    }

    @Test
    void shaderClickAreasMatchButtonGrid() {
        var used = new HashSet<Integer>();
        for (int i = 0; i < 20; i++) {
            int slot = SettingsMenu.slot(i);
            assertTrue(used.add(slot));
            assertTrue(used.add(slot + 1));
            assertEquals(i / 4, slot / 9);
            assertEquals(new int[] {8, 44, 98, 134}[i % 4], 8 + 18 * (slot % 9));
        }
        assertEquals(40, used.size());
    }
}

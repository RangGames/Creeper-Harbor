package wiki.creeper.harbor.shop.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.PlayerComponent;

/**
 * The emote wheel's outer cells (proposed): which owned emote sits in each of the eight cells
 * around the middle. Cells are numbered 0-8 row by row; the middle one (4) is the main emote, the
 * equipped emote of {@link ShopProfile#equipped()}, so it is not kept here. Stored as rows of
 * cosmetics_equipped with the slot key {@code emote_wheel_<cell>}: the profile load skips keys that
 * are not a category, and taking away an emote deletes its rows by cosmetic id. An immutable value
 * kept as its own player component; changes are written at once.
 *
 * @param cells cell → emote cosmetic
 */
public record EmoteWheel(Map<Integer, HarborId> cells) {

    public static final int MAIN = 4;
    public static final int CELLS = 9;

    private static final String KEY = "emote_wheel_";

    public static final EmoteWheel EMPTY = new EmoteWheel(Map.of());

    public static final PlayerComponent<EmoteWheel> COMPONENT =
            new PlayerComponent<>(
                    "shop_emote_wheel",
                    (c, uuid, season) -> load(c, uuid),
                    (c, uuid, season, v) -> {});

    public EmoteWheel {
        cells = Map.copyOf(cells);
    }

    public @Nullable HarborId at(int cell) {
        return cells.get(cell);
    }

    /** The outer cell holding this emote, or -1. */
    public int cellOf(HarborId emote) {
        for (Map.Entry<Integer, HarborId> e : cells.entrySet()) {
            if (e.getValue().equals(emote)) {
                return e.getKey();
            }
        }
        return -1;
    }

    public EmoteWheel with(int cell, @Nullable HarborId emote) {
        Map<Integer, HarborId> map = new HashMap<>(cells);
        if (emote == null) {
            map.remove(cell);
        } else {
            map.put(cell, emote);
        }
        return new EmoteWheel(map);
    }

    /** Drops cells whose emote the player no longer owns. */
    public EmoteWheel ownedOnly(Set<HarborId> owned) {
        Map<Integer, HarborId> map = new HashMap<>(cells);
        map.values().removeIf(id -> !owned.contains(id));
        return map.size() == cells.size() ? this : new EmoteWheel(map);
    }

    static EmoteWheel load(Connection c, UUID player) throws SQLException {
        Map<Integer, HarborId> map = new HashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT slot, cosmetic_id FROM cosmetics_equipped"
                                + " WHERE uuid = ? AND slot LIKE 'emote_wheel_%'")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int cell = cellOf(rs.getString(1));
                    if (cell >= 0) {
                        int at = cell;
                        HarborId.tryParse(rs.getString(2)).ifPresent(id -> map.put(at, id));
                    }
                }
            }
        }
        return map.isEmpty() ? EMPTY : new EmoteWheel(map);
    }

    private static int cellOf(String slot) {
        if (!slot.startsWith(KEY)) {
            return -1;
        }
        try {
            int cell = Integer.parseInt(slot.substring(KEY.length()));
            return cell >= 0 && cell < CELLS && cell != MAIN ? cell : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Saves one outer cell (null empties it). */
    public static void save(Connection c, UUID player, int cell, @Nullable HarborId emote)
            throws SQLException {
        String slot = KEY + cell;
        if (emote == null) {
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "DELETE FROM cosmetics_equipped WHERE uuid = ? AND slot = ?")) {
                ps.setString(1, player.toString());
                ps.setString(2, slot);
                ps.executeUpdate();
            }
            return;
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO cosmetics_equipped (uuid, slot, cosmetic_id) VALUES (?, ?, ?)"
                                + " ON DUPLICATE KEY UPDATE cosmetic_id = VALUES(cosmetic_id)")) {
            ps.setString(1, player.toString());
            ps.setString(2, slot);
            ps.setString(3, emote.toString());
            ps.executeUpdate();
        }
    }
}

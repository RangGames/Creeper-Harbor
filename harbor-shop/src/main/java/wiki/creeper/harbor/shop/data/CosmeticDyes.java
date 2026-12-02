package wiki.creeper.harbor.shop.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.PlayerComponent;

/**
 * Dye colors a player picked for their dyeable cosmetics (proposed; the HMCCosmetics dye menu).
 * Stored in cosmetics_owned.dye (0xRRGGBB, null = the model's own color), so a color goes away with
 * the ownership row. An immutable value kept as its own player component; changes are written at
 * once, so the component's save function does nothing.
 *
 * @param colors cosmetic → RGB color
 */
public record CosmeticDyes(Map<HarborId, Integer> colors) {

    public static final CosmeticDyes EMPTY = new CosmeticDyes(Map.of());

    public static final PlayerComponent<CosmeticDyes> COMPONENT =
            new PlayerComponent<>(
                    "shop_dye", (c, uuid, season) -> load(c, uuid), (c, uuid, season, v) -> {});

    public CosmeticDyes {
        colors = Map.copyOf(colors);
    }

    /** The chosen color, or null for the model's own color. */
    public @Nullable Integer color(HarborId cosmetic) {
        return colors.get(cosmetic);
    }

    public CosmeticDyes with(HarborId cosmetic, @Nullable Integer rgb) {
        Map<HarborId, Integer> map = new HashMap<>(colors);
        if (rgb == null) {
            map.remove(cosmetic);
        } else {
            map.put(cosmetic, rgb);
        }
        return new CosmeticDyes(map);
    }

    static CosmeticDyes load(Connection c, UUID player) throws SQLException {
        Map<HarborId, Integer> map = new HashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT cosmetic_id, dye FROM cosmetics_owned"
                                + " WHERE uuid = ? AND dye IS NOT NULL")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int rgb = rs.getInt(2) & 0xFFFFFF;
                    HarborId.tryParse(rs.getString(1)).ifPresent(id -> map.put(id, rgb));
                }
            }
        }
        return map.isEmpty() ? EMPTY : new CosmeticDyes(map);
    }

    /**
     * Saves one color (null clears it).
     *
     * @return false if the player does not own the cosmetic (no row)
     */
    public static boolean save(Connection c, UUID player, HarborId cosmetic, @Nullable Integer rgb)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE cosmetics_owned SET dye = ? WHERE uuid = ? AND cosmetic_id = ?")) {
            if (rgb == null) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setInt(1, rgb & 0xFFFFFF);
            }
            ps.setString(2, player.toString());
            ps.setString(3, cosmetic.toString());
            return ps.executeUpdate() == 1;
        }
    }
}

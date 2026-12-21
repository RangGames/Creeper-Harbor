package wiki.creeper.harbor.social.hud;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;

/** One right-aligned HUD strip, independent of the profile and notice animation. */
record WorldStatus(Component phase, Component clock, Component location, int mapScale) {
    static final String PLACES = "world_hud.places.";

    // Match CastContext.timeKey including the wrap through Minecraft tick zero.
    static String phase(long tick) {
        return tick >= 23000 || tick < 1000
                ? "dawn"
                : tick < 12000 ? "day" : tick < 13800 ? "dusk" : "night";
    }

    static String clock(long tick) {
        long minutes = ((tick + 6000) % 24000) * 60 / 1000;
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    static WorldStatus read(HarborApi api, Player player, boolean worldEnabled) {
        long time = player.getWorld().getTime();
        MessageService msg = api.messages();
        Component place;
        if (api.infra().serverId().equals("lobby")) place = msg.get(PLACES + "lobby");
        else if (worldEnabled) place = WorldLocation.resolve(api, player);
        else place = fallback(msg, player.getWorld().getName());
        return new WorldStatus(
                msg.get("world_hud." + phase(time)),
                Component.text(clock(time), NamedTextColor.WHITE),
                place,
                mapScale(api, player));
    }

    static Component fallback(MessageService msg, String world) {
        return msg.get(PLACES + (msg.has(PLACES + world) ? world : "unknown"));
    }

    private static int mapScale(HarborApi api, Player player) {
        if (!api.content().snapshot().single(Balance.TYPE).bool("fx_settings.minimap", false))
            return 0;
        var view = api.fx().view(player, FxOption.HUD);
        if (view == null) return 0;
        int mask = view.get(FxShared.HUD_BASE + FxShared.H_WIDGETS);
        if ((mask & FxShared.W_MAP) == 0
                || (mask & (FxShared.W_BOSS | FxShared.W_CARD | FxShared.W_COMBO)) != 0) return 0;
        return (mask & FxShared.W_MAP_SMALL) != 0 ? 1 : (mask & FxShared.W_MAP_LARGE) != 0 ? 3 : 2;
    }

    void draw(StatusLine line) {
        // Keep the first strip of the existing pack for every optional minimap size.
        int code = 32 + mapScale * 16;
        line.sprite(14, code, 0, '\ue360', 104);
        line.sprite(14, code + 1, 0, '\ue361', 104);

        float left = 6.5f;
        float phaseX = 96.5f - GlyphText.width(phase);
        float clockX = phaseX - 4 - GlyphText.width(clock);
        float available = clockX - 4 - left;
        Component place = location;
        if (GlyphText.width(place) > available) {
            place =
                    Journal.fit(
                            PlainTextComponentSerializer.plainText().serialize(place),
                            available,
                            false);
        }
        line.label(14, code + 2, left, place.color(TextColor.color(0x9bf4e2)));
        line.label(14, code + 2, clockX, clock);
        line.label(14, code + 2, phaseX, phase);
    }
}

package wiki.creeper.harbor.shop.cosmetic;

import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.donor.DonorTier;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ChatTags;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.data.ShopProfile;

/**
 * Chat line tags (Core ChatTags, proposed): {@code <chat_icon>} = the equipped chat icon cosmetic's
 * glyph, else the donor tier's icon; {@code <title>} = the equipped title (Season), framed by the
 * equipped title frame's glyph on both sides, else in gray brackets. Both end with a space and are
 * empty when there is nothing to show. Main thread.
 */
public final class ChatDecor {

    private final ShopRuntime rt;

    public ChatDecor(ShopRuntime rt) {
        this.rt = rt;
    }

    public void register(Plugin plugin) {
        ChatTags tags = rt.api().chatTags();
        tags.register(plugin, ChatTags.CHAT_ICON, this::icon);
        tags.register(plugin, ChatTags.TITLE, this::title);
    }

    Component icon(Player player) {
        ShopProfile profile = rt.profile(player.getUniqueId());
        String glyph = styled(equippedDef(profile, CosmeticDef.Category.CHAT_ICON));
        if (glyph == null && profile.tier() != DonorTier.NONE) {
            String perk = rt.settings().perk(profile.tier()).chatIcon();
            glyph = perk.isBlank() ? null : perk;
        }
        if (glyph == null) {
            return Component.empty();
        }
        return render(glyph).append(Component.space());
    }

    Component title(Player player) {
        UUID uuid = player.getUniqueId();
        Optional<Component> title = SeasonServices.titles().equippedDisplay(uuid);
        if (title.isEmpty()) {
            return Component.empty();
        }
        var equipped = equippedDef(rt.profile(uuid), CosmeticDef.Category.TITLE_FRAME);
        var service = SeasonServices.titles();
        String name =
                service.equipped(uuid).flatMap(service::definition).map(d -> d.name()).orElse("");
        return framed(equipped, name, title.get());
    }

    /** Use the same badge and fallback as chat without changing either equipped slot. */
    public void preview(Player player, CosmeticDef frame, java.util.List<Component> lore) {
        var service = SeasonServices.titles();
        var uuid = player.getUniqueId();
        var selected = service.equipped(uuid).flatMap(service::definition);
        var messages = rt.api().messages();
        String name = selected.map(d -> d.name()).orElse(TitleFrames.sample());
        Component title = service.equippedDisplay(uuid).orElseGet(() -> render(name));
        lore.add(Component.empty());
        lore.add(
                messages.get(
                        selected.isPresent() ? "shop.wardrobe.preview" : "shop.wardrobe.sample"));
        lore.add(
                Component.empty()
                        .append(framed(frame, name, title))
                        .append(
                                messages.get(
                                        "shop.wardrobe.chat_example",
                                        net.kyori.adventure.text.minimessage.tag.resolver
                                                .Placeholder.unparsed(
                                                "player", player.getName()))));
        lore.add(
                messages.get(
                        selected.isPresent()
                                ? "shop.wardrobe.preview_hint"
                                : "shop.wardrobe.sample_hint"));
    }

    private Component framed(@Nullable CosmeticDef equipped, String name, Component title) {
        if (equipped != null) {
            var badge = TitleFrames.badge(equipped.id().path(), name);
            if (badge != null) return Component.empty().append(badge).append(Component.space());
        }
        String frame = styled(equipped);
        if (frame == null) {
            return Component.text("[", NamedTextColor.GRAY)
                    .append(title)
                    .append(Component.text("] ", NamedTextColor.GRAY));
        }
        Component f = render(frame);
        return f.append(Component.space())
                .append(title)
                .append(Component.space())
                .append(f)
                .append(Component.space());
    }

    private @Nullable CosmeticDef equippedDef(ShopProfile profile, CosmeticDef.Category slot) {
        HarborId id = profile.equipped().get(slot);
        return id == null ? null : rt.cosmetic(id).orElse(null);
    }

    /** Glyph with the cosmetic's opening color tag, or null if it has no glyph. */
    private static @Nullable String styled(@Nullable CosmeticDef def) {
        if (def == null) {
            return null;
        }
        String glyph = def.glyph();
        if (glyph == null || glyph.isBlank()) {
            return null;
        }
        String color = def.color();
        return color == null ? glyph : color + glyph;
    }

    private Component render(String mini) {
        try {
            return MiniMessage.miniMessage().deserialize(mini, rt.api().ui().glyphs());
        } catch (RuntimeException e) {
            return Component.text(mini);
        }
    }
}

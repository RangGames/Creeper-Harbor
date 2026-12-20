package wiki.creeper.harbor.core.item;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.GatheringDrops;

public final class UsageTags {
    private static volatile java.util.Map<String, Component> labels = java.util.Map.of();

    public static @org.jspecify.annotations.Nullable Component label(String model) {
        return labels.get(model);
    }

    public static void publish(java.util.Map<String, java.util.Set<String>> input) {
        var out = new java.util.HashMap<String, Component>();
        input.forEach(
                (key, tags) -> {
                    var label = Component.text();
                    for (String tag : tags) {
                        var text =
                                Component.text(
                                        "#" + tag,
                                        net.kyori.adventure.text.format.TextColor.color(0xffdc24));
                        int w =
                                (int) Math.ceil(wiki.creeper.harbor.core.api.GlyphText.width(text))
                                        + 6;
                        int bars = (w + 6) / 7;
                        for (int i = 0; i < bars; i++) {
                            label.append(
                                    Component.text(
                                                    "\uea01",
                                                    net.kyori.adventure.text.format.TextColor.color(
                                                            0x211620))
                                            .font(net.kyori.adventure.key.Key.key("harbor:usage")));
                            label.append(space(-1));
                        }
                        label.append(space(3 - bars * 7))
                                .append(text)
                                .append(
                                        space(
                                                bars * 7
                                                        - 3
                                                        - (int)
                                                                Math.ceil(
                                                                        wiki.creeper.harbor.core.api
                                                                                .GlyphText.width(
                                                                                text))
                                                        + 3));
                    }
                    out.put(
                            key,
                            label.build()
                                    .decoration(
                                            net.kyori.adventure.text.format.TextDecoration.ITALIC,
                                            false));
                });
        labels = java.util.Map.copyOf(out);
    }

    private static Component space(int n) {
        return Component.text(wiki.creeper.harbor.core.api.GlyphText.space(n))
                .font(wiki.creeper.harbor.core.api.GlyphText.SPACE_FONT);
    }

    private UsageTags() {}

    static boolean apply(ItemStack stack, ItemId id) {
        var key = id.id();
        if (!key.hasPrefix("item/material/")) return false;
        String hints =
                switch (key.name()) {
                    case "boss_scale" -> "#제련  #장비제작  #조선소";
                    case "deep_crystal", "coral_fragment" -> "#장비제작  #조선소";
                    case "glow_ink_sac" -> "#제작";
                    default -> GatheringDrops.MATERIALS.contains(key.name()) ? "#요리" : "";
                };
        if (hints.isEmpty()) return false;
        return add(stack, hints);
    }

    static boolean add(ItemStack stack, String text) {
        var tag =
                Component.text(text, net.kyori.adventure.text.format.NamedTextColor.AQUA)
                        .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false);
        var old = stack.getData(DataComponentTypes.LORE);
        if (old != null && old.lines().contains(tag)) return false;
        var lines = new java.util.ArrayList<Component>();
        if (old != null) lines.addAll(old.lines());
        lines.add(tag);
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        return true;
    }
}

package wiki.creeper.harbor.core.item;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.GatheringDrops;

public final class UsageTags {
    private static final java.util.Map<String, Component> DEFAULTS = defaults();
    private static volatile java.util.Map<String, Component> labels = DEFAULTS;
    private static final java.util.regex.Pattern LEGACY =
            java.util.regex.Pattern.compile("#(?:요리|장비제작|제련|조선소|제작)(?: +#(?:요리|장비제작|제련|조선소|제작))*");

    private static java.util.Map<String, Component> defaults() {
        var map = new java.util.HashMap<String, java.util.Set<String>>();
        for (String key : GatheringDrops.VANILLA) map.put(key, java.util.Set.of("요리"));
        for (String name : GatheringDrops.MATERIALS)
            map.put("harbor:material/" + name, java.util.Set.of("요리"));
        map.put("harbor:material/boss_scale", java.util.Set.of("제련", "장비제작", "선박"));
        for (String key : java.util.List.of("deep_crystal", "coral_fragment"))
            map.put("harbor:material/" + key, java.util.Set.of("장비제작", "선박"));
        map.put("harbor:material/glow_ink_sac", java.util.Set.of("제작"));
        return render(map);
    }

    public static @org.jspecify.annotations.Nullable Component label(String model) {
        return labels.get(model);
    }

    public static void publish(java.util.Map<String, java.util.Set<String>> input) {
        var out = new java.util.HashMap<>(DEFAULTS);
        out.putAll(render(input));
        labels = java.util.Map.copyOf(out);
    }

    private static java.util.Map<String, Component> render(
            java.util.Map<String, java.util.Set<String>> input) {
        var out = new java.util.HashMap<String, Component>();
        input.forEach(
                (key, tags) -> {
                    var label = Component.text();
                    for (String tag : new java.util.TreeSet<>(tags)) {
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
        return java.util.Map.copyOf(out);
    }

    private static Component space(int n) {
        return Component.text(wiki.creeper.harbor.core.api.GlyphText.space(n))
                .font(wiki.creeper.harbor.core.api.GlyphText.SPACE_FONT);
    }

    private UsageTags() {}

    static boolean apply(ItemStack stack, ItemId id) {
        var key = id.id();
        if (!key.hasPrefix("item/material/")) return false;
        var label = label("harbor:material/" + key.name());
        return label != null && replace(stack, label);
    }

    public static boolean ingredient(ItemStack stack) {
        String key =
                switch (stack.getType()) {
                    case POTATO -> "minecraft:potato";
                    case BROWN_MUSHROOM -> "minecraft:brown_mushroom";
                    default -> "";
                };
        if (key.isEmpty()
                || stack.isDataOverridden(DataComponentTypes.ITEM_MODEL)
                || stack.hasData(DataComponentTypes.CUSTOM_NAME)) return false;
        var label = label(key);
        if (label == null) return false;
        var old = stack.getData(DataComponentTypes.LORE);
        if (old != null
                && !old.lines().isEmpty()
                && old.lines().stream().noneMatch(UsageTags::managed)) return false;
        return replace(stack, label);
    }

    private static boolean managed(Component line) {
        return managedText(
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(line));
    }

    public static boolean managedText(String text) {
        return text.startsWith("\uea01") || LEGACY.matcher(text).matches();
    }

    static java.util.List<Component> updated(java.util.List<Component> existing, Component label) {
        var lines = new java.util.ArrayList<>(existing);
        lines.removeIf(UsageTags::managed);
        if (lines.size() >= 256) return existing;
        lines.add(label);
        return lines;
    }

    private static boolean replace(ItemStack stack, Component label) {
        var old = stack.getData(DataComponentTypes.LORE);
        var before = old == null ? java.util.List.<Component>of() : old.lines();
        var after = updated(before, label);
        if (before.equals(after)) return false;
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(after));
        return true;
    }
}

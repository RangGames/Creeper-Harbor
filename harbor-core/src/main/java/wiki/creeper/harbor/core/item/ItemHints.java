package wiki.creeper.harbor.core.item;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.MessageService;

final class ItemHints {
    private ItemHints() {}

    static @Nullable String key(String id, String type) {
        if (id.startsWith("item/boss/summon_")) return "summon";
        if (id.startsWith("item/tool/bugnet")) return "net";
        return switch (id) {
            case "item/material/herb",
                    "item/material/berry",
                    "item/material/clam",
                    "item/material/octopus",
                    "item/material/seaweed",
                    "item/material/abalone",
                    "item/material/urchin",
                    "item/material/onion",
                    "item/material/cabbage",
                    "item/material/tomato" ->
                    "ingredient";
            case "item/material/glow_ink_sac",
                    "item/material/coral_fragment",
                    "item/material/deep_crystal",
                    "item/material/boss_scale" ->
                    "workshop";
            case "item/material/rpg_red_crab" -> "gift";
            case "item/gear/apprentice_harpoon", "item/gear/whaler_harpoon" -> "harpoon";
            case "item/islet/pearl" -> "islet";
            case "item/tool/rake" -> "rake";
            case "item/boat/repair_kit",
                    "item/tool/first_aid_bandage",
                    "item/tool/rescue_flare",
                    "item/tool/telescope",
                    "item/tool/nav_compass",
                    "item/tool/return_conch",
                    "item/tool/line_tape",
                    "item/tool/fish_finder",
                    "item/tool/treasure_map",
                    "item/tool/sea_chart",
                    "item/gear/cold_coat",
                    "item/gear/heat_boots",
                    "item/gear/diving_helmet" ->
                    id.substring(id.lastIndexOf('/') + 1);
            default ->
                    switch (type) {
                        case "line", "float", "reel" -> "part";
                        case "bait", "boat", "trap", "food", "rod" -> type;
                        default -> null;
                    };
        };
    }

    static boolean add(MessageService messages, ItemDef def, List<Component> out) {
        var key = key(def.id().id().path(), def.type().key());
        if (key == null || !messages.has("tooltip.quick_use." + key)) return false;
        out.add(messages.get("tooltip.quick_use." + key, Placeholder.unparsed("name", def.name())));
        return true;
    }
}

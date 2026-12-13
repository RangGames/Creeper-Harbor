package wiki.creeper.harbor.quest.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.quest.content.AchievementDef;

/**
 * Advancement JSON for achievements and loading them in memory only (no datapack, the same way as
 * the collection toasts: {@code UnsafeValues.loadAdvancement(key, json, false)}). Every advancement
 * has one impossible criterion that the plugin awards.
 */
final class AdvancementJson {

    static final String NAMESPACE = "harbor";
    static final String CRITERION = "done";

    private final Logger log;

    AdvancementJson(Logger log) {
        this.log = log;
    }

    static String rootPath(String tab) {
        return "achievement/" + tab + "/root";
    }

    static String path(String id) {
        return "achievement/" + id;
    }

    /**
     * Loads one advancement in memory (persist = false). UnsafeValues is deprecated as a whole
     * class in the Paper API but is the only runtime way to add an advancement without a datapack.
     */
    @SuppressWarnings("deprecation")
    boolean load(String path, String json) {
        NamespacedKey key = new NamespacedKey(NAMESPACE, path);
        try {
            if (Bukkit.getAdvancement(key) != null) {
                return true;
            }
            if (Bukkit.getUnsafe().loadAdvancement(Key.key(NAMESPACE, path), json, false) == null) {
                log.warn("업적 도전과제를 등록하지 못했습니다 {}: loadAdvancement returned null", path);
                return false;
            }
            return true;
        } catch (RuntimeException e) {
            log.warn("업적 도전과제를 등록하지 못했습니다 {}: {}", path, String.valueOf(e.getMessage()));
            return false;
        }
    }

    String root(AchievementDef.Tab tab) {
        JsonObject display = new JsonObject();
        display.add("icon", icon(tab.icon(), tab.model()));
        display.add("title", text(tab.title()));
        display.add("description", text(tab.description()));
        display.addProperty("background", tab.background());
        display.addProperty("show_toast", false);
        display.addProperty("announce_to_chat", false);
        display.addProperty("hidden", false);
        return advancement(null, display).toString();
    }

    String child(AchievementDef.Achievement a, String parentPath) {
        JsonObject display = new JsonObject();
        display.add("icon", icon(a.icon(), a.model()));
        display.add("title", text(a.title()));
        display.add("description", text(a.description()));
        display.addProperty("frame", a.frame());
        display.addProperty("show_toast", true);
        // our own chat line instead: the vanilla one would repeat on every join, since the
        // achieved ones are awarded again then
        display.addProperty("announce_to_chat", false);
        display.addProperty("hidden", a.hidden());
        return advancement(NAMESPACE + ":" + parentPath, display).toString();
    }

    private static JsonObject advancement(@Nullable String parent, JsonObject display) {
        JsonObject root = new JsonObject();
        if (parent != null) {
            root.addProperty("parent", parent);
        }
        JsonObject trigger = new JsonObject();
        trigger.addProperty("trigger", "minecraft:impossible");
        JsonObject criteria = new JsonObject();
        criteria.add(CRITERION, trigger);
        root.add("criteria", criteria);
        root.add("display", display);
        return root;
    }

    private static JsonObject icon(String item, @Nullable String model) {
        JsonObject icon = new JsonObject();
        icon.addProperty("id", item);
        if (model != null) {
            JsonObject components = new JsonObject();
            components.addProperty("minecraft:item_model", model);
            icon.add("components", components);
        }
        return icon;
    }

    private static JsonElement text(String miniMessage) {
        Component c =
                MiniMessage.miniMessage()
                        .deserialize(miniMessage)
                        .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
        return GsonComponentSerializer.gson().serializeToTree(c);
    }
}

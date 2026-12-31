package wiki.creeper.harbor.quest.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.QualityStars;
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
    private final Predicate<String> modelAvailable;

    private final java.util.function.BooleanSupplier icons;

    AdvancementJson(Logger log, Predicate<String> modelAvailable) {
        this(log, modelAvailable, () -> false);
    }

    AdvancementJson(
            Logger log,
            Predicate<String> modelAvailable,
            java.util.function.BooleanSupplier icons) {
        this.icons = icons;
        this.log = log;
        this.modelAvailable = modelAvailable;
    }

    static String rootPath(String tab) {
        return "achievement/" + tab + "/root";
    }

    static String path(String id) {
        return "achievement/" + id;
    }

    // Register in one pass. A single-entry call repositions every tree and resends every
    // online player's advancements, so doing it once per achievement is prohibitively expensive.
    @SuppressWarnings("deprecation")
    Set<String> register(AchievementIndex index) {
        Map<Key, String> batch = new LinkedHashMap<>();
        for (var tab : index.def.tabs())
            batch.put(Key.key(NAMESPACE, rootPath(tab.id())), root(tab));
        for (var a : index.def.achievements())
            batch.put(Key.key(NAMESPACE, path(a.id())), child(a, index.parent(a)));
        Map<Key, String> missing = new LinkedHashMap<>(batch);
        missing.keySet()
                .removeIf(
                        k ->
                                Bukkit.getAdvancement(new NamespacedKey(NAMESPACE, k.value()))
                                        != null);
        if (!missing.isEmpty()) {
            try {
                Bukkit.getUnsafe().loadAdvancements(missing, false);
            } catch (RuntimeException failure) {
                log.warn("업적 일괄 등록 실패, 개별 항목을 검사합니다", failure);
                for (var entry : missing.entrySet()) {
                    Key key = entry.getKey();
                    if (Bukkit.getAdvancement(new NamespacedKey(NAMESPACE, key.value())) != null)
                        continue;
                    try {
                        Bukkit.getUnsafe().loadAdvancement(key, entry.getValue(), false);
                    } catch (RuntimeException e) {
                        log.warn("도전과제를 등록하지 못했습니다 {}: {}", key, String.valueOf(e.getMessage()));
                    }
                }
            }
        }
        Set<String> registered = new HashSet<>();
        for (Key key : batch.keySet()) {
            if (Bukkit.getAdvancement(new NamespacedKey(NAMESPACE, key.value())) != null)
                registered.add(key.value());
            else log.warn("도전과제 등록 누락: {}", key);
        }
        return Set.copyOf(registered);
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
        // Species already have a collection toast and detailed stories have quest feedback.
        display.addProperty("show_toast", !quiet(a));
        // our own chat line instead: the vanilla one would repeat on every join, since the
        // achieved ones are awarded again then
        display.addProperty("announce_to_chat", false);
        display.addProperty("hidden", a.hidden());
        return advancement(NAMESPACE + ":" + parentPath, display).toString();
    }

    static boolean quiet(AchievementDef.Achievement a) {
        return switch (a.objective().type()) {
            case "species", "network_quest", "lobby_quest", "skill" -> true;
            case "quest" -> a.id().startsWith("q_");
            default -> false;
        };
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

    private JsonObject icon(String item, @Nullable String model) {
        JsonObject icon = new JsonObject();
        icon.addProperty("id", item);
        // A model listed in item content can be absent from the pack served to the player.
        if (model != null && modelAvailable.test(model)) {
            JsonObject components = new JsonObject();
            components.addProperty("minecraft:item_model", model);
            icon.add("components", components);
        }
        return icon;
    }

    private JsonElement text(String miniMessage) {
        Component c =
                MiniMessage.miniMessage()
                        .deserialize(miniMessage)
                        .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
        return GsonComponentSerializer.gson()
                .serializeToTree(QualityStars.decorate(c, icons.getAsBoolean()));
    }
}

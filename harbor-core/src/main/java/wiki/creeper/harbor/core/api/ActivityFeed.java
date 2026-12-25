package wiki.creeper.harbor.core.api;

import java.util.function.BiPredicate;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/** Optional main-thread HUD. A rejected entry keeps its original delivery path. */
public final class ActivityFeed {
    private ActivityFeed() {}

    public record Entry(
            String category,
            String text,
            long count,
            double size,
            int stars,
            long gold,
            int target) {
        public Entry(String category, String text, int count, double size, int stars) {
            this(category, text, count, size, stars, 0, 0);
        }

        public static Entry amount(String category, String text, long count) {
            return new Entry(category, text, count, 0, 0, 0, 0);
        }
    }

    private static volatile @Nullable BiPredicate<Player, Entry> sink;

    public static void register(@Nullable BiPredicate<Player, Entry> receiver) {
        sink = receiver;
    }

    public static boolean offer(Player player, Entry entry) {
        var receiver = sink;
        return receiver != null && Bukkit.isPrimaryThread() && receiver.test(player, entry);
    }

    private static boolean simple(Component part) {
        return part instanceof TextComponent
                && part.clickEvent() == null
                && part.hoverEvent() == null
                && part.insertion() == null
                && part.children().stream().allMatch(ActivityFeed::simple);
    }

    // HUD positioning needs a known text width. Unknown translations stay in native chat.
    static String label(Component name) {
        if (simple(name)) return PlainTextComponentSerializer.plainText().serialize(name);
        if (!(name instanceof net.kyori.adventure.text.TranslatableComponent t)
                || !t.children().isEmpty()
                || t.clickEvent() != null
                || t.hoverEvent() != null
                || t.insertion() != null
                || !t.arguments().isEmpty()) return "";
        return switch (t.key()) {
            case "item.minecraft.potato" -> "감자";
            case "item.minecraft.iron_ingot" -> "철 주괴";
            case "item.minecraft.gold_ingot" -> "금 주괴";
            case "item.minecraft.gunpowder" -> "화약";
            case "item.minecraft.redstone" -> "레드스톤 가루";
            case "item.minecraft.string" -> "실";
            case "item.minecraft.slime_ball" -> "슬라임볼";
            case "item.minecraft.sugar" -> "설탕";
            case "block.minecraft.brown_mushroom" -> "갈색 버섯";
            case "item.minecraft.glass_bottle" -> "유리병";
            case "item.minecraft.magma_cream" -> "마그마 크림";
            case "item.minecraft.chorus_fruit" -> "후렴과";
            default -> "";
        };
    }

    static boolean item(Player player, Component name, int count) {
        return sink != null && offer(player, Entry.amount("획득", label(name), count));
    }

    public static boolean purchase(Player player, Component name, int count, long price) {
        return sink != null && offer(player, new Entry("구매", label(name), count, 0, 0, -price, 0));
    }

    public static boolean notice(Audience audience, String key, Component message) {
        if (sink == null || !(audience instanceof Player player)) return false;
        Entry entry = transientNotice(key, message);
        return entry != null && offer(player, entry);
    }

    static @Nullable Entry transientNotice(String key, Component message) {
        String category =
                switch (key) {
                    case "fishing.result.released",
                            "fishing.result.line_broke",
                            "fishing.result.escaped",
                            "fishing.cleanup" ->
                            "낚시";
                    case "npc.reputation.gained" -> "평판";
                    case "rpg.crab_gold" -> "골드";
                    case "gather.got" -> "채집";
                    case "gather.bonus" -> "협동";
                    case "gather.pair" -> "우정";
                    case "economy.busy",
                            "economy.sell.nothing",
                            "economy.lock.locked",
                            "economy.lock.unlocked" ->
                            "상태";
                    default -> "";
                };
        if (category.isEmpty() || !simple(message)) return null;
        String text = PlainTextComponentSerializer.plainText().serialize(message).strip();
        if (key.equals("gather.got") || key.equals("gather.bonus")) {
            String suffix = " 아이템을 1개 얻었습니다. (인벤토리)";
            if (!text.endsWith(suffix)) return null;
            return Entry.amount(
                    category,
                    text.substring(0, text.length() - suffix.length()).replace("[협동 보너스] ", ""),
                    1);
        }
        return Entry.amount(category, text, 0);
    }
}

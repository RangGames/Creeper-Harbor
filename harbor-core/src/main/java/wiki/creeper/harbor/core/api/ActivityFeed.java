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
            int target,
            int cents) {
        public Entry(
                String category,
                String text,
                long count,
                double size,
                int stars,
                long gold,
                int target) {
            this(category, text, count, size, stars, gold, target, 0);
        }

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
                    case "economy.busy" -> "거래";
                    case "economy.sell.nothing" -> "판매";
                    case "economy.lock.locked", "economy.lock.unlocked" -> "잠금";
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
        if (key.equals("fishing.result.released")) {
            String suffix = "을(를) 도감에 기록하고 바다로 돌려보냈습니다.";
            if (!text.endsWith(suffix)) return null;
            text = text.substring(0, text.length() - suffix.length()) + " · 도감 기록 후 방류";
        }
        if (key.equals("npc.reputation.gained") || key.equals("rpg.crab_gold")) {
            boolean gold = key.equals("rpg.crab_gold");
            String prefix = gold ? "꽃게 사냥 · +" : "항구 평판 +";
            String suffix = gold ? " 골드" : "";
            if (!text.startsWith(prefix) || !text.endsWith(suffix)) return null;
            try {
                long amount =
                        Long.parseLong(
                                text.substring(prefix.length(), text.length() - suffix.length())
                                        .replace(",", ""));
                if (amount <= 0) return null;
                return gold
                        ? new Entry(category, "꽃게 사냥", 1, 0, 0, amount, 0)
                        : Entry.amount(category, "항구", amount);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        if (key.equals("gather.pair")) return Entry.amount(category, "함께 채집", 1);
        if (key.equals("fishing.cleanup")) return Entry.amount(category, "바다 청소 · 쓰레기", 1);
        return Entry.amount(
                category,
                switch (key) {
                    case "economy.busy" -> "거래 처리 중이에요. 잠시만 기다려 주세요.";
                    case "economy.sell.nothing" -> "팔 수 있는 물고기가 없어요.";
                    case "economy.lock.locked" -> "일괄 판매·경매·제작·납품·기부·방류 제외";
                    case "economy.lock.unlocked" -> "아이템 잠금 해제";
                    case "fishing.result.line_broke" -> "낚싯줄이 끊어졌어요.";
                    case "fishing.result.escaped" -> "물고기가 달아났어요.";
                    default -> text;
                },
                0);
    }
}

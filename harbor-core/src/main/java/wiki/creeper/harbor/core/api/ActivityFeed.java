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

    public record Entry(String category, String text, int count, double size, int stars) {}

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

    static boolean item(Player player, Component name, int count) {
        return sink != null
                && simple(name)
                && offer(
                        player,
                        new Entry(
                                "획득",
                                PlainTextComponentSerializer.plainText().serialize(name),
                                count,
                                0,
                                0));
    }

    public static boolean notice(Audience audience, String key, Component message) {
        if (sink == null || !(audience instanceof Player player)) return false;
        String category =
                switch (key) {
                    case "quest.accepted",
                            "quest.ready",
                            "quest.ready_self",
                            "quest.completed",
                            "quest.abandoned" ->
                            "퀘스트";
                    case "quest.achievement.done" -> "업적";
                    case "gold.received",
                            "rpg.crab_gold",
                            "economy.sell.done",
                            "economy.big_deal.done",
                            "boss.reward.gold" ->
                            "골드";
                    case "fishing.result.released",
                            "fishing.result.line_broke",
                            "fishing.result.escaped",
                            "fishing.cleanup" ->
                            "낚시";
                    case "economy.mail.arrived", "economy.mail.claimed" -> "우편";
                    case "npc.reputation.gained", "npc.reputation.tier_up" -> "평판";
                    case "npc.affinity.level_up" -> "친밀도";
                    case "collection.milestone" -> "도감";
                    case "jobs.advance.done" -> "전직";
                    default -> "";
                };
        if (category.isEmpty() || !simple(message)) return false;
        String text =
                PlainTextComponentSerializer.plainText()
                        .serialize(message)
                        .replace("[퀘스트] ", "")
                        .replace("[퀘스트 완료] ", "완료 · ")
                        .replace("✦ 업적 달성!", "달성 ·")
                        .strip();
        return offer(player, new Entry(category, text, 0, 0, 0));
    }
}

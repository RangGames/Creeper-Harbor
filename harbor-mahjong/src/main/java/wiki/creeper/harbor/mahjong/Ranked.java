package wiki.creeper.harbor.mahjong;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.MessageService;

/**
 * Ranked mahjong: a first-come queue of four humans, then a half game with fixed rules. Rating
 * change per match (in points, kept in tenths): (final score − 30000) / 1000 + uma 20/10/−10/−20,
 * and oka 20 for first. A seat that leaves is played on by a bot and still counts for its owner.
 */
final class Ranked {

    /** Return point of the rating formula (proposed value, as the usual 25000/30000 rule). */
    static final int TARGET = 30000;

    /** Uma by place, in points (proposed value). */
    static final int[] UMA = {20, 10, -10, -20};

    /** Oka for first, in points: (30000 − 25000) × 4 / 1000 (proposed value). */
    static final int OKA = 20;

    /** Tier floors in tenths of a point, low to high (proposed values). */
    static final int[] TIER_MIN = {Integer.MIN_VALUE, 2000, 4000, 6000, 8000};

    static final String[] TIER_KEYS = {"bronze", "silver", "gold", "platinum", "diamond"};

    private final Set<UUID> queue = new LinkedHashSet<>();
    private final MessageService msg;
    private final Records records;
    private final Executor main;

    Ranked(MessageService msg, Records records, Executor main) {
        this.msg = msg;
        this.records = records;
        this.main = main;
    }

    /** Rating change in tenths of a point for a final score and place (0 = first). */
    static int delta(int score, int place) {
        int tenths = Math.round((score - TARGET) / 100f);
        return tenths + UMA[place] * 10 + (place == 0 ? OKA * 10 : 0);
    }

    static String tierKey(int rating) {
        int t = 0;
        for (int i = 0; i < TIER_MIN.length; i++) {
            if (rating >= TIER_MIN[i]) {
                t = i;
            }
        }
        return TIER_KEYS[t];
    }

    static String points(int tenths) {
        return String.format(Locale.ROOT, "%.1f", tenths / 10.0);
    }

    Component tier(int rating) {
        return msg.get("mahjong.rank.tier." + tierKey(rating));
    }

    boolean queued(UUID id) {
        return queue.contains(id);
    }

    /** Joins or leaves the queue. */
    void toggle(Player p) {
        if (queue.remove(p.getUniqueId())) {
            msg.send(p, "mahjong.rank.left_queue");
            return;
        }
        queue.add(p.getUniqueId());
        msg.send(p, "mahjong.rank.joined_queue");
    }

    void remove(UUID id) {
        queue.remove(id);
    }

    /**
     * Once a second: drops players who left or sat down, shows the count, and returns four players
     * (in random seat order) when there are enough.
     */
    List<Player> poll(java.util.function.Predicate<UUID> seated) {
        List<Player> ready = new ArrayList<>(4);
        queue.removeIf(id -> Bukkit.getPlayer(id) == null || seated.test(id));
        for (UUID id : queue) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                ready.add(p);
            }
        }
        if (ready.size() >= 4) {
            List<Player> four = new ArrayList<>(ready.subList(0, 4));
            for (Player p : four) {
                queue.remove(p.getUniqueId());
            }
            Collections.shuffle(four);
            return four;
        }
        for (Player p : ready) {
            p.sendActionBar(
                    msg.get(
                            "mahjong.rank.waiting",
                            Placeholder.unparsed("n", Integer.toString(ready.size()))));
        }
        return List.of();
    }

    /** End of a ranked match: rating for each seat's owner, told to them if they are still on. */
    void finish(Table t, java.util.function.BiConsumer<UUID, Component> tell) {
        for (int s = 0; s < 4; s++) {
            UUID owner = t.owners[s];
            if (owner == null) {
                continue;
            }
            int place = t.game.rank(s);
            int d = delta(t.game.score(s), place);
            var _ =
                    records.addRank(owner, t.ownerNames[s], place, d)
                            .whenCompleteAsync(
                                    (rating, err) -> {
                                        if (err != null || rating == null) {
                                            return;
                                        }
                                        tell.accept(
                                                owner,
                                                msg.get(
                                                        "mahjong.rank.result",
                                                        Placeholder.unparsed(
                                                                "place",
                                                                Integer.toString(place + 1)),
                                                        Placeholder.unparsed(
                                                                "delta",
                                                                (d >= 0 ? "+" : "") + points(d)),
                                                        Placeholder.unparsed(
                                                                "rating", points(rating)),
                                                        Placeholder.component(
                                                                "tier", tier(rating))));
                                    },
                                    main);
        }
    }
}

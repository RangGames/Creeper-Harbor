package wiki.creeper.harbor.economy.service;

import java.util.*;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.season.api.TitleService;

/** Personal cooking records, independent of item transfers and inn deliveries. */
final class TastingBook {
    private TastingBook() {}

    record Page(String key, List<String> dishes, int split) {
        CookOrder.History history(CookOrder.Book book, String name) {
            return book.get("harbor:recipe/" + name);
        }

        private List<String> days(CookOrder.Book book, List<String> group) {
            return group.stream()
                    .map(name -> history(book, name))
                    .filter(h -> h.count() > 0)
                    .map(CookOrder.History::firstDay)
                    .sorted()
                    .toList();
        }

        Progress progress(CookOrder.Book book) {
            var dates = new ArrayList<String>();
            if (split == 0) dates.addAll(days(book, dishes).stream().limit(2).toList());
            else {
                days(book, dishes.subList(0, split)).stream().findFirst().ifPresent(dates::add);
                days(book, dishes.subList(split, dishes.size())).stream()
                        .findFirst()
                        .ifPresent(dates::add);
            }
            int best = dishes.stream().mapToInt(name -> history(book, name).best()).max().orElse(0);
            return new Progress(
                    dates.size(), dates.size() == 2 ? Collections.max(dates) : "", best);
        }
    }

    record Progress(int count, String firstDay, int best) {}

    static final List<Page> PAGES =
            List.of(
                    new Page(
                            "first",
                            List.of("salt_mackerel", "harbor_jerky", "stuffed_fish_potato"),
                            0),
                    new Page(
                            "second",
                            List.of("clam_soup", "abalone_broth", "bay_roll", "tidal_salad"),
                            2),
                    new Page(
                            "third",
                            List.of("river_mushroom", "trout_roast", "coral_kebab", "fjord_braise"),
                            0));

    static boolean complete(CookOrder.Book book) {
        return PAGES.stream().allMatch(page -> page.progress(book).count() == 2);
    }

    static void award(HarborApi api, Player player, CookOrder.Book book) {
        if (!complete(book)) return;
        var uuid = player.getUniqueId();
        var title = TitleId.of("inn_regular");
        api.service(TitleService.class)
                .ifPresent(
                        service -> {
                            if (service.has(uuid, title)) return;
                            var ignored =
                                    service.grant(uuid, title, "kitchen:inn_regular")
                                            .thenAccept(
                                                    result -> {
                                                        if (result == TitleService.Grant.GRANTED
                                                                && player.isOnline())
                                                            api.messages()
                                                                    .send(
                                                                            player,
                                                                            "inn_book.complete");
                                                    });
                        });
    }
}

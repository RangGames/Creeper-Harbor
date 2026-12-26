package wiki.creeper.harbor.economy.service;

import java.time.LocalDate;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.*;
import wiki.creeper.harbor.common.ledger.*;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.economy.content.RecipeDef;

final class MealOrders {
    private final HarborApi api;
    private final SellService sell;
    private final MailManager mail;
    private final CraftManager craft;

    private record Offer(ItemDef food, long price, int limit, String key) {}

    MealOrders(HarborApi api, SellService sell, MailManager mail, CraftManager craft) {
        this.craft = craft;
        this.api = api;
        this.sell = sell;
        this.mail = mail;
    }

    private long basis(RecipeDef recipe) {
        var all = api.content().snapshot();
        long value = 0;
        boolean harvested = false;
        for (var line : recipe.ingredients()) {
            if (line instanceof RecipeDef.FishMatch m) {
                int min =
                        all.all(FishDef.TYPE).values().stream()
                                .filter(CraftMath::ingredientSpecies)
                                .filter(
                                        f ->
                                                (m.gradeMin() == null
                                                                || f.grade()
                                                                        .isAtLeast(m.gradeMin()))
                                                        && (m.fishAny().isEmpty()
                                                                || m.fishAny().contains(f.id()))
                                                        && (m.region() == null
                                                                || f.region().equals(m.region())))
                                .mapToInt(FishDef::basePrice)
                                .min()
                                .orElse(0);
                if (min <= 0) return 0;
                value += (long) min * m.count();
                harvested = true;
            } else if (line instanceof RecipeDef.Item i) {
                var item = all.get(ItemDef.TYPE, i.item().id());
                if (item.isEmpty()) return 0;
                if (item.get().buyPrice().isEmpty()
                        && GatheringDrops.MATERIALS.contains(i.item().id().name()))
                    harvested = true;
                value += (long) item.get().sellPrice().orElse(3) * i.count();
            } else if (line instanceof RecipeDef.Vanilla v) {
                value += (long) (v.key().equals("minecraft:brown_mushroom") ? 3 : 2) * v.count();
            }
        }
        return harvested ? Math.max(1, value / Math.max(1, recipe.amount())) : 0;
    }

    private List<Offer> offers(LocalDate day, Player player) {
        var snap = api.content().snapshot();
        var recipes =
                new ArrayList<>(
                        snap.all(RecipeDef.TYPE).values().stream()
                                .filter(r -> r.category() == RecipeDef.Category.FOOD)
                                .sorted(Comparator.comparing(RecipeDef::id))
                                .toList());
        Collections.shuffle(recipes, new Random(day.toEpochDay()));
        // Keep the same three daily quotas for every player, even after a mid-day unlock.
        recipes.sort(Comparator.comparing(r -> !RecipeDef.Unlock.NONE.equals(r.unlock())));
        List<Offer> offers = new ArrayList<>();
        for (var recipe : recipes) {
            boolean gated = !RecipeDef.Unlock.NONE.equals(recipe.unlock());
            if (gated && craft.lockReason(player, recipe) != null) continue;
            var item = snap.get(ItemDef.TYPE, recipe.result().id());
            if (item.isEmpty() || !item.get().tradeable() || item.get().buyPrice().isPresent())
                continue;
            long value = basis(recipe);
            if (value <= 0) continue;
            int i = gated ? Math.max(3, offers.size()) : offers.size();
            int limit =
                    switch (i) {
                        case 0 -> 10;
                        case 1 -> 5;
                        case 2 -> 3;
                        default -> 20;
                    };
            int rate = i == 2 ? 150 : i < 2 ? 130 : 110;
            offers.add(
                    new Offer(
                            item.get(),
                            (value * rate + 99) / 100,
                            limit,
                            i < 3 ? "inn:" + i : "inn:regular"));
        }
        return offers;
    }

    private Component msg(String key) {
        return api.messages().get("economy.inn." + key);
    }

    void open(Player p) {
        var day = api.time().gameDay();
        var uuid = p.getUniqueId();
        var _ =
                api.database()
                        .async(
                                c -> {
                                    Map<String, Integer> map = new HashMap<>();
                                    try (var st =
                                            c.prepareStatement(
                                                    "SELECT shop_entry,count FROM shop_limit WHERE uuid=? AND day=? AND shop_entry LIKE 'inn:%'")) {
                                        st.setString(1, uuid.toString());
                                        st.setObject(2, day);
                                        try (var rs = st.executeQuery()) {
                                            while (rs.next())
                                                map.put(rs.getString(1), rs.getInt(2));
                                        }
                                    }
                                    return map;
                                })
                        .whenCompleteAsync(
                                (counts, err) -> {
                                    if (!p.isOnline()) return;
                                    if (err != null) {
                                        p.sendMessage(msg("failed"));
                                        return;
                                    }
                                    Menu menu = new Menu(msg("title"), 6);
                                    List<Offer> list = offers(day, p);
                                    for (int i = 0; i < Math.min(list.size(), 54); i++) {
                                        var offer = list.get(i);
                                        int count = counts.getOrDefault(offer.key(), 0);
                                        var icon = api.items().create(offer.food(), 1);
                                        var price =
                                                api.messages()
                                                        .get(
                                                                "economy.inn.price",
                                                                Placeholder.unparsed(
                                                                        "gold_amount",
                                                                        Long.toString(
                                                                                offer.price())),
                                                                Placeholder.unparsed(
                                                                        "count",
                                                                        count
                                                                                + "/"
                                                                                + offer.limit()));
                                        menu.button(
                                                i,
                                                MenuIcons.of(
                                                        icon,
                                                        Component.text(offer.food().name()),
                                                        List.of(
                                                                msg(
                                                                        offer.key()
                                                                                        .equals(
                                                                                                "inn:regular")
                                                                                ? "regular"
                                                                                : i == 2
                                                                                        ? "special"
                                                                                        : "order"),
                                                                price,
                                                                msg("tip"))),
                                                e -> {
                                                    p.closeInventory();
                                                    int n =
                                                            Math.min(
                                                                    offer.limit() - count,
                                                                    available(p, offer).size());
                                                    if (n <= 0) {
                                                        p.sendMessage(msg("none"));
                                                        return;
                                                    }
                                                    int bonus =
                                                            !offer.key().equals("inn:regular")
                                                                            && counts.getOrDefault(
                                                                                                    "inn:0",
                                                                                                    0)
                                                                                            + counts
                                                                                                    .getOrDefault(
                                                                                                            "inn:1",
                                                                                                            0)
                                                                                            + counts
                                                                                                    .getOrDefault(
                                                                                                            "inn:2",
                                                                                                            0)
                                                                                            + n
                                                                                    == 18
                                                                    ? 10
                                                                    : 0;
                                                    var line =
                                                            api.messages()
                                                                    .get(
                                                                            "economy.inn.confirm",
                                                                            Placeholder.unparsed(
                                                                                    "name",
                                                                                    offer.food()
                                                                                            .name()),
                                                                            Placeholder.unparsed(
                                                                                    "amount",
                                                                                    Integer
                                                                                            .toString(
                                                                                                    n)),
                                                                            Placeholder.unparsed(
                                                                                    "gold_amount",
                                                                                    Long.toString(
                                                                                            n
                                                                                                            * offer
                                                                                                                    .price()
                                                                                                    + bonus)));
                                                    api.dialogs()
                                                            .confirm(
                                                                    p,
                                                                    msg("title"),
                                                                    List.of(line),
                                                                    msg("yes"),
                                                                    msg("no"),
                                                                    ok -> {
                                                                        if (ok && p.isOnline())
                                                                            deliver(
                                                                                    p, day, offer,
                                                                                    n, bonus);
                                                                    });
                                                });
                                    }
                                    menu.open(p);
                                },
                                org.bukkit.Bukkit.getScheduler()
                                        .getMainThreadExecutor(
                                                Objects.requireNonNull(
                                                        org.bukkit.Bukkit.getPluginManager()
                                                                .getPlugin("Harbor-Economy"))));
    }

    private List<Integer> available(Player p, Offer offer) {
        var content = p.getInventory().getStorageContents();
        var reserve = sell.reserve(p, content);
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < content.length; i++) {
            var stack = content[i];
            if (stack == null
                    || ItemLock.locked(stack)
                    || stack.isEmpty()
                    || MealIdentity.stars(stack) == 0
                    || !MealIdentity.cookedBy(stack, p)) continue;
            if (!(api.items().read(stack).orElse(null) instanceof HarborItem.Plain plain)
                    || !plain.id().equals(offer.food().id())) continue;
            for (int n = reserve.getOrDefault(i, 0);
                    n < stack.getAmount() && slots.size() < offer.limit();
                    n++) slots.add(i);
        }
        return slots;
    }

    private void deliver(Player p, LocalDate day, Offer offer, int n, int bonus) {
        var uuid = p.getUniqueId();
        var slots = available(p, offer);
        if (!api.time().gameDay().equals(day)
                || !offers(day, p).contains(offer)
                || slots.size() < n) {
            p.sendMessage(msg("none"));
            return;
        }
        var ticket = api.service(TradeGuard.class).orElseThrow().begin(uuid);
        if (ticket.isEmpty()) {
            api.messages().send(p, "economy.busy");
            return;
        }
        var inv = p.getInventory();
        List<ItemStack> held = new ArrayList<>();
        for (int index : new LinkedHashSet<>(slots.subList(0, n))) {
            var stack = Objects.requireNonNull(inv.getItem(index));
            int take = Collections.frequency(slots.subList(0, n), index);
            held.add(stack.asQuantity(take));
            inv.setItem(
                    index,
                    stack.getAmount() == take ? null : stack.asQuantity(stack.getAmount() - take));
        }
        String ref = "inn:" + UUID.randomUUID();
        long total = offer.price() * n + bonus;
        var _ =
                ticket.get()
                        .track(
                                api.currency()
                                        .atomic(
                                                List.of(
                                                        new LedgerEntry(
                                                                uuid,
                                                                Currency.GOLD,
                                                                total,
                                                                LedgerReason.ITEM_SELL,
                                                                ref)),
                                                c -> {
                                                    try (var st =
                                                            c.prepareStatement(
                                                                    "INSERT INTO shop_limit (uuid,shop_entry,day,count) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE count=count+VALUES(count)")) {
                                                        st.setString(1, uuid.toString());
                                                        st.setString(2, offer.key());
                                                        st.setObject(3, day);
                                                        st.setInt(4, n);
                                                        st.executeUpdate();
                                                    }
                                                    if (bonus > 0) {
                                                        try (var sum =
                                                                c.prepareStatement(
                                                                        "SELECT SUM(count) FROM shop_limit WHERE uuid=? AND day=? AND shop_entry IN ('inn:0','inn:1','inn:2')")) {
                                                            sum.setString(1, uuid.toString());
                                                            sum.setObject(2, day);
                                                            try (var rs = sum.executeQuery()) {
                                                                if (!rs.next()
                                                                        || rs.getInt(1) != 18)
                                                                    throw new LedgerException(
                                                                            LedgerError.REJECTED,
                                                                            "Order changed");
                                                            }
                                                        }
                                                    }
                                                    try (var st =
                                                            c.prepareStatement(
                                                                    "SELECT count FROM shop_limit WHERE uuid=? AND shop_entry=? AND day=?")) {
                                                        st.setString(1, uuid.toString());
                                                        st.setString(2, offer.key());
                                                        st.setObject(3, day);
                                                        try (var rs = st.executeQuery()) {
                                                            if (!rs.next()
                                                                    || rs.getInt(1) > offer.limit())
                                                                throw new LedgerException(
                                                                        LedgerError.REJECTED,
                                                                        "Daily meal limit");
                                                        }
                                                    }
                                                }))
                        .whenComplete(
                                (result, error) -> {
                                    if (error != null || !result.isOk()) {
                                        mail.giveOrMail(uuid, held, "sell_return", ref);
                                        if (p.isOnline()) p.sendMessage(msg("failed"));
                                    } else if (p.isOnline())
                                        api.messages()
                                                .send(
                                                        p,
                                                        "economy.inn.paid",
                                                        Placeholder.unparsed(
                                                                "gold_amount",
                                                                Long.toString(total)));
                                });
    }
}

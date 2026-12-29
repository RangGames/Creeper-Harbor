package wiki.creeper.harbor.core.api.mail;

import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryView;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.mail.DailyPlayStore.Receipt;
import wiki.creeper.harbor.core.api.mail.DailyPlayStore.Tier;
import wiki.creeper.harbor.core.currency.CurrencyManager;
import wiki.creeper.harbor.core.gui.DailyPlayMenu;
import wiki.creeper.harbor.core.task.Tasks;

/** Online time includes the lobby and idle players. No activity or movement requirement. */
final class DailyPlay {
    private final HarborApi api;
    private final Tasks tasks;
    private final MailManager mail;
    private final Logger log;
    private final CurrencyManager currency;
    private final Map<UUID, Long> since = new HashMap<>();
    private final Map<UUID, CompletableFuture<Void>> pending = new HashMap<>();
    private @Nullable ContentSnapshot loaded;
    private List<Tier> tiers = List.of();
    private boolean closing;

    private record Screen(DailyPlayMenu menu, Receipt receipt, List<Tier> schedule, long at) {}

    private final Map<UUID, Screen> screens = new HashMap<>();
    private final Map<UUID, InventoryView> requests = new HashMap<>();

    private void request(Player player) {
        UUID id = player.getUniqueId();
        if (!since.containsKey(id) || closing) return;
        requests.put(id, player.getOpenInventory());
        if (!pending.containsKey(id)) flush(id, System.currentTimeMillis());
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (UUID id : List.copyOf(screens.keySet())) {
            var screen = screens.get(id);
            Player p = Bukkit.getPlayer(id);
            if (screen == null || p == null || !screen.menu().showing(p)) {
                screens.remove(id);
                continue;
            }
            Receipt row = screen.receipt();
            long elapsed = row.elapsed() + Math.max(0, now - screen.at());
            int next = DailyPlayMenu.next(row.claimed());
            boolean reset = !row.day().equals(api.time().gameDay());
            if ((reset || (next < 4 && elapsed >= screen.schedule().get(next).minute() * 60000L))
                    && !pending.containsKey(id)) flush(id, now);
            if (!reset)
                screen.menu()
                        .refresh(
                                p,
                                DailyPlayMenu.draw(
                                        api.messages()::plainText,
                                        screen.schedule(),
                                        elapsed,
                                        row.claimed()));
        }
    }

    private void display(UUID id, Receipt row, List<Tier> schedule, long at) {
        var request = requests.remove(id);
        Player p = Bukkit.getPlayer(id);
        if (p == null || !since.containsKey(id)) return;
        var current = screens.get(id);
        if (current != null && current.menu().showing(p)) {
            screens.put(id, new Screen(current.menu(), row, schedule, at));
            current.menu()
                    .refresh(
                            p,
                            DailyPlayMenu.draw(
                                    api.messages()::plainText,
                                    schedule,
                                    row.elapsed(),
                                    row.claimed()));
        } else if (request != null
                && request.getPlayer().equals(p)
                && request.getTopInventory().equals(p.getOpenInventory().getTopInventory())) {
            var title =
                    DailyPlayMenu.draw(
                            api.messages()::plainText, schedule, row.elapsed(), row.claimed());
            var menu = new DailyPlayMenu(title, p, () -> p.performCommand("우편함"));
            menu.onBack(() -> request(p));
            menu.onClose(_ -> screens.remove(id));
            menu.open(p);
            if (menu.showing(p)) screens.put(id, new Screen(menu, row, schedule, at));
        }
    }

    DailyPlay(HarborApi api, Tasks tasks, MailManager mail, Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.mail = mail;
        this.log = log;
        currency = (CurrencyManager) api.currency();
    }

    void start() {
        var _ = tasks.timer(20, 20, this::tick);
        var _ =
                tasks.timer(
                        200,
                        200,
                        () -> {
                            long now = System.currentTimeMillis();
                            for (UUID id : List.copyOf(since.keySet()))
                                if (!pending.containsKey(id)) flush(id, now);
                        });
    }

    void join(Player p) {
        since.put(p.getUniqueId(), System.currentTimeMillis());
    }

    void quit(Player p) {
        UUID id = p.getUniqueId();
        flush(id, System.currentTimeMillis());
        since.remove(id);
        requests.remove(id);
        screens.remove(id);
    }

    void shutdown() {
        closing = true;
        long now = System.currentTimeMillis();
        for (UUID id : List.copyOf(since.keySet())) flush(id, now);
        try {
            CompletableFuture.allOf(pending.values().toArray(CompletableFuture<?>[]::new))
                    .get(10, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException
                | java.util.concurrent.TimeoutException ex) {
            log.error("Daily play flush failed", ex);
        }
    }

    void register(Commands commands) {
        commands.register(
                Commands.literal("접속보상")
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getSender() instanceof Player p) {
                                        request(p);
                                    }
                                    return 1;
                                })
                        .build(),
                "일일 접속 시간 및 보상",
                List.of("플레이보상"));
    }

    private void refresh() {
        var snap = api.content().snapshot();
        if (loaded == snap) return;
        Balance b = snap.single(Balance.TYPE);
        List<Tier> list = new ArrayList<>();
        for (String key : List.of("first", "second", "third", "fourth")) {
            String root = "daily_play." + key + ".";
            int minutes = (int) b.number(root + "minutes", 0);
            int amount = (int) b.number(root + "amount", 0);
            long gold = (long) b.number(root + "gold", 0);
            if (minutes <= 0
                    || minutes > 1440
                    || (!list.isEmpty() && minutes <= list.getLast().minute())
                    || gold <= 0
                    || amount < 1
                    || amount > 64) throw new IllegalArgumentException(root);
            var def =
                    snap.get(ItemDef.TYPE, HarborId.parse(b.string(root + "item").orElseThrow()))
                            .orElseThrow();
            var item = api.items().create(def, amount);
            if (item.getAmount() != amount || amount > item.getMaxStackSize())
                throw new IllegalArgumentException(root + "amount");
            list.add(
                    new Tier(
                            minutes,
                            gold,
                            def.name(),
                            amount,
                            java.util.Base64.getEncoder().encodeToString(item.serializeAsBytes())));
        }
        tiers = List.copyOf(list);
        loaded = snap;
    }

    private void flush(UUID id, long end) {
        Long start = since.get(id);
        if (start == null || end < start) return;
        try {
            refresh();
        } catch (RuntimeException ex) {
            log.error("Invalid daily_play configuration", ex);
            if (requests.remove(id) != null) notifyFailure(id);
            return;
        }
        var schedule = tiers;
        var previous = pending.getOrDefault(id, CompletableFuture.completedFuture(null));
        var future =
                previous.handle((_, _) -> true)
                        .thenCompose(
                                _ ->
                                        api.database()
                                                .async(
                                                        c -> {
                                                            List<Receipt> rows = new ArrayList<>();
                                                            for (var span :
                                                                    DailyPlayStore.spans(
                                                                            start,
                                                                            end,
                                                                            api.time().zone(),
                                                                            api.infra()
                                                                                    .dailyReset())) {
                                                                rows.add(
                                                                        DailyPlayStore.settle(
                                                                                c,
                                                                                currency.writer(),
                                                                                id,
                                                                                api.infra()
                                                                                        .season()
                                                                                        .value(),
                                                                                span.day(),
                                                                                span.start(),
                                                                                span.end(),
                                                                                schedule));
                                                            }
                                                            return rows;
                                                        }));
        var done = future.thenAccept(_ -> {});
        pending.put(id, done);
        api.players().holdSession(id, done);
        var _ =
                future.whenCompleteAsync(
                        (rows, error) -> {
                            pending.remove(id, done);
                            if (error != null) {
                                log.error("Daily play transaction failed for {}", id, error);
                                if (requests.remove(id) != null) notifyFailure(id);
                                return;
                            }
                            since.replace(id, start, end);
                            if (closing) return;
                            for (Receipt row : rows)
                                for (var grant : row.grants()) {
                                    currency.committed(grant.entry(), grant.balance(), -1);
                                    mail.notifyArrived(id);
                                    var p = Bukkit.getPlayer(id);
                                    if (p != null) line(p, "daily_play.earned", grant.tier());
                                }
                            display(id, rows.getLast(), schedule, end);
                        },
                        tasks.main());
    }

    private void notifyFailure(UUID id) {
        var p = Bukkit.getPlayer(id);
        if (p != null) api.messages().send(p, "daily_play.error");
    }

    private void line(Player p, String key, Tier t) {
        api.messages()
                .send(
                        p,
                        key,
                        Placeholder.unparsed("minutes", Integer.toString(t.minute())),
                        Placeholder.unparsed("gold_amount", Long.toString(t.gold())),
                        Placeholder.unparsed("item", t.name()),
                        Placeholder.unparsed("amount", Integer.toString(t.count())));
    }
}

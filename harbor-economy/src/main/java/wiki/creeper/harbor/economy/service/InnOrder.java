package wiki.creeper.harbor.economy.service;

import java.time.LocalDate;
import java.util.*;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.economy.api.event.InnOrderDeliveredEvent;
import wiki.creeper.harbor.economy.content.RecipeDef;

/** The per-day sale reference is unique per player, including concurrent submissions. */
record InnOrder(LocalDate day, RecipeDef recipe, int gold) {
    static Optional<InnOrder> today(Kitchen kitchen, List<RecipeDef> recipes) {
        LocalDate day = kitchen.api.time().gameDay();
        Balance balance = kitchen.api.content().snapshot().single(Balance.TYPE);
        int gold = balance.integer("kitchen.daily_gold", 120);
        if (gold < 1) return Optional.empty();
        var options = recipes.stream().filter(r -> r.orderable(balance)).toList();
        if (options.isEmpty()) return Optional.empty();
        return Optional.of(
                new InnOrder(
                        day, options.get(Math.floorMod(day.toEpochDay(), options.size())), gold));
    }

    void deliver(Player p, Kitchen kitchen) {
        if (!day.equals(kitchen.api.time().gameDay())) {
            kitchen.api.messages().send(p, "economy.inn.expired");
            return;
        }
        if (kitchen.stove(p).isEmpty()) {
            StoveGuide.show(kitchen.api, p);
            return;
        }
        var hand = p.getInventory().getItemInMainHand();
        if (hand.isEmpty()
                || ItemLock.locked(hand)
                || !(kitchen.api.items().read(hand).orElse(null) instanceof HarborItem.Plain item)
                || !item.id().equals(recipe.result())
                || MealIdentity.stars(hand) < 3) {
            kitchen.api.messages().send(p, "economy.inn.required");
            return;
        }
        if (!MealIdentity.cookedBy(hand, p)) {
            kitchen.api.messages().send(p, "economy.inn.own");
            return;
        }
        int held = p.getInventory().getHeldItemSlot();
        if (hand.getAmount() <= Kitchen.reserved(kitchen.api, p).getOrDefault(held, 0)) {
            kitchen.api.messages().send(p, "economy.inn.reserved");
            return;
        }
        UUID uuid = p.getUniqueId();
        var ticket = kitchen.guard.begin(uuid);
        if (ticket.isEmpty()) {
            Kitchen.note(p, "다른 거래를 마친 뒤 다시 시도해 주세요.");
            return;
        }
        var meal = hand.asOne();
        var rest = hand.clone();
        rest.setAmount(hand.getAmount() - 1);
        p.getInventory().setItemInMainHand(rest);
        var sale = new LedgerEntry(uuid, Currency.GOLD, gold, LedgerReason.ITEM_SELL, "inn:" + day);
        var ignored =
                ticket.get()
                        .track(Tx.run(kitchen.api, kitchen.tasks, List.of(sale), null))
                        .thenAccept(
                                result -> {
                                    var failure = Tx.error(result);
                                    if (failure != null) {
                                        kitchen.mail.giveOrMail(
                                                uuid,
                                                List.of(meal),
                                                "craft_return",
                                                "inn_return:" + UUID.randomUUID());
                                        if (p.isOnline())
                                            Kitchen.note(
                                                    p,
                                                    failure == LedgerError.DUPLICATE
                                                            ? "오늘 주문은 이미 마쳤습니다."
                                                            : "납품에 실패해 요리를 돌려드렸습니다.");
                                    } else {
                                        org.bukkit.Bukkit.getPluginManager()
                                                .callEvent(
                                                        new InnOrderDeliveredEvent(
                                                                uuid, recipe.result()));
                                        if (p.isOnline())
                                            Kitchen.note(p, "오늘의 주문 완료!  +" + gold + "G");
                                    }
                                });
    }
}

package wiki.creeper.harbor.fishing.rpg;

import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.fishing.session.FishingManager;

/** One optional material per encounter. Gold references are unique per player and hitbox. */
record CrabLoot(
        HarborApi api, FishingManager fishing, Logger log, java.util.concurrent.Executor main) {
    private static final HarborId DROP = HarborId.parse("item/material/rpg_red_crab");

    void drop(Player player) {
        var found = api.content().snapshot().get(ItemDef.TYPE, DROP);
        if (found.isEmpty()) {
            log.error("Missing crab drop definition: {}", DROP);
            return;
        }
        fishing.give(player, api.items().create(found.get(), 1));
        api.messages().send(player, "rpg.crab_loot");
    }

    void pay(Player player, long gold, UUID hitbox) {
        UUID id = player.getUniqueId();
        String ref = "crab:" + hitbox;
        var _ =
                api.currency()
                        .give(id, Currency.GOLD, gold, LedgerReason.RPG_HUNT, ref)
                        .whenCompleteAsync(
                                (result, error) -> {
                                    if (error != null || result == null || !result.isOk()) {
                                        log.error(
                                                "Crab gold failed for {} ({}): {}",
                                                id,
                                                ref,
                                                result,
                                                error);
                                        if (player.isOnline())
                                            api.messages().send(player, "rpg.crab_gold_failed");
                                    } else if (player.isOnline()) {
                                        api.messages()
                                                .send(
                                                        player,
                                                        "rpg.crab_gold",
                                                        Placeholder.unparsed(
                                                                "gold", Long.toString(gold)));
                                    }
                                },
                                main);
    }
}

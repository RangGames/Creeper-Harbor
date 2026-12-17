package wiki.creeper.harbor.fishing.rpg;

import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.fishing.session.FishingManager;

/** One material and a ledger credit per defeated crab, keyed by its unique hitbox. */
record CrabLoot(
        HarborApi api, FishingManager fishing, Logger log, java.util.concurrent.Executor main) {
    private static final HarborId DROP = HarborId.parse("item/material/rpg_red_crab");

    void give(Player player, Balance balance, UUID hitbox) {
        var found = api.content().snapshot().get(ItemDef.TYPE, DROP);
        if (found.isEmpty()) {
            log.error("Missing crab drop definition: {}", DROP);
            return;
        }
        UUID id = player.getUniqueId();
        int gold = Math.clamp(balance.integer("rpg.crab_gold", 5), 1, 1000000);
        fishing.give(player, api.items().create(found.get(), 1));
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
                                                        "rpg.crab_loot",
                                                        Placeholder.unparsed(
                                                                "gold", Integer.toString(gold)));
                                    }
                                },
                                main);
    }
}

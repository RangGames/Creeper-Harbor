package wiki.creeper.harbor.quest.ui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.service.QuestServices;

/** Keep the resource-pack row layout while sharing all player-facing text with the reader. */
final class QuestBookIcons {

    private final HarborApi api;
    private final QuestServices q;

    QuestBookIcons(HarborApi api, QuestServices q) {
        this.api = api;
        this.q = q;
    }

    record Row(ItemStack item, String status) {}

    Row icon(Player player, HarborPlayer hp, QuestDef def) {
        var card = QuestDisplay.capture(api, q, player, def, q.engine().avail(hp, def).state());
        var item =
                MenuIcons.icon(
                        material(def, card.state()),
                        card.title(),
                        card.lore(),
                        card.tracked() || card.state() == QuestState.READY);
        if (def.type() == QuestType.REGION && card.state() != QuestState.READY) {
            wiki.creeper.harbor.core.api.ItemModels.apply(item, "harbor:ui/reef_log");
        }
        return new Row(item, card.status());
    }

    private Material material(QuestDef def, QuestState state) {
        Balance b = api.content().snapshot().single(Balance.TYPE);
        if (state == QuestState.READY) {
            return MenuIcons.material(b, "ready", Material.EMERALD);
        }
        return switch (def.type()) {
            case MAIN -> MenuIcons.material(b, "main", Material.NETHER_STAR);
            case REGION -> MenuIcons.material(b, "region", Material.FILLED_MAP);
            case JOB -> MenuIcons.material(b, "job", Material.FISHING_ROD);
            case DAILY, WEEKLY -> MenuIcons.material(b, "board_quest", Material.PAPER);
            case COLLECT -> MenuIcons.material(b, "collect", Material.TROPICAL_FISH_BUCKET);
            case HIDDEN -> MenuIcons.material(b, "hidden", Material.ECHO_SHARD);
            case EVENT -> MenuIcons.material(b, "event", Material.FIREWORK_ROCKET);
        };
    }
}

package wiki.creeper.harbor.boss.command;

import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.WorldBossService;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.common.id.BossId;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.HarborApi;

/** Keep technical identifiers available to operators without using them as display names. */
record BossLabels(HarborApi api, EncounterManager encounters) {
    static String worldResultKey(WorldBossService.StartResult result) {
        String group =
                switch (result) {
                    case STARTED, UNKNOWN_BOSS -> "boss.start.";
                    case LOCKED, ALREADY_RUNNING, NO_ARENA, FAILED -> "boss.admin.world_start.";
                };
        return group + result.name().toLowerCase(Locale.ROOT);
    }

    Component bossLabel(BossId id) {
        return encounters
                .definition(id)
                .<Component>map(d -> MiniMessage.miniMessage().deserialize(d.name()))
                .orElseGet(() -> ContentNames.component(id.id()));
    }

    Component encounterLabel(CommandSender sender, UUID id) {
        Component raw = Component.text(id.toString());
        if (!(sender instanceof Player)) return raw;
        return api.messages()
                .get("boss.admin.encounter_label")
                .hoverEvent(raw)
                .clickEvent(ClickEvent.copyToClipboard(id.toString()));
    }
}

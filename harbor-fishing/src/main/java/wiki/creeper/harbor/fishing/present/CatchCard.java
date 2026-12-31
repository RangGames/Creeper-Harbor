package wiki.creeper.harbor.fishing.present;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.QualityStars;

/** Non-modal follow-up to the measurement and shader card. Main thread only. */
final class CatchCard {

    /** Show-off cooldown per player (proposed value). */
    private static final Duration BRAG_COOLDOWN = Duration.ofSeconds(30);

    private static final String CODEX_COMMAND = "도감";

    private final HarborApi api;
    private final Map<UUID, Instant> lastBrag = new HashMap<>();

    private final Executor main;

    CatchCard(HarborApi api, Executor main) {
        this.main = main;
        this.api = api;
    }

    void show(Player player, FishDef fish, double sizeCm, Quality quality, boolean firstCatch) {
        String size = String.format(Locale.ROOT, "%.1f", sizeCm);
        List<Component> body = new ArrayList<>();
        body.add(
                api.messages()
                        .get(
                                "fishing.present.card",
                                Placeholder.unparsed("size", size),
                                QualityStars.placeholder(api, "quality", quality.display())));
        if (firstCatch) {
            body.add(api.messages().get("fishing.present.first_catch"));
            if (fish.grade().isAtLeast(Grade.LEGENDARY)) {
                for (String line : fish.lore()) {
                    body.add(
                            api.messages()
                                    .get(
                                            "fishing.present.cut_line",
                                            Placeholder.parsed("line", line)));
                }
            }
        }

        Component name =
                api.messages()
                        .get(
                                "item.name." + fish.grade().key(),
                                Placeholder.unparsed("name", fish.name()));
        Component line =
                Component.empty().append(name).append(Component.space()).append(body.getFirst());
        if (body.size() > 1) {
            line =
                    line.hoverEvent(
                                    Component.join(
                                            JoinConfiguration.newlines(),
                                            body.subList(1, body.size())))
                            .append(Component.text(" ★", NamedTextColor.GOLD));
        }
        if (Bukkit.getCommandMap().getCommand(CODEX_COMMAND) != null) {
            line =
                    line.append(
                            action("card_codex", NamedTextColor.AQUA)
                                    .clickEvent(CommandClicks.run("/" + CODEX_COMMAND)));
        }
        UUID owner = player.getUniqueId();
        player.sendMessage(
                line.append(
                        action("card_brag", NamedTextColor.GOLD)
                                .clickEvent(
                                        ClickEvent.callback(
                                                audience -> {
                                                    if (audience instanceof Player sender
                                                            && owner.equals(sender.getUniqueId())) {
                                                        main.execute(
                                                                () -> {
                                                                    if (sender.isOnline()
                                                                            && !api.players()
                                                                                    .frozen(
                                                                                            owner)) {
                                                                        brag(
                                                                                sender, fish, size,
                                                                                quality);
                                                                    }
                                                                });
                                                    }
                                                },
                                                ClickCallback.Options.builder()
                                                        .uses(1)
                                                        .lifetime(Duration.ofMinutes(2))
                                                        .build()))));
    }

    private Component action(String key, NamedTextColor color) {
        return Component.text("  [", color)
                .append(api.messages().get("fishing.present." + key))
                .append(Component.text("]"))
                .hoverEvent(api.messages().get("fishing.present." + key + "_tip"));
    }

    /** Show off: one line to everyone on this server (cooldown per player). */
    private void brag(Player player, FishDef fish, String size, Quality quality) {
        Instant now = Instant.now();
        Instant last = lastBrag.get(player.getUniqueId());
        if (last != null && last.plus(BRAG_COOLDOWN).isAfter(now)) {
            api.messages().send(player, "fishing.present.brag_cooldown");
            return;
        }
        lastBrag.put(player.getUniqueId(), now);
        Component line =
                api.messages()
                        .get(
                                "fishing.present.brag",
                                Placeholder.unparsed("player", player.getName()),
                                Placeholder.unparsed("name", fish.name()),
                                Placeholder.unparsed("size", size),
                                Placeholder.component(
                                        "quality",
                                        QualityStars.of(
                                                quality,
                                                api.content().snapshot().single(Balance.TYPE))));
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.sendMessage(line);
        }
    }

    void forget(UUID player) {
        lastBrag.remove(player);
    }
}

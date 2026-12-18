package wiki.creeper.harbor.fishing.forge;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.ConsoleCommandSender;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.StarterTools;

/** Console-only comparison set, once per recipient and season. */
final class ForgeSamples {
    private ForgeSamples() {}

    static void register(Commands commands, HarborApi api, Logger log) {
        commands.register(
                Commands.literal("forgeglowset")
                        .requires(src -> src.getSender() instanceof ConsoleCommandSender)
                        .then(
                                Commands.argument("player", StringArgumentType.word())
                                        .executes(
                                                ctx ->
                                                        grant(
                                                                api,
                                                                log,
                                                                StringArgumentType.getString(
                                                                        ctx, "player"))))
                        .build());
    }

    private static int grant(HarborApi api, Logger log, String name) {
        var target = Bukkit.getOfflinePlayerIfCached(name);
        var mail = api.mail().orElse(null);
        var def = api.content().snapshot().get(ItemDef.TYPE, StarterTools.NET.id()).orElse(null);
        if (target == null
                || !name.equalsIgnoreCase(target.getName())
                || mail == null
                || def == null) {
            log.warn("뜰채 세트 지급 실패: 대상 또는 우편 서비스를 확인하세요.");
            return 0;
        }
        var id = target.getUniqueId();
        var entries = new ArrayList<SqlConsumer>();
        for (int level = 0; level <= 10; level++) {
            var net = api.items().create(def, 1);
            if (level > 0)
                ForgeGlow.markNet(
                        api,
                        net,
                        net.getDataOrDefault(DataComponentTypes.ITEM_NAME, Component.text("뜰채")),
                        level);
            if (ForgeRod.level(net) != level)
                throw new IllegalStateException("Invalid forge level");
            entries.add(
                    mail.sendItemInTx(
                            id,
                            net,
                            "forge_glow",
                            "net:" + api.infra().season().value() + ":" + level));
        }
        var _ =
                api.database()
                        .asyncVoid(
                                c -> {
                                    for (var entry : entries) entry.accept(c);
                                })
                        .whenComplete(
                                (ignored, error) -> {
                                    if (error != null) log.error("뜰채 세트 우편 실패: {}", name, error);
                                    else {
                                        log.info("뜰채 +0~+10 우편 처리 완료: {} ({})", name, id);
                                        mail.notifyArrived(id);
                                    }
                                });
        return 1;
    }
}

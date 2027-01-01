package wiki.creeper.harbor.shop;

import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.shop.api.event.CosmeticEquipEvent;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.cosmetic.CosmeticManager;
import wiki.creeper.harbor.shop.data.NoticeRepository;
import wiki.creeper.harbor.shop.donor.DonorManager;
import wiki.creeper.harbor.shop.festival.FestivalManager;
import wiki.creeper.harbor.shop.pass.PassManager;
import wiki.creeper.harbor.shop.pearl.PearlManager;

/**
 * Join and cross-server notice handling (docs 20 12.2: PlayerJoinEvent → unshown payment notices,
 * apply subscription perks). On a harbor:shop notice, if that player is on this server, re-read the
 * cache from the DB and show unacknowledged notices. Collection milestone cosmetics are granted by
 * bridge/CollectionBridge ('17-2' 4.4).
 */
public final class ShopListener implements Listener {

    private final ShopRuntime rt;
    private final PearlManager pearls;
    private final CosmeticManager cosmetics;
    private final DonorManager donors;
    private final PassManager passes;
    private final FestivalManager festivals;

    public ShopListener(
            ShopRuntime rt,
            PearlManager pearls,
            CosmeticManager cosmetics,
            DonorManager donors,
            PassManager passes,
            FestivalManager festivals) {
        this.rt = rt;
        this.pearls = pearls;
        this.cosmetics = cosmetics;
        this.donors = donors;
        this.passes = passes;
        this.festivals = festivals;
    }

    public void start() {
        rt.api()
                .bus()
                .subscribe(
                        ShopRuntime.NOTICES,
                        env -> rt.tasks().main().execute(() -> onNotice(env.payload())));
        rt.api()
                .bus()
                .subscribe(
                        ShopRuntime.ALERTS,
                        env -> rt.tasks().main().execute(() -> rt.showAlert(env.payload())));
    }

    /** A name color equipped or taken off: rebuild the display name right away. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquip(CosmeticEquipEvent event) {
        if (event.slot() == CosmeticDef.Category.NAME_COLOR) {
            donors.applyName(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        wiki.creeper.harbor.shop.ui.ReturnMenu.remind(rt, player);
        donors.apply(player);
        var _ =
                rt.tasks()
                        .async(
                                () ->
                                        donors.syncRedis(
                                                player.getUniqueId(),
                                                donors.tier(player.getUniqueId())));
        cosmetics.applySkins(player);
        passes.claim(player.getUniqueId());
        festivals.grantRewards(player);
        showNotices(player.getUniqueId());
    }

    private void onNotice(ShopRuntime.ShopNotice notice) {
        UUID uuid = notice.player();
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) {
            return;
        }
        var _ = pearls.refresh(uuid);
        var _ = cosmetics.refresh(uuid);
        donors.refresh(uuid);
        passes.refresh(uuid);
        showNotices(uuid);
    }

    /** Shows unacknowledged payment and gift notices and marks them acknowledged. */
    private void showNotices(UUID uuid) {
        var _ =
                rt.db(c -> NoticeRepository.takeNotices(c, uuid))
                        .thenAccept(
                                notices -> {
                                    Player player = Bukkit.getPlayer(uuid);
                                    if (player == null) {
                                        return;
                                    }
                                    boolean legacyShown = false;
                                    for (NoticeRepository.Notice n : notices) {
                                        // Legacy web credits lack an order reference. Never guess
                                        // by amount.
                                        if (n.kind().equals("PEARLS") && "web".equals(n.detail())) {
                                            if (!legacyShown)
                                                player.sendMessage(
                                                        Component.text("[후원] ", NamedTextColor.GOLD)
                                                                .append(
                                                                        Component.text(
                                                                                "지난 결제와 환불 내역은 /우편함에서 확인하세요.",
                                                                                NamedTextColor
                                                                                        .WHITE)));
                                            legacyShown = true;
                                            continue;
                                        }
                                        if (n.kind().startsWith("WEB_")) {
                                            var title =
                                                    switch (n.kind()) {
                                                        case "WEB_HELD" -> "환불 접수";
                                                        case "WEB_RELEASE" -> "잠금 해제";
                                                        case "WEB_REFUND" -> "환불 완료";
                                                        default -> "진주";
                                                    };
                                            String change =
                                                    switch (n.kind()) {
                                                        case "WEB_HELD" -> " 잠금";
                                                        case "WEB_RELEASE" -> " 사용 가능";
                                                        case "WEB_REFUND" -> " 회수";
                                                        default -> "";
                                                    };
                                            player.sendMessage(
                                                    Component.text(
                                                                    "[" + title + "] ",
                                                                    n.kind().equals("WEB_HELD")
                                                                            ? NamedTextColor.GOLD
                                                                            : n.kind()
                                                                                            .equals(
                                                                                                    "WEB_REFUND")
                                                                                    ? NamedTextColor
                                                                                            .RED
                                                                                    : NamedTextColor
                                                                                            .AQUA)
                                                            .append(
                                                                    Component.text(
                                                                            "진주 "
                                                                                    + String.format(
                                                                                            java
                                                                                                    .util
                                                                                                    .Locale
                                                                                                    .KOREA,
                                                                                            "%,d",
                                                                                            n
                                                                                                    .amount())
                                                                                    + "개"
                                                                                    + change,
                                                                            NamedTextColor.WHITE)));
                                            continue;
                                        }
                                        String detail = n.detail() == null ? "" : n.detail();
                                        String from =
                                                detail.contains("|")
                                                        ? detail.substring(0, detail.indexOf('|'))
                                                        : "";
                                        String item =
                                                detail.contains("|")
                                                        ? detail.substring(detail.indexOf('|') + 1)
                                                        : detail;
                                        String name =
                                                HarborId.tryParse(item)
                                                        .flatMap(rt::cosmetic)
                                                        .map(c -> c.name())
                                                        .orElse(item);
                                        rt.api()
                                                .messages()
                                                .send(
                                                        player,
                                                        "shop.notice."
                                                                + n.kind()
                                                                        .toLowerCase(
                                                                                java.util.Locale
                                                                                        .ROOT),
                                                        Placeholder.unparsed(
                                                                "amount",
                                                                String.valueOf(n.amount())),
                                                        Placeholder.unparsed("from", from),
                                                        Placeholder.unparsed("name", name));
                                    }
                                });
    }
}

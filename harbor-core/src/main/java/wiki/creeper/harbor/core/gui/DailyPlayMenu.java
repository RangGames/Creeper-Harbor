package wiki.creeper.harbor.core.gui;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.mail.DailyPlayStore.Tier;

/** The title carries both the chest and the approved six-row overlay. */
public final class DailyPlayMenu extends Menu implements BareScreen {
    private Component last;
    private boolean fallback;

    public DailyPlayMenu(Component title, Player player, Runnable mail) {
        super(title, 6);
        last = title;
        detached();
        for (int slot = 51; slot <= 53; slot++)
            button(slot, UiIcons.blank(Material.PAPER), _ -> afterClick(player, mail));
    }

    public static int next(int claimed) {
        for (int i = 0; i < 4; i++) if ((claimed & (1 << i)) == 0) return i;
        return 4;
    }

    static long remaining(long elapsed, Tier tier) {
        return Math.max(0, tier.minute() * 60000L - elapsed + 999) / 1000;
    }

    private static String text(Function<String, String> labels, String key, Object... args) {
        return String.format(Locale.ROOT, labels.apply("daily_play_gui." + key), args);
    }

    public static Component draw(
            Function<String, String> labels, List<Tier> tiers, long elapsed, int claimed) {
        var c = new PanelCanvas(InventoryPage.SELL, null, new ItemStack[54], Component.empty());
        int next = next(claimed);
        c.tile("d", 8, 23, 160, 16);
        c.text(
                43,
                31,
                68,
                text(labels, "today", elapsed / 60000, elapsed / 1000 % 60),
                PanelCanvas.PAPER);
        long left = next == 4 ? 0 : remaining(elapsed, tiers.get(next));
        String info =
                next == 4
                        ? text(labels, "done")
                        : left == 0
                                ? text(labels, "settling")
                                : text(labels, "left", left / 60, left % 60);
        c.text(120, 31, 87, info, next == 4 ? 0x9df3c4 : 0xffe18c);
        long gold = 0;
        for (int i = 0; i < 4; i++) {
            Tier tier = tiers.get(i);
            int y = 49 + 18 * i;
            boolean paid = (claimed & (1 << i)) != 0;
            boolean upcoming = i == next;
            if (paid) gold += tier.gold();
            c.tile(paid ? "a" : upcoming ? "b" : "card", 8, y - 8, 34, 16);
            c.text(
                    25,
                    y,
                    31,
                    text(labels, paid ? "paid" : upcoming ? "next" : "waiting"),
                    paid || upcoming ? PanelCanvas.PAPER : 0x987252);
            c.tile("card", 44, y - 8, 52, 16);
            c.text(57, y, 24, text(labels, "minutes", tier.minute()), PanelCanvas.INK);
            c.text(82, y, 24, tier.gold() + "G", PanelCanvas.BROWN);
            c.tile("card", 98, y - 8, 70, 16);
            c.text(
                    133,
                    y,
                    66,
                    text(labels, "amount", tier.name(), tier.count()),
                    paid || upcoming ? PanelCanvas.TEAL : PanelCanvas.INK);
        }
        c.tile("card", 8, 113, 104, 16);
        c.text(
                60,
                121,
                100,
                text(labels, "totals", Integer.bitCount(claimed & 15), gold),
                PanelCanvas.TEAL);
        c.tile("a", 116, 113, 52, 16);
        c.text(142, 121, 48, text(labels, "mail"), PanelCanvas.PAPER);
        return Component.empty()
                .append(ChestPanel.background(6))
                .append(c.finish(text(labels, "title")));
    }

    /** Keep the same container id and server-side inventory, as in the bag counter. */
    public void refresh(Player player, Component title) {
        if (last.equals(title) || !showing(player)) return;
        last = title;
        if (!fallback) {
            try {
                var view = player.getOpenInventory();
                var menu = view.getClass().getMethod("getHandle").invoke(view);
                var base = Class.forName("net.minecraft.world.inventory.AbstractContainerMenu");
                var packet =
                        Class.forName(
                                        "net.minecraft.network.protocol.game.ClientboundOpenScreenPacket")
                                .getConstructor(
                                        int.class,
                                        Class.forName("net.minecraft.world.inventory.MenuType"),
                                        Class.forName("net.minecraft.network.chat.Component"))
                                .newInstance(
                                        base.getField("containerId").getInt(menu),
                                        base.getMethod("getType").invoke(menu),
                                        Class.forName("io.papermc.paper.adventure.PaperAdventure")
                                                .getMethod("asVanilla", Component.class)
                                                .invoke(null, title));
                var handle = player.getClass().getMethod("getHandle").invoke(player);
                var connection = handle.getClass().getField("connection").get(handle);
                connection
                        .getClass()
                        .getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"))
                        .invoke(connection, packet);
                player.updateInventory();
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(DailyPlayMenu.class)
                        .warn("Daily reward title refresh unavailable", e);
                fallback = true;
            }
        }
        player.sendActionBar(Component.text(PanelCanvas.plain(title)));
    }
}

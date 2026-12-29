package wiki.creeper.harbor.shop.command;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.shop.ShopRuntime;

/** Shared controls for player-requested shop screens. */
abstract class ShopDialog {
    final ShopRuntime rt;

    ShopDialog(ShopRuntime rt) {
        this.rt = rt;
    }

    final boolean available(Player p) {
        return p.isOnline()
                && p.hasPermission("harbor.shop")
                && !rt.api().players().frozen(p.getUniqueId());
    }

    final DialogMenu menu(Player p) {
        return new DialogMenu(rt.api(), p, "harbor.shop");
    }

    final Component msg(String key, TagResolver... args) {
        return rt.api().messages().get("shop_dialog." + key, args);
    }

    final Component shop(String key, TagResolver... args) {
        return rt.api().messages().get("shop." + key, args);
    }

    static TagResolver value(String key, Object value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }

    final <T> void read(Player p, CompletableFuture<T> work, Consumer<T> render) {
        var current = rt.api().dialogs().reserve(p);
        var _ =
                work.whenCompleteAsync(
                        (result, error) -> {
                            if (error != null) rt.log().warn("Could not load shop dialog", error);
                            if (!current.getAsBoolean() || !available(p)) return;
                            if (error == null) render.accept(result);
                            else p.sendMessage(shop("error.failed"));
                        },
                        rt.tasks().main());
    }

    record Page(int number, int pages, int first, int end) {
        static Page of(int size, int requested, int perPage) {
            int pages = Math.max(1, Math.ceilDiv(size, perPage));
            int number = Math.clamp(requested, 0, pages - 1);
            int first = number * perPage;
            return new Page(number, pages, first, Math.min(size, first + perPage));
        }
    }

    final void navigate(DialogMenu menu, List<Component> body, Page page, IntConsumer render) {
        if (page.pages() <= 1) return;
        body.add(msg("page", value("page", page.number() + 1), value("pages", page.pages())));
        if (page.number() > 0) menu.add(msg("previous"), () -> render.accept(page.number() - 1));
        if (page.number() + 1 < page.pages())
            menu.add(msg("next"), () -> render.accept(page.number() + 1));
    }
}

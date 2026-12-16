package wiki.creeper.harbor.world.housing;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;

/** Shared dock icons and navigation. */
abstract class DockMenuBase {
    static final int COLUMNS = 7;
    static final int PER_PAGE = 4 * COLUMNS;
    final WorldKit kit;
    final HousingManager housing;

    DockMenuBase(WorldKit kit, HousingManager housing) {
        this.kit = kit;
        this.housing = housing;
    }

    Component t(String key, TagResolver... r) {
        return kit.api().messages().get("world.housing.menu." + key, r);
    }

    List<Component> lore(String key, TagResolver... r) {
        List<Component> out = new ArrayList<>();
        out.add(t(key, r));
        return out;
    }

    ItemStack icon(Material m, String key, TagResolver... r) {
        return Icons.of(m, t(key + ".name", r), lore(key + ".lore", r));
    }

    /** An icon whose lore is its description, an empty line and then the click hints. */
    ItemStack hinted(Material m, String key, List<String> hints, TagResolver... r) {
        List<Component> lines = lore(key + ".lore", r);
        lines.add(Component.empty());
        for (String hint : hints) {
            lines.add(t("hint." + hint));
        }
        return Icons.of(m, t(key + ".name", r), lines);
    }

    /** A paging arrow: the name only. */
    ItemStack arrow(String key) {
        return Icons.of(Material.ARROW, t(key + ".name"), List.of());
    }

    /** Title placeholders of a paged list: the page (from 1) and the page count. */
    static TagResolver[] pageTags(int page, int pages) {
        return new TagResolver[] {
            Placeholder.unparsed("page", String.valueOf(page + 1)),
            Placeholder.unparsed("pages", String.valueOf(pages))
        };
    }

    static ItemStack head(ItemStack stack, UUID uuid) {
        stack.setData(
                DataComponentTypes.PROFILE,
                ResolvableProfile.resolvableProfile().uuid(uuid).build());
        return stack;
    }

    void close(Player player, Consumer<Player> then) {
        player.closeInventory();
        then.accept(player);
    }

    TagResolver[] levelTags(DockProgress progress) {
        return new TagResolver[] {
            Placeholder.unparsed("level", "" + progress.level()),
            Placeholder.unparsed("bar", progress.bar()),
            Placeholder.component("badge", t("badge.l" + progress.level()))
        };
    }
}

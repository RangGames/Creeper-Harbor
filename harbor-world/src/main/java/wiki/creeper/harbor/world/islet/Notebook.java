package wiki.creeper.harbor.world.islet;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.gui.*;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.IsletTheme;
import wiki.creeper.harbor.world.bridge.IsletCraft;
import wiki.creeper.harbor.world.chart.VoyageGuide;
import wiki.creeper.harbor.world.content.RegionExt;

/** The selection is a generation, never a slot number. Recheck it after every delayed click. */
final class Notebook {
    static final List<String> RECIPES =
            List.of("compass", "scope", "moon", "pearl", "rake", "lens", "rod", "charm");
    private final Islets islands;
    private final VoyageGuide guide;
    private final WorldKit kit;

    Notebook(Islets islands, VoyageGuide guide) {
        this.islands = islands;
        this.guide = guide;
        kit = islands.kit;
    }

    private Component text(String key, TagResolver... args) {
        return kit.api().messages().get("islet." + key, args);
    }

    private static TagResolver arg(String key, Object value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }

    private static TagResolver part(String key, Component value) {
        return Placeholder.component(key, value);
    }

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    Component area(Island a) {
        return text("area." + a.area());
    }

    private Menu menu(String key) {
        Menu panel = new Menu(HarborPanel.CHART.title(text(key)), 5);
        panel.caption(98, key);
        return panel;
    }

    private void button(Menu m, Player p, int slot, ItemStack icon, Runnable run) {
        m.button(
                slot,
                icon,
                event ->
                        m.afterClick(
                                p,
                                () -> {
                                    if (islands.ready(p)) run.run();
                                }));
    }

    private void nav(Menu m, Player p, int slot, Material icon, String key, Runnable action) {
        button(m, p, slot, MenuIcons.of(icon, text(key), List.of(text(key + "_hint"))), action);
    }

    private Component details(Player p, Island a) {
        if (islands.book(p).has(a, Logbook.DISCOVER)
                && islands.regions.hasVisited(p.getUniqueId(), a.region()))
            return text("located", part("name", islands.name(a)), arg("x", a.x()), arg("z", a.z()));
        var at = WorldKit.loc(p);
        int direction =
                Math.floorMod(
                        Math.round(
                                Math.toDegrees(Math.atan2(a.x() - at.getX(), at.getZ() - a.z()))
                                        / 45),
                        8);
        return text("unknown", part("area", area(a)), part("dir", text("dir.d" + direction)));
    }

    void show(Player p, @Nullable Island preferred) {
        var m = menu("title");
        var list = islands.sea.active();
        if (list.isEmpty())
            m.button(13, MenuIcons.of(Material.CLOCK, text("empty"), List.of()), null);
        int start = 14 - list.size();
        long now = System.currentTimeMillis();
        var chosen =
                list.stream()
                        .filter(a -> preferred != null && preferred.seed() == a.seed())
                        .findFirst()
                        .or(() -> list.stream().findFirst());
        for (int i = 0; i < list.size(); i++) {
            var a = list.get(i);
            boolean found = islands.book(p).has(a, Logbook.DISCOVER);
            var title =
                    text(
                            chosen.filter(a::equals).isPresent() ? "selected" : "option",
                            part("label", details(p, a)));
            List<Component> lore = new ArrayList<>();
            lore.add(text("time", part("area", area(a)), arg("minutes", a.minutes(now))));
            if (!a.finder().isEmpty()) lore.add(text("finder", arg("player", a.finder())));
            if (found) {
                lore.add(
                        text(
                                "harvest",
                                arg("one", kit.itemName(Islets.item(a.theme().first))),
                                arg("two", kit.itemName(Islets.item(a.theme().second)))));
                lore.add(text("fish", arg("fish", kit.itemName(Islets.item(a.theme().catchId)))));
                if (a.theme() == IsletTheme.MOON) lore.add(text("moon"));
            }
            lore.add(text("select"));
            button(
                    m,
                    p,
                    start + 2 * i,
                    MenuIcons.of(found ? Material.NETHER_STAR : Material.GRAY_DYE, title, lore),
                    () -> show(p, a));
            if (chosen.filter(a::equals).isPresent()) {
                m.caption(96, plain(details(p, a)) + " · " + a.minutes(now) + "분 남음");
                m.selected(start + 2 * i, true);
            }
        }
        chosen.ifPresent(
                a -> {
                    nav(m, p, 37, Material.COMPASS, "sail", () -> route(p, a));
                    nav(m, p, 42, Material.OAK_BOAT, "share", () -> share(p, a));
                });
        nav(m, p, 38, Material.WRITABLE_BOOK, "book", () -> catalog(p));
        nav(m, p, 40, Material.CRAFTING_TABLE, "craft", () -> workshop(p));
        nav(m, p, 43, Material.CLOCK, "refresh", () -> show(p, preferred));
        m.button(
                22,
                MenuIcons.of(
                        Material.SPYGLASS,
                        text("help"),
                        List.of(
                                text("gather_help"),
                                text("cast_help"),
                                text(
                                        "school",
                                        arg("minutes", islands.setting("school_minutes", 3))),
                                text("escape"))),
                null);
        m.open(p);
    }

    private boolean valid(Player p, Island a) {
        if (!islands.sea.current(a)) {
            kit.send(p, "islet.gone");
            return false;
        }
        if (!a.world().equals(p.getWorld().getUID())) {
            kit.send(p, "islet.world");
            return false;
        }
        return true;
    }

    private void route(Player p, Island a) {
        p.closeInventory();
        if (!valid(p, a)) return;
        var entry = kit.index().get(a.region()).orElse(null);
        if (entry == null) return;
        var status = islands.regions.status(p, entry, false);
        if (!status.allowed()) {
            islands.regions.showRequirements(p, entry, status);
            return;
        }
        var mark = islands.mark(p, a);
        guide.waypoint(
                p,
                entry,
                new RegionExt.Point(mark.x(), IslandPlan.SEA + 1, mark.z(), 0),
                mark.discovered() ? islands.name(a) : area(a),
                a.end());
    }

    private void share(Player p, Island a) {
        if (!valid(p, a)) return;
        if (!islands.book(p).has(a, Logbook.DISCOVER)) {
            kit.send(p, "islet.find_first");
            return;
        }
        p.closeInventory();
        var label =
                text(
                        "sharing",
                        part("name", islands.name(a)),
                        part("area", area(a)),
                        arg("x", "?"),
                        arg("z", "?"),
                        arg("minutes", a.minutes(System.currentTimeMillis())));
        if (!p.performCommand("선단 채팅 " + plain(label).replace(" X ? Z ?", "")))
            kit.send(p, "islet.unavailable");
    }

    private void catalog(Player p) {
        var m = menu("book");
        var data = islands.book(p);
        int index = 0;
        for (var t : IsletTheme.values()) {
            long visits = data.count("visit/" + t.key());
            var lore = new ArrayList<Component>();
            lore.add(text("visits", arg("count", visits)));
            for (String id : List.of(t.first, t.second, t.catchId))
                lore.add(
                        text(
                                "count",
                                arg("item", kit.itemName(Islets.item(id))),
                                arg("count", data.count(id))));
            if (t == IsletTheme.MOON) lore.add(text("moon"));
            var icon =
                    visits == 0
                            ? ItemStack.of(Material.GRAY_DYE)
                            : kit.createItem(Islets.item(t.catchId).id(), 1)
                                    .orElseGet(() -> ItemStack.of(Material.MAP));
            m.button(slot(index++), MenuIcons.of(icon, text("theme." + t.key()), lore), null);
        }
        m.button(
                40,
                MenuIcons.of(
                        Material.NETHER_STAR,
                        text("first_count", arg("count", data.count("first"))),
                        List.of(text("achievement"))),
                null);
        back(m, p);
        m.open(p);
    }

    static int slot(int index) {
        return 10 + 2 * (index % 4) + 18 * (index / 4);
    }

    private void back(Menu m, Player p) {
        nav(m, p, 37, Material.ARROW, "back", () -> islands.open(p));
    }

    private void workshop(Player p) {
        var m = menu("craft").design(wiki.creeper.harbor.core.gui.InventoryPage.WORKSHOP);
        for (int i = 0; i < RECIPES.size(); i++) {
            var id = RECIPES.get(i);
            var stack = kit.createItem(Islets.item(id).id(), 1).orElse(null);
            if (stack == null) continue;
            var lore = new ArrayList<Component>();
            kit.api()
                    .content()
                    .snapshot()
                    .get(wiki.creeper.harbor.common.content.type.ItemDef.TYPE, Islets.item(id).id())
                    .ifPresent(def -> def.lore().forEach(line -> lore.add(Component.text(line))));
            lore.add(text("recipes." + id));
            lore.add(text("make"));
            button(
                    m,
                    p,
                    slot(i),
                    MenuIcons.of(stack, stack.effectiveName(), lore),
                    () -> {
                        p.closeInventory();
                        if (!Bukkit.getPluginManager().isPluginEnabled("Harbor-Economy")) {
                            kit.send(p, "islet.unavailable");
                            return;
                        }
                        IsletCraft.make(kit, p, id);
                    });
        }
        back(m, p);
        m.open(p);
        if (m.equals(p.getOpenInventory().getTopInventory().getHolder()))
            kit.journey(p, "workshop");
    }
}

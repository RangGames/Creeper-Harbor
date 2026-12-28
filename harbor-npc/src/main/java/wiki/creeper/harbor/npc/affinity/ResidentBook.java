package wiki.creeper.harbor.npc.affinity;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.gui.InventoryPage;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.api.ActionResult;
import wiki.creeper.harbor.npc.api.AffinityLevel;
import wiki.creeper.harbor.npc.api.DialogService;
import wiki.creeper.harbor.npc.api.GiftReaction;
import wiki.creeper.harbor.npc.api.ResidentGuide;
import wiki.creeper.harbor.npc.api.ResidentVisibility;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.data.AffinityState;
import wiki.creeper.harbor.npc.entity.MannequinBody;
import wiki.creeper.harbor.npc.entity.NpcManager;

/** Five full-width rows and a detail page. Every visit reads fresh state and current NPC names. */
public final class ResidentBook implements wiki.creeper.harbor.npc.api.ResidentJournal {
    private enum Tab {
        ALL,
        GIFT,
        NEAR
    }

    private record Row(
            NpcDef npc,
            String name,
            AffinityState state,
            double distance,
            boolean canGift,
            boolean hidden) {}

    private static final int PAGE_SIZE = 5;
    private final HarborApi api;
    private final NpcManager npcs;
    private final DialogService dialogs;
    private final AffinityManager affinity;
    private final ResidentMemory memory;
    private final ResidentStories stories;

    ResidentBook(
            HarborApi api,
            NpcManager npcs,
            DialogService dialogs,
            AffinityManager affinity,
            ResidentMemory memory) {
        this.api = api;
        this.npcs = npcs;
        this.dialogs = dialogs;
        this.affinity = affinity;
        this.memory = memory;
        this.stories = new ResidentStories(api, npcs, dialogs, affinity, memory);
    }

    public void open(Player p, String query) {
        if (!p.isOnline() || p.isDead() || api.players().frozen(p.getUniqueId())) return;
        var busy = npcs.busyReason(p);
        if (busy.isPresent()) {
            var messages = api.messages();
            String key =
                    "housing".equals(busy.get())
                            ? "resident.return_to_harbor"
                            : "npc.busy." + busy.get();
            messages.send(p, messages.has(key) ? key : "npc.busy.default");
            return;
        }
        dialogs.close(p);
        if (!query.isBlank()) {
            var match =
                    rows(p, Tab.ALL).stream()
                            .filter(
                                    r ->
                                            r.name().equalsIgnoreCase(query)
                                                    || r.npc()
                                                            .id()
                                                            .id()
                                                            .path()
                                                            .equals("npc/" + query))
                            .findFirst();
            if (match.isPresent()) {
                profile(p, match.get().npc().id());
                return;
            }
            api.messages().send(p, "resident.not_found");
        }
        list(p, Tab.ALL, 0);
    }

    private boolean available(Player p) {
        return p.isOnline()
                && !p.isDead()
                && !api.players().frozen(p.getUniqueId())
                && npcs.busyReason(p).isEmpty();
    }

    private List<Row> rows(Player p, Tab tab) {
        var data = api.players().get(p).get(affinity.component());
        var today = api.time().gameDay();
        var here = Worlds.loc(p);
        double radius =
                api.content()
                        .snapshot()
                        .single(Balance.TYPE)
                        .number("npc.affinity.nearby_radius", 64);
        List<Row> rows = new ArrayList<>();
        for (NpcDef npc : npcs.defs()) {
            boolean resident = affinity.profile(npc.id()).isPresent();
            var state = data.affinity(npc.id());
            boolean met = data.affinity().containsKey(npc.id());
            if (!npcs.placedHere(npc) || (!resident && !met)) continue;
            var at = npcs.location(npc.id());
            if (at.isEmpty() && !met) continue;
            boolean hidden =
                    at.isPresent() && !ResidentVisibility.allowed(api, p.getUniqueId(), at.get());
            double distance =
                    at.filter(l -> !hidden && p.getWorld().equals(l.getWorld()))
                            .map(here::distance)
                            .orElse(Double.POSITIVE_INFINITY);
            boolean canGift =
                    resident
                            && at.isPresent()
                            && state.giftsOn(today) < affinity.balance().giftsPerDay();
            if ((tab == Tab.GIFT && !canGift) || (tab == Tab.NEAR && distance > radius)) continue;
            rows.add(
                    new Row(
                            npc,
                            plain(npcs.displayName(p, npc.id())),
                            state,
                            distance,
                            canGift,
                            hidden));
        }
        Comparator<Row> byDistance = Comparator.comparingDouble(Row::distance);
        Comparator<Row> byPoints =
                Comparator.comparingInt((Row r) -> r.state().points()).reversed();
        rows.sort(
                (tab == Tab.NEAR ? byDistance : byPoints.thenComparing(byDistance))
                        .thenComparing(Row::name));
        return rows;
    }

    private void list(Player p, Tab tab, int page) {
        if (!available(p)) return;
        List<Row> rows = rows(p, tab);
        int pages = Math.max(1, Math.ceilDiv(rows.size(), PAGE_SIZE));
        int current = Math.clamp(page, 0, pages - 1);
        var menu =
                new Menu(msg("title", v("page", current + 1), v("pages", pages)), 6)
                        .design(InventoryPage.RESIDENTS)
                        .detached()
                        .onBack(() -> list(p, tab, current));
        for (int i = 0; i < PAGE_SIZE && i + current * PAGE_SIZE < rows.size(); i++) {
            Row row = rows.get(i + current * PAGE_SIZE);
            int slot = i * 9;
            NpcId id = row.npc().id();
            AffinityLevel level = affinity.levelInfo(p.getUniqueId(), id);
            String status =
                    row.hidden()
                            ? "guide.locked"
                            : row.canGift()
                                    ? "gift_ready"
                                    : (Double.isFinite(row.distance()) ? "gift_done" : "absent");
            menu.caption(slot, row.name());
            menu.caption(slot + 1, level.name());
            menu.caption(slot + 2, text(status));
            menu.selected(slot, row.canGift());
            var lore = new ArrayList<Component>();
            lore.add(points(p, id));
            lore.add(msg(row.hidden() ? "guide.unvisited" : status));
            if (Double.isFinite(row.distance()))
                lore.add(msg("distance", v("meters", Math.round(row.distance()))));
            lore.add(msg("view"));
            menu.button(
                    slot,
                    portrait(p, row.npc(), lore),
                    click -> {
                        if (click.getClick() == ClickType.LEFT)
                            menu.afterClick(p, () -> profile(p, id, tab, current));
                    });
        }
        if (rows.isEmpty()) {
            String key = "empty_" + tab.name().toLowerCase(Locale.ROOT);
            menu.caption(22, text(key));
            menu.button(22, MenuIcons.of(Material.PAPER, msg(key), List.of()), null);
        }
        if (current > 0) button(menu, p, 45, "prev", List.of(), () -> list(p, tab, current - 1));
        if (current + 1 < pages)
            button(menu, p, 53, "next", List.of(), () -> list(p, tab, current + 1));
        for (Tab filter : Tab.values()) {
            int slot =
                    switch (filter) {
                        case ALL -> 47;
                        case GIFT -> 49;
                        case NEAR -> 51;
                    };
            String key = "tab_" + filter.name().toLowerCase(Locale.ROOT);
            button(menu, p, slot, key, List.of(msg(key + "_hint")), () -> list(p, filter, 0));
            menu.selected(slot, filter == tab);
        }
        menu.open(p);
    }

    public ActionResult profile(Player p, NpcId id) {
        profile(p, id, Tab.ALL, 0);
        return ActionResult.HANDOFF;
    }

    private void profile(Player p, NpcId id, Tab tab, int page) {
        if (!available(p)) return;
        var npc = npcs.def(id).orElse(null);
        if (npc == null || !npcs.placedHere(npc)) {
            api.messages().send(p, "resident.not_found");
            return;
        }
        var level = affinity.levelInfo(p.getUniqueId(), id);
        var levels = affinity.levels(id);
        var state = api.players().get(p).get(affinity.component()).affinity(id);
        boolean max = level.level() + 1 >= levels.size();
        var title = msg("profile", v("name", fullName(p, id)), v("level", level.name()));
        Menu menu =
                new Menu(title, 6)
                        .design(InventoryPage.RESIDENT_PROFILE)
                        .onBack(() -> profile(p, id, tab, page));
        var info = points(p, id);
        var next =
                max
                        ? msg("max")
                        : msg("next_level", v("level", levels.get(level.level() + 1).name()));
        menu.caption(0, plain(info));
        menu.caption(1, plain(next));
        var infoLore = new ArrayList<>(List.of(info, next));
        if (!max)
            infoLore.add(
                    msg(
                            "remaining",
                            v("points", levels.get(level.level() + 1).points() - state.points())));
        if (npc.shop() != null && level.discountPercent() > 0)
            infoLore.add(msg("discount", v("rate", level.discountPercent())));
        menu.button(0, portrait(p, npc, infoLore), null);
        var today = api.time().gameDay();
        boolean canGift = affinity.giftsLeft(p, npc, today) > 0;
        var status =
                msg(
                        "today",
                        v("greeting", text(state.greetedOn(today) ? "greeted" : "greet")),
                        v("gift", text(canGift ? "gift_ready" : "gift_done")));
        menu.caption(13, plain(status));
        menu.button(
                13,
                MenuIcons.of(
                        Material.PAPER, status, List.of(msg(canGift ? "give_hint" : "gift_reset"))),
                click -> {
                    if (canGift && click.getClick() == ClickType.LEFT)
                        menu.afterClick(p, () -> give(p, npc));
                });
        preference(menu, p, npc, 22, GiftReaction.LOVE);
        preference(menu, p, npc, 31, GiftReaction.LIKE);
        preference(menu, p, npc, 40, GiftReaction.DISLIKE);
        button(menu, p, 46, "list", List.of(), () -> list(p, tab, page));
        boolean hidden = hidden(p, id);
        boolean active =
                api.service(ResidentGuide.class).map(g -> g.following(p, id)).orElse(false);
        button(
                menu,
                p,
                49,
                active ? "guide.stop" : hidden ? "guide.locked" : "guide.go",
                List.of(msg(hidden && !active ? "guide.unvisited" : "guide.hint")),
                () -> {
                    p.closeInventory();
                    api.service(ResidentGuide.class)
                            .ifPresentOrElse(
                                    g -> g.toggle(p, id),
                                    () -> api.messages().send(p, "resident.guide.away"));
                });
        button(
                menu,
                p,
                52,
                "stories",
                stories.notes(p, id),
                () -> {
                    if (near(p, npc)) {
                        p.closeInventory();
                        stories.open(p, id);
                    }
                });
        menu.open(p);
    }

    private boolean near(Player player, NpcDef npc) {
        if (!available(player)) return false;
        if (npcs.isNear(player, npc.id(), npc.interactRadius())) return true;
        api.messages().send(player, "resident.come_closer");
        return false;
    }

    private void give(Player p, NpcDef npc) {
        if (!near(p, npc)) return;
        if (affinity.openGift(p, npc.id()) instanceof ActionResult.Fail fail
                && fail.messageKey() != null) {
            api.messages().send(p, java.util.Objects.requireNonNull(fail.messageKey()));
        }
    }

    public ActionResult talk(Player p, NpcId id) {
        if (!available(p) || !npcs.isNear(p, id, affinity.balance().optionDistance()))
            return ActionResult.CLOSE;
        stories.open(p, id);
        return ActionResult.HANDOFF;
    }

    @Override
    public List<Component> reactions(Player player, HarborId item) {
        List<Component> found = new ArrayList<>();
        for (NpcDef npc : npcs.defs()) {
            if (!npcs.placedHere(npc) || !memory.knows(player.getUniqueId(), npc.id(), item))
                continue;
            int base = affinity.tastes(npc).getOrDefault(item, affinity.balance().giftDefault());
            var reaction = msg("taste." + affinity.reactionFor(base).key());
            found.add(
                    msg(
                            "gift.known",
                            Placeholder.component("name", npcs.displayName(player, npc.id())),
                            Placeholder.component("reaction", reaction)));
        }
        return List.copyOf(found);
    }

    private void preference(Menu menu, Player p, NpcDef npc, int slot, GiftReaction group) {
        var row =
                DiscoveredTastes.of(
                        affinity.tastes(npc),
                        group,
                        affinity::reactionFor,
                        item -> memory.knows(p.getUniqueId(), npc.id(), item),
                        this::itemName);
        var label = msg("taste." + group.key());
        String values = row.text(text("unknown"), text("mystery"), " · ");
        menu.caption(slot, plain(label));
        menu.caption(slot + 1, values);
        menu.selected(slot, !row.names().isEmpty());
        List<Component> lore = new ArrayList<>();
        for (String value : row.names()) lore.add(Component.text(value));
        if (row.unknown() > 0 || row.names().isEmpty()) lore.add(msg("discover"));
        menu.button(slot, MenuIcons.of(Material.PAPER, label, lore), null);
    }

    private String itemName(HarborId id) {
        var snap = api.content().snapshot();
        return snap.get(FishDef.TYPE, id)
                .map(FishDef::name)
                .or(() -> snap.get(ItemDef.TYPE, id).map(ItemDef::name))
                .map(n -> plain(MiniMessage.miniMessage().deserialize(n)))
                .orElseGet(() -> text("mystery"));
    }

    private Component points(Player p, NpcId id) {
        int value = affinity.points(p.getUniqueId(), id);
        Optional<AffinityLevel> next =
                affinity.levels(id).stream().filter(l -> l.points() > value).findFirst();
        String number = String.format(Locale.ROOT, "%,d", value);
        return next.map(
                        n ->
                                msg(
                                        "points",
                                        v("points", number),
                                        v("next", String.format(Locale.ROOT, "%,d", n.points()))))
                .orElseGet(() -> msg("points_max", v("points", number)));
    }

    private boolean hidden(Player p, NpcId id) {
        return npcs.location(id)
                .filter(at -> !ResidentVisibility.allowed(api, p.getUniqueId(), at))
                .isPresent();
    }

    private String fullName(Player p, NpcId id) {
        if (hidden(p, id)) return plain(npcs.displayName(p, id));
        return (npcs.dialogTitle(p, id) + " " + plain(npcs.displayName(p, id))).strip();
    }

    private ItemStack portrait(Player p, NpcDef npc, List<Component> lore) {
        ItemStack head = ItemStack.of(Material.PLAYER_HEAD);
        var skin = npc.skin();
        if (skin != null) head.setData(DataComponentTypes.PROFILE, MannequinBody.profile(skin));
        ItemModels.apply(head, "harbor:ui/resident_head", api.content().snapshot());
        return MenuIcons.of(head, Component.text(fullName(p, npc.id())), lore);
    }

    private void button(
            Menu menu, Player p, int slot, String key, List<Component> lore, Runnable action) {
        var label = msg(key);
        menu.caption(slot, plain(label));
        menu.button(
                slot,
                MenuIcons.of(Material.PAPER, label, lore),
                click -> {
                    if (click.getClick() == ClickType.LEFT) menu.afterClick(p, action);
                });
    }

    private String text(String key) {
        return plain(msg(key));
    }

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    private static TagResolver v(String key, Object value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }

    private Component msg(String key, TagResolver... args) {
        return api.messages().get("resident." + key, args);
    }
}

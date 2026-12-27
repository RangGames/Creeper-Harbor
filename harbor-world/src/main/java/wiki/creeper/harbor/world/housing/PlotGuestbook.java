package wiki.creeper.harbor.world.housing;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Plot guestbook (proposed): a visitor leaves one short note per plot per day; the owner reads them
 * in a chest list and may delete any. The owner is told when a note arrives. The list has six rows:
 * the notes in the middle four rows in 7 columns with a margin on both sides, and in the bottom row
 * the paging arrows with the write button (visitors only) between them; the page is in the title.
 * Main thread.
 */
final class PlotGuestbook {

    private static final int COLUMNS = 7;
    private static final int PER_PAGE = 4 * COLUMNS;
    private static final int LIMIT = 135;

    private final WorldKit kit;
    private final PlotStore store;
    private final PlotPresence presence;

    PlotGuestbook(WorldKit kit, PlotStore store, PlotPresence presence) {
        this.kit = kit;
        this.store = store;
        this.presence = presence;
    }

    private int max() {
        return kit.balance().b().integer("world.housing.guestbook_max", 80);
    }

    /** The plot the player stands in, or their own. */
    private Optional<PlotState> target(Player player) {
        Optional<PlotState> s =
                store.isHousingWorld(player.getWorld())
                        ? store.stateAt(WorldKit.loc(player))
                        : Optional.empty();
        if (s.isEmpty()) {
            s = Optional.ofNullable(store.ofOwner(player.getUniqueId()));
        }
        return s;
    }

    // ------------------------------------------------------------------ write

    /** Input dialog for a note in the plot the player stands in. */
    void ask(Player player) {
        Optional<PlotState> s =
                store.isHousingWorld(player.getWorld())
                        ? store.stateAt(WorldKit.loc(player))
                        : Optional.empty();
        if (s.isEmpty()) {
            kit.send(player, "world.housing.not_in_plot");
            return;
        }
        var msg = kit.api().messages();
        PlotState state = s.get();
        kit.api()
                .dialogs()
                .input(
                        player,
                        msg.get(
                                "world.housing.guestbook.ask_title",
                                Placeholder.unparsed("name", presence.displayName(state))),
                        List.of(msg.get("world.housing.guestbook.ask_body")),
                        msg.get("world.housing.guestbook.ask_label"),
                        "",
                        max(),
                        false,
                        msg.get("world.housing.ask_confirm"),
                        msg.get("world.housing.ask_cancel"),
                        text -> write(player, state, text));
    }

    /** /부두 방명록 쓰기 &lt;글&gt;. */
    void write(Player player, String raw) {
        Optional<PlotState> s =
                store.isHousingWorld(player.getWorld())
                        ? store.stateAt(WorldKit.loc(player))
                        : Optional.empty();
        if (s.isEmpty()) {
            kit.send(player, "world.housing.not_in_plot");
            return;
        }
        write(player, s.get(), raw);
    }

    private void write(Player player, PlotState state, String raw) {
        if (!player.isOnline()
                || player.isDead()
                || kit.api().players().frozen(player.getUniqueId())) return;
        if (!store.isHousingWorld(player.getWorld())
                || store.stateAt(WorldKit.loc(player)).orElse(null) != state
                || !PlotPresence.allowed(player, state)) {
            kit.send(player, "world.housing.closed");
            return;
        }
        String text = PlotSettings.clean(raw);
        if (text.isEmpty()) {
            return;
        }
        if (text.length() > max()) {
            kit.send(
                    player,
                    "world.housing.text_too_long",
                    Placeholder.unparsed("max", String.valueOf(max())));
            return;
        }
        UUID uuid = player.getUniqueId();
        if (state.info.owner().equals(uuid)) {
            kit.send(player, "world.housing.guestbook.own");
            return;
        }
        long plotId = state.info.plotId();
        String name = player.getName();
        UUID expectedOwner = state.info.owner();
        boolean bypass = player.hasPermission("harbor.world.bypass");
        var day = kit.api().time().gameDay();
        var _ =
                kit.api()
                        .database()
                        .async(
                                c ->
                                        ProfileRepository.submit(
                                                c,
                                                plotId,
                                                expectedOwner,
                                                uuid,
                                                name,
                                                text,
                                                day,
                                                bypass))
                        .thenAcceptAsync(
                                ok -> {
                                    if (ok == ProfileRepository.Submission.CLOSED) {
                                        kit.send(player, "world.housing.closed");
                                        return;
                                    }
                                    if (ok == ProfileRepository.Submission.DUPLICATE) {
                                        kit.send(player, "world.housing.guestbook.already");
                                        return;
                                    }
                                    kit.send(
                                            player,
                                            "world.housing.guestbook.written",
                                            Placeholder.unparsed(
                                                    "name", presence.displayName(state)));
                                    Player owner = Bukkit.getPlayer(state.info.owner());
                                    if (owner != null) {
                                        kit.send(
                                                owner,
                                                "world.housing.guestbook.notify",
                                                Placeholder.unparsed("name", name),
                                                Placeholder.unparsed("text", text));
                                        owner.playSound(
                                                owner, Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.2f);
                                    }
                                },
                                kit.tasks().main())
                        .exceptionallyAsync(
                                error -> {
                                    kit.log()
                                            .warn(
                                                    "Could not save guestbook note for plot {}",
                                                    plotId,
                                                    error);
                                    if (player.isOnline()) kit.send(player, "world.housing.failed");
                                    return null;
                                },
                                kit.tasks().main());
    }

    // ------------------------------------------------------------------ read

    /** /부두 방명록: the notes of the plot the player stands in (or their own). */
    void open(Player player) {
        Optional<PlotState> s = target(player);
        if (s.isEmpty()) {
            kit.send(player, "world.housing.no_plot");
            return;
        }
        PlotState state = s.get();
        long plotId = state.info.plotId();
        var _ =
                kit.api()
                        .database()
                        .async(c -> ProfileRepository.guestbook(c, plotId, LIMIT))
                        .thenAcceptAsync(list -> show(player, state, list, 0), kit.tasks().main());
    }

    private void show(
            Player player, PlotState state, List<ProfileRepository.GuestEntry> list, int page) {
        if (!player.isOnline()
                || target(player).orElse(null) != state
                || !PlotPresence.allowed(player, state)) {
            return;
        }
        var msg = kit.api().messages();
        boolean owner =
                state.info.owner().equals(player.getUniqueId())
                        || player.hasPermission("harbor.world.bypass");
        int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        msg.get(
                                "world.housing.guestbook.title",
                                Placeholder.unparsed("name", presence.displayName(state)),
                                Placeholder.unparsed("count", String.valueOf(list.size())),
                                Placeholder.unparsed("page", String.valueOf(pg + 1)),
                                Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        for (int i = 0; i < PER_PAGE && pg * PER_PAGE + i < list.size(); i++) {
            ProfileRepository.GuestEntry e = list.get(pg * PER_PAGE + i);
            List<Component> lore = new ArrayList<>();
            // Player text may have no spaces for the automatic lore wrapping to break at
            for (String line : wrap(e.message(), 24)) {
                lore.add(
                        msg.get(
                                "world.housing.guestbook.line",
                                Placeholder.unparsed("text", line)));
            }
            lore.add(
                    msg.get(
                            "world.housing.guestbook.date",
                            Placeholder.unparsed("day", e.day().toString())));
            if (owner) {
                lore.add(Component.empty());
                lore.add(msg.get("world.housing.guestbook.delete_hint"));
            }
            ItemStack stack =
                    Icons.of(
                            Material.PLAYER_HEAD,
                            msg.get(
                                    "world.housing.guestbook.author",
                                    Placeholder.unparsed("name", e.name())),
                            lore);
            stack.setData(
                    DataComponentTypes.PROFILE,
                    ResolvableProfile.resolvableProfile().uuid(e.author()).build());
            long entryId = e.id();
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, list.size() - pg * PER_PAGE, 1, 4, COLUMNS),
                    stack,
                    owner
                            ? click -> {
                                if (click.getClick() != ClickType.SHIFT_RIGHT
                                        || !menu.showing(player)
                                        || target(player).orElse(null) != state) {
                                    return;
                                }
                                long plotId = state.info.plotId();
                                var _ =
                                        kit.api()
                                                .database()
                                                .asyncVoid(
                                                        c ->
                                                                ProfileRepository.deleteEntry(
                                                                        c, plotId, entryId))
                                                .thenRunAsync(
                                                        () -> {
                                                            List<ProfileRepository.GuestEntry>
                                                                    rest = new ArrayList<>(list);
                                                            rest.removeIf(x -> x.id() == entryId);
                                                            if (menu.showing(player)) {
                                                                show(player, state, rest, pg);
                                                            }
                                                        },
                                                        kit.tasks().main());
                            }
                            : null);
        }
        if (list.isEmpty()) {
            menu.button(
                    22,
                    Icons.of(
                            Material.WRITABLE_BOOK,
                            msg.get("world.housing.guestbook.empty"),
                            List.of()),
                    null);
        }
        if (pg > 0) {
            menu.button(
                    45,
                    Icons.of(Material.ARROW, msg.get("world.decor.previous"), List.of()),
                    e -> show(player, state, list, pg - 1));
        }
        if (pg < pages - 1) {
            menu.button(
                    53,
                    Icons.of(Material.ARROW, msg.get("world.decor.next"), List.of()),
                    e -> show(player, state, list, pg + 1));
        }
        if (!state.info.owner().equals(player.getUniqueId())) {
            menu.button(
                    49,
                    Icons.of(
                            Material.FEATHER,
                            msg.get("world.housing.guestbook.write_button"),
                            List.of(msg.get("world.housing.guestbook.write_hint"))),
                    e -> {
                        player.closeInventory();
                        ask(player);
                    });
        }
        menu.open(player);
    }

    static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ", -1)) {
            if (line.length() > 0 && line.length() + word.length() + 1 > width) {
                out.add(line.toString());
                line.setLength(0);
            }
            while (word.length() > width) {
                out.add(word.substring(0, width));
                word = word.substring(width);
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
        return out;
    }
}

package wiki.creeper.harbor.core.party;

import static wiki.creeper.harbor.core.party.DepartureStore.*;

import io.papermc.paper.command.brigadier.Commands;
import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.group.GroupCommand;
import wiki.creeper.harbor.core.gui.*;

/** Same six-row departure menu and slot mapping on every backend. */
final class Departures {
    private Departures() {}

    record Page(Menu menu, int number, DepartureBoard.Snapshot roster, long shownAt) {}

    static void register(Commands commands, DepartureBoard board, Executor main) {
        new GroupCommand("동행", "harbor.party", "같이 갈 선원 구하기", List.of())
                .register(
                        commands,
                        board::command,
                        (id, text) ->
                                CompletableFuture.supplyAsync(() -> board.choices(id, text), main));
    }

    static Page show(
            DepartureBoard board, Player p, DepartureBoard.Snapshot data, int requestedPage) {
        var msg = board.api.messages();
        int last = DepartureChecks.lastPage(data.posts().size(), data.applicants().size());
        int page = Math.clamp(requestedPage, 0, last);
        var m =
                new Menu(
                                msg.get(
                                        "group.board.title",
                                        Placeholder.unparsed("page", Integer.toString(page + 1))),
                                6)
                        .design(InventoryPage.DEPARTURES);
        m.band(0).band(5);
        if (p.hasPermission("harbor.social")
                && board.api
                        .service(wiki.creeper.harbor.core.api.CompanionService.class)
                        .isPresent()) {
            m.button(
                    0,
                    MenuIcons.of(
                            Material.WRITABLE_BOOK,
                            msg.get("companions.board"),
                            List.of(msg.get("companions.board_tip"))),
                    e ->
                            m.afterClick(
                                    p,
                                    () -> {
                                        p.closeInventory();
                                        board.command(p, "퀘스트");
                                    }));
            m.button(
                    8,
                    MenuIcons.of(
                            Material.COOKED_COD,
                            msg.get("companions.food"),
                            List.of(msg.get("companions.food_tip"))),
                    e ->
                            m.afterClick(
                                    p,
                                    () -> {
                                        p.closeInventory();
                                        board.command(p, "식탁");
                                    }));
        }
        int cell = 1;
        for (String goal : GOALS) {
            m.button(
                    cell++,
                    MenuIcons.of(
                            Material.OAK_BOAT,
                            msg.get("group.board.recruit", Placeholder.unparsed("goal", goal)),
                            List.of(msg.get("group.board.duration"))),
                    e -> m.afterClick(p, () -> board.command(p, "모집 " + goal)));
        }
        var mine = data.mine();
        m.button(
                7,
                MenuIcons.of(
                        Material.BARRIER,
                        msg.get("group.board.cancel"),
                        mine == null ? List.of() : List.of(board.line("mine", mine))),
                e ->
                        m.afterClick(
                                p,
                                () -> {
                                    if (mine != null) board.click(p, "취소", mine);
                                    else msg.send(p, "group.board.empty");
                                }));
        int i = 0;
        for (Entry applicant : data.applicants().stream().skip((long) page * 7).limit(7).toList()) {
            m.button(
                    10 + i++,
                    MenuIcons.of(
                            Material.PLAYER_HEAD,
                            board.line("applicant", applicant),
                            List.of(
                                    board.roster.location(applicant.owner()),
                                    msg.get("group.board.left_right"))),
                    e -> {
                        boolean deny = e.isRightClick();
                        m.afterClick(p, () -> board.click(p, deny ? "거절" : "초대", applicant));
                    });
        }
        if (i == 0)
            m.button(
                    13,
                    MenuIcons.of(
                            Material.PAPER,
                            msg.get("group.board.hint"),
                            List.of(msg.get("group.board.receive"))),
                    null);
        int start = page * 21;
        for (int k = 0; k < 21 && start + k < data.posts().size(); k++) {
            var post = data.posts().get(start + k);
            boolean own = p.getUniqueId().equals(post.owner());
            String label =
                    own
                            ? "own"
                            : mine != null && mine.post().equals(post.post()) ? "sent" : "apply";
            long minutes =
                    Math.max(1, (post.expiry() - System.currentTimeMillis() + 59999) / 60000);
            m.button(
                    19 + k / 7 * 9 + k % 7,
                    MenuIcons.of(
                            Material.SPYGLASS,
                            board.line("post", post),
                            List.of(
                                    board.roster.location(post.owner()),
                                    msg.get(
                                            "group.board.summary",
                                            Placeholder.unparsed(
                                                    "count",
                                                    Integer.toString(
                                                            data.sizes()
                                                                    .getOrDefault(
                                                                            post.owner(), 1))),
                                            Placeholder.unparsed(
                                                    "minutes", Long.toString(minutes))),
                                    msg.get("group.board." + label))),
                    e ->
                            m.afterClick(
                                    p,
                                    () -> {
                                        if (own) msg.send(p, "group.board.own");
                                        else board.click(p, "신청", post);
                                    }));
        }
        if (page > 0)
            m.button(
                    45,
                    MenuIcons.of(Material.ARROW, msg.get("group.board.back"), List.of()),
                    e -> m.afterClick(p, () -> board.page(p, page - 1)));
        if (page < last)
            m.button(
                    53,
                    MenuIcons.of(Material.ARROW, msg.get("group.board.next"), List.of()),
                    e -> m.afterClick(p, () -> board.page(p, page + 1)));
        m.button(
                49,
                MenuIcons.of(Material.CLOCK, msg.get("group.board.refresh"), List.of()),
                e ->
                        m.afterClick(
                                p,
                                () -> {
                                    board.page(p, page);
                                    board.schedule();
                                }));
        m.open(p);
        return new Page(m, page, data, System.currentTimeMillis());
    }
}

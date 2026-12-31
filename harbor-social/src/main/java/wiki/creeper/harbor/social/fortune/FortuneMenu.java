package wiki.creeper.harbor.social.fortune;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.talk.TalkService;
import wiki.creeper.harbor.social.talk.TalkStore;

/**
 * The tarot of the fortune shell (chest screen; card pictures come from the pack when it has them):
 * the cards are shuffled, the player picks three face-down cards one by one and each turns over
 * into its place of the spread (the grade, today's field, the lucky things), then the reading and
 * the buttons (brag, send to Sora Talk, compatibility). A fortune drawn earlier today opens on the
 * finished spread. Main thread.
 */
final class FortuneMenu {

    /** Spread slots: grade, field, luck. */
    private static final int[] SPREAD = {11, 13, 15};

    /** Face-down fan to pick from. */
    private static final int[] FAN = {28, 29, 30, 31, 32, 33, 34};

    private static final int READING = 22;
    private static final int MISSION = 4;

    private final FortuneService fortunes;
    private final TalkService talk;
    private final Tasks tasks;

    FortuneMenu(FortuneService fortunes, TalkService talk, Tasks tasks) {
        this.fortunes = fortunes;
        this.talk = talk;
        this.tasks = tasks;
    }

    private MessageService msg() {
        return fortunes.social().api().messages();
    }

    /** The shell was clicked. */
    void open(Player player) {
        fortunes.read(player, true, f -> finished(player, f), d -> shuffle(player, d));
    }

    void review(Player player) {
        fortunes.read(player, false, f -> finished(player, f), d -> {});
    }

    // ------------------------------------------------------------------ shuffle → pick → flip

    private void shuffle(Player player, java.time.LocalDate day) {
        var random = new SplittableRandom();
        long seed = random.nextLong();
        if (!TarotPanel.available(fortunes)) {
            pick(player, day, seed);
            return;
        }
        var menu = new TarotPanel(false);
        int direction = random.nextInt(4);
        menu.frame(0, direction);
        menu.open(player);
        player.playSound(player, Sound.AMBIENT_UNDERWATER_ENTER, 0.6f, 1.2f);
        advance(player, day, seed, menu, direction, 1);
    }

    private void advance(
            Player player,
            java.time.LocalDate day,
            long seed,
            TarotPanel menu,
            int direction,
            int tick) {
        var _ =
                tasks.later(
                        1,
                        menu.ifOpen(
                                player,
                                () -> {
                                    if (tick == TarotPanel.FRAMES) {
                                        pick(player, day, seed);
                                        return;
                                    }
                                    menu.frame(tick, direction);
                                    switch (tick) {
                                        case 7,
                                                13,
                                                19,
                                                29,
                                                36,
                                                43,
                                                52,
                                                58,
                                                61,
                                                64,
                                                70,
                                                75,
                                                78,
                                                81 ->
                                                player.playSound(
                                                        player,
                                                        Sound.ITEM_BOOK_PAGE_TURN,
                                                        0.42f,
                                                        1.15f + tick % 5 * 0.12f);
                                        default -> {}
                                    }
                                    advance(player, day, seed, menu, direction, tick + 1);
                                }));
    }

    private ItemStack back(Menu menu) {
        ItemStack item = fortunes.text().back();
        if (menu instanceof TarotPanel) TarotPanel.styleBack(item);
        return item;
    }

    private void pick(Player player, java.time.LocalDate day, long shuffle) {
        Menu menu =
                TarotPanel.available(fortunes)
                        ? new TarotPanel(true)
                        : new Menu(msg().get("social.fortune.title_pick"), 6);
        Set<Integer> taken = new HashSet<>();
        List<Integer> picked = new ArrayList<>();
        if (menu instanceof TarotPanel panel) {
            panel.counter(0);
        } else {
            for (int i = 0; i < SPREAD.length; i++) {
                menu.button(SPREAD[i], placeholder(i), null);
            }
            menu.button(
                    MISSION,
                    Icons.of(
                            Material.NAUTILUS_SHELL,
                            msg().get("social.fortune.pick_hint"),
                            List.of(msg().get("social.fortune.pick_hint_tip"))),
                    null);
        }
        for (int slot : FAN) {
            menu.button(
                    slot,
                    back(menu),
                    e -> {
                        if (taken.contains(slot) || picked.size() >= SPREAD.length) {
                            return;
                        }
                        taken.add(slot);
                        int index = picked.size();
                        picked.add(slot - FAN[0]);
                        menu.clear(slot);
                        if (menu instanceof TarotPanel panel) panel.counter(picked.size());
                        menu.button(SPREAD[index], back(menu), null);
                        if (picked.size() != SPREAD.length) return;
                        if (!day.equals(fortunes.day())) {
                            player.closeInventory();
                            fortunes.social().send(player, "social.fortune.not_drawn");
                            return;
                        }
                        var picks =
                                new FortuneRoll.Picks(
                                        picked.get(0), picked.get(1), picked.get(2), shuffle);
                        fortunes.draw(
                                player,
                                day,
                                picks,
                                f -> {
                                    if (!menu.showing(player) || !f.day().equals(fortunes.day()))
                                        return;
                                    flip(player, menu, f, 0, false);
                                    var _ =
                                            tasks.later(
                                                    9,
                                                    menu.ifOpen(
                                                            player,
                                                            () -> flip(player, menu, f, 1, false)));
                                    var _ =
                                            tasks.later(
                                                    18,
                                                    menu.ifOpen(
                                                            player,
                                                            () -> flip(player, menu, f, 2, true)));
                                });
                    });
        }
        menu.open(player);
    }

    private ItemStack placeholder(int index) {
        String key =
                switch (index) {
                    case 0 -> "social.fortune.place_grade";
                    case 1 -> "social.fortune.place_field";
                    default -> "social.fortune.place_luck";
                };
        return Icons.of(Material.GRAY_STAINED_GLASS_PANE, msg().get(key), List.of());
    }

    private ItemStack card(Fortune f, int index) {
        return switch (index) {
            case 0 -> fortunes.text().gradeCard(f);
            case 1 -> fortunes.text().fieldCard(f);
            default -> fortunes.text().luckCard(f);
        };
    }

    /** Turns a card over in its spread slot: back, a glint, then the card. */
    private void flip(Player player, Menu menu, Fortune f, int index, boolean last) {
        int slot = SPREAD[index];
        ItemStack back = back(menu);
        menu.button(slot, back, null);
        player.playSound(player, Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.0f);
        var _ =
                tasks.later(
                        3,
                        menu.ifOpen(
                                player,
                                () -> {
                                    ItemStack glint = back.clone();
                                    glint.setData(
                                            DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
                                    menu.button(slot, glint, null);
                                    player.playSound(
                                            player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.5f);
                                }));
        var _ =
                tasks.later(
                        7,
                        menu.ifOpen(
                                player,
                                () -> {
                                    menu.button(slot, card(f, index), null);
                                    revealSound(player, f, index);
                                    if (last) {
                                        var _ =
                                                tasks.later(
                                                        10,
                                                        menu.ifOpen(
                                                                player, () -> finished(player, f)));
                                    }
                                }));
    }

    private static void revealSound(Player player, Fortune f, int index) {
        if (index != 0) {
            player.playSound(player, Sound.BLOCK_AMETHYST_CLUSTER_PLACE, 0.8f, 1.3f);
            return;
        }
        switch (f.grade()) {
            case FortuneRules.GREAT ->
                    player.playSound(player, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.2f);
            case FortuneRules.BAD ->
                    player.playSound(player, Sound.ITEM_TRIDENT_THUNDER, 0.4f, 1.4f);
            default -> player.playSound(player, Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.6f);
        }
    }

    // ------------------------------------------------------------------ finished spread

    private void finished(Player player, Fortune shown) {
        if (!shown.day().equals(fortunes.day())) {
            player.closeInventory();
            fortunes.social().send(player, "social.fortune.not_drawn");
            return;
        }
        Fortune f = fortunes.cached(player.getUniqueId()).orElse(shown);
        Menu menu = new Menu(msg().get("social.fortune.title_done"), 6);
        for (int i = 0; i < SPREAD.length; i++) {
            menu.button(SPREAD[i], card(f, i), null);
        }
        if (f.grade().equals(FortuneRules.BAD) && f.mission() != null) {
            menu.button(MISSION, fortunes.text().missionItem(f), null);
        }
        menu.button(30, fortunes.text().targetItem(f), null);
        updateClock(menu, player, f);
        fortunes.social()
                .then(
                        player,
                        fortunes.store().stats(player.getUniqueId()),
                        stats -> {
                            if (menu.showing(player))
                                menu.button(31, fortunes.text().stampItem(stats), null);
                        });
        menu.button(READING, fortunes.text().readingItem(f), null);
        menu.button(
                45,
                Icons.of(
                        Material.GOAT_HORN,
                        msg().get("social.fortune.btn_brag"),
                        List.of(
                                msg().get(
                                                f.bragged()
                                                        ? "social.fortune.btn_brag_done"
                                                        : "social.fortune.btn_brag_tip"))),
                e -> {
                    player.closeInventory();
                    fortunes.brag(player);
                });
        menu.button(
                47,
                Icons.of(
                        Material.NAUTILUS_SHELL,
                        msg().get("social.fortune.btn_talk"),
                        List.of(msg().get("social.fortune.btn_talk_tip"))),
                e -> pickRoom(player, f));
        menu.button(
                51,
                Icons.of(
                        Material.PINK_TULIP,
                        msg().get("social.fortune.btn_match"),
                        List.of(
                                msg().get(
                                                "social.fortune.btn_match_tip",
                                                Social.text(
                                                        "score", fortunes.bal().matchMinScore()),
                                                Social.text(
                                                        "range",
                                                        (int) fortunes.bal().matchRange())))),
                e -> pickFriend(player));
        menu.button(
                53,
                Icons.of(Material.BARRIER, msg().get("social.fortune.btn_close"), List.of()),
                e -> player.closeInventory());
        menu.open(player);
        if (menu.equals(player.getOpenInventory().getTopInventory().getHolder())) {
            var api = fortunes.social().api();
            if (!api.flags().hasPlayer(player.getUniqueId(), "journey/neighbors")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        player.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/neighbors");
            }
        }
    }

    private void updateClock(Menu menu, Player player, Fortune f) {
        if (!fortunes.day().equals(f.day())) {
            player.closeInventory();
            return;
        }
        menu.button(32, fortunes.text().clockItem(f), null);
        int seconds = 60 - fortunes.social().api().time().now().getSecond();
        var _ = tasks.later(seconds * 20L, menu.ifOpen(player, () -> updateClock(menu, player, f)));
    }

    // ------------------------------------------------------------------ share

    private void pickRoom(Player player, Fortune f) {
        Social social = fortunes.social();
        UUID self = player.getUniqueId();
        social.then(
                player,
                talk.store().rooms(self),
                rooms -> {
                    if (rooms.isEmpty()) {
                        social.send(player, "social.fortune.talk_no_room");
                        return;
                    }
                    Menu menu = new Menu(msg().get("social.fortune.title_talk"), 6);
                    for (int i = 0; i < 45 && i < rooms.size(); i++) {
                        TalkStore.Room room = rooms.get(i);
                        menu.button(
                                i,
                                Icons.of(
                                        TalkStore.named(room.kind())
                                                ? Material.BOOKSHELF
                                                : Material.PAPER,
                                        msg().get(
                                                        "social.fortune.talk_room",
                                                        Social.name(roomName(room, self))),
                                        List.of()),
                                e -> {
                                    player.closeInventory();
                                    talk.send(
                                            player,
                                            room.id(),
                                            fortunes.text().summary(f),
                                            () ->
                                                    social.send(
                                                            player,
                                                            "social.fortune.talk_sent",
                                                            Social.name(roomName(room, self))));
                                });
                    }
                    menu.open(player);
                });
    }

    private static String roomName(TalkStore.Room room, UUID self) {
        String name = room.name();
        if (TalkStore.named(room.kind()) && name != null) {
            return name;
        }
        List<TalkStore.Member> others = room.others(self);
        return others.isEmpty() ? "-" : others.getFirst().name();
    }

    private void pickFriend(Player player) {
        Social social = fortunes.social();
        social.then(
                player,
                fortunes.friends().store().friends(player.getUniqueId()),
                list -> {
                    if (list.isEmpty()) {
                        social.send(player, "social.fortune.match_no_friends");
                        return;
                    }
                    Menu menu = new Menu(msg().get("social.fortune.title_match"), 6);
                    for (int i = 0; i < 45 && i < list.size(); i++) {
                        var friend = list.get(i);
                        menu.button(
                                i,
                                Icons.head(
                                        friend.uuid(),
                                        msg().get(
                                                        "social.fortune.match_name",
                                                        Social.name(friend.name())),
                                        List.of()),
                                e -> {
                                    player.closeInventory();
                                    fortunes.match(
                                            player,
                                            new PlayerRef(friend.uuid(), friend.name()),
                                            score -> showMatch(player, friend.name(), score));
                                });
                    }
                    menu.open(player);
                });
    }

    private void showMatch(Player player, String friend, int score) {
        String verdict =
                score >= 90
                        ? "social.fortune.match_v4"
                        : score >= 70
                                ? "social.fortune.match_v3"
                                : score >= 50
                                        ? "social.fortune.match_v2"
                                        : "social.fortune.match_v1";
        List<Component> lines = new ArrayList<>();
        lines.add(
                msg().get(
                                "social.fortune.match_result",
                                Social.name(friend),
                                Social.text("score", score)));
        lines.add(msg().get(verdict));
        String bonus = fortunes.matchBonus(score);
        if (bonus != null) {
            lines.add(msg().get(bonus));
        }
        lines.forEach(player::sendMessage);
        player.playSound(player, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, score >= 70 ? 1.8f : 1.0f);
    }
}

package wiki.creeper.harbor.social.talk;

import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Presence;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.profile.ProfileMenu;

/**
 * The full room screen of Sora Talk ({@link TalkScreen}): opening it, its button bar, older
 * messages and the Dialog input. Main thread.
 */
final class TalkScreens {

    private final TalkService talk;
    private final Social social;

    TalkScreens(TalkService talk) {
        this.talk = talk;
        this.social = talk.social();
    }

    void show(
            Player player,
            TalkStore.Room room,
            Component header,
            List<TalkStore.Msg> messages,
            boolean more) {
        TalkScreen screen = TalkScreen.create(player.getUniqueId(), room, header, messages, more);
        buttons(screen, player);
        screen.onClose(
                p -> {
                    if (talk.viewing().get(p.getUniqueId()) == screen) {
                        talk.viewing().remove(p.getUniqueId());
                        talk.presence().force(p.getUniqueId(), null);
                    }
                });
        screen.open(player);
        talk.viewing().put(player.getUniqueId(), screen);
        talk.presence().force(player.getUniqueId(), Presence.TALKING);
        talk.markRead(player, screen.room(), screen.newestId());
    }

    /** The button bar in the hotbar row: list, older, newest, chat box, input window, profile. */
    private void buttons(TalkScreen screen, Player player) {
        MessageService msg = social.api().messages();
        screen.barButton(
                0,
                Icons.of(Material.ARROW, msg.get("social.talk.btn_list"), List.of()),
                e -> player.performCommand("톡"));
        screen.barButton(
                2,
                Icons.of(Material.FEATHER, msg.get("social.talk.btn_older"), List.of()),
                e -> older(player, screen));
        screen.barButton(
                3,
                Icons.of(Material.CLOCK, msg.get("social.talk.btn_newest"), List.of()),
                e -> {
                    if (screen.scroll(-9999)) {
                        screen.redraw(player);
                    }
                });
        screen.barButton(
                4,
                Icons.of(
                        Material.WRITABLE_BOOK,
                        msg.get("social.talk.btn_chat"),
                        List.of(msg.get("social.talk.btn_chat_tip"))),
                e -> {
                    player.closeInventory();
                    talk.openRoom(player, screen.roomId());
                });
        screen.barButton(
                5,
                Icons.of(
                        Material.PAPER,
                        msg.get("social.talk.btn_write"),
                        List.of(msg.get("social.talk.btn_write_tip"))),
                e -> write(player, screen.roomId()));
        List<TalkStore.Member> others = screen.room().others(player.getUniqueId());
        if (TalkStore.named(screen.room().kind())) {
            if (TalkRooms.mayRename(screen.room(), player.getUniqueId())) {
                screen.barButton(
                        6,
                        Icons.of(
                                Material.NAME_TAG,
                                msg.get("social.talk.btn_rename"),
                                List.of(msg.get("social.talk.btn_rename_tip"))),
                        e ->
                                talk.rooms()
                                        .rename(
                                                player,
                                                screen.roomId(),
                                                () -> talk.openScreen(player, screen.roomId())));
            }
            if (screen.room().kind().equals(TalkStore.OPEN)) {
                screen.barButton(
                        7,
                        Icons.of(
                                Material.COMPARATOR,
                                msg.get("social.talk.btn_settings"),
                                List.of(msg.get("social.talk.btn_settings_tip"))),
                        e -> talk.openSettings(player, screen.roomId()));
            }
            screen.barButton(
                    8,
                    Icons.of(Material.OAK_DOOR, msg.get("social.talk.btn_leave"), List.of()),
                    e -> leave(player, screen.roomId()));
        } else if (others.size() == 1) {
            TalkStore.Member other = others.getFirst();
            screen.barButton(
                    7,
                    Icons.of(
                            Material.SPONGE,
                            msg.get("social.talk.btn_clear"),
                            List.of(msg.get("social.talk.btn_clear_tip"))),
                    e -> leave(player, screen.roomId()));
            screen.barButton(
                    8,
                    Icons.head(
                            other.uuid(),
                            msg.get("social.talk.btn_profile", Social.name(other.name())),
                            List.of()),
                    e ->
                            talk.profileOpener()
                                    .open(player, new PlayerRef(other.uuid(), other.name())));
        }
    }

    /** Leaves (or clears) the room shown, back to the room list after. */
    private void leave(Player player, long roomId) {
        talk.rooms()
                .leave(
                        player,
                        roomId,
                        () -> talk.openScreen(player, roomId),
                        () -> talk.openMenu(player));
    }

    private void older(Player player, TalkScreen screen) {
        if (!screen.atTop()) {
            screen.scroll(TalkScreen.LINES - 2);
            screen.redraw(player);
            return;
        }
        if (!screen.hasMore()) {
            return;
        }
        social.then(
                player,
                talk.store()
                        .messages(
                                screen.roomId(),
                                player.getUniqueId(),
                                screen.oldestId(),
                                TalkService.PAGE + 1),
                m -> {
                    if (!screen.showing(player)) {
                        return;
                    }
                    boolean more = m.size() > TalkService.PAGE;
                    screen.prepend(more ? m.subList(1, m.size()) : m, more);
                    screen.scroll(TalkScreen.LINES - 2);
                    screen.redraw(player);
                });
    }

    /** Asks for a message (Dialog input) and sends it, then shows the room again. */
    void write(Player player, long roomId) {
        MessageService msg = social.api().messages();
        int max = social.balance().talkMax();
        social.api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.talk.write_title"),
                        List.of(),
                        msg.get("social.talk.write_label"),
                        "",
                        max,
                        false,
                        msg.get("social.talk.send"),
                        msg.get("social.cancel"),
                        text -> {
                            String body = ProfileMenu.clean(text, max);
                            if (body.isEmpty()) {
                                talk.openScreen(player, roomId);
                                return;
                            }
                            talk.send(player, roomId, body, () -> talk.openScreen(player, roomId));
                        });
    }
}

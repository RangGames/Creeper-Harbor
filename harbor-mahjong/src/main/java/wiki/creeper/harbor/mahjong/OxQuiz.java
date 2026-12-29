package wiki.creeper.harbor.mahjong;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.api.MailService;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.gui.Menu;

final class OxQuiz implements Listener {
    private static final String SOURCE = "oxquiz";
    private final ModuleContext ctx;
    private final Tables tables;
    private final Seating seating;
    private final Map<UUID, View> views = new HashMap<>();
    private List<OxGame.Question> bank = List.of();

    OxQuiz(ModuleContext ctx, Tables tables, Seating seating) {
        this.ctx = ctx;
        this.tables = tables;
        this.seating = seating;
        var path = ctx.plugin().getDataFolder().toPath().resolve("oxquiz.tsv");
        var log = ctx.plugin().getSLF4JLogger();
        var _ =
                ctx.tasks()
                        .supplyAsync(() -> OxGame.load(path))
                        .whenCompleteAsync(
                                (questions, error) -> {
                                    if (error != null || questions == null) {
                                        log.error("Could not load oxquiz.tsv", error);
                                        return;
                                    }
                                    bank = questions;
                                    log.info(
                                            "OX quiz ready: {} questions, {} categories",
                                            bank.size(),
                                            bank.stream()
                                                    .map(OxGame.Question::type)
                                                    .distinct()
                                                    .count());
                                },
                                ctx.tasks().main());
    }

    LiteralCommandNode<CommandSourceStack> register(Commands commands) {
        var node =
                Commands.literal("ox퀴즈")
                        .requires(
                                s ->
                                        s.getExecutor() instanceof Player
                                                && s.getSender().hasPermission("harbor.oxquiz"))
                        .executes(
                                c -> {
                                    if (c.getSource().getExecutor() instanceof Player p) open(p);
                                    return 1;
                                })
                        .then(
                                Commands.literal("순위")
                                        .executes(
                                                c -> {
                                                    if (c.getSource().getExecutor()
                                                            instanceof Player p) top(p);
                                                    return 1;
                                                }))
                        .build();
        commands.register(node, "OX 퀴즈", List.of("oxquiz", "퀴즈"));
        return node;
    }

    private void top(Player p) {
        var _ =
                ctx.api()
                        .database()
                        .async(OxRecords::top)
                        .whenCompleteAsync(
                                (ranks, error) -> {
                                    if (!p.isOnline()) return;
                                    if (error != null || ranks == null) {
                                        ctx.api().messages().send(p, "mahjong.records.failed");
                                        return;
                                    }
                                    p.sendMessage(Component.text("OX 퀴즈  ·  연속 정답 TOP 10", GOLD));
                                    if (ranks.isEmpty())
                                        p.sendMessage(Component.text("아직 기록이 없습니다.", GRAY));
                                    int place = 1;
                                    for (var rank : ranks) {
                                        p.sendMessage(
                                                Component.text(
                                                        place++
                                                                + "위  "
                                                                + rank.name()
                                                                + "  ·  "
                                                                + rank.score()
                                                                + "문제",
                                                        WHITE));
                                    }
                                },
                                ctx.tasks().main());
    }

    boolean playing(Player p) {
        return views.containsKey(p.getUniqueId());
    }

    private void open(Player p) {
        if (playing(p) || tables.seated(p.getUniqueId()) || seating.pending(p)) {
            ctx.api().messages().send(p, "mahjong.already");
            return;
        }
        var mail = ctx.api().mail().orElse(null);
        if (bank.isEmpty() || mail == null) {
            p.sendMessage(Component.text("OX 퀴즈를 준비 중입니다. 잠시 후 다시 시도해 주세요.", YELLOW));
            return;
        }
        View view = new View(p, mail);
        views.put(p.getUniqueId(), view);
        view.show();
        if (!view.menu.showing(p)) view.finish();
    }

    void tick() {
        if (views.isEmpty()) return;
        for (View view : List.copyOf(views.values())) view.tick();
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        View v = views.get(event.getPlayer().getUniqueId());
        if (v != null) v.finish();
    }

    void shutdown() {
        for (View v : List.copyOf(views.values())) v.close();
    }

    private static ItemStack icon(
            Material material, String name, NamedTextColor color, String... lore) {
        ItemStack item = ItemStack.of(material);
        item.editMeta(
                meta -> {
                    meta.displayName(
                            Component.text(name, color).decoration(TextDecoration.ITALIC, false));
                    meta.lore(
                            java.util.Arrays.stream(lore)
                                    .map(
                                            s ->
                                                    Component.text(s, WHITE)
                                                            .decoration(
                                                                    TextDecoration.ITALIC, false))
                                    .toList());
                });
        return item;
    }

    private final class View {
        private final Player player;
        private final UUID id;
        private final MailService mail;
        private final Menu menu = new Menu(Component.text("OX 퀴즈"), 3).detached().oneShot();
        private @Nullable OxGame game;

        View(Player player, MailService mail) {
            this.player = player;
            id = player.getUniqueId();
            this.mail = mail;
        }

        void show() {
            menu.onClose(p -> finish());
            menu.button(
                    4,
                    icon(
                            Material.OAK_SIGN,
                            "OX 퀴즈",
                            GOLD,
                            "7초 안에 O 또는 X를 고르세요. 시간이 끝날 때까지 답을 바꿀 수 있어요.",
                            "연속 정답 1개당 미니게임 코인 1개를 받습니다.",
                            "오답, 시간 초과 또는 창을 닫으면 종료됩니다."),
                    null);
            group(
                    10,
                    icon(Material.LIME_CONCRETE, "시작하기", GREEN),
                    e -> {
                        if (views.get(id) != this || game != null) return;
                        var started = new OxGame(bank);
                        game = started;
                        draw(started);
                    });
            group(
                    14,
                    icon(Material.RED_CONCRETE, "그만하기", RED),
                    e -> menu.afterClick(player, this::close));
            menu.button(
                    22,
                    icon(Material.GOLD_INGOT, "상위 10명", YELLOW, "클릭하면 채팅에 순위를 표시합니다."),
                    e -> {
                        menu.afterClick(
                                player,
                                () -> {
                                    if (game == null) {
                                        close();
                                        top(player);
                                    }
                                });
                    });
            menu.open(player);
            var _ =
                    ctx.api()
                            .database()
                            .async(c -> OxRecords.best(c, id))
                            .whenCompleteAsync(
                                    (best, error) -> {
                                        if (views.get(id) == this && game == null && best != null) {
                                            menu.button(
                                                    20,
                                                    icon(
                                                            Material.BOOK,
                                                            "내 최고 기록  ·  " + best + "문제",
                                                            AQUA),
                                                    null);
                                        }
                                    },
                                    ctx.tasks().main());
        }

        void group(int start, ItemStack item, Menu.@Nullable ClickHandler handler) {
            for (int slot = start; slot < start + 3; slot++) menu.button(slot, item, handler);
        }

        void sound(String key) {
            player.playSound(
                    net.kyori.adventure.sound.Sound.sound(
                            net.kyori.adventure.key.Key.key(key),
                            net.kyori.adventure.sound.Sound.Source.AMBIENT,
                            0.15f,
                            1f));
        }

        void tick() {
            if (!menu.showing(player)) {
                finish();
                return;
            }
            var g = game;
            if (g == null || !g.tick()) return;
            if (g.phase() == OxGame.Phase.WRONG) {
                sound("entity.sniffer.drop_seed");
                player.sendMessage(Component.text(g.unanswered() ? "시간 초과!" : "오답!", RED));
                close();
            } else if (g.phase() == OxGame.Phase.COMPLETE) {
                player.sendMessage(Component.text("모든 문제를 맞혔습니다!", GOLD));
                close();
            } else {
                if (g.phase() == OxGame.Phase.EXPLANATION && g.seconds() == OxGame.TIME)
                    sound("entity.player.levelup");
                draw(g);
            }
        }

        void draw(OxGame g) {
            int seconds = g.seconds();
            if (seconds <= 3) sound("block.note_block.hat");
            String timer = "  ·  " + seconds + "초";
            menu.button(22, icon(Material.CLOCK, "남은 시간" + timer, YELLOW), null);
            menu.button(20, icon(Material.BOOK, "연속 정답  ·  " + g.score() + "개", AQUA), null);
            if (g.phase() == OxGame.Phase.READY) {
                menu.button(4, icon(Material.OAK_SIGN, "시작까지 " + seconds + "초", GOLD), null);
                waiting("문제 준비 중" + timer, "표지판이나 O, X 버튼에 마우스를 올려 문제를 확인하세요.");
                return;
            }
            var q = g.current();
            if (g.phase() == OxGame.Phase.EXPLANATION) {
                String title = "[" + q.type() + "] 정답 " + q.symbol() + timer;
                menu.button(4, icon(Material.PAPER, title, GREEN, q.explanation()), null);
                waiting(title, q.explanation());
                return;
            }
            String label = "[" + q.type() + "] " + (g.score() + 1) + "번째 문제";
            menu.button(4, icon(Material.OAK_SIGN, label + timer, GOLD, q.text()), null);
            answer(g, true, label);
            answer(g, false, label);
        }

        void waiting(String title, String hint) {
            var item = icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, title, WHITE, hint);
            group(10, item, null);
            group(14, item, null);
        }

        void answer(OxGame g, boolean value, String label) {
            boolean selected = g.selected(value);
            var symbol = value ? "O" : "X";
            var item =
                    icon(
                            value ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
                            symbol + (selected ? "  ✓ 선택됨" : "") + "  ·  " + g.seconds() + "초",
                            value ? GREEN : RED,
                            label,
                            g.current().text());
            if (selected) item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            group(
                    value ? 10 : 14,
                    item,
                    e -> {
                        if (views.get(id) == this && g.choose(value)) {
                            answer(g, true, label);
                            answer(g, false, label);
                        }
                    });
        }

        void close() {
            finish();
            if (menu.showing(player)) player.closeInventory();
        }

        void finish() {
            if (!views.remove(id, this)) return;
            var g = game;
            if (g == null || g.phase() == OxGame.Phase.READY) return;
            if (player.isOnline()
                    && (g.phase() == OxGame.Phase.WRONG || g.phase() == OxGame.Phase.QUESTION)) {
                var q = g.current();
                player.sendMessage(
                        Component.text("[" + q.type() + "] 정답은 " + q.symbol() + "입니다.", GOLD));
                player.sendMessage(Component.text(q.explanation(), WHITE));
            }
            settle(player, mail, g.score());
        }
    }

    private void settle(Player player, MailService mail, int score) {
        UUID id = player.getUniqueId(), run = UUID.randomUUID();
        String name = player.getName();
        List<SqlConsumer> inserts = new ArrayList<>();
        List<String> refs = new ArrayList<>();
        for (int remaining = score; remaining > 0; remaining -= 64) {
            var coin = icon(Material.PAPER, "미니게임 코인", WHITE, "미니게임을 플레이해서 얻을 수 있다.");
            coin.setAmount(Math.min(64, remaining));
            coin.setData(
                    DataComponentTypes.CUSTOM_MODEL_DATA,
                    CustomModelData.customModelData().addFloat(1596f).build());
            String ref = run + "-" + refs.size();
            refs.add(ref);
            inserts.add(mail.sendItemInTx(id, coin, SOURCE, ref));
        }
        var _ =
                ctx.api()
                        .database()
                        .async(c -> OxRecords.save(c, run, id, name, score, inserts))
                        .whenCompleteAsync(
                                (record, error) -> {
                                    if (error != null) {
                                        ctx.plugin()
                                                .getSLF4JLogger()
                                                .error(
                                                        "OX settlement failed: run={} player={} score={}",
                                                        run,
                                                        id,
                                                        score,
                                                        error);
                                        if (player.isOnline())
                                            player.sendMessage(
                                                    Component.text(
                                                            "기록과 보상 저장에 실패했습니다. 운영진에게 알려 주세요.",
                                                            RED));
                                        return;
                                    }
                                    if (player.isOnline())
                                        player.sendMessage(
                                                Component.text(
                                                        "연속 정답 "
                                                                + score
                                                                + "개"
                                                                + (Boolean.TRUE.equals(record)
                                                                        ? "  신기록!"
                                                                        : "")
                                                                + "  ·  미니게임 코인 +"
                                                                + score,
                                                        GOLD));
                                    if (!refs.isEmpty()) deliver(player, mail, refs);
                                },
                                ctx.tasks().main());
    }

    private void deliver(Player player, MailService mail, List<String> refs) {
        UUID id = player.getUniqueId();
        var chain = CompletableFuture.completedFuture(true);
        for (String ref : refs) {
            chain =
                    chain.thenComposeAsync(
                            ok ->
                                    Boolean.TRUE.equals(ok) && player.isOnline()
                                            ? mail.autoClaimItem(player, SOURCE, ref)
                                            : CompletableFuture.completedFuture(false),
                            ctx.tasks().main());
        }
        var _ =
                chain.whenCompleteAsync(
                        (ok, error) -> {
                            if (error != null || !Boolean.TRUE.equals(ok)) {
                                mail.notifyArrived(id);
                                if (player.isOnline())
                                    player.sendMessage(
                                            Component.text("받지 못한 미니게임 코인은 우편함에서 확인하세요.", YELLOW));
                            }
                        },
                        ctx.tasks().main());
    }
}

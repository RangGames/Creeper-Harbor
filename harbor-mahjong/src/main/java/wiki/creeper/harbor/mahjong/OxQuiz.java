package wiki.creeper.harbor.mahjong;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.gui.Menu;

final class OxQuiz implements Listener {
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
                        .supplyAsync(() -> OxPanel.validate(OxGame.load(path)))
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
                        .then(
                                Commands.literal("포인트")
                                        .executes(
                                                c -> {
                                                    if (c.getSource().getExecutor()
                                                            instanceof Player p) points(p);
                                                    return 1;
                                                }))
                        .build();
        commands.register(node, "OX 퀴즈", List.of("oxquiz", "퀴즈"));
        return node;
    }

    private void points(Player p) {
        UUID viewer = p.getUniqueId();
        var _ =
                ctx.api()
                        .database()
                        .async(c -> OxRecords.stats(c, viewer))
                        .whenCompleteAsync(
                                (stats, error) -> {
                                    if (!p.isOnline()) return;
                                    if (error != null || stats == null)
                                        ctx.api().messages().send(p, "mahjong.records.failed");
                                    else
                                        p.sendMessage(
                                                Component.text(
                                                        "보유 OX 포인트  ·  " + stats.points() + "P",
                                                        GOLD));
                                },
                                ctx.tasks().main());
    }

    private void top(Player p) {
        if (playing(p) || tables.seated(p.getUniqueId()) || seating.pending(p)) {
            ctx.api().messages().send(p, "mahjong.already");
            return;
        }
        UUID viewer = p.getUniqueId();
        boolean effects = ctx.api().fx().enabled(p);
        Menu menu = new Menu(OxPanel.leaders(null, effects), 6).detached().oneShot();
        for (int slot = 51; slot < 54; slot++)
            menu.button(slot, ItemStack.empty(), e -> menu.afterClick(p, () -> open(p)));
        menu.open(p);
        var _ =
                ctx.api()
                        .database()
                        .async(c -> OxRecords.board(c, viewer))
                        .whenCompleteAsync(
                                (board, error) -> {
                                    if (!menu.showing(p)) return;
                                    if (error != null || board == null) {
                                        p.closeInventory();
                                        ctx.api().messages().send(p, "mahjong.records.failed");
                                        return;
                                    }
                                    int index = 0;
                                    for (var rank : board.ranks()) {
                                        var online = org.bukkit.Bukkit.getPlayer(rank.uuid());
                                        var head =
                                                icon(
                                                        Material.PLAYER_HEAD,
                                                        (index + 1) + "위  ·  " + rank.name(),
                                                        index < 3 ? GOLD : AQUA,
                                                        "최고 연속 정답  " + rank.score() + "개");
                                        head.setData(
                                                DataComponentTypes.PROFILE,
                                                online != null
                                                        ? ResolvableProfile.resolvableProfile(
                                                                online.getPlayerProfile())
                                                        : ResolvableProfile.resolvableProfile()
                                                                .uuid(rank.uuid())
                                                                .build());
                                        menu.button(OxPanel.rankSlot(index++), head, null);
                                    }
                                    OxPanel.refresh(p, OxPanel.leaders(board, effects));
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
        if (bank.isEmpty()) {
            p.sendMessage(Component.text("OX 퀴즈를 준비 중입니다. 잠시 후 다시 시도해 주세요.", YELLOW));
            return;
        }
        View view = new View(p);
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
        private final Menu menu;
        private final boolean effects;
        private OxRecords.@Nullable Stats stats;
        private boolean pending;
        private boolean dirty;
        private @Nullable OxGame game;
        private @Nullable ItemStack timerItem;
        private @Nullable OxTimer displayed;
        private static final int TIMER_SLOT = 39;

        View(Player player) {
            this.player = player;
            id = player.getUniqueId();
            effects = ctx.api().fx().enabled(player);
            menu = new Menu(OxPanel.render(null, stats, effects, false), 6).detached().oneShot();
        }

        void show() {
            menu.onClose(p -> finish());
            // Empty slots remain clickable via MenuListener. No tooltip hides the question.
            for (int slot = 18; slot < 54; slot++) {
                if (slot >= 36 && slot < 45) continue;
                int index = slot;
                menu.button(
                        slot,
                        ItemStack.empty(),
                        e -> {
                            if (e.getClick() != org.bukkit.event.inventory.ClickType.LEFT
                                    && e.getClick() != org.bukkit.event.inventory.ClickType.RIGHT)
                                return;
                            click(index);
                        });
            }
            menu.guide(GuideTopic.OX).open(player);
            var _ =
                    ctx.api()
                            .database()
                            .async(c -> OxRecords.stats(c, id))
                            .whenCompleteAsync(
                                    (personal, error) -> {
                                        if (views.get(id) != this
                                                || game != null
                                                || !menu.showing(player)) return;
                                        if (personal != null) {
                                            stats = personal;
                                            paint();
                                        }
                                    },
                                    ctx.tasks().main());
        }

        void startTimer() {
            var stack = ItemStack.of(Material.PAPER);
            if (!ItemModels.apply(stack, "harbor:ui/ox_timer")) return;
            stack.setData(
                    DataComponentTypes.TOOLTIP_DISPLAY,
                    TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
            timerItem = stack;
        }

        // Between title updates let the container synchronize only the changed display slot.
        void updateTimer(OxGame g) {
            var base = timerItem;
            if (base == null) return;
            var frame = g.timer();
            if (frame.equals(displayed)) return;
            var stack = base.clone();
            stack.setData(
                    DataComponentTypes.CUSTOM_MODEL_DATA,
                    CustomModelData.customModelData()
                            .addFloat(frame.width())
                            .addColor(Color.fromRGB(frame.highlight()))
                            .addColor(Color.fromRGB(frame.fill()))
                            .addColor(Color.fromRGB(frame.shadow()))
                            .build());
            menu.getInventory().setItem(TIMER_SLOT, stack);
            displayed = frame;
        }

        void paint() {
            if (!menu.showing(player)) return;
            var g = game;
            if (g != null) updateTimer(g);
            OxPanel.refresh(player, OxPanel.render(g, stats, effects, timerItem != null));
        }

        void click(int slot) {
            if (pending || views.get(id) != this) return;
            OxGame g = game;
            if (g != null && g.phase() == OxGame.Phase.READY) return;
            int column = slot % 9;
            if (slot >= 45 && (g == null || g.phase() != OxGame.Phase.EXPLANATION)) return;
            if (g != null && g.phase() == OxGame.Phase.QUESTION) {
                if (column < 3 || column >= 6) {
                    if (g.choose(column < 3)) dirty = true;
                    return;
                }
                if (g.unanswered()) return;
            }
            schedule(
                    () -> {
                        if (g == null) {
                            if (column < 3) {
                                game = new OxGame(bank);
                                startTimer();
                                paint();
                            } else {
                                close();
                                if (column < 6) top(player);
                            }
                        } else {
                            int score = g.score();
                            if (g.advance()) changed(g, score);
                        }
                    });
        }

        void schedule(Runnable action) {
            pending = true;
            menu.afterClick(
                    player,
                    () -> {
                        pending = false;
                        if (views.get(id) == this) action.run();
                    });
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
            if (g == null || pending) return;
            int score = g.score();
            if (g.tick()) changed(g, score);
            else if (dirty) paint();
            else updateTimer(g);
            dirty = false;
        }

        void changed(OxGame g, int score) {
            if (g.score() > score) sound("entity.player.levelup");
            if (g.phase() == OxGame.Phase.WRONG) {
                sound("entity.sniffer.drop_seed");
                player.sendMessage(Component.text(g.unanswered() ? "시간 초과!" : "오답!", RED));
                close();
            } else if (g.phase() == OxGame.Phase.COMPLETE) {
                player.sendMessage(Component.text("모든 문제를 맞혔습니다!", GOLD));
                close();
            } else {
                if (g.seconds() <= 3 && g.phase() != OxGame.Phase.EXPLANATION)
                    sound("block.note_block.hat");
                paint();
            }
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
            settle(player, g.score());
        }
    }

    private void settle(Player player, int score) {
        UUID id = player.getUniqueId(), run = UUID.randomUUID();
        String name = player.getName();
        var _ =
                ctx.api()
                        .database()
                        .async(c -> OxRecords.save(c, run, id, name, score))
                        .whenCompleteAsync(
                                (result, error) -> {
                                    if (error != null || result == null) {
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
                                                            "기록과 포인트 저장에 실패했습니다. 운영진에게 알려 주세요.",
                                                            RED));
                                        return;
                                    }
                                    if (player.isOnline())
                                        player.sendMessage(
                                                Component.text(
                                                        "연속 정답 "
                                                                + score
                                                                + "개"
                                                                + (result.record() ? "  신기록!" : "")
                                                                + "  ·  OX 포인트 +"
                                                                + score
                                                                + "P  ·  보유 "
                                                                + result.points()
                                                                + "P",
                                                        GOLD));
                                },
                                ctx.tasks().main());
    }
}

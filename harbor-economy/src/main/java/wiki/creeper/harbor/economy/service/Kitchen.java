package wiki.creeper.harbor.economy.service;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.*;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.economy.api.TradeResult;
import wiki.creeper.harbor.economy.content.*;

public final class Kitchen implements Listener {
    final HarborApi api;
    final CraftManager craft;
    private final StationManager stations;
    final Tasks tasks;
    final MailManager mail;
    final TradeGuard guard;
    private final Map<UUID, Session> active = new HashMap<>();
    private final Set<UUID> loading = new HashSet<>();
    private @Nullable BukkitTask timer;

    Kitchen(
            HarborApi api,
            Tasks tasks,
            StationManager stations,
            CraftManager craft,
            TradeGuard guard,
            MailManager mail) {
        this.guard = guard;
        this.mail = mail;
        this.api = api;
        this.tasks = tasks;
        this.stations = stations;
        this.craft = craft;
    }

    static void note(Player player, String text) {
        player.sendMessage(
                Component.text("주방  ", NamedTextColor.GOLD)
                        .append(Component.text(text, NamedTextColor.WHITE)));
    }

    Optional<Location> stove(Player player) {
        double radius = craft.balance().craftStationRadius();
        return stations.nearest(player, StationDef.Kind.COOKING, radius)
                .flatMap(stations::location)
                .or(() -> stations.nearbyStaff(player, radius, "npc/cook", "npc/moss_cook"));
    }

    CookRules.Dish dish(RecipeDef r) {
        return CookRules.Dish.of(api.content().snapshot().single(Balance.TYPE), r.id().name());
    }

    private String plain(String key) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(api.messages().get("sashimi." + key));
    }

    String label(CookRules.Dish dish) {
        return dish.style().isPresent() ? plain("label") : dish.method().label;
    }

    String hint(CookRules.Dish dish) {
        return dish.style().isPresent() ? plain("hint") : dish.method().hint;
    }

    void open(Player player) {
        UUID id = player.getUniqueId();
        if (active.containsKey(id)) {
            note(player, "조리 중입니다. 화로에서 멀어지면 취소됩니다.");
            return;
        }
        if (!loading.add(id)) return;
        var inventory = player.getOpenInventory().getTopInventory();
        var ignored =
                api.database()
                        .async(c -> CookOrder.read(c, id))
                        .whenCompleteAsync(
                                (book, error) -> {
                                    loading.remove(id);
                                    if (!player.isOnline()
                                            || !player.getOpenInventory()
                                                    .getTopInventory()
                                                    .equals(inventory)
                                            || active.containsKey(id)) return;
                                    if (error != null) {
                                        note(player, "요리 기록을 읽지 못했습니다. 잠시 후 다시 열어 주세요.");
                                        return;
                                    }
                                    TastingBook.award(api, player, book);
                                    new KitchenMenu(this, player, book).book(0);
                                },
                                tasks.main());
    }

    void learn(Player p, RecipeDef recipe, int page) {
        UUID id = p.getUniqueId();
        if (stove(p).isEmpty()) {
            StoveGuide.show(api, p);
            return;
        }
        if (active.containsKey(id)
                || craft.lockReason(p, recipe) != null
                || !api.content()
                        .snapshot()
                        .get(RecipeDef.TYPE, recipe.id())
                        .filter(recipe::equals)
                        .isPresent()
                || !loading.add(id)) return;
        var inventory = p.getOpenInventory().getTopInventory();
        int required = dish(recipe).required();
        String key = recipe.id().toString();
        var ignored =
                api.database()
                        .async(
                                c -> {
                                    var book = CookOrder.read(c, id);
                                    if (book.level() < required || book.knows(key)) return book;
                                    CookOrder.learn(c, id, key);
                                    return CookOrder.read(c, id);
                                })
                        .whenCompleteAsync(
                                (book, error) -> {
                                    loading.remove(id);
                                    if (!p.isOnline()) return;
                                    if (error != null) {
                                        note(p, "레시피를 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.");
                                        return;
                                    }
                                    if (!book.knows(key)) {
                                        note(p, "요리 숙련 Lv." + required + "부터 배울 수 있습니다.");
                                        return;
                                    }
                                    note(
                                            p,
                                            craft.resultDef(recipe)
                                                            .map(ItemDef::name)
                                                            .orElseGet(
                                                                    () ->
                                                                            ContentNames.plain(
                                                                                    recipe.result()
                                                                                            .id()))
                                                    + " 레시피를 요리책에 적었어요.");
                                    if (recipe.id().name().equals("salt_mackerel"))
                                        api.messages().send(p, "inn_book.intro");
                                    if (p.getOpenInventory().getTopInventory().equals(inventory)
                                            && !active.containsKey(id))
                                        new KitchenMenu(this, p, book).show(recipe, page);
                                },
                                tasks.main());
    }

    static Map<Integer, Integer> reserved(HarborApi api, Player p) {
        return api.service(DeliveryReserve.class)
                .map(service -> service.required(p, p.getInventory().getStorageContents()))
                .orElse(Map.of());
    }

    record Selection(
            RecipeDef recipe,
            ItemDef result,
            CookRules.Dish dish,
            Map<Integer, Integer> plan,
            Map<Integer, ItemStack> samples,
            int level,
            int batch,
            double quality,
            String main) {
        boolean valid(Player p, HarborApi api) {
            var reserved = Kitchen.reserved(api, p);
            for (var entry : samples.entrySet()) {
                var item = p.getInventory().getItem(entry.getKey());
                if (item == null
                        || !item.equals(entry.getValue())
                        || item.getAmount() - reserved.getOrDefault(entry.getKey(), 0)
                                < plan.getOrDefault(entry.getKey(), 0)) return false;
            }
            return true;
        }
    }

    void start(Player player, Selection selection, boolean quick) {
        boolean precious =
                selection.samples().values().stream()
                        .anyMatch(
                                stack ->
                                        api.items().read(stack).orElse(null)
                                                        instanceof HarborItem.Fish fish
                                                && (fish.quality().stars() >= 4
                                                        || api.content()
                                                                .snapshot()
                                                                .get(
                                                                        FishDef.TYPE,
                                                                        fish.species().id())
                                                                .map(
                                                                        d ->
                                                                                d.grade()
                                                                                        .isAtLeast(
                                                                                                wiki
                                                                                                        .creeper
                                                                                                        .harbor
                                                                                                        .common
                                                                                                        .model
                                                                                                        .Grade
                                                                                                        .RARE))
                                                                .orElse(false)));
        if (precious) {
            player.closeInventory();
            api.dialogs()
                    .confirm(
                            player,
                            api.messages().get("economy.inn.warning"),
                            List.of(api.messages().get("economy.inn.caution")),
                            api.messages().get("economy.inn.cook"),
                            api.messages().get("economy.inn.no"),
                            ok -> {
                                if (ok && player.isOnline()) startChecked(player, selection, quick);
                            });
        } else startChecked(player, selection, quick);
    }

    private void startChecked(Player player, Selection selection, boolean quick) {
        Location at = stove(player).orElse(null);
        if (at == null) {
            StoveGuide.show(api, player);
            return;
        }
        if (!selection.valid(player, api) || active.containsKey(player.getUniqueId())) {
            note(player, "재료가 바뀌었습니다. 다시 선택해 주세요.");
            return;
        }
        player.closeInventory();
        if (quick) {
            finish(player, selection, .45);
            return;
        }
        Session session = new Session(player, selection, at);
        active.put(player.getUniqueId(), session);
        if (timer == null) timer = tasks.timer(1, 1, this::tick);
        note(player, hint(selection.dish()) + " · 화로를 떠나면 재료를 쓰지 않고 취소됩니다.");
    }

    private void finish(Player p, Selection s, double performance) {
        var recipe = s.recipe();
        if (!p.isOnline()
                || !s.valid(p, api)
                || stove(p).isEmpty()
                || craft.lockReason(p, recipe) != null
                || !api.content()
                        .snapshot()
                        .get(RecipeDef.TYPE, recipe.id())
                        .filter(recipe::equals)
                        .isPresent()
                || !craft.resultDef(recipe).filter(s.result()::equals).isPresent()
                || !dish(recipe).equals(s.dish())) {
            note(p, "재료나 조리 조건이 달라져 취소했습니다.");
            return;
        }
        UUID chef = p.getUniqueId();
        int stars = CookRules.stars(s.quality(), performance, s.level());
        CookOrder order =
                new CookOrder(
                        recipe.id().toString(),
                        p.getName(),
                        s.batch(),
                        stars,
                        s.main(),
                        s.dish().effect());
        var ignored =
                craft.settle(p, recipe, s.result(), s.plan(), order)
                        .thenAccept(
                                r -> {
                                    if (!p.isOnline() || r.status() != TradeResult.Status.OK)
                                        return;
                                    if (TastingBook.PAGES.stream()
                                            .anyMatch(
                                                    page ->
                                                            page.dishes()
                                                                    .contains(
                                                                            recipe.id().name()))) {
                                        var _ =
                                                api.database()
                                                        .async(c -> CookOrder.read(c, chef))
                                                        .whenCompleteAsync(
                                                                (book, error) -> {
                                                                    if (error == null
                                                                            && p.isOnline())
                                                                        TastingBook.award(
                                                                                api, p, book);
                                                                },
                                                                tasks.main());
                                    }
                                    p.playSound(
                                            java.util.Objects.requireNonNull(p.getLocation()),
                                            Sound.ENTITY_PLAYER_LEVELUP,
                                            .45f,
                                            1.65f);
                                    p.showTitle(
                                            Title.title(
                                                    QualityStars.of(
                                                            Quality.of(stars),
                                                            api.content()
                                                                    .snapshot()
                                                                    .single(Balance.TYPE)),
                                                    Component.text(
                                                            s.result().name() + "  × " + r.amount(),
                                                            NamedTextColor.WHITE)));
                                });
    }

    @EventHandler
    public void sliceInput(PlayerInputEvent event) {
        var session = active.get(event.getPlayer().getUniqueId());
        if (session == null || session.slicing == null) return;
        var input = event.getInput();
        session.slicing.input(input.isLeft(), input.isRight(), input.isSneak());
    }

    // A and D adjust the blade. Walking forward or back still lets the cook leave.
    @EventHandler(ignoreCancelled = true)
    public void sliceMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || !event.hasChangedPosition()) return;
        var session = active.get(event.getPlayer().getUniqueId());
        if (session == null || session.slicing == null) return;
        var input = event.getPlayer().getCurrentInput();
        if ((input.isLeft() || input.isRight()) && !input.isForward() && !input.isBackward()) {
            var to = event.getTo().clone();
            to.setX(event.getFrom().getX());
            to.setZ(event.getFrom().getZ());
            event.setTo(to);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void sneak(PlayerToggleSneakEvent event) {
        Session s = active.get(event.getPlayer().getUniqueId());
        if (s != null && s.slicing == null && event.isSneaking() && s.game.press()) {
            Player p = event.getPlayer();
            p.playSound(
                    java.util.Objects.requireNonNull(p.getLocation()),
                    s.game.distance() <= 10
                            ? Sound.BLOCK_NOTE_BLOCK_BELL
                            : Sound.BLOCK_WOODEN_BUTTON_CLICK_ON,
                    .65f,
                    1.4f);
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        remove(e.getPlayer());
    }

    @EventHandler
    public void changed(PlayerChangedWorldEvent e) {
        remove(e.getPlayer());
    }

    @EventHandler
    public void died(org.bukkit.event.entity.PlayerDeathEvent e) {
        remove(e.getEntity());
    }

    private void remove(Player p) {
        var session = active.remove(p.getUniqueId());
        if (session != null) session.clear();
    }

    private void tick() {
        for (var s : List.copyOf(active.values())) {
            Player p = s.player;
            if (!p.isOnline() || p.isDead() || !s.nearby()) {
                remove(p);
                if (p.isOnline()) note(p, "화로에서 멀어져 조리를 취소했습니다.");
                continue;
            }
            var slicing = s.slicing;
            if (slicing != null) {
                if (slicing.expired()) {
                    remove(p);
                    api.messages().send(p, "sashimi.timeout");
                } else if (slicing.done()) {
                    remove(p);
                    finish(p, s.selection, slicing.performance());
                } else s.slice(slicing);
                continue;
            }
            if (s.game.done()) {
                remove(p);
                if (s.game.presses > 0) finish(p, s.selection, s.game.performance());
                else note(p, "조작이 없어 조리를 취소했습니다. 재료는 그대로입니다.");
            } else s.tick();
        }
        if (active.isEmpty() && timer != null) {
            timer.cancel();
            timer = null;
        }
    }

    public void stop() {
        if (timer != null) timer.cancel();
        timer = null;
        // Avoid linking a method reference to an unused session class at shutdown.
        for (var session : active.values()) session.clear();
        active.clear();
        loading.clear();
    }

    // Only 21 cursor positions and a fixed set of target bands. Main thread only.
    private static final Map<Integer, Component> GAUGES = new HashMap<>();

    private static Component gauge(int pos, int zone, boolean heat) {
        int key = pos + 32 * zone + (heat ? 1024 : 0);
        return GAUGES.computeIfAbsent(
                key,
                ignored -> {
                    var bar = Component.text();
                    for (int i = 0; i <= 20; i++) {
                        NamedTextColor color =
                                Math.abs(i - zone) <= 2
                                        ? (heat ? NamedTextColor.GREEN : NamedTextColor.GOLD)
                                        : NamedTextColor.DARK_GRAY;
                        bar.append(
                                Component.text(
                                        i == pos ? "┃" : "▏",
                                        i == pos ? NamedTextColor.WHITE : color));
                    }
                    return bar.build();
                });
    }

    private final class Session {
        final Player player;
        final Selection selection;
        final CookRules.Round game;
        final @Nullable Sashimi slicing;
        int shown;
        int previousWidth = -1;
        final Location at;
        final ItemDisplay plate;
        final TextDisplay progress;

        Session(Player p, Selection s, Location stove) {
            player = p;
            selection = s;
            game = new CookRules.Round(s.dish().method());
            slicing =
                    s.dish()
                            .style()
                            .map(
                                    style ->
                                            new Sashimi(
                                                    style,
                                                    api.content().snapshot().single(Balance.TYPE),
                                                    p.getCurrentInput().isSneak()))
                            .orElse(null);
            at = stove.clone();
            var pos = at.clone().add(0, 1.12, 0);
            var ingredient =
                    s.samples().values().stream()
                            .filter(
                                    item ->
                                            api.items().read(item).orElse(null)
                                                    instanceof HarborItem.Fish)
                            .findFirst()
                            .orElseGet(() -> api.items().create(s.result(), 1));
            boolean busy = active.values().stream().anyMatch(other -> other.at.equals(at));
            plate =
                    p.getWorld()
                            .spawn(
                                    pos,
                                    ItemDisplay.class,
                                    d -> {
                                        setup(d);
                                        d.setItemStack(ingredient.asOne());
                                        if (busy) d.setVisibleByDefault(false);
                                    });
            progress =
                    p.getWorld()
                            .spawn(
                                    pos.clone().add(0, .49, 0),
                                    TextDisplay.class,
                                    d -> {
                                        setup(d);
                                        d.setVisibleByDefault(false);
                                    });
            if (busy)
                p.showEntity(
                        org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(Kitchen.class), plate);
            p.showEntity(
                    org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(Kitchen.class), progress);
            if (slicing != null) {
                progress.text(Component.text(s.result().name(), NamedTextColor.GOLD));
                return;
            }
            p.playSound(at, Sound.BLOCK_CAMPFIRE_CRACKLE, .6f, 1.2f);
        }

        void setup(Display d) {
            d.setPersistent(false);
            d.setViewRange(.32f);
            d.setBillboard(Display.Billboard.CENTER);
        }

        boolean nearby() {
            double radius = craft.balance().craftStationRadius();
            return player.getWorld().equals(at.getWorld())
                    && java.util.Objects.requireNonNull(player.getLocation()).distanceSquared(at)
                            <= radius * radius;
        }

        void slice(Sashimi board) {
            board.tick();
            boolean cut = shown != board.count;
            if (cut) {
                shown = board.count;
                player.playSound(
                        at,
                        board.lastScore == 100
                                ? Sound.BLOCK_NOTE_BLOCK_CHIME
                                : Sound.BLOCK_WOODEN_BUTTON_CLICK_ON,
                        .55f,
                        1.4f);
                if (board.complete()) plate.setItemStack(api.items().create(selection.result(), 1));
            }
            if (cut || board.drawing() || previousWidth != board.width || game.elapsed % 4 == 0) {
                SashimiView.show(player, board, api.messages());
                previousWidth = board.width;
            }
            game.elapsed++;
        }

        void tick() {
            int t = game.elapsed;
            if (t == game.method.period * game.method.rounds * 3 / 4) {
                plate.setItemStack(api.items().create(selection.result(), 1));
                player.playSound(at, Sound.BLOCK_NOTE_BLOCK_CHIME, .45f, 1.4f);
            }
            if (t % 2 == 0) {
                int pos = game.position() / 5;
                int zone = game.method.target(game.round()) / 5;
                Component bar = gauge(pos, zone, game.method.heat());
                String prompt = game.last == game.round() ? "입력 완료" : game.method.hint;
                Component msg =
                        Component.text(prompt + "  ", NamedTextColor.YELLOW)
                                .append(bar)
                                .append(
                                        Component.text(
                                                "  "
                                                        + (game.round() + 1)
                                                        + "/"
                                                        + game.method.rounds,
                                                NamedTextColor.WHITE));
                player.sendActionBar(msg);
                if (t % 20 == 0) {
                    int seconds = (game.method.period * game.method.rounds - t + 19) / 20;
                    progress.text(
                            Component.text(
                                    selection.result().name() + "  ·  " + seconds + "초",
                                    NamedTextColor.GOLD));
                    if (game.method != CookRules.Method.CUT)
                        player.spawnParticle(
                                Particle.CAMPFIRE_COSY_SMOKE,
                                at.clone().add(0, 1.2, 0),
                                1,
                                .08,
                                .01,
                                .08,
                                .003);
                }
            }
            game.advance(player.isSneaking());
        }

        void clear() {
            progress.remove();
            plate.remove();
            if (player.isOnline()) {
                if (slicing != null) player.clearTitle();
                player.sendActionBar(Component.empty());
            }
        }
    }
}

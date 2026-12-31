package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.*;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.economy.content.RecipeDef;

final class KitchenMenu {
    private static final int PAGE = 15;
    private final Kitchen kitchen;
    private final CraftManager craft;
    private final Player p;
    private final CookOrder.Book book;
    private final List<RecipeDef> recipes;
    private final Map<Integer, Integer> selected = new LinkedHashMap<>();
    private final Map<Integer, ItemStack> seen = new HashMap<>();
    private final List<CraftMath.Slot> slots;
    private final KitchenShelf shelf;
    private int batch = 1;
    private int page;

    KitchenMenu(Kitchen kitchen, Player p, CookOrder.Book book) {
        this.kitchen = kitchen;
        this.craft = kitchen.craft;
        this.p = p;
        this.book = book;
        recipes =
                kitchen.api.content().snapshot().all(RecipeDef.TYPE).values().stream()
                        .filter(r -> r.station() == RecipeDef.Station.COOKING)
                        .sorted(
                                Comparator.comparingInt((RecipeDef r) -> kitchen.dish(r).required())
                                        .thenComparing(RecipeDef::id))
                        .toList();
        var reserved = Kitchen.reserved(kitchen.api, p);
        slots =
                craft.slots(p).stream()
                        .map(
                                s ->
                                        new CraftMath.Slot(
                                                s.index(),
                                                s.item(),
                                                s.vanillaKey(),
                                                s.amount() - reserved.getOrDefault(s.index(), 0)))
                        .filter(s -> s.amount() > 0)
                        .filter(this::safe)
                        .toList();
        shelf = new KitchenShelf(kitchen, p, book, slots, recipes);
    }

    private boolean safe(CraftMath.Slot slot) {
        var stack = p.getInventory().getItem(slot.index());
        if (stack == null) return false;
        if (stack.getType() == Material.POTION
                && (!(stack.getItemMeta() instanceof PotionMeta potion)
                        || potion.getBasePotionType() != PotionType.WATER
                        || potion.hasCustomEffects())) return false;
        seen.put(slot.index(), stack.clone());
        return true;
    }

    private Component title(String text, int glyph) {
        Component caption = Component.text(text, TextColor.color(0x552c22));
        if (!ItemModels.available(kitchen.api.content().snapshot(), "harbor:food/grilled_fish"))
            return caption;
        return Component.text("\ue000" + (char) glyph + "\ue003", NamedTextColor.WHITE)
                .font(Key.key("harbor", "kitchen"))
                .shadowColor(ShadowColor.none())
                .append(caption.font(Key.key("minecraft", "default")));
    }

    private Component line(String text, NamedTextColor color) {
        Component line = ClickHints.text(text, color).decoration(TextDecoration.ITALIC, false);
        return text.indexOf('★') < 0
                ? line
                : QualityStars.decorate(line, QualityStars.enabled(kitchen.api));
    }

    private ItemStack button(Material material, String label, String... hints) {
        var item = ItemStack.of(material);
        item.setData(DataComponentTypes.ITEM_NAME, line(label, NamedTextColor.GOLD));
        item.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(
                        Arrays.stream(hints).map(t -> line(t, NamedTextColor.GRAY)).toList()));
        return item;
    }

    private List<CraftMath.Need> needs(RecipeDef r) {
        return craft.needs(p.getUniqueId(), r).stream()
                .map(n -> new CraftMath.Need(n.ingredient(), n.count() * batch))
                .toList();
    }

    private ItemStack icon(RecipeDef r, boolean prep) {
        var def = craft.resultDef(r);
        if (def.isEmpty()) return button(Material.BARRIER, "조리할 수 없는 요리");
        var item = kitchen.api.items().create(def.get(), 1);
        var dish = kitchen.dish(r);
        var history = book.get(r.id().toString());
        var lore = new ArrayList<Component>();
        var old = item.getData(DataComponentTypes.LORE);
        if (old != null) lore.addAll(old.lines());
        lore.add(line(kitchen.label(dish) + "  ·  " + dish.effect(), NamedTextColor.AQUA));
        lore.add(
                line(
                        "숙련 Lv." + dish.required() + "  ·  " + history.count() + "회 조리",
                        NamedTextColor.YELLOW));
        if (history.best() > 0)
            lore.add(line("최고 기록  " + Quality.of(history.best()).display(), NamedTextColor.GOLD));
        lore.add(Component.empty());
        for (var n : needs(r)) {
            lore.add(
                    line(" · ", NamedTextColor.GRAY)
                            .append(craft.ingredientName(n.ingredient()))
                            .append(Component.text(" × " + n.count())));
            lore.addAll(shelf.sources(n.ingredient()));
        }
        if (r.gold() > 0) lore.add(line(r.gold() + " G", NamedTextColor.GOLD));
        if (r.unlock().flags().contains("gather/clam_soup")
                && !kitchen.api.flags().hasPlayer(p.getUniqueId(), "gather/clam_soup")) {
            var hidden = ItemStack.of(Material.BOOK);
            hidden.setData(
                    DataComponentTypes.CUSTOM_NAME, kitchen.api.messages().get("gather.secret"));
            hidden.setData(
                    DataComponentTypes.LORE,
                    ItemLore.lore(
                            List.of(
                                    kitchen.api
                                            .messages()
                                            .get(
                                                    kitchen.api
                                                                    .flags()
                                                                    .hasPlayer(
                                                                            p.getUniqueId(),
                                                                            "gather/hint")
                                                            ? "gather.seek_clam"
                                                            : "gather.read"))));
            return hidden;
        }
        if (!prep && shelf.shortage(r) > 0)
            lore.add(line(shelf.label("find"), NamedTextColor.GRAY));
        if (!eligible(r)) lore.add(line("숙련도와 해금 조건을 확인하세요.", NamedTextColor.RED));
        else if (!book.knows(r.id().toString()))
            lore.add(line("미등록  ·  클릭해서 레시피 보기", NamedTextColor.YELLOW));
        else if (!prep) lore.add(line("배운 레시피", NamedTextColor.GREEN));
        if (!unlocked(r)) {
            item.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
            return item;
        } else if (prep) lore.add(line(kitchen.hint(dish), NamedTextColor.GREEN));
        else if (shelf.shortage(r) == 0)
            lore.add(line("재료 준비 완료  ·  클릭해서 고르기", NamedTextColor.GREEN));
        else lore.add(line("재료 부족  ·  클릭해서 살펴보기", NamedTextColor.GRAY));
        item.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
        return item;
    }

    private boolean unlocked(RecipeDef r) {
        return book.knows(r.id().toString()) && eligible(r);
    }

    private boolean eligible(RecipeDef r) {
        return book.level() >= kitchen.dish(r).required() && craft.lockReason(p, r) == null;
    }

    void book(int number) {
        selected.clear();
        batch = 1;
        var shown = shelf.shown(recipes, this::eligible);
        int pages = Math.max(1, (shown.size() + PAGE - 1) / PAGE);
        page = Math.clamp(number, 0, pages - 1);
        var menu = new Menu(title("여관의 요리책   " + (page + 1) + " / " + pages, 0xe001), 6).detached();
        menu.button(
                4,
                button(
                        Material.WRITABLE_BOOK,
                        book.rank() + "  Lv." + book.level(),
                        StoveGuide.hints(
                                kitchen.api,
                                book.level() == 50
                                        ? "최고 숙련도"
                                        : "다음 단계까지 " + book.untilNext() + "접시",
                                "완성 "
                                        + book.count()
                                        + "접시  ·  배운 레시피 "
                                        + book.history().size()
                                        + "종",
                                "Lv.10부터 3회 만든 요리는 빠른 조리 가능",
                                "① 화로 우클릭 → 요리 선택 → 레시피 배우기",
                                "② 재료 준비 → 요리 선택 → 조리 시작",
                                "③ 안내에 맞춰 웅크리기 키를 사용하세요.",
                                shelf.label("heading"))),
                e -> menu.afterClick(p, () -> shelf.notebook(() -> book(page))));
        menu.button(
                47,
                shelf.filterIcon(),
                e ->
                        menu.afterClick(
                                p,
                                () -> {
                                    shelf.next();
                                    book(0);
                                }));
        if (shown.isEmpty()) menu.button(22, button(Material.BARRIER, shelf.label("none")), null);
        menu.button(
                52,
                wiki.creeper.harbor.core.gui.MenuIcons.of(
                        Material.CHEST,
                        kitchen.api.messages().get("economy.inn.title"),
                        List.of(kitchen.api.messages().get("economy.inn.link"))),
                e -> menu.afterClick(p, () -> p.performCommand("요리납품")));
        InnOrder.today(kitchen, recipes)
                .ifPresent(
                        order -> {
                            String name =
                                    craft.resultDef(order.recipe())
                                            .map(d -> d.name())
                                            .orElse("오늘의 요리");
                            menu.button(
                                    51,
                                    button(
                                            Material.PAPER,
                                            "여관 주문  ·  " + name,
                                            "★3 이상 한 접시  ·  " + order.gold() + "G  ·  하루 한 번",
                                            StoveGuide.label(kitchen.api, "hand"),
                                            "우클릭하면 한 접시를 바로 납품합니다."),
                                    e -> {
                                        if (e.isRightClick())
                                            menu.afterClick(
                                                    p,
                                                    () -> {
                                                        p.closeInventory();
                                                        order.deliver(p, kitchen);
                                                    });
                                        else menu.afterClick(p, () -> prepare(order.recipe()));
                                    });
                        });
        for (int i = 0; i < PAGE && page * PAGE + i < shown.size(); i++) {
            var recipe = shown.get(page * PAGE + i);
            menu.button(
                    11 + 9 * (i / 5) + i % 5,
                    icon(recipe, false),
                    e -> {
                        if (e.isRightClick() && !shelf.hidden(recipe))
                            menu.afterClick(
                                    p,
                                    () -> {
                                        p.closeInventory();
                                        shelf.explain(recipe);
                                    });
                        else menu.afterClick(p, () -> prepare(recipe));
                    });
        }
        if (page > 0)
            menu.button(
                    45,
                    button(Material.ARROW, "앞 장"),
                    e -> menu.afterClick(p, () -> book(page - 1)));
        if (page + 1 < pages)
            menu.button(
                    53,
                    button(Material.ARROW, "다음 장"),
                    e -> menu.afterClick(p, () -> book(page + 1)));
        menu.button(
                49,
                button(
                        Material.CAMPFIRE,
                        "요리 화로",
                        StoveGuide.hints(
                                kitchen.api,
                                "물병은 유리병에 물을 담아 준비해 주세요.",
                                "잠금 · 고유 번호 · 최고 품질 어종은 제외됩니다.",
                                shelf.label("reserved"))),
                null);
        menu.guide(GuideTopic.KITCHEN).open(p);
    }

    void show(RecipeDef recipe, int number) {
        page = number;
        prepare(recipe);
    }

    private void prepare(RecipeDef r) {
        if (!unlocked(r)) {
            var lesson = new Menu(title("여관의 레시피", 0xe002), 6).detached();
            lesson.button(4, icon(r, false), null);
            lesson.button(
                    45, button(Material.BOOK, "요리책"), e -> lesson.afterClick(p, () -> book(page)));
            boolean available = eligible(r);
            lesson.button(
                    49,
                    button(
                            available ? Material.WRITABLE_BOOK : Material.BARRIER,
                            available ? "레시피 배우기" : "아직 배울 수 없어요",
                            StoveGuide.hints(
                                    kitchen.api,
                                    "필요 숙련 Lv." + kitchen.dish(r).required(),
                                    StoveGuide.label(kitchen.api, "learn_stove"))),
                    e -> {
                        if (available && e.isLeftClick())
                            lesson.afterClick(p, () -> kitchen.learn(p, r, page));
                    });
            lesson.guide(GuideTopic.KITCHEN).open(p);
            return;
        }
        var menu = new Menu(title("재료 고르기   ·   " + batch + "인분", 0xe002), 6).detached();
        var needs = needs(r);
        menu.button(4, icon(r, true), null);
        int total = needs.stream().mapToInt(CraftMath.Need::count).sum();
        int count = selected.values().stream().mapToInt(Integer::intValue).sum();
        int slot = 9;
        for (var candidate : slots) {
            if (needs.stream()
                    .noneMatch(n -> CraftMath.matches(n.ingredient(), candidate, craft::fish)))
                continue;
            int index = candidate.index();
            int taken = selected.getOrDefault(index, 0);
            var stack = java.util.Objects.requireNonNull(seen.get(index)).clone();
            var lore = new ArrayList<Component>();
            var old = stack.getData(DataComponentTypes.LORE);
            if (old != null) lore.addAll(old.lines());
            lore.add(
                    line(
                            "선택 " + taken + " / " + candidate.amount() + "  ·  좌클릭 +1  우클릭 −1",
                            NamedTextColor.GOLD));
            if (taken > 0) stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            stack.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
            menu.button(
                    slot++,
                    stack,
                    event -> {
                        if (event.getClick() != org.bukkit.event.inventory.ClickType.LEFT
                                && event.getClick() != org.bukkit.event.inventory.ClickType.RIGHT)
                            return;
                        boolean subtract = event.isRightClick();
                        menu.afterClick(
                                p,
                                () -> {
                                    if (subtract) {
                                        if (taken == 0) return;
                                        if (taken == 1) selected.remove(index);
                                        else selected.put(index, taken - 1);
                                    } else {
                                        if (taken >= candidate.amount()) return;
                                        selected.put(index, taken + 1);
                                        if (!CraftMath.fits(needs, picked(), craft::fish)) {
                                            if (taken == 0) selected.remove(index);
                                            else selected.put(index, taken);
                                            Kitchen.note(p, "이 재료는 필요한 만큼 다 넣었어요.");
                                            return;
                                        }
                                    }
                                    prepare(r);
                                });
                    });
        }
        menu.button(45, button(Material.BOOK, "요리책"), e -> menu.afterClick(p, () -> book(page)));
        var list = button(Material.PAPER, "넣은 재료  ·  " + count + " / " + total);
        var lines = new ArrayList<Component>();
        for (var entry : selected.entrySet()) {
            lines.add(
                    Objects.requireNonNull(seen.get(entry.getKey()))
                            .displayName()
                            .append(Component.text(" × " + entry.getValue(), NamedTextColor.GOLD)));
        }
        lines.add(line("좌클릭 하나 넣기  ·  우클릭 하나 빼기", NamedTextColor.GRAY));
        list.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        menu.button(47, list, null);
        boolean ready = unlocked(r) && count == total && allocation(r).isPresent();
        boolean quick =
                book.level() >= 10
                        && book.get(r.id().toString()).count() >= 3
                        && r.gold() == 0
                        && r.weeklyLimit() == 0;
        if (quick)
            menu.button(
                    51,
                    button(
                            Material.BUNDLE,
                            "분량  × " + batch,
                            "1 → 3 → 5인분  ·  선택한 재료 초기화",
                            "여러 인분은 빠른 조리로만 만들 수 있어요."),
                    e ->
                            menu.afterClick(
                                    p,
                                    () -> {
                                        batch = batch == 1 ? 3 : batch == 3 ? 5 : 1;
                                        selected.clear();
                                        prepare(r);
                                    }));
        if (quick)
            menu.button(
                    53,
                    button(Material.CLOCK, "빠른 조리  × " + batch, "미니게임 없이 보통 솜씨로 완성합니다."),
                    e -> menu.afterClick(p, () -> cook(r, true)));
        menu.button(
                49,
                button(
                        ready ? Material.CAMPFIRE : Material.CAULDRON,
                        "조리 시작  ·  " + count + " / " + total,
                        !unlocked(r)
                                ? "숙련도와 해금 조건을 확인하세요."
                                : batch > 1
                                        ? "오른쪽 시계로 빠른 조리를 선택하세요."
                                        : kitchen.hint(kitchen.dish(r)),
                        "재료를 하나씩 넣어 주세요.",
                        "잠금 · 고유 번호 · 최고 품질 어종은 제외됩니다."),
                e -> menu.afterClick(p, () -> cook(r, false)));
        menu.guide(GuideTopic.KITCHEN).open(p);
    }

    private List<CraftMath.Slot> picked() {
        return slots.stream()
                .filter(s -> selected.containsKey(s.index()))
                .map(
                        s ->
                                new CraftMath.Slot(
                                        s.index(),
                                        s.item(),
                                        s.vanillaKey(),
                                        selected.getOrDefault(s.index(), 0)))
                .toList();
    }

    private Optional<Map<Integer, Integer>> allocation(RecipeDef r) {
        return CraftMath.allocate(needs(r), picked(), craft::fish).filter(selected::equals);
    }

    private void cook(RecipeDef r, boolean quick) {
        if (!unlocked(r)) {
            Kitchen.note(p, "이 요리는 아직 배울 수 없습니다.");
            return;
        }
        if (!quick && batch > 1) {
            Kitchen.note(p, "여러 인분은 빠른 조리를 이용하세요.");
            return;
        }
        var plan = allocation(r);
        var result = craft.resultDef(r);
        if (plan.isEmpty() || result.isEmpty()) {
            Kitchen.note(p, "필요한 재료와 수량이 맞지 않습니다.");
            return;
        }
        Map<Integer, ItemStack> samples = new HashMap<>();
        int sum = 0, n = 0;
        String main = "";
        for (var slot : slots) {
            int use = selected.getOrDefault(slot.index(), 0);
            if (use <= 0) continue;
            samples.put(slot.index(), seen.get(slot.index()));
            if (slot.item() instanceof HarborItem.Fish fish) {
                n += use;
                sum += use * fish.quality().stars();
                if (main.isEmpty())
                    main =
                            craft.fish(fish.species())
                                    .map(FishDef::name)
                                    .orElseGet(() -> ContentNames.plain(fish.species().id()));
            }
        }
        if (main.isEmpty()) {
            main =
                    r.ingredients().stream()
                            .filter(RecipeDef.Item.class::isInstance)
                            .map(RecipeDef.Item.class::cast)
                            .map(
                                    it ->
                                            kitchen.api
                                                    .content()
                                                    .snapshot()
                                                    .get(ItemDef.TYPE, it.item().id()))
                            .flatMap(Optional::stream)
                            .map(ItemDef::name)
                            .findFirst()
                            .orElse(result.get().name());
        }
        kitchen.start(
                p,
                new Kitchen.Selection(
                        r,
                        result.get(),
                        kitchen.dish(r),
                        Map.copyOf(plan.get()),
                        Map.copyOf(samples),
                        book.level(),
                        batch,
                        n == 0 ? 3.0 : (double) sum / n,
                        main),
                quick);
    }
}

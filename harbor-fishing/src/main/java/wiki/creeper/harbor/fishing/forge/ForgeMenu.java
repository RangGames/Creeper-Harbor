package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.RpgWeapon;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.ItemService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.fishing.rod.RodParts;

final class ForgeMenu {
    private static final Material[] ICON = {
        Material.COBBLESTONE,
        Material.COAL,
        Material.MAGMA_BLOCK,
        Material.RAW_COPPER,
        Material.EMERALD,
        Material.LAPIS_LAZULI,
        Material.DIAMOND,
        Material.FIRE_CORAL,
        Material.PRISMARINE_CRYSTALS,
        Material.ENDER_EYE,
        Material.HEART_OF_THE_SEA,
        Material.SOUL_TORCH,
        Material.LIGHTNING_ROD,
        Material.NETHER_STAR,
        Material.GHAST_TEAR,
        Material.CONDUIT
    };
    private final Forge forge;
    private final Player p;
    private final HarborPlayer hp;
    private final ForgeStore.Snapshot snapshot;
    private final Furnace f;
    private final Balance b;
    private final Menu menu;
    private final ItemStack held;
    private boolean clicked;

    ForgeMenu(Forge forge, Player p) {
        this.forge = forge;
        this.p = p;
        hp = forge.api.players().get(p);
        snapshot = hp.get(ForgeStore.DATA);
        f = Forge.draft(hp);
        b = forge.settings();
        held = p.getInventory().getItemInMainHand().clone();
        menu = new Menu(m("title"), 6).detached();
    }

    private Component m(String key, Object... values) {
        TagResolver[] tags = new TagResolver[values.length];
        for (int i = 0; i < values.length; i++) {
            Object v = values[i];
            tags[i] =
                    v instanceof Component c
                            ? Placeholder.component("v" + i, c)
                            : Placeholder.unparsed("v" + i, String.valueOf(v));
        }
        return forge.api.messages().get("forge." + key, tags);
    }

    static Material icon(int level) {
        return ICON[level];
    }

    // Only keys within the forge use this palette. Particle decorations keep their own materials.
    static ItemStack stack(Material material) {
        ItemStack stack = ItemStack.of(material);
        String name =
                switch (material) {
                    case ANVIL, CHIPPED_ANVIL, DAMAGED_ANVIL -> "anvil";
                    case MACE -> "hammer";
                    case FLINT, CHARCOAL -> "shard";
                    case GLOWSTONE_DUST -> "dust";
                    case PRISMARINE_SHARD -> "stone";
                    case AMETHYST_SHARD -> "high";
                    case DRAGON_BREATH -> "essence";
                    case CLAY_BALL -> "practice";
                    default -> {
                        int level = java.util.Arrays.asList(ICON).indexOf(material);
                        yield level < 0 ? "" : "ore_" + level;
                    }
                };
        if (!name.isEmpty()) ItemModels.apply(stack, "harbor:forge/" + name);
        return stack;
    }

    private void animate(List<ForgeScene.Frame> frames, Runnable nextScreen) {
        forge.save(hp, f);
        new ForgeAnimation(
                        forge,
                        p,
                        menu,
                        frames,
                        resume -> {
                            if (resume) nextScreen.run();
                        })
                .play();
    }

    private Component gem(int i) {
        return m("gem", i, m("g" + i));
    }

    private ForgeMenu next() {
        return new ForgeMenu(forge, p);
    }

    private void button(
            int slot, Material icon, Component title, Runnable action, Component... lines) {
        menu.button(
                slot,
                MenuIcons.of(stack(icon), title, List.of(lines)),
                e ->
                        menu.afterClick(
                                p,
                                () -> {
                                    if (clicked || !forge.ready(p)) return;
                                    if (!hp.get(ForgeStore.DATA).equals(snapshot)
                                            || !forge.settings().equals(b)) {
                                        forge.open(p);
                                        return;
                                    }
                                    clicked = true;
                                    action.run();
                                }));
    }

    private void info(int slot, Material icon, Component title, Component... lines) {
        menu.button(slot, MenuIcons.of(stack(icon), title, List.of(lines)), null);
    }

    private void end() {
        menu.caption(0, String.valueOf(f.stones));
        menu.caption(1, String.valueOf(f.high));
        menu.caption(2, String.valueOf(f.essence));
        menu.caption(3, String.valueOf(f.level()));
        menu.caption(4, String.valueOf(f.shards));
        menu.caption(5, String.valueOf(Integer.bitCount(f.found & 65535)));
        menu.caption(6, String.valueOf(f.hits));
        menu.caption(7, String.valueOf(f.breaks));
        info(
                4,
                Material.GOLD_INGOT,
                m("stock", hp.balance(Currency.GOLD), f.ore),
                m("counts", f.stones, f.high, f.essence),
                m("more", f.shards, f.dust, f.gift));
        button(45, Material.BLAST_FURNACE, m("title"), () -> next().home());
        button(47, Material.CHEST, m("vault"), () -> next().vault());
        button(
                49,
                Material.FISHING_ROD,
                Component.text("낚싯대 · 뜰채 강화", NamedTextColor.YELLOW),
                () -> next().rod(false),
                upgradeHint());
        button(51, Material.FLINT, m("exchange"), () -> next().exchange());
        button(53, Material.WRITABLE_BOOK, m("book"), () -> next().book());
        menu.open(p);
    }

    private void reject() {
        p.sendMessage(m("missing"));
        forge.open(p);
    }

    private void save() {
        forge.save(hp, f);
        p.playSound(p.getEyeLocation(), "minecraft:block.amethyst_block.hit", 1, 1);
    }

    private Component reward(int i) {
        return i < 4
                ? m("dust", i)
                : m("counts", Furnace.normal(b, i), Furnace.upper(b, i), Furnace.pure(b, i));
    }

    void home() {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.FORGE);
        int i = f.level();
        if (!f.unlocked || i < 0) {
            button(
                    22,
                    Material.COBBLESTONE,
                    m(f.unlocked ? "insert" : "start"),
                    () -> {
                        if (!f.insert()) {
                            reject();
                            return;
                        }
                        animate(ForgeScene.load(), () -> next().home());
                    },
                    m(
                            "sources",
                            Furnace.Source.GATHER.percent(b),
                            Furnace.Source.HUNT.percent(b),
                            Furnace.Source.FISH.percent(b)));
        } else {
            info(
                    13,
                    ICON[i],
                    gem(i),
                    m(f.practice() ? "lesson" : "holding"),
                    f.practice() ? m("training") : i > 0 ? reward(i) : m("free"));
            if (!f.practice()
                    && Furnace.requiresGem(i)
                    && sameTool()
                    && ForgeRod.level(held) + 1 == i
                    && cap() >= i) {
                info(22, Material.SMITHING_TABLE, m("hint", i), requirements(i, f.costFor(i, b)));
            }
            if (i < (f.practice() ? 4 : 15)) {
                button(
                        29,
                        Material.MACE,
                        m("hit", f.cost(b)),
                        () -> {
                            if (i >= 10) {
                                next().confirmHammer();
                                return;
                            }
                            hammer();
                        },
                        m("odds", f.chance(b), 100 - f.chance(b)),
                        m("success", gem(i + 1)),
                        f.practice() ? m("training") : reward(i + 1),
                        f.practice() ? m("lesson") : m("risk", i + 1));
            }
            if (i > 0 && (!f.practice() || i == 4)) {
                button(
                        33,
                        Material.WATER_BUCKET,
                        m("water"),
                        () -> next().water(),
                        f.practice() ? m("training") : reward(i));
            } else if (!f.practice()) {
                button(
                        33,
                        Material.HOPPER,
                        m("return"),
                        () -> {
                            f.ore++;
                            f.step = -1;
                            save();
                            next().home();
                        });
            }
        }
        if (f.lastBreak > 0) info(40, Material.CHARCOAL, m("last", f.lastBreak));
        end();
    }

    private void hammer() {
        if (hp.balance(Currency.GOLD) < f.cost(b)) {
            p.sendMessage(m("poor"));
            next().home();
            return;
        }
        forge.hammer(p, menu, f, b);
    }

    private void confirmHammer() {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.FORGE);
        button(
                22,
                Material.ANVIL,
                m("confirm", gem(f.step)),
                this::hammer,
                m("hit", f.cost(b)),
                m("odds", f.chance(b), 100 - f.chance(b)),
                m("risk", f.step + 1));
        end();
    }

    private void water() {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.QUENCH);
        int i = f.level();
        if (!f.practice()) button(20, ICON[i], m("keep", gem(i)), () -> quench(true), m("kept"));
        button(
                24,
                Material.GRINDSTONE,
                m("crush", gem(i)),
                () -> quench(false),
                f.practice() ? m("training") : reward(i),
                m("gone"));
        end();
    }

    private void quench(boolean keep) {
        boolean training = f.practice();
        int level = f.level();
        if (!f.quench(keep, b)) {
            reject();
            return;
        }
        if (training) {
            if (!forge.api.flags().hasPlayer(p.getUniqueId(), "journey/quench")) {
                var _ =
                        forge.api
                                .flags()
                                .setPlayer(
                                        p.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/quench");
            }
        }
        animate(
                ForgeScene.quench(ICON[level], keep),
                () -> {
                    if (training) next().rod(false);
                    else next().vault();
                });
    }

    private void vault() {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.VAULT);
        for (int n = 1; n <= 15; n++) {
            int i = n;
            button(
                    9 + i,
                    ICON[i],
                    gem(i),
                    () -> {
                        if (f.gems[i] == 0) {
                            reject();
                            return;
                        }
                        next().crush(i);
                    },
                    m("owned", f.gems[i], f.recycled[i]),
                    m("crushHint"),
                    reward(i));
        }
        info(37, Material.FLINT, m("shardStock", f.shards));
        info(38, Material.GLOWSTONE_DUST, m("dust", f.dust));
        info(39, Material.PRISMARINE_SHARD, m("stoneStock", f.stones));
        info(40, Material.AMETHYST_SHARD, m("highStock", f.high));
        info(41, Material.DRAGON_BREATH, m("essenceStock", f.essence));
        info(42, Material.CLAY_BALL, m("practiceStock", f.gift));
        button(
                30,
                Material.AMETHYST_SHARD,
                m("convert"),
                () -> {
                    if (f.high < 1) {
                        reject();
                        return;
                    }
                    f.high--;
                    f.stones += 30;
                    save();
                    next().vault();
                });
        for (int n = 1; n <= 3; n++) {
            int i = n, price = i == 1 ? 1 : i == 2 ? 3 : 9;
            boolean has = (f.effects & (1 << i)) != 0;
            menu.selected(32 + i, has && f.style == i);
            button(
                    32 + i,
                    Material.DRAGON_BREATH,
                    m("fx" + i),
                    () -> {
                        if (!has) {
                            if (f.essence < price) {
                                reject();
                                return;
                            }
                            f.essence -= price;
                            f.effects |= 1 << i;
                        }
                        f.style = f.style == i ? 0 : i;
                        save();
                        next().vault();
                    },
                    has ? m(f.style == i ? "off" : "on") : m("unlock", price));
        }
        end();
    }

    private void crush(int i) {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.VAULT);
        button(
                22,
                Material.GRINDSTONE,
                m("crush", gem(i)),
                () -> {
                    if (f.gems[i] < 1) {
                        reject();
                        return;
                    }
                    f.gems[i]--;
                    f.crush(i, b);
                    animate(ForgeScene.crush(ICON[i]), () -> next().vault());
                },
                reward(i),
                m("gone"));
        end();
    }

    private void exchange() {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.EXCHANGE);
        Material[] rewards = {
            ICON[0], Material.PRISMARINE_SHARD, ICON[5], ICON[8], Material.AMETHYST_SHARD, ICON[10]
        };
        int[] prices = {25, 30, 40, 100, 150, 250};
        for (int n = 0; n < 6; n++) {
            int i = n, cost = Math.max(1, b.integer("forge.exchange.s" + i, prices[i]));
            menu.caption(19 + i, String.valueOf(cost));
            button(
                    19 + i,
                    rewards[i],
                    m("x" + i),
                    () -> {
                        if (f.shards < cost) {
                            reject();
                            return;
                        }
                        f.shards -= cost;
                        switch (i) {
                            case 0 -> f.ore++;
                            case 1 -> f.stones += 5;
                            case 2 -> f.recycled[5]++;
                            case 3 -> f.recycled[8]++;
                            case 4 -> f.high++;
                            case 5 -> f.recycled[10]++;
                            default -> throw new IllegalArgumentException();
                        }
                        save();
                        next().exchange();
                    },
                    m("pay", cost),
                    m("bound"));
        }
        end();
    }

    private void book() {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.ORES);
        for (int i = 0; i <= 15; i++) {
            if ((f.found & (1 << i)) == 0) info(10 + i, Material.GRAY_DYE, m("unknown", i));
            else info(10 + i, ICON[i], gem(i), m((f.cooled & (1 << i)) == 0 ? "seen" : "cooled"));
        }
        info(28, Material.BOOK, m("records", f.hits, f.breaks));
        for (var src : Furnace.Source.values()) {
            int i = src.index;
            info(
                    31 + i,
                    Material.PAPER,
                    m(src.key),
                    m("rate", src.percent(b), f.attempts[i], f.drops[i]));
        }
        end();
    }

    private boolean net() {
        return held.getType() == Material.STICK
                && forge.rods.rodDef(held).map(d -> RpgWeapon.isNet(d.id())).orElse(false);
    }

    private int cap() {
        return net() ? 10 : Furnace.cap(forge.rods.rodDef(held).orElseThrow().stats());
    }

    private boolean sameTool() {
        return (net() || (RodParts.isRod(held) && forge.rods.rodDef(held).isPresent()))
                && held.getAmount() == 1
                && !ItemProtection.locked(held)
                && held.equals(p.getInventory().getItemInMainHand());
    }

    private Component preview(java.util.Map<String, Double> total) {
        var base = forge.rods.rodDef(held).orElseThrow().stats();
        return m(
                "preview",
                value(total, base, "cast_distance", 100),
                value(total, base, "bite_wait", 100),
                value(total, base, "line_strength", 1));
    }

    private static Component value(
            java.util.Map<String, Double> total,
            java.util.Map<String, Double> base,
            String key,
            int multiplier) {
        double v = total.getOrDefault(key, 0.0);
        return Component.text(
                Math.round(v * multiplier), ItemService.statColor(v, base.getOrDefault(key, 0.0)));
    }

    private Component netPreview(int level) {
        var base = RpgWeapon.from(forge.rods.rodDef(held).orElseThrow(), b).orElseThrow();
        var stats = base.forged(level);
        return Component.text("공격력 ", NamedTextColor.GRAY)
                .append(
                        Component.text(
                                stats.attack(),
                                ItemService.statColor(stats.attack(), base.attack())))
                .append(Component.text(" · 공격 간격 "))
                .append(
                        Component.text(
                                stats.seconds() + "초",
                                ItemService.statColor(stats.hitTicks(), base.hitTicks())));
    }

    private Component upgradeHint() {
        if (!sameTool()) return Component.text("강화할 항구 낚싯대나 뜰채를 주 손에 들어 주세요.", NamedTextColor.GRAY);
        int target = ForgeRod.level(held) + 1;
        if (target > cap()) return m("max");
        return requirements(target, f.costFor(target, b));
    }

    private static Component quantity(Component name, int need, int owned) {
        int missing = need - owned;
        return name.append(
                        Component.text(" " + need + "개 · 보유 " + owned + "개", NamedTextColor.WHITE))
                .append(
                        missing > 0
                                ? Component.text(" · " + missing + "개 부족", NamedTextColor.RED)
                                : Component.text(" · 충족", NamedTextColor.GREEN));
    }

    private Component requirements(int target, Furnace.Cost cost) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.text("+" + target + " 강화 재료", NamedTextColor.GOLD));
        if (cost.practice() > 0)
            lines.add(
                    quantity(Component.text("연습석", NamedTextColor.GREEN), cost.practice(), f.gift));
        if (cost.normal() > 0)
            lines.add(
                    quantity(Component.text("강화석", NamedTextColor.AQUA), cost.normal(), f.stones));
        if (cost.upper() > 0)
            lines.add(
                    quantity(
                            Component.text("상급 강화석", NamedTextColor.LIGHT_PURPLE),
                            cost.upper(),
                            f.high));
        int i = cost.gemLevel();
        if (i > 0) lines.add(quantity(gem(i), 1, f.gems[i] + f.recycled[i]));
        if (f.stones < cost.normal() || f.high < cost.upper()) {
            lines.add(Component.text("돌멩이 제련 → 담금질 → 분해하기", NamedTextColor.YELLOW));
            if (f.stones < cost.normal()) {
                lines.add(
                        gem(5).append(
                                        Component.text(
                                                " 분해 → 강화석 " + Furnace.normal(b, 5) + "개",
                                                NamedTextColor.GRAY)));
                if (target == 2)
                    lines.add(
                            Component.text(
                                    "+1~3 광물은 가루를 줘요. 가루 5개가 강화석 1개예요.", NamedTextColor.GRAY));
            }
            if (f.high < cost.upper())
                lines.add(
                        gem(10).append(
                                        Component.text(
                                                " 분해 → 상급 강화석 " + Furnace.upper(b, 10) + "개",
                                                NamedTextColor.GRAY)));
        }
        if (i > 0 && f.gems[i] + f.recycled[i] == 0) {
            lines.add(gem(i).append(Component.text(" 1개는 담금질에서 보관하세요.", NamedTextColor.YELLOW)));
        }
        return Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), lines);
    }

    private void rod(boolean confirm) {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.UPGRADE);
        if (!sameTool()) {
            info(
                    22,
                    Material.BARRIER,
                    Component.text("잠금 해제한 항구 낚싯대나 뜰채를 주 손에 들어 주세요.", NamedTextColor.YELLOW));
            end();
            return;
        }
        int level = ForgeRod.level(held), target = level + 1;
        menu.caption(9, "+" + level + (level < cap() ? " → +" + target : ""));
        menu.caption(10, Boolean.toString(confirm));
        int socket = ForgeRod.socket(held, hp.season().value());
        menu.button(13, held.clone(), null);
        var def = forge.rods.rodDef(held).orElseThrow();
        int cap = cap();
        boolean net = net();
        var total = new java.util.HashMap<>(def.stats());
        forge.rods.stats(held).forEach((key, value) -> total.merge(key, value, Double::sum));
        info(11, Material.ANVIL, m("cap", level, cap), net ? netPreview(level) : preview(total));
        if (level < cap) {
            var before = new java.util.HashMap<String, Double>();
            ForgeRod.stats(level, before, b);
            before.forEach((key, value) -> total.merge(key, -value, Double::sum));
            ForgeRod.stats(target, total, b);
            var cost = f.costFor(target, b);
            var materials = requirements(target, cost);
            button(
                    20,
                    Material.SMITHING_TABLE,
                    m(confirm ? "accept" : "next", target),
                    () -> {
                        if (!sameTool()) {
                            reject();
                            return;
                        }
                        if (!cost.available(f)) {
                            p.sendMessage(materials);
                            next().rod(false);
                            return;
                        }
                        if (!confirm) {
                            next().rod(true);
                            return;
                        }
                        if (!f.improve(target, b)) {
                            reject();
                            return;
                        }
                        apply(target, socket);
                    },
                    materials,
                    m("safe"),
                    net ? ForgeGlow.label(target) : m("boost" + target),
                    net ? netPreview(target) : preview(total),
                    net
                            ? Component.text("광물 장착 불가", NamedTextColor.GRAY)
                            : ForgeGlow.label(target));
        } else info(20, Material.NETHER_STAR, m("max"));
        if (!net && level >= 8) {
            button(
                    24,
                    socket == 0 ? Material.END_CRYSTAL : ICON[Math.abs(socket)],
                    m("socket"),
                    () -> {
                        if (!sameTool() || socket == 0) {
                            reject();
                            return;
                        }
                        release(socket);
                        apply(level, 0);
                    },
                    socket == 0 ? m("empty") : m("detach", gem(Math.abs(socket))));
            int slot = 29;
            for (int i : new int[] {5, 8, 9, 10}) {
                button(
                        slot++,
                        ICON[i],
                        gem(i),
                        () -> {
                            if (!sameTool() || Math.abs(socket) == i) {
                                reject();
                                return;
                            }
                            boolean bound = f.recycled[i] > 0;
                            if (!f.consume(i)) {
                                reject();
                                return;
                            }
                            release(socket);
                            apply(level, bound ? -i : i);
                        },
                        m("owned", f.gems[i], f.recycled[i]),
                        m("effect" + i));
            }
        }
        end();
    }

    private void release(int socket) {
        if (socket > 0) f.gems[socket]++;
        if (socket < 0) f.recycled[-socket]++;
    }

    private void apply(int level, int socket) {
        ItemStack copy = held.clone();
        if (net()) {
            var base = forge.api.items().create(forge.rods.rodDef(held).orElseThrow(), 1);
            ForgeGlow.markNet(
                    forge.api,
                    copy,
                    base.getDataOrDefault(DataComponentTypes.ITEM_NAME, Component.text("뜰채")),
                    level);
        } else {
            ForgeRod.set(copy, level, socket, hp.season().value());
            forge.rods.refreshLore(copy);
        }
        p.getInventory().setItemInMainHand(copy);
        if (level == ForgeRod.level(held)) {
            save();
            next().rod(false);
            return;
        }
        forge.save(hp, f);
        new wiki.creeper.harbor.fishing.api.event.EquipmentForgedEvent(p, net(), level).callEvent();
        var frames = ForgeScene.hammer(level - 1, held.getType(), copy.getType(), true);
        var message =
                forge.api
                        .messages()
                        .get("forge.rod", Placeholder.unparsed("n", Integer.toString(level)));
        new ForgeAnimation(
                        forge,
                        p,
                        menu,
                        frames,
                        resume -> {
                            if (resume && forge.ready(p)) next().rod(false);
                        })
                .strike(held, copy, message);
    }
}

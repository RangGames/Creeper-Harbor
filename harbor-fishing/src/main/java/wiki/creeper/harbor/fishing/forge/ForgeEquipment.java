package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.RpgWeapon;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.ItemService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.fishing.rod.RodParts;

/** One equipment screen, including the exact hand and hotbar slot the player confirmed. */
final class ForgeEquipment {
    private final ForgeMenu screen;
    private final Forge forge;
    private final Player p;
    private final HarborPlayer hp;
    private final Furnace f;
    private final Balance b;
    private final Menu menu;
    private final int slot;
    final ItemStack held;

    ForgeEquipment(ForgeMenu screen) {
        this.screen = screen;
        forge = screen.forge;
        p = screen.p;
        hp = screen.hp;
        f = screen.f;
        b = screen.b;
        menu = screen.menu;
        slot = p.getInventory().getHeldItemSlot();
        held = p.getInventory().getItemInMainHand().clone();
    }

    private boolean net() {
        return held.getType() == Material.STICK
                && forge.rods.rodDef(held).map(d -> RpgWeapon.isNet(d.id())).orElse(false);
    }

    int cap() {
        return net() ? 10 : Furnace.cap(forge.rods.rodDef(held).orElseThrow().stats());
    }

    boolean sameTool() {
        return (net()
                        || (RodParts.isRod(held)
                                && forge.rods
                                        .rodDef(held)
                                        .filter(
                                                d ->
                                                        d.type()
                                                                == wiki.creeper.harbor.common
                                                                        .content.type.ItemDef.Type
                                                                        .ROD)
                                        .isPresent()))
                && held.getAmount() == 1
                && slot == p.getInventory().getHeldItemSlot()
                && ForgeRod.valid(held, hp.season().value(), net())
                && !ItemProtection.locked(held)
                && held.equals(p.getInventory().getItemInMainHand());
    }

    private Component preview(java.util.Map<String, Double> total) {
        var base = forge.rods.rodDef(held).orElseThrow().stats();
        return screen.m(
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

    Component upgradeHint() {
        if (!sameTool()) return Component.text("강화할 항구 낚싯대나 뜰채를 주 손에 들어 주세요.", NamedTextColor.GRAY);
        int target = ForgeRod.level(held) + 1;
        if (target > cap()) return screen.m("max");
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

    Component requirements(int target, Furnace.Cost cost) {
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
        if (i > 0) lines.add(quantity(screen.gem(i), 1, f.gems[i] + f.recycled[i]));
        if (f.stones < cost.normal() || f.high < cost.upper()) {
            lines.add(Component.text("돌멩이 제련 → 담금질 → 분해하기", NamedTextColor.YELLOW));
            if (f.stones < cost.normal()) {
                lines.add(
                        screen.gem(5)
                                .append(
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
                        screen.gem(10)
                                .append(
                                        Component.text(
                                                " 분해 → 상급 강화석 " + Furnace.upper(b, 10) + "개",
                                                NamedTextColor.GRAY)));
        }
        if (i > 0 && f.gems[i] + f.recycled[i] == 0) {
            lines.add(
                    screen.gem(i)
                            .append(Component.text(" 1개는 담금질에서 보관하세요.", NamedTextColor.YELLOW)));
        }
        return Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), lines);
    }

    void rod(boolean confirm) {
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.UPGRADE);
        if (!sameTool()) {
            screen.info(
                    22,
                    Material.BARRIER,
                    Component.text("잠금 해제한 항구 낚싯대나 뜰채를 주 손에 들어 주세요.", NamedTextColor.YELLOW));
            screen.end();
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
        screen.info(
                11,
                Material.ANVIL,
                screen.m("cap", level, cap),
                net ? netPreview(level) : preview(total));
        if (level < cap) {
            var before = new java.util.HashMap<String, Double>();
            ForgeRod.stats(level, before, b);
            before.forEach((key, value) -> total.merge(key, -value, Double::sum));
            ForgeRod.stats(target, total, b);
            var cost = f.costFor(target, b);
            var materials = requirements(target, cost);
            screen.button(
                    20,
                    Material.SMITHING_TABLE,
                    screen.m(confirm ? "accept" : "next", target),
                    () -> {
                        if (!sameTool()) {
                            screen.reject();
                            return;
                        }
                        if (!cost.available(f)) {
                            p.sendMessage(materials);
                            screen.next().gear.rod(false);
                            return;
                        }
                        if (!confirm) {
                            screen.next().gear.rod(true);
                            return;
                        }
                        if (!f.enhance(level, cap, b)) {
                            screen.reject();
                            return;
                        }
                        apply(target, socket);
                    },
                    materials,
                    screen.m("safe"),
                    net ? ForgeGlow.label(target) : screen.m("boost" + target),
                    net ? netPreview(target) : preview(total),
                    net
                            ? Component.text("광물 장착 불가", NamedTextColor.GRAY)
                            : ForgeGlow.label(target));
        } else screen.info(20, Material.NETHER_STAR, screen.m("max"));
        if (!net && level >= 8) {
            screen.button(
                    24,
                    socket == 0 ? Material.END_CRYSTAL : ForgeMenu.icon(Math.abs(socket)),
                    screen.m("socket"),
                    () -> {
                        if (!sameTool() || f.exchangeSocket(socket, 0).isEmpty()) {
                            screen.reject();
                            return;
                        }
                        apply(level, 0);
                    },
                    socket == 0
                            ? screen.m("empty")
                            : screen.m("detach", screen.gem(Math.abs(socket))));
            int slot = 29;
            for (int i : new int[] {5, 8, 9, 10}) {
                screen.button(
                        slot++,
                        ForgeMenu.icon(i),
                        screen.gem(i),
                        () -> {
                            if (!sameTool()) {
                                screen.reject();
                                return;
                            }
                            var nextSocket = f.exchangeSocket(socket, i);
                            if (nextSocket.isEmpty()) {
                                screen.reject();
                                return;
                            }
                            apply(level, nextSocket.getAsInt());
                        },
                        screen.m("owned", f.gems[i], f.recycled[i]),
                        screen.m("effect" + i));
            }
        }
        screen.end();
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
            screen.save();
            screen.next().gear.rod(false);
            return;
        }
        forge.settle(p, menu, hp, f, () -> celebrate(level, copy));
        new wiki.creeper.harbor.fishing.api.event.EquipmentForgedEvent(p, net(), level).callEvent();
    }

    private void celebrate(int level, ItemStack copy) {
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
                            if (resume && forge.ready(p)) screen.next().gear.rod(false);
                        })
                .strike(held, copy, message);
    }
}

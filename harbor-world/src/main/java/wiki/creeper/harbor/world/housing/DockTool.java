package wiki.creeper.harbor.world.housing;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Tool;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.set.RegistrySet;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.util.TriState;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.world.Icons;

/** One utility per dock bag. Store the choice on the tool so it travels with the inventory. */
final class DockTool {
    private DockTool() {}

    private static final NamespacedKey KEY = new NamespacedKey("harbor-world", "decor");
    private static final NamespacedKey LEVEL = new NamespacedKey("harbor-world", "dock_speed");
    private static final String ID = "harbor:tool/dock_builder";

    // Filled lazily on the main thread after the block registry is available.
    private static final java.util.Map<Mode, Tool> RULES = new java.util.EnumMap<>(Mode.class);

    enum Mode {
        PRECISE(1, 8, "정밀", "0.4초"),
        FAST(2, 4, "빠르게", "0.2초"),
        INSTANT(3, 0, "즉시", "한 번에 파괴");

        final int level;
        final int ticks;
        final String label;

        NamedTextColor color() {
            return switch (this) {
                case PRECISE -> NamedTextColor.GREEN;
                case FAST -> NamedTextColor.YELLOW;
                case INSTANT -> NamedTextColor.RED;
            };
        }

        Mode(int level, int ticks, String name, String time) {
            this.level = level;
            this.ticks = ticks;
            this.label = level + "단계 · " + name + "  " + time;
        }

        // Compensate for block hardness. A small margin avoids an extra tick due to rounding.
        float speed(float hardness) {
            return hardness * 30f / (ticks == 0 ? 0.95f : ticks - 0.25f);
        }

        private Tool tool() {
            var groups = new TreeMap<Float, List<BlockType>>();
            for (var type : RegistryAccess.registryAccess().getRegistry(RegistryKey.BLOCK)) {
                float hardness = type.getHardness();
                if (hardness > 0)
                    groups.computeIfAbsent(speed(hardness), ignored -> new ArrayList<>()).add(type);
            }
            var builder = Tool.tool().damagePerBlock(0).defaultMiningSpeed(1f);
            groups.forEach(
                    (rate, types) ->
                            builder.addRule(
                                    Tool.rule(
                                            RegistrySet.keySetFromValues(RegistryKey.BLOCK, types),
                                            rate,
                                            TriState.TRUE)));
            return builder.build();
        }

        private void apply(ItemStack item) {
            item.setData(DataComponentTypes.TOOL, RULES.computeIfAbsent(this, Mode::tool));
            item.setData(
                    DataComponentTypes.ITEM_NAME,
                    Component.text("부두 건축 도구 · ", NamedTextColor.GOLD)
                            .append(Component.text(level + "단계", color())));
            item.editPersistentDataContainer(
                    data -> data.set(LEVEL, PersistentDataType.INTEGER, level));
        }
    }

    static boolean matches(@Nullable ItemStack item) {
        return item != null
                && item.getType() == Material.GOLDEN_PICKAXE
                && ID.equals(item.getPersistentDataContainer().get(KEY, PersistentDataType.STRING));
    }

    static Mode mode(ItemStack item) {
        return switch (item.getPersistentDataContainer()
                .getOrDefault(LEVEL, PersistentDataType.INTEGER, 1)) {
            case 2 -> Mode.FAST;
            case 3 -> Mode.INSTANT;
            default -> Mode.PRECISE;
        };
    }

    static void upgrade(Player player) {
        var inventory = player.getInventory();
        var items = inventory.getContents();
        for (int i = 0; i < items.length; i++) {
            var item = items[i];
            if (matches(item)
                    && (!item.getPersistentDataContainer().has(LEVEL, PersistentDataType.INTEGER)
                            || !item.isDataOverridden(DataComponentTypes.TOOL))) {
                mode(item).apply(item);
                inventory.setItem(i, item);
            }
        }
    }

    static void choose(Player player, FleetBuild builds, Consumer<Mode> select) {
        var current = Mode.PRECISE;
        for (var item : player.getInventory().getContents()) {
            if (matches(item)) {
                current = mode(item);
                break;
            }
        }
        Menu menu = new Menu(Component.text("건축 도구 속도 선택"), 4).oneShot();
        if (builds.captainHere(player)) {
            menu.button(
                    28,
                    MenuIcons.of(
                            Material.WRITABLE_BOOK,
                            Component.text("선단 건축 관리", NamedTextColor.GOLD),
                            List.of(Component.text("선원 권한 · 기록 · 개인별 롤백"))),
                    e -> menu.afterClick(player, () -> builds.open(player)));
        }
        menu.caption(1, current.level + "단계");
        for (Mode mode : Mode.values()) {
            int slot = 10 + 3 * (mode.level - 1);
            menu.selected(slot, mode == current);
            menu.button(
                    slot,
                    MenuIcons.of(
                            Material.GOLDEN_PICKAXE,
                            Component.text(mode.label, mode.color()),
                            List.of()),
                    e ->
                            menu.afterClick(
                                    player,
                                    () -> {
                                        player.closeInventory();
                                        select.accept(mode);
                                    }));
        }
        menu.button(
                31,
                MenuIcons.of(Material.ARROW, Component.text("돌아가기"), List.of()),
                e -> menu.afterClick(player, () -> player.closeInventory()));
        menu.open(player);
    }

    static boolean issue(Player player, Mode choice) {
        var inventory = player.getInventory();
        var items = inventory.getContents();
        for (int i = 0; i < items.length; i++) {
            var item = items[i];
            if (!matches(item)) continue;
            String slot =
                    i == 40 ? "보조 손" : i < 9 ? "핫바 " + (i + 1) + "번" : "부두 가방 " + (i - 8) + "번째 칸";
            if (mode(item) == choice
                    && item.getPersistentDataContainer().has(LEVEL, PersistentDataType.INTEGER)) {
                player.sendMessage("부두 건축 도구가 이미 " + slot + "에 있어요.");
                return false;
            }
            choice.apply(item);
            inventory.setItem(i, item);
            player.sendMessage(Component.text(slot + " · " + choice.label, choice.color()));
            return true;
        }
        if (matches(player.getItemOnCursor())) {
            player.sendMessage("부두 건축 도구가 커서에 있어요.");
            return false;
        }
        int empty = inventory.firstEmpty();
        if (empty < 0) {
            player.sendMessage("부두 가방을 한 칸 비운 뒤 다시 시도해 주세요.");
            return false;
        }
        var item =
                Icons.of(
                        Material.GOLDEN_PICKAXE,
                        Component.empty(),
                        List.of(
                                Component.text("부두 전용 · 내구도 무제한", NamedTextColor.AQUA),
                                Component.text(
                                        "나무, 돌, 흙, 유리 등 건축 블록을 빠르게 캡니다.", NamedTextColor.GRAY),
                                Component.text("건축 권한이 있는 곳에서만 사용할 수 있습니다.", NamedTextColor.GRAY)));
        item.editPersistentDataContainer(data -> data.set(KEY, PersistentDataType.STRING, ID));
        item.setData(DataComponentTypes.UNBREAKABLE);
        choice.apply(item);
        inventory.setItem(empty, item);
        player.sendMessage(Component.text("부두 가방에 건축 도구를 넣었어요. " + choice.label, choice.color()));
        return true;
    }
}

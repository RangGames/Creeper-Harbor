package wiki.creeper.harbor.world.housing;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Tool;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.set.RegistrySet;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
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
import wiki.creeper.harbor.world.Icons;

/** A dock bag utility, deliberately not a purchasable or redeemable catalogue entry. */
final class DockTool {
    private DockTool() {}

    private static final NamespacedKey KEY = new NamespacedKey("harbor-world", "decor");
    private static final String ID = "harbor:tool/dock_builder";

    // Proposed feel at 20 TPS: a quarter second on glass/dirt, slightly longer on wood/stone.
    // The native tool component lets the client stop progress by releasing the mouse.
    static float speed(float hardness) {
        int ticks = hardness <= 0.6f ? 5 : hardness <= 1.5f ? 7 : hardness <= 2.5f ? 8 : 10;
        return Math.min(24f, hardness * 30f / (ticks - 0.25f));
    }

    private static final class Rules {
        private static final Tool TOOL = build();

        private static Tool build() {
            var groups = new TreeMap<Float, List<BlockType>>();
            for (var type : RegistryAccess.registryAccess().getRegistry(RegistryKey.BLOCK)) {
                float hardness = type.getHardness();
                if (hardness > 0)
                    groups.computeIfAbsent(speed(hardness), ignored -> new ArrayList<>()).add(type);
            }
            var tool = Tool.tool().damagePerBlock(0).defaultMiningSpeed(1f);
            groups.forEach(
                    (rate, types) ->
                            tool.addRule(
                                    Tool.rule(
                                            RegistrySet.keySetFromValues(RegistryKey.BLOCK, types),
                                            rate,
                                            TriState.TRUE)));
            return tool.build();
        }
    }

    static void upgrade(Player player) {
        var inventory = player.getInventory();
        var items = inventory.getContents();
        for (int i = 0; i < items.length; i++) {
            var item = items[i];
            if (matches(item) && !item.isDataOverridden(DataComponentTypes.TOOL)) {
                item.setData(DataComponentTypes.TOOL, Rules.TOOL);
                inventory.setItem(i, item);
            }
        }
    }

    static ItemStack create() {
        var item =
                Icons.of(
                        Material.GOLDEN_PICKAXE,
                        Component.text("부두 건축 도구", NamedTextColor.GOLD),
                        List.of(
                                Component.text("부두 전용 · 내구도 무제한", NamedTextColor.AQUA),
                                Component.text(
                                        "나무, 돌, 흙, 유리 등 건축 블록을 빠르게 캡니다.", NamedTextColor.GRAY),
                                Component.text("건축 권한이 있는 곳에서만 사용할 수 있습니다.", NamedTextColor.GRAY)));
        item.editPersistentDataContainer(p -> p.set(KEY, PersistentDataType.STRING, ID));
        item.setData(DataComponentTypes.UNBREAKABLE);
        item.setData(DataComponentTypes.TOOL, Rules.TOOL);
        return item;
    }

    static boolean matches(@Nullable ItemStack item) {
        return item != null
                && item.getType() == Material.GOLDEN_PICKAXE
                && ID.equals(item.getPersistentDataContainer().get(KEY, PersistentDataType.STRING));
    }

    static boolean issue(Player player) {
        var inventory = player.getInventory();
        var items = inventory.getContents();
        for (int i = 0; i < items.length; i++) {
            if (!matches(items[i])) continue;
            String slot =
                    i == 40 ? "보조 손" : i < 9 ? "핫바 " + (i + 1) + "번" : "부두 가방 " + (i - 8) + "번째 칸";
            player.sendMessage("부두 건축 도구가 이미 " + slot + "에 있어요.");
            return false;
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
        inventory.setItem(empty, create());
        player.sendMessage("부두 가방에 건축 도구를 넣었어요. 손에 들고 블록을 캐 보세요.");
        return true;
    }
}

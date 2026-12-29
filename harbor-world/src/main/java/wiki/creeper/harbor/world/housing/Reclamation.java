package wiki.creeper.harbor.world.housing;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

final class Reclamation {
    private final WorldKit kit;
    private final PlotStore store;
    private final Map<UUID, Preview> pending = new HashMap<>();

    private record Preview(
            UUID world, long id, int cx, int cz, int size, List<ShorePlan> cells, long until) {}

    Reclamation(WorldKit kit, PlotStore store) {
        this.kit = kit;
        this.store = store;
    }

    void cancel(Player p) {
        pending.remove(p.getUniqueId());
    }

    private int water() {
        return kit.balance().housingFloorY() - 2;
    }

    private Block block(World world, int cx, int cz, ShorePlan cell) {
        return world.getBlockAt(cx + cell.x(), water(), cz + cell.z());
    }

    private boolean clear(World world, PlotState state, int cx, int cz, ShorePlan cell) {
        int x = cx + cell.x(), z = cz + cell.z(), y = water();
        if (!state.info.contains(state.info.world(), x + 0.5, z + 0.5)
                || !world.isChunkLoaded(x >> 4, z >> 4)) return false;
        var b = block(world, cx, cz, cell);
        if (b.getType() != Material.WATER
                || !(b.getBlockData() instanceof Levelled level)
                || level.getLevel() != 0) return false;
        for (int i = 0; i <= 3; i++) {
            var at = b.getRelative(0, i, 0);
            if ((i > 0 && !at.getType().isAir())
                    || PlotLimits.entry(state, at.getLocation())
                    || kit.api().furniture().furnitureAt(at.getLocation()).isPresent())
                return false;
        }
        return world.getNearbyEntities(new BoundingBox(x, y, z, x + 1, y + 2, z + 1)).isEmpty();
    }

    void command(Player player, String arg) {
        var id = player.getUniqueId();
        var old = pending.get(id);
        if (arg.startsWith("확정 ")) {
            if (old == null || !arg.equals("확정 " + old.until())) {
                player.sendMessage("이전 미리보기입니다. 현재 표시된 범위를 확인하세요.");
                return;
            }
            arg = "확정";
        }
        if (!arg.equals("정보")) pending.remove(id);
        if (arg.equals("취소")) {
            player.sendMessage("간척 미리보기를 닫았습니다.");
            return;
        }
        var world = player.getWorld();
        var state = store.stateAt(WorldKit.loc(player)).orElse(null);
        if (state == null
                || !store.isHousingWorld(world)
                || !state.info.owner().equals(id)
                || state.info.theme().equals("default")) {
            player.sendMessage("자기 부두 안에서 소유자만 간척할 수 있습니다.");
            return;
        }
        var plot = state.info;
        int cx = plot.minX() + plot.size() / 2, cz = plot.minZ() + plot.size() / 2;
        var key = kit.key("reclaimed_" + plot.plotId());
        var data = world.getPersistentDataContainer();
        var used = new HashSet<Integer>();
        for (int n : data.getOrDefault(key, PersistentDataType.INTEGER_ARRAY, new int[0]))
            used.add(n);
        int limit = ShorePlan.limit(plot.size()), left = limit - used.size();
        player.sendMessage(
                "간척 가능 " + Math.max(0, left) + "칸 / 총 " + limit + "칸 · 사용 " + used.size() + "칸");
        if (left <= 0) {
            player.sendMessage(limit == 768 ? "간척 한도를 모두 사용했습니다." : "/부두 확장으로 간척 면적을 늘릴 수 있습니다.");
            return;
        }
        if (arg.equals("정보")) {
            player.sendMessage("해변이나 간척지 바로 옆 물을 보고 /부두 간척 [1~64] · 한 칸만 지정하려면 /부두 간척 1");
            return;
        }
        if (!PlotAccess.canModify(player, state)
                || kit.api().players().frozen(id)
                || (player.getGameMode() != GameMode.CREATIVE
                        && (player.getGameMode() != GameMode.SURVIVAL
                                || !DockBag.active(player)))) {
            player.sendMessage("부두 건축이 가능한 상태에서 다시 시도하세요.");
            return;
        }
        if (arg.equals("확정")) {
            if (old == null
                    || old.until() <= System.currentTimeMillis()
                    || !old.world().equals(world.getUID())
                    || old.id() != plot.plotId()
                    || old.cx() != cx
                    || old.cz() != cz
                    || old.size() != plot.size()) {
                player.sendMessage("먼저 /부두 간척 으로 위치를 다시 선택하세요.");
                return;
            }
            var cells = old.cells();
            var valid =
                    cells.getFirst()
                            .select(
                                    cx,
                                    cz,
                                    plot.size(),
                                    used,
                                    cells.size(),
                                    p -> clear(world, state, cx, cz, p));
            if (!valid.equals(cells)) {
                player.sendMessage("간척 범위가 달라졌거나 누군가 안에 있습니다. 다시 선택하세요.");
                return;
            }
            var backup = new ArrayList<BlockState>();
            try {
                for (var cell : cells) {
                    var base = block(world, cx, cz, cell);
                    var surface = base.getRelative(0, 1, 0);
                    backup.add(base.getState());
                    backup.add(surface.getState());
                    base.setType(Material.SANDSTONE, false);
                    surface.setType(Material.GRASS_BLOCK, false);
                    used.add(cell.key());
                }
                data.set(
                        key,
                        PersistentDataType.INTEGER_ARRAY,
                        used.stream().mapToInt(Integer::intValue).sorted().toArray());
            } catch (RuntimeException e) {
                for (var s : backup) s.update(true, false);
                player.sendMessage("간척 중 오류가 발생했습니다. 복구 상태를 관리자에게 확인하세요.");
                throw e;
            }
            player.sendMessage(
                    "간척 완료 · " + cells.size() + "칸 추가 · 남은 면적 " + (limit - used.size()) + "칸");
            return;
        }
        int count;
        try {
            count = arg.isBlank() ? 16 : Integer.parseInt(arg);
        } catch (NumberFormatException e) {
            count = 0;
        }
        if (count < 1 || count > 64) {
            player.sendMessage("/부두 간척 [1~64] | 정보 | 확정 | 취소");
            return;
        }
        var hit = player.rayTraceBlocks(32, FluidCollisionMode.SOURCE_ONLY);
        Block target = hit == null ? null : hit.getHitBlock();
        if (target == null || target.getY() != water() || target.getType() != Material.WATER) {
            player.sendMessage("32블록 이내 해변이나 간척지 바로 옆의 물을 바라보세요.");
            return;
        }
        var start = new ShorePlan(target.getX() - cx, target.getZ() - cz);
        var cells =
                start.select(cx, cz, plot.size(), used, count, p -> clear(world, state, cx, cz, p));
        if (cells.isEmpty()) {
            player.sendMessage("해변이나 간척지에 붙은 빈 물칸을 선택하세요. 선착장과 출항 수로는 비워 둬야 합니다.");
            return;
        }
        var preview =
                new Preview(
                        world.getUID(),
                        plot.plotId(),
                        cx,
                        cz,
                        plot.size(),
                        cells,
                        System.currentTimeMillis() + 30000);
        pending.put(id, preview);
        player.sendMessage(
                "시작 X "
                        + target.getX()
                        + " Z "
                        + target.getZ()
                        + " · 표시된 "
                        + cells.size()
                        + "칸 간척 후 "
                        + (left - cells.size())
                        + "칸 남음 · 확정 후 면적 반환 불가");
        player.sendMessage(
                Component.text("30초 안에 ", NamedTextColor.GRAY)
                        .append(
                                Component.text("[/부두 간척 확정]", NamedTextColor.GREEN)
                                        .clickEvent(
                                                ClickEvent.runCommand(
                                                        "/부두 간척 확정 " + preview.until())))
                        .append(
                                Component.text("  [취소]", NamedTextColor.YELLOW)
                                        .clickEvent(ClickEvent.runCommand("/부두 간척 취소"))));
        show(player, preview);
    }

    private void show(Player player, Preview preview) {
        if (!preview.equals(pending.get(player.getUniqueId()))) return;
        if (!player.isOnline()
                || !player.getWorld().getUID().equals(preview.world())
                || preview.until() <= System.currentTimeMillis()) {
            cancel(player);
            return;
        }
        var dust = new Particle.DustOptions(Color.fromRGB(0x52f0c1), 1.2f);
        for (var cell : preview.cells())
            player.spawnParticle(
                    Particle.DUST,
                    preview.cx() + cell.x() + 0.5,
                    water() + 1.15,
                    preview.cz() + cell.z() + 0.5,
                    1,
                    0,
                    0,
                    0,
                    0,
                    dust);
        var _ = kit.tasks().later(10, () -> show(player, preview));
    }
}

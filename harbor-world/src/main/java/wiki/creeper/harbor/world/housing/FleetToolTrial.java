package wiki.creeper.harbor.world.housing;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.VisitPolicy;

/** Exercises the actual listeners with the dock trial actor and an isolated fleet plot. */
final class FleetToolTrial {
    private FleetToolTrial() {}

    static void run(WorldKit kit, Block block, Player actor) {
        var member = actor.getUniqueId();
        var plot =
                new PlotInfo(
                        0,
                        UUID.randomUUID(),
                        "Trial fleet",
                        0,
                        0,
                        1,
                        "tropical",
                        VisitPolicy.MEMBERS,
                        0,
                        block.getWorld().getName(),
                        block.getX(),
                        block.getZ(),
                        block.getX(),
                        block.getZ(),
                        block.getX(),
                        block.getY() + 2,
                        block.getZ(),
                        0,
                        Set.of(member),
                        Set.of(member));
        var store = PlotStore.isolated(kit, plot);
        var state = store.stateAt(block.getLocation()).orElseThrow();
        var guard = new PlotProtection(kit, store);
        var instant = actor.getInventory().getItemInMainHand().clone();
        check(DockTool.mode(instant) == DockTool.Mode.INSTANT, "expected instant tool");
        var grant =
                Map.of(FleetRights.Permission.INSTANT, new FleetRights.Grant(true, Long.MAX_VALUE));
        var officer = new FleetRights.Member("Trial", 3, 0, Map.of());
        state.rights = Map.of(member, officer);
        check(!guard.builds.allowInstant(actor), "officer issued instant tool");
        check(!instantHit(guard, actor, block, instant), "imported instant tool");
        try {
            check(DockTool.issue(actor, DockTool.Mode.FAST), "switch tool");
            check(!instantHit(guard, actor, block, instant), "stale instant event");
        } finally {
            actor.getInventory().setItem(0, instant);
        }
        state.rights = Map.of(member, new FleetRights.Member("Trial", 1, 0, grant));
        check(!instantHit(guard, actor, block, instant), "instant alone removed foreign block");
        state.rights = Map.of(member, new FleetRights.Member("Trial", 3, 0, grant));
        check(
                guard.builds.allowInstant(actor) && instantHit(guard, actor, block, instant),
                "authorized officer");
        state.rights = Map.of(member, officer);
        var revoked = new BlockBreakEvent(block, actor);
        guard.onBreak(revoked);
        check(revoked.isCancelled(), "revoked before break");
        state.rights = Map.of();
        check(!instantHit(guard, actor, block, instant), "missing rights");
        state.rights = Map.of(member, new FleetRights.Member("Trial", 4, 0, Map.of()));
        check(instantHit(guard, actor, block, instant), "captain denied");
        kit.log()
                .info(
                        "Fleet tool trial PASS imported, switched, independent grants, revocation, reload, captain");
    }

    private static boolean instantHit(
            PlotProtection guard, Player actor, Block block, ItemStack tool) {
        var event = new BlockDamageEvent(actor, block, BlockFace.UP, tool, false);
        guard.onTool(event);
        check(event.isCancelled() != event.getInstaBreak(), "unexpected damage event");
        return event.getInstaBreak();
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}

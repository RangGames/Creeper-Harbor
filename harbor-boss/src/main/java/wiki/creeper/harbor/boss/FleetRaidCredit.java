package wiki.creeper.harbor.boss;

import org.bukkit.event.*;
import wiki.creeper.harbor.boss.api.event.BossEncounterEndEvent;
import wiki.creeper.harbor.core.api.FleetService;

/** Award credit on the encounter server, including instances without the Social module. */
public record FleetRaidCredit(FleetService fleets) implements Listener {
    @EventHandler(priority = EventPriority.MONITOR)
    public void clear(BossEncounterEndEvent event) {
        if (event.cleared()) event.participants().forEach(id -> fleets.earn(id, "토벌", 1));
    }
}

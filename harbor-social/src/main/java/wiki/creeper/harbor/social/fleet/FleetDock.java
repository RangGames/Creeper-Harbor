package wiki.creeper.harbor.social.fleet;

import java.sql.*;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.api.HousingService;
import wiki.creeper.harbor.world.api.VisitPolicy;

interface FleetDock {
    long write(
            Connection c, UUID owner, String name, int size, String policy, Map<UUID, Boolean> crew)
            throws SQLException;

    void refresh(long id);

    void visit(Player p, UUID owner);

    record Housing(HousingService service, HousingService.FleetWriter writer) implements FleetDock {
        static @Nullable FleetDock connect() {
            var service = Bukkit.getServicesManager().load(HousingService.class);
            return service == null ? null : new Housing(service, service.fleetWriter());
        }

        @Override
        public long write(
                Connection c,
                UUID owner,
                String name,
                int size,
                String policy,
                Map<UUID, Boolean> crew)
                throws SQLException {
            return writer.write(c, owner, name, size, VisitPolicy.valueOf(policy), crew);
        }

        @Override
        public void refresh(long id) {
            service.refreshFleet(id);
        }

        @Override
        public void visit(Player p, UUID owner) {
            var _ = service.visit(p, owner, false);
        }
    }
}

package wiki.creeper.harbor.world.housing;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.account.AccountLinkReader;
import wiki.creeper.harbor.core.gui.ChoiceMenu;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.VisitPolicy;
import wiki.creeper.harbor.world.api.event.PlotLikedEvent;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Plot settings commands (/부두 설정·방문자·입구·좋아요). Changes the visit policy, approved visitors and entry
 * point, and counts likes. Likes are once a day per visitor per plot, and likes from accounts
 * sharing the owner's IP (Common AccountLinkReader) are not counted (proposed). Main thread only.
 */
final class PlotActions {

    private final WorldKit kit;
    private final PlotStore store;
    private final PlotPresence presence;

    PlotActions(WorldKit kit, PlotStore store, PlotPresence presence) {
        this.kit = kit;
        this.store = store;
        this.presence = presence;
    }

    void settings(Player player) {
        Optional<PlotInfo> plot =
                Optional.ofNullable(store.ofOwner(player.getUniqueId())).map(s -> s.info);
        if (plot.isEmpty()) {
            kit.send(player, "world.housing.no_plot");
            return;
        }
        var msg = kit.api().messages();
        List<wiki.creeper.harbor.core.api.Dialogs.Choice> choices = new ArrayList<>();
        List<VisitPolicy> policies =
                List.of(VisitPolicy.PUBLIC, VisitPolicy.MEMBERS, VisitPolicy.PRIVATE);
        for (VisitPolicy p : policies) {
            choices.add(
                    new wiki.creeper.harbor.core.api.Dialogs.Choice(
                            msg.get("world.housing.policy." + p.key()),
                            msg.get("world.housing.policy_tip." + p.key())));
        }
        ChoiceMenu.show(
                kit.api(),
                ChoiceMenu.Theme.HOUSE,
                player,
                msg.get("world.housing.settings_title"),
                List.of(
                        msg.get(
                                "world.housing.settings_body",
                                Placeholder.unparsed(
                                        "policy",
                                        plain(
                                                "world.housing.policy."
                                                        + plot.get().visitPolicy().key())))),
                choices,
                index -> setPolicy(player, policies.get(index)));
    }

    private String plain(String key) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(kit.api().messages().get(key));
    }

    private void setPolicy(Player player, VisitPolicy policy) {
        PlotState s = store.ofOwner(player.getUniqueId());
        if (s == null) {
            return;
        }
        var _ =
                applyPolicy(s, policy)
                        .whenCompleteAsync(
                                (ignored, error) -> {
                                    if (error != null) failed(player, error);
                                    else if (player.isOnline())
                                        kit.send(
                                                player,
                                                "world.housing.policy_set",
                                                Placeholder.unparsed(
                                                        "policy",
                                                        plain(
                                                                "world.housing.policy."
                                                                        + policy.key())));
                                },
                                kit.tasks().main());
    }

    private void failed(Player player, Throwable error) {
        kit.log().warn("Dock settings were not saved", error);
        if (player.isOnline()) kit.send(player, "world.housing.failed");
    }

    CompletableFuture<Void> applyPolicy(PlotState s, VisitPolicy policy) {
        long plotId = s.info.plotId();
        return store.change(
                s,
                c -> {
                    HousingRepository.updatePolicy(c, plotId, policy);
                    return policy;
                },
                saved -> {
                    PlotInfo o = s.info;
                    s.info =
                            new PlotInfo(
                                    o.plotId(),
                                    o.owner(),
                                    o.ownerName(),
                                    o.gridX(),
                                    o.gridZ(),
                                    o.size(),
                                    o.theme(),
                                    saved,
                                    o.likes(),
                                    o.world(),
                                    o.minX(),
                                    o.minZ(),
                                    o.maxX(),
                                    o.maxZ(),
                                    o.spawnX(),
                                    o.spawnY(),
                                    o.spawnZ(),
                                    o.spawnYaw(),
                                    o.members(),
                                    o.builders());
                    presence.refresh(s);
                });
    }

    /** Serialize visitor edits with transfers and other owner settings. */
    CompletableFuture<Void> applyMember(PlotState s, UUID target, boolean add) {
        long plotId = s.info.plotId();
        return store.change(
                s,
                c -> {
                    HousingRepository.member(c, plotId, target, add);
                    return target;
                },
                saved -> memberChanged(s, saved, add));
    }

    private void memberChanged(PlotState s, UUID target, boolean add) {
        Set<UUID> members = new HashSet<>(s.info.members());
        if (add) {
            members.add(target);
        } else {
            members.remove(target);
        }
        PlotInfo o = s.info;
        s.info =
                new PlotInfo(
                        o.plotId(),
                        o.owner(),
                        o.ownerName(),
                        o.gridX(),
                        o.gridZ(),
                        o.size(),
                        o.theme(),
                        o.visitPolicy(),
                        o.likes(),
                        o.world(),
                        o.minX(),
                        o.minZ(),
                        o.maxX(),
                        o.maxZ(),
                        o.spawnX(),
                        o.spawnY(),
                        o.spawnZ(),
                        o.spawnYaw(),
                        members,
                        o.builders());
        presence.refresh(s);
    }

    /** /부두 방문자 추가·제거 &lt;name&gt; (add/remove visitor). */
    void member(Player player, String name, boolean add) {
        member(player, name, add, ignored -> {});
    }

    void member(Player player, String name, boolean add, Consumer<Boolean> finished) {
        PlotState s = store.ofOwner(player.getUniqueId());
        if (s == null) {
            kit.send(player, "world.housing.no_plot");
            return;
        }
        long plotId = s.info.plotId();
        var _ =
                store.change(
                                s,
                                c -> {
                                    var target = HousingRepository.uuidByName(c, name);
                                    if (target.isPresent())
                                        HousingRepository.member(c, plotId, target.get(), add);
                                    return target;
                                },
                                target -> {
                                    target.ifPresent(id -> memberChanged(s, id, add));
                                    if (!player.isOnline()) return;
                                    if (target.isEmpty()) {
                                        kit.send(
                                                player,
                                                "world.housing.not_found",
                                                Placeholder.unparsed("name", name));
                                        finished.accept(false);
                                        return;
                                    }
                                    kit.send(
                                            player,
                                            add
                                                    ? "world.housing.member_added"
                                                    : "world.housing.member_removed",
                                            Placeholder.unparsed("name", name));
                                    finished.accept(true);
                                })
                        .exceptionallyAsync(
                                error -> {
                                    failed(player, error);
                                    return null;
                                },
                                kit.tasks().main());
    }

    /** /부두 입구: sets the current position inside my plot as the entry point. */
    void setSpawn(Player player) {
        Location at = WorldKit.loc(player);
        Optional<PlotState> s = store.stateAt(at);
        if (s.isEmpty() || !s.get().info.owner().equals(player.getUniqueId())) {
            kit.send(player, "world.housing.not_own_plot");
            return;
        }
        PlotState state = s.get();
        // Save a centered landing so a player's hitbox cannot clip the next block over.
        at.setX(at.getBlockX() + 0.5);
        at.setY(at.getBlockY());
        at.setZ(at.getBlockZ() + 0.5);
        if (state.info.theme().equals("default") || !DockSafety.safe(at)) {
            kit.send(player, "world.housing.spawn_unsafe");
            return;
        }
        long id = state.info.plotId();
        double x = at.getX(), y = at.getY(), z = at.getZ();
        float yaw = at.getYaw();
        state.pendingEntries.add(at);
        var _ =
                store.change(
                                state,
                                c -> {
                                    HousingRepository.updateSpawn(c, id, x, y, z, yaw);
                                    return true;
                                },
                                ignored -> {
                                    PlotInfo o = state.info;
                                    state.info =
                                            new PlotInfo(
                                                    o.plotId(),
                                                    o.owner(),
                                                    o.ownerName(),
                                                    o.gridX(),
                                                    o.gridZ(),
                                                    o.size(),
                                                    o.theme(),
                                                    o.visitPolicy(),
                                                    o.likes(),
                                                    o.world(),
                                                    o.minX(),
                                                    o.minZ(),
                                                    o.maxX(),
                                                    o.maxZ(),
                                                    at.getX(),
                                                    at.getY(),
                                                    at.getZ(),
                                                    at.getYaw(),
                                                    o.members(),
                                                    o.builders());
                                    if (player.isOnline())
                                        kit.send(player, "world.housing.spawn_set");
                                })
                        .whenCompleteAsync(
                                (ignored, error) -> {
                                    state.pendingEntries.remove(at);
                                    if (error != null) failed(player, error);
                                },
                                kit.tasks().main());
    }

    /** /부두 좋아요: likes the other player's plot the player is standing in. */
    void like(Player player) {
        Optional<PlotState> s = store.stateAt(WorldKit.loc(player));
        if (s.isEmpty()) {
            kit.send(player, "world.housing.not_in_plot");
            return;
        }
        PlotInfo plot = s.get().info;
        UUID uuid = player.getUniqueId();
        if (plot.owner().equals(uuid)) {
            kit.send(player, "world.housing.like_self");
            return;
        }
        LocalDate day = kit.api().time().gameDay();
        var _ =
                kit.api()
                        .database()
                        .async(
                                c -> {
                                    if (AccountLinkReader.areLinked(c, plot.owner(), uuid)) {
                                        return -2;
                                    }
                                    return HousingRepository.like(c, plot.plotId(), uuid, day);
                                })
                        .thenAcceptAsync(
                                likes -> {
                                    if (likes == -2) {
                                        kit.send(player, "world.housing.like_linked");
                                        return;
                                    }
                                    if (likes < 0) {
                                        kit.send(player, "world.housing.like_already");
                                        return;
                                    }
                                    PlotInfo o = s.get().info;
                                    s.get().info =
                                            new PlotInfo(
                                                    o.plotId(),
                                                    o.owner(),
                                                    o.ownerName(),
                                                    o.gridX(),
                                                    o.gridZ(),
                                                    o.size(),
                                                    o.theme(),
                                                    o.visitPolicy(),
                                                    likes,
                                                    o.world(),
                                                    o.minX(),
                                                    o.minZ(),
                                                    o.maxX(),
                                                    o.maxZ(),
                                                    o.spawnX(),
                                                    o.spawnY(),
                                                    o.spawnZ(),
                                                    o.spawnYaw(),
                                                    o.members(),
                                                    o.builders());
                                    kit.send(
                                            player,
                                            "world.housing.liked",
                                            Placeholder.unparsed("name", o.ownerName()),
                                            Placeholder.unparsed("likes", String.valueOf(likes)));
                                    Bukkit.getPluginManager()
                                            .callEvent(
                                                    new PlotLikedEvent(
                                                            player, s.get().info, likes));
                                },
                                kit.tasks().main());
    }
}

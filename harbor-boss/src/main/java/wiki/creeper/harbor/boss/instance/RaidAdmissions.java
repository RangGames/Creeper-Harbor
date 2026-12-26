package wiki.creeper.harbor.boss.instance;

import static wiki.creeper.harbor.boss.instance.InstanceManager.REQUEST;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.content.BossBalance;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.instance.InstanceManager.EnterResult;
import wiki.creeper.harbor.boss.instance.InstanceManager.SlotOffer;
import wiki.creeper.harbor.boss.instance.InstanceManager.SlotRequest;
import wiki.creeper.harbor.boss.logic.UuidV7;
import wiki.creeper.harbor.boss.party.PartyManager;
import wiki.creeper.harbor.boss.party.PartyReady;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.BossId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.api.SeasonServices;

/** Validate the same party at the ready check, offer, saved handoff and on the destination. */
record RaidAdmissions(
        HarborApi api,
        EncounterManager encounters,
        PartyManager parties,
        PartyReady votes,
        RaidTransfer transfer,
        Map<String, Outgoing> outgoing,
        java.util.function.LongSupplier clockTick) {
    private record Outgoing(BossDef def, List<UUID> party, long deadline) {}

    RaidAdmissions(
            HarborApi api,
            EncounterManager encounters,
            PartyManager parties,
            PartyReady votes,
            RaidTransfer transfer,
            java.util.function.LongSupplier clock) {
        this(api, encounters, parties, votes, transfer, new HashMap<>(), clock);
    }

    private BossBalance bb() {
        return encounters.balance();
    }

    private void send(UUID id, String key) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) api.messages().send(p, key);
    }

    boolean awaiting(UUID player) {
        return outgoing.values().stream().anyMatch(request -> request.party().contains(player));
    }

    void second(long tick) {
        outgoing.entrySet()
                .removeIf(
                        e -> {
                            if (e.getValue().deadline <= tick) {
                                for (UUID u : e.getValue().party) {
                                    send(u, "boss.instance.no_slot");
                                }
                                return true;
                            }
                            return false;
                        });
    }

    EnterResult check(BossDef def, Collection<UUID> members) {
        if (!RaidGate.fits(def.party(), members)) return EnterResult.PARTY_SIZE;
        var clock = SeasonServices.clock();
        var gate =
                RaidGate.from(
                        bb().balance(),
                        clock.current().value(),
                        clock.week(),
                        api.time().gameDay());
        boolean hasRod = false;
        for (UUID u : members) {
            Player p = Bukkit.getPlayer(u);
            if (p == null || !p.isOnline()) return EnterResult.AWAY;
            if (p.isDead()) return EnterResult.BUSY;
            if (!p.hasPermission("harbor.boss")) return EnterResult.DENIED;
            hasRod |= wiki.creeper.harbor.boss.encounter.AnchorDuty.hasRod(p);
            var hp = api.players().get(u);
            if (hp.isEmpty() || api.players().frozen(u) || parties.busy(u)) {
                return EnterResult.BUSY;
            }
            if (def.id().id().path().equals("boss/trench_lord_raid")
                    && !gate.eligible(
                            hp.get().level(),
                            api.flags().hasPlayer(u, RaidGate.CHAPTER),
                            api.flags().hasPlayer(u, RaidGate.FINAL_QUEST))) {
                return EnterResult.LOCKED;
            }
        }
        if (!hasRod && wiki.creeper.harbor.boss.encounter.AnchorDuty.requiresRod(def))
            return EnterResult.NEED_ROD;
        return EnterResult.REQUESTED;
    }

    void deny(Collection<UUID> members, EnterResult reason) {
        for (UUID u : members) send(u, "boss.instance." + reason.name().toLowerCase(Locale.ROOT));
    }

    /** Party leader requests raid entry (/boss enter, NPC dialog action boss:enter). */
    public EnterResult requestEntry(Player leader, BossId bossId) {
        return requestEntry(leader, bossId, List.of());
    }

    private EnterResult requestEntry(Player leader, BossId bossId, List<UUID> approved) {
        if (api.infra().role() != ServerRole.MAIN) return EnterResult.AWAY;
        Optional<BossDef> def =
                encounters
                        .definition(bossId)
                        .filter(d -> d.arena().mode() == BossDef.ArenaMode.INSTANCE);
        if (def.isEmpty()) {
            return EnterResult.UNKNOWN_BOSS;
        }
        UUID uuid = leader.getUniqueId();
        if (!parties.isLeader(uuid)) {
            return EnterResult.NOT_LEADER;
        }
        List<UUID> party = List.copyOf(parties.ordered(uuid));
        if (!approved.isEmpty() && !party.equals(approved)) return EnterResult.AWAY;
        if (party.stream().anyMatch(encounters::transferring)) return EnterResult.PENDING;
        EnterResult result = check(def.get(), party);
        if (result != EnterResult.REQUESTED) return result;
        for (Outgoing o : outgoing.values()) {
            if (!java.util.Collections.disjoint(o.party, party)) return EnterResult.PENDING;
        }
        if (approved.isEmpty() && party.size() > 1) {
            boolean opened =
                    votes.ask(
                            party,
                            def.get().name(),
                            false,
                            () -> {
                                EnterResult r = requestEntry(leader, bossId, party);
                                if (r != EnterResult.REQUESTED) deny(party, r);
                            });
            return opened ? EnterResult.REQUESTED : EnterResult.PENDING;
        }
        String requestId = UuidV7.next().toString();
        outgoing.put(
                requestId,
                new Outgoing(
                        def.get(),
                        List.copyOf(party),
                        clockTick.getAsLong() + Math.max(1, bb().instanceReplyTicks() / 20)));
        api.bus()
                .publish(
                        REQUEST,
                        new SlotRequest(
                                requestId,
                                bossId.toString(),
                                List.copyOf(party),
                                uuid,
                                api.infra().serverId()));
        for (UUID u : party) {
            send(u, "boss.instance.searching");
        }
        return EnterResult.REQUESTED;
    }

    void onOffer(SlotOffer offer) {
        Outgoing o = outgoing.remove(offer.requestId());
        if (o == null) return;
        UUID leader = o.party.getFirst();
        var current = parties.ordered(leader);
        var result = check(o.def, current);
        if (!parties.isLeader(leader)
                || result != EnterResult.REQUESTED
                || !current.equals(o.party)) {
            deny(o.party, result == EnterResult.REQUESTED ? EnterResult.PARTY_SIZE : result);
            return;
        }
        transfer.move(
                o.party,
                offer,
                () ->
                        parties.isLeader(leader)
                                && parties.ordered(leader).equals(o.party)
                                && check(o.def, o.party) == EnterResult.REQUESTED);
    }
}

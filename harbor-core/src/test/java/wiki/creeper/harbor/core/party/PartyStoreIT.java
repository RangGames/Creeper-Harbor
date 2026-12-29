package wiki.creeper.harbor.core.party;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.core.party.PartyChange.Kind.*;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import wiki.creeper.harbor.common.redis.*;
import wiki.creeper.harbor.common.session.*;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.core.api.PartyService;
import wiki.creeper.harbor.core.api.PartyService.Result;
import wiki.creeper.harbor.core.api.PartyService.Role;

@Testcontainers(disabledWithoutDocker = true)
class PartyStoreIT {
    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                    .withExposedPorts(6379);

    static Redis redis;
    static SessionLocks locks;
    static PartyStore lobby, play, island, battle;
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();

    @BeforeAll
    static void connect() {
        redis =
                Redis.connect(
                        new RedisConfig(
                                "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379)));
        locks = new SessionLocks(redis);
        lobby = new PartyStore(redis.sync(), "lobby");
        play = new PartyStore(redis.sync(), "play");
        island = new PartyStore(redis.sync(), "island");
        battle = new PartyStore(redis.sync(), "instance");
    }

    @BeforeEach
    void sessions() {
        locks.claim(a, "lobby");
        locks.claim(b, "play");
        locks.claim(c, "island");
    }

    @AfterAll
    static void close() {
        redis.close();
    }

    static PartyChange command(PartyChange.Kind kind, UUID actor, UUID other, String token) {
        return new PartyChange(
                kind,
                actor,
                actor.toString().substring(0, 8),
                other,
                other.toString().substring(0, 8),
                Role.CAPTAIN,
                token);
    }

    static void ok(PartyStore store, PartyChange.Kind kind, UUID actor, UUID target) {
        assertEquals(Result.OK, store.change(command(kind, actor, target, ""), 60000).result());
    }

    static PartyChange accept(UUID actor, UUID leader) {
        return command(
                ACCEPT,
                actor,
                leader,
                Objects.requireNonNull(lobby.room(actor)).offers().get(actor).token());
    }

    @Test
    void simultaneousJoinsAcrossServersKeepEverySeat() throws Exception {
        List<UUID> members = new ArrayList<>(List.of(a));
        List<Callable<Result>> joins = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            UUID member = UUID.randomUUID();
            locks.claim(member, i % 2 == 0 ? "island" : "play");
            ok(lobby, INVITE, a, member);
            var join = accept(member, a);
            var backend = i % 2 == 0 ? island : play;
            joins.add(() -> backend.change(join, 60000).result());
            members.add(member);
        }
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = executor.invokeAll(joins);
            long accepted = 0;
            for (var f : results) if (f.get() == Result.OK) accepted++;
            assertEquals(9, accepted);
        }
        var team = lobby.chat(a);
        assertEquals(10, team.size());
        for (UUID id : members) {
            if (team.contains(id)) assertEquals(team, play.chat(id));
            else assertNull(play.room(id));
        }
        assertTrue(Objects.requireNonNull(lobby.room(a)).offers().isEmpty());
    }

    @Test
    void staleButtonCannotConsumeNewInviteOrLeakChat() {
        ok(lobby, INVITE, a, b);
        var old = accept(b, a);
        assertTrue(play.chat(b).isEmpty());
        assertEquals(Result.OK, play.change(command(DECLINE, b, a, old.token()), 60000).result());
        ok(island, INVITE, c, b);
        assertEquals(Result.NO_INVITE, play.change(old, 60000).result());
        assertEquals(Result.OK, play.change(accept(b, c), 60000).result());
        assertEquals(List.of(c, b), play.chat(b));
        assertEquals(List.of(a), lobby.chat(a));
        assertEquals(Result.NO_INVITE, play.change(old, 60000).result());
        ok(island, KICK, c, b);
        assertTrue(play.chat(b).isEmpty());
        assertTrue(lobby.chat(c).isEmpty());
    }

    @Test
    void transferChecksTokenOwnerBusySeatAndSnapshot() {
        ok(lobby, INVITE, a, b);
        var accept = accept(b, a);
        assertTrue(locks.beginHandoff(b, "play", "instance", "trial"));
        assertEquals("moving", play.change(accept, 60000).problem());
        assertEquals(ClaimResult.HANDOFF_CLAIMED, locks.claim(b, "instance"));
        assertEquals(Result.OK, battle.change(accept, 60000).result());
        redis.sync().set(PartyStore.BUSY + b, "instance");
        assertEquals(Result.BUSY, lobby.change(command(PROMOTE, a, b, ""), 60000).result());
        assertEquals(Result.BUSY, lobby.change(command(DISBAND, a, a, ""), 60000).result());
        redis.sync().del(PartyStore.BUSY + b);
        ok(lobby, ROLE, a, b);
        ok(lobby, PROMOTE, a, b);
        assertEquals(
                "moving",
                lobby.change(
                                command(
                                        DROP,
                                        b,
                                        b,
                                        Objects.requireNonNull(lobby.room(b)).id().toString()),
                                60000)
                        .problem());
        PartyManager restored = new PartyManager(id -> false);
        play.load().forEach(room -> room.apply(restored));
        assertEquals(Role.CAPTAIN, restored.roleOf(b).orElseThrow());
        assertEquals(List.of(b, a), restored.ordered(b));
        assertTrue(locks.release(b, "instance"));
        assertEquals(
                Result.NOT_IN_PARTY,
                lobby.change(command(DROP, b, b, UUID.randomUUID().toString()), 60000).result());
        var token = Objects.requireNonNull(lobby.room(b)).id().toString();
        assertEquals(Result.OK, lobby.change(command(DROP, b, b, token), 60000).result());
        assertTrue(play.chat(a).isEmpty());
    }

    @Test
    void oneInvitationWinsAndExpeditionNeverAcceptsSomeoneElsesInvite() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var x = executor.submit(() -> lobby.change(command(INVITE, a, b, ""), 60000).result());
            var y = executor.submit(() -> island.change(command(INVITE, c, b, ""), 60000).result());
            assertEquals(Set.of(Result.OK, Result.INVITE_PENDING), Set.of(x.get(), y.get()));
            UUID winner = x.get() == Result.OK ? a : c, other = winner.equals(a) ? c : a;
            assertEquals(
                    Result.INVITE_PENDING,
                    play.change(command(EXPEDITION, b, other, ""), 60000).result());
            assertNull(island.room(other));
            ok(play, EXPEDITION, b, winner);
            assertEquals(List.of(winner, b), lobby.chat(b));
        }
    }

    @Test
    void migrateOldPartyAndRemoveStaleSnapshots() {
        var party = new PartyManager(u -> false);
        party.create(a);
        var id = party.partyOf(a).orElseThrow().id();
        record Legacy(PartyManager.Shared party, long updatedAt) {}
        redis.sync()
                .hset(
                        PartyStore.ROOMS,
                        id.toString(),
                        Json.GSON.toJson(
                                new Legacy(
                                        party.shared(id).orElseThrow(),
                                        System.currentTimeMillis())));
        lobby.load();
        assertEquals(List.of(a), play.chat(a));
        ok(lobby, INVITE, a, b);
        assertTrue(locks.release(a, "lobby"));
        var room = Objects.requireNonNull(lobby.room(a));
        redis.sync()
                .hset(
                        PartyStore.ROOMS,
                        id.toString(),
                        Json.GSON.toJson(new PartyRoom(room.party(), 0, room.offers())));
        lobby.load();
        assertNull(lobby.room(a));
        assertNull(lobby.room(b));
    }

    @Test
    void localServerSwitchCannotShortenTheNextNetworkAbsence() {
        ok(lobby, INVITE, a, b);
        assertEquals(Result.OK, play.change(accept(b, a), 60000).result());
        var expiry = command(DROP, b, b, Objects.requireNonNull(lobby.room(b)).id().toString());
        assertTrue(locks.beginHandoff(b, "play", "instance", "transfer"));
        assertEquals(ClaimResult.HANDOFF_CLAIMED, locks.claim(b, "instance"));
        redis.sync().set(PartyStore.HOLD + b, "1", io.lettuce.core.SetArgs.Builder.px(60000));
        assertTrue(locks.release(b, "instance"));
        assertEquals("moving", lobby.change(expiry, 60000).problem());
        assertEquals(List.of(a, b), battle.chat(b));
        redis.sync().del(PartyStore.HOLD + b);
        assertEquals(Result.OK, lobby.change(expiry, 60000).result());
        assertTrue(battle.chat(b).isEmpty());
    }

    @Test
    void stalePresenceResponseCannotDropAReconnectingMember() {
        ok(lobby, INVITE, a, b);
        assertEquals(Result.OK, play.change(accept(b, a), 60000).result());
        var expiry = command(DROP, b, b, Objects.requireNonNull(lobby.room(b)).id().toString());
        assertTrue(locks.release(b, "play"));
        assertTrue(locks.inspect(b).isEmpty());
        locks.claim(b, "island");
        assertEquals("moving", play.change(expiry, 60000).problem());
        assertEquals(List.of(a, b), island.chat(b));
    }

    @Test
    void readOnlyCommandSeesRemoteChangesWithoutWaitingForNotifications() {
        ok(lobby, INVITE, a, b);
        PartyRoom old = Objects.requireNonNull(play.room(a));
        assertTrue(old.offers().containsKey(b));
        assertEquals(Result.OK, play.change(accept(b, a), 60000).result());
        PartyManager display = new PartyManager(id -> false);
        Objects.requireNonNull(island.room(a)).apply(display);
        assertEquals(List.of(a, b), display.membersOf(a));
        assertTrue(display.sent(a).isEmpty());
        ok(lobby, KICK, a, b);
        assertNull(play.room(b));
        assertEquals(List.of(a, b), display.membersOf(a));
    }

    @Test
    void brokenLegacySnapshotDoesNotDisableOtherParties() {
        String broken = UUID.randomUUID().toString();
        ok(lobby, INVITE, a, b);
        redis.sync().hset(PartyStore.ROOMS, broken, "{broken");
        try {
            List<String> skipped = new ArrayList<>();
            var rooms = play.load(skipped::add);
            assertTrue(skipped.contains(broken));
            assertTrue(rooms.stream().anyMatch(r -> r.players().contains(a)));
            assertEquals("{broken", redis.sync().hget(PartyStore.ROOMS, broken));
            assertEquals(Result.OK, play.change(accept(b, a), 60000).result());
            assertEquals(List.of(a, b), play.chat(b));
        } finally {
            redis.sync().hdel(PartyStore.ROOMS, broken);
        }
    }

    @Test
    void cancelReinviteOnSameTickDoesNotRecycleButtons() {
        var original = new PartyManager.Invite(a, b, 100L);
        var next = new PartyManager.Invite(a, b, 100L);
        assertNotEquals(original.token(), next.token());
        ok(lobby, INVITE, a, b);
        var old = accept(b, a);
        assertEquals(Result.OK, lobby.change(command(CANCEL, a, b, old.token()), 60000).result());
        ok(lobby, INVITE, a, b);
        assertEquals(Result.NO_INVITE, play.change(old, 60000).result());
        assertEquals(
                Result.NO_INVITE, lobby.change(command(CANCEL, a, b, old.token()), 60000).result());
        var current = Objects.requireNonNull(island.room(b)).offers().get(b);
        assertEquals(b.toString().substring(0, 8), current.guestName());
        assertEquals(Result.OK, play.change(accept(b, a), 60000).result());
    }

    @Test
    void subscribingBackendReceivesCommittedStateInOrder() throws Exception {
        var incoming = new LinkedBlockingQueue<PartyStore.Commit>();
        try (var peer =
                        Redis.connect(
                                new RedisConfig(
                                        "redis://"
                                                + REDIS.getHost()
                                                + ":"
                                                + REDIS.getMappedPort(6379)));
                var bus = new MessageBus(peer, "island")) {
            bus.subscribe(PartyStore.CHANGES, e -> incoming.add(e.payload()));
            var probe =
                    Json.GSON.toJson(new Envelope<>("probe", "play", java.time.Instant.now(), ""));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (redis.sync().publish(PartyStore.CHANGES.name(), probe) == 0L) {
                assertTrue(System.nanoTime() < deadline);
                Thread.sleep(10);
            }
            ok(lobby, INVITE, a, b);
            var accept = accept(b, a);
            assertEquals(Result.OK, play.change(accept, 60000).result());
            PartyManager remote = new PartyManager(u -> false);
            var first = Objects.requireNonNull(incoming.poll(5, TimeUnit.SECONDS));
            first.delta().apply(remote);
            assertEquals(
                    accept.token(),
                    remote.invitation(b, System.currentTimeMillis()).orElseThrow().token());
            var second = Objects.requireNonNull(incoming.poll(5, TimeUnit.SECONDS));
            second.delta().apply(remote);
            assertEquals(List.of(a, b), remote.ordered(b));
            first.delta().apply(remote);
            assertTrue(remote.inviter(b, System.currentTimeMillis()).isEmpty());
            assertEquals(List.of(a, b), remote.ordered(b));
        }
    }

    @Test
    void changingLeadersWithdrawsAllOutstandingTickets() {
        ok(lobby, INVITE, a, b);
        assertEquals(Result.OK, play.change(accept(b, a), 60000).result());
        ok(lobby, INVITE, a, c);
        var stale = accept(c, a);
        var result = lobby.change(command(PROMOTE, a, b, ""), 60000);
        assertEquals(Map.of(c, a), Objects.requireNonNull(result.commit()).withdrawn());
        assertNull(play.room(c));
        assertEquals(Result.NO_INVITE, island.change(stale, 60000).result());
        ok(play, INVITE, b, c);
        assertEquals(Result.OK, island.change(accept(c, b), 60000).result());
    }

    @Test
    void recruitmentAcrossServersHonorsReplacementsAndMoves() {
        var hosts = new DepartureStore(redis.sync(), "lobby");
        var guests = new DepartureStore(redis.sync(), "play");
        var post = DepartureStore.Entry.post(a, "A", "해상 보스", System.currentTimeMillis());
        assertEquals("ok", hosts.change(a, DepartureStore.Kind.POST, post));
        assertTrue(guests.list().contains(post));
        var old = post.apply(b, "B");
        var next = DepartureStore.Entry.post(a, "A", "낚시", System.currentTimeMillis());
        assertEquals("ok", hosts.change(a, DepartureStore.Kind.POST, next));
        assertEquals("stale", guests.change(b, DepartureStore.Kind.APPLY, old));
        assertEquals("stale", hosts.change(a, DepartureStore.Kind.CANCEL, post));
        var ticket = next.apply(b, "B");
        assertEquals("ok", guests.change(b, DepartureStore.Kind.APPLY, ticket));
        assertEquals("pending", guests.change(b, DepartureStore.Kind.APPLY, next.apply(b, "B")));
        assertEquals(
                "pending",
                guests.change(
                        b,
                        DepartureStore.Kind.POST,
                        DepartureStore.Entry.post(b, "B", "낚시", System.currentTimeMillis())));
        assertTrue(guests.list().contains(ticket));
        assertEquals("stale", hosts.change(a, DepartureStore.Kind.DECLINE, old));
        assertEquals(
                "stale_request",
                lobby.change(command(INVITE, a, b, old.token().toString()), 60000).problem());
        assertTrue(locks.beginHandoff(b, "play", "instance", "transfer"));
        assertTrue(hosts.list().contains(ticket));
        assertEquals("moving", guests.change(b, DepartureStore.Kind.CANCEL, ticket));
        assertEquals(ClaimResult.HANDOFF_CLAIMED, locks.claim(b, "instance"));
        assertEquals(
                Result.OK,
                lobby.change(command(INVITE, a, b, ticket.token().toString()), 60000).result());
        assertFalse(hosts.list().contains(ticket));
        assertEquals(Result.OK, battle.change(accept(b, a), 60000).result());
        assertEquals(List.of(a, b), lobby.chat(a));
        assertTrue(locks.release(a, "lobby"));
        assertFalse(guests.list().contains(next));
    }

    @Test
    void cancelledRecruitmentNeverCreatesALateInvite() {
        var hosts = new DepartureStore(redis.sync(), "lobby");
        var guests = new DepartureStore(redis.sync(), "play");
        var post = DepartureStore.Entry.post(a, "A", "갯벌", System.currentTimeMillis());
        var entry = post.apply(b, "B");
        var invite = command(INVITE, a, b, entry.token().toString());
        assertEquals("ok", hosts.change(a, DepartureStore.Kind.POST, post));
        assertEquals("ok", guests.change(b, DepartureStore.Kind.APPLY, entry));
        assertEquals("ok", guests.change(b, DepartureStore.Kind.CANCEL, entry));
        assertEquals("stale_request", lobby.change(invite, 60000).problem());
        assertNull(lobby.room(a));
        assertNull(lobby.room(b));
        assertEquals("cooldown", guests.change(b, DepartureStore.Kind.APPLY, post.apply(b, "B")));
        var others = new DepartureStore(redis.sync(), "island");
        var waiting = post.apply(c, "C");
        assertEquals("ok", others.change(c, DepartureStore.Kind.APPLY, waiting));
        assertEquals("ok", hosts.change(a, DepartureStore.Kind.CANCEL, post));
        assertFalse(guests.list().contains(waiting));
        assertEquals(
                "stale_request",
                lobby.change(command(INVITE, a, c, waiting.token().toString()), 60000).problem());
        assertNull(lobby.room(a));
    }

    @Test
    void recruitmentDoesNotExposeFullBusyOrExpiredGroups() {
        var hosts = new DepartureStore(redis.sync(), "lobby");
        var guests = new DepartureStore(redis.sync(), "play");
        // Use the same clock as the Lua expiry check, even when Docker runs in another VM.
        var clock = redis.sync().time();
        long now = Long.parseLong(clock.getFirst()) * 1000 + Long.parseLong(clock.getLast()) / 1000;
        var expired = DepartureStore.Entry.post(a, "A", "왕궁", now - DepartureStore.LIFETIME);
        assertEquals("host", hosts.change(a, DepartureStore.Kind.POST, expired));
        var open = DepartureStore.Entry.post(a, "A", "레이드", now);
        assertEquals("ok", hosts.change(a, DepartureStore.Kind.POST, open));
        var ticket = open.apply(b, "B");
        assertEquals("ok", guests.change(b, DepartureStore.Kind.APPLY, ticket));
        redis.sync().set(PartyStore.BUSY + a, "lobby");
        assertEquals(
                Result.BUSY,
                lobby.change(command(INVITE, a, b, ticket.token().toString()), 60000).result());
        assertFalse(guests.list().contains(open));
        assertFalse(guests.list().contains(ticket));
        redis.sync().del(PartyStore.BUSY + a);
        assertEquals("ok", hosts.change(a, DepartureStore.Kind.POST, open));
        for (int i = 1; i < PartyService.MAX_MEMBERS; i++) {
            UUID partner = UUID.randomUUID();
            locks.claim(partner, "island");
            ok(lobby, INVITE, a, partner);
            assertEquals(Result.OK, island.change(accept(partner, a), 60000).result());
        }
        assertFalse(guests.list().contains(open));
        assertEquals("host", hosts.change(a, DepartureStore.Kind.POST, open));
    }

    private PartySelection shown(UUID viewer) {
        PartyManager state = new PartyManager(id -> false);
        Optional.ofNullable(play.room(viewer)).ifPresent(room -> room.apply(state));
        return PartySelection.of(state, viewer);
    }

    @Test
    void anOpenMenuCannotDiscardAnIncomingInviteOrDisbandAReplacementParty() {
        var alone = shown(a);
        ok(play, INVITE, b, a);
        assertEquals("retry", lobby.change(command(CREATE, a, a, ""), 60000, alone).problem());
        assertEquals("retry", lobby.change(command(INVITE, a, c, ""), 60000, alone).problem());
        assertEquals(Result.OK, lobby.change(accept(a, b), 60000).result());
        var first = shown(b);
        var end = command(DISBAND, b, b, "");
        assertEquals(Result.OK, play.change(end, 60000, first).result());
        ok(play, INVITE, b, a);
        assertEquals(Result.OK, lobby.change(accept(a, b), 60000).result());
        assertEquals("retry", play.change(end, 60000, first).problem());
        assertEquals("retry", play.change(command(KICK, b, a, ""), 60000, first).problem());
        assertEquals(List.of(b, a), lobby.chat(a));
    }

    @Test
    void aMessageDraftNeverFollowsTheSenderIntoAnotherRoomOrAChangedAudience() {
        ok(play, INVITE, b, a);
        assertEquals(Result.OK, lobby.change(accept(a, b), 60000).result());
        var state = new PartyManager(id -> false);
        assertTrue(Objects.requireNonNull(play.room(a)).apply(state));
        var shown = state.partyOf(a).orElseThrow();
        assertEquals(List.of(b, a), lobby.chat(a, shown));
        ok(play, INVITE, b, c);
        assertEquals(Result.OK, island.change(accept(c, b), 60000).result());
        assertTrue(lobby.chat(a, shown).isEmpty());
        ok(play, DISBAND, b, b);
        ok(play, INVITE, b, a);
        assertEquals(Result.OK, lobby.change(accept(a, b), 60000).result());
        assertTrue(lobby.chat(a, shown).isEmpty());
        assertEquals(List.of(b, a), lobby.chat(a));
    }

    @Test
    void anotherBackendJoiningInvalidatesAnOpenManagementConfirmation() {
        ok(lobby, INVITE, a, b);
        assertEquals(Result.OK, play.change(accept(b, a), 60000).result());
        ok(lobby, INVITE, a, c);
        var before = shown(a);
        assertEquals(Result.OK, island.change(accept(c, a), 60000).result());
        var transfer = command(PROMOTE, a, b, "");
        assertEquals("retry", lobby.change(transfer, 60000, before).problem());
        assertEquals(Result.OK, lobby.change(transfer, 60000, shown(a)).result());
        assertEquals(b, Objects.requireNonNull(play.room(b)).party().leader());
    }
}

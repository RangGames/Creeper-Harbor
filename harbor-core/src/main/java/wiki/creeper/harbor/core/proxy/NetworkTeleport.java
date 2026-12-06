package wiki.creeper.harbor.core.proxy;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.FinePositionResolver;
import io.papermc.paper.math.FinePosition;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.common.redis.MessageBus;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.session.LockState;
import wiki.creeper.harbor.common.session.SessionLocks;
import wiki.creeper.harbor.core.admin.AdminLog;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.PlayerService;
import wiki.creeper.harbor.core.api.ProxyBridge;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Network-wide /tp and /tphere for staff (permission harbor.admin.tp, proposed). Replaces CMI's /tp
 * and /tphere, which cannot cross servers (and a proxy switch outside Harbor would skip the session
 * handoff and inventory save).
 *
 * <ul>
 *   <li>Where a player is comes from the session lock ({@code harbor:lock:<uuid>}: owner server or
 *       handoff destination).
 *   <li>Same server: plain teleport. Mover elsewhere: the target's server is told to teleport
 *       ({@code harbor:teleport}). Different servers: a pending order {@code
 *       harbor:tp:pending:<mover>} is stored, the mover is moved through {@link ProxyBridge} (the
 *       normal save and handoff), and the destination teleports on arrival.
 * </ul>
 *
 * <pre>
 * /tp &lt;player&gt;            go to a player (any server)
 * /tp &lt;player&gt; &lt;target&gt;   send a player to another (any servers)
 * /tp &lt;x y z&gt;             coordinates on this server (~ relative)
 * /tphere &lt;player&gt;        bring a player here
 * </pre>
 */
public final class NetworkTeleport implements Listener {

    public static final String PERM = "harbor.admin.tp";

    /** Teleport on the server where both are (proposed). */
    public record TeleportOrder(UUID player, UUID target) {}

    static final Channel<TeleportOrder> CHANNEL =
            new Channel<>("harbor:teleport", TeleportOrder.class);

    private static final String PENDING = "harbor:tp:pending:";
    private static final long PENDING_TTL_S = 60;

    /** Ticks after arrival before teleporting (lets inventory sync and join handlers settle). */
    private static final long ARRIVAL_DELAY = 10;

    private record Where(PlayerRef ref, @Nullable String server) {}

    private final String serverId;
    private final PlayerService players;
    private final ProxyBridge proxy;
    private final Redis redis;
    private final SessionLocks locks;
    private final MessageBus bus;
    private final MessageService messages;
    private final AdminLog adminLog;
    private final Tasks tasks;
    private final Logger log;

    public NetworkTeleport(
            String serverId,
            PlayerService players,
            ProxyBridge proxy,
            Redis redis,
            MessageBus bus,
            MessageService messages,
            AdminLog adminLog,
            Tasks tasks,
            Logger log) {
        this.serverId = serverId;
        this.players = players;
        this.proxy = proxy;
        this.redis = redis;
        this.locks = new SessionLocks(redis);
        this.bus = bus;
        this.messages = messages;
        this.adminLog = adminLog;
        this.tasks = tasks;
        this.log = log;
    }

    public void start() {
        bus.subscribe(
                CHANNEL,
                envelope -> {
                    TeleportOrder order = envelope.payload();
                    tasks.main().execute(() -> runOrder(order));
                });
    }

    // ------------------------------------------------------------------ Commands

    public void register(Commands commands) {
        commands.register(
                Commands.literal("tp")
                        .requires(src -> src.getSender().hasPermission(PERM))
                        .then(
                                Commands.argument("pos", ArgumentTypes.finePosition(true))
                                        .executes(this::toPosition))
                        .then(
                                name("player")
                                        .executes(this::goTo)
                                        .then(name("target").executes(this::send)))
                        .build(),
                "다른 서버에 있어도 플레이어에게 순간이동 (Harbor)",
                List.of());
        commands.register(
                Commands.literal("tphere")
                        .requires(src -> src.getSender().hasPermission(PERM))
                        .then(name("player").executes(this::bringHere))
                        .build(),
                "다른 서버에 있는 플레이어도 여기로 데려오기 (Harbor)",
                List.of());
    }

    private int goTo(CommandContext<CommandSourceStack> ctx) {
        Optional<Player> me = self(ctx);
        return me.isEmpty() ? 0 : start(ctx, me.get().getName(), arg(ctx, "player"));
    }

    private int send(CommandContext<CommandSourceStack> ctx) {
        return start(ctx, arg(ctx, "player"), arg(ctx, "target"));
    }

    private int bringHere(CommandContext<CommandSourceStack> ctx) {
        Optional<Player> me = self(ctx);
        return me.isEmpty() ? 0 : start(ctx, arg(ctx, "player"), me.get().getName());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> name(String key) {
        return Commands.argument(key, StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            String typed = b.getRemainingLowerCase();
                            for (Player p : Bukkit.getOnlinePlayers()) {
                                if (p.getName()
                                        .toLowerCase(java.util.Locale.ROOT)
                                        .startsWith(typed)) {
                                    b.suggest(p.getName());
                                }
                            }
                            return b.buildFuture();
                        });
    }

    private static String arg(CommandContext<CommandSourceStack> ctx, String key) {
        return StringArgumentType.getString(ctx, key);
    }

    private Optional<Player> self(CommandContext<CommandSourceStack> ctx) {
        if (ctx.getSource().getSender() instanceof Player p) {
            return Optional.of(p);
        }
        messages.send(ctx.getSource().getSender(), "teleport.player_only");
        return Optional.empty();
    }

    private int toPosition(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Optional<Player> me = self(ctx);
        if (me.isEmpty()) {
            return 0;
        }
        FinePosition pos =
                ctx.getArgument("pos", FinePositionResolver.class).resolve(ctx.getSource());
        Player p = me.get();
        Location here = java.util.Objects.requireNonNull(p.getLocation());
        p.teleport(
                new Location(
                        p.getWorld(), pos.x(), pos.y(), pos.z(), here.getYaw(), here.getPitch()),
                TeleportCause.COMMAND);
        return 1;
    }

    // ------------------------------------------------------------------ Moving

    private int start(CommandContext<CommandSourceStack> ctx, String moverName, String targetName) {
        CommandSender sender = ctx.getSource().getSender();
        if (moverName.equalsIgnoreCase(targetName)) {
            messages.send(sender, "teleport.same");
            return 0;
        }
        var _ =
                locate(moverName)
                        .thenCombine(locate(targetName), (m, t) -> new Where[] {m, t})
                        .thenAcceptAsync(
                                found -> {
                                    Where mover = found[0];
                                    Where target = found[1];
                                    if (mover == null || target == null) {
                                        messages.send(
                                                sender,
                                                "teleport.unknown_player",
                                                Placeholder.unparsed(
                                                        "player",
                                                        mover == null ? moverName : targetName));
                                        return;
                                    }
                                    move(sender, mover, target);
                                },
                                tasks.main())
                        .exceptionally(
                                e -> {
                                    log.warn("순간이동 위치 확인 실패: {}", String.valueOf(e));
                                    tasks.main()
                                            .execute(
                                                    () ->
                                                            messages.send(
                                                                    sender,
                                                                    "teleport.failed",
                                                                    Placeholder.unparsed(
                                                                            "reason", "lookup")));
                                    return null;
                                });
        return 1;
    }

    /** Main thread. */
    private void move(CommandSender sender, Where mover, Where target) {
        String moverServer = mover.server();
        String targetServer = target.server();
        if (moverServer == null || targetServer == null) {
            messages.send(
                    sender,
                    "teleport.offline",
                    Placeholder.unparsed(
                            "player", (moverServer == null ? mover : target).ref().name()));
            return;
        }
        UUID moverId = mover.ref().uuid();
        UUID targetId = target.ref().uuid();
        adminLog.record(
                sender,
                "teleport",
                moverId.toString(),
                "→ " + target.ref().name() + " @" + targetServer + " (from " + moverServer + ")");
        if (moverServer.equals(targetServer)) {
            if (moverServer.equals(serverId)) {
                runOrder(new TeleportOrder(moverId, targetId));
            } else {
                bus.publish(CHANNEL, new TeleportOrder(moverId, targetId));
            }
            done(sender, mover, target, targetServer);
            return;
        }
        var _ =
                tasks.supplyAsync(
                                () -> {
                                    redis.sync()
                                            .set(
                                                    PENDING + moverId,
                                                    targetId.toString(),
                                                    io.lettuce.core.SetArgs.Builder.ex(
                                                            PENDING_TTL_S));
                                    return Boolean.TRUE;
                                })
                        .thenCompose(ok -> proxy.requestMove(moverId, targetServer, "teleport"))
                        .thenAcceptAsync(
                                result -> {
                                    if (result.ok()) {
                                        done(sender, mover, target, targetServer);
                                    } else {
                                        messages.send(
                                                sender,
                                                "teleport.failed",
                                                Placeholder.unparsed("reason", result.reason()));
                                        var _ =
                                                tasks.async(
                                                        () -> redis.sync().del(PENDING + moverId));
                                    }
                                },
                                tasks.main())
                        .exceptionally(
                                e -> {
                                    log.warn("순간이동 서버 이동 실패: {}", String.valueOf(e));
                                    tasks.main()
                                            .execute(
                                                    () ->
                                                            messages.send(
                                                                    sender,
                                                                    "teleport.failed",
                                                                    Placeholder.unparsed(
                                                                            "reason", "error")));
                                    return null;
                                });
    }

    private void done(CommandSender sender, Where mover, Where target, String server) {
        messages.send(
                sender,
                "teleport.done",
                Placeholder.unparsed("player", mover.ref().name()),
                Placeholder.unparsed("target", target.ref().name()),
                Placeholder.unparsed("server", server));
    }

    /** Main thread: both should be on this server. */
    private void runOrder(TeleportOrder order) {
        Player mover = Bukkit.getPlayer(order.player());
        Player target = Bukkit.getPlayer(order.target());
        if (mover == null || target == null || players.frozen(order.player())) {
            return;
        }
        mover.teleport(
                java.util.Objects.requireNonNull(target.getLocation()), TeleportCause.COMMAND);
        messages.send(mover, "teleport.arrived", Placeholder.unparsed("target", target.getName()));
    }

    /** Arrival after a cross-server teleport: finish the pending order. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        var _ =
                tasks.supplyAsync(
                                () -> {
                                    String key = PENDING + uuid;
                                    String value = redis.sync().get(key);
                                    if (value != null) {
                                        redis.sync().del(key);
                                    }
                                    return Optional.ofNullable(value);
                                })
                        .thenAcceptAsync(
                                pending ->
                                        pending.ifPresent(
                                                target -> {
                                                    var _ =
                                                            tasks.later(
                                                                    ARRIVAL_DELAY,
                                                                    () ->
                                                                            runOrder(
                                                                                    new TeleportOrder(
                                                                                            uuid,
                                                                                            UUID
                                                                                                    .fromString(
                                                                                                            target))));
                                                }),
                                tasks.main());
    }

    // ------------------------------------------------------------------ Lookup

    /** Name → player and current server (null server = offline). Null if the name is unknown. */
    private CompletableFuture<@Nullable Where> locate(String name) {
        Player local = Bukkit.getPlayerExact(name);
        if (local != null) {
            return CompletableFuture.completedFuture(
                    new Where(new PlayerRef(local.getUniqueId(), local.getName()), serverId));
        }
        return players.find(name)
                .thenApplyAsync(
                        ref -> {
                            if (ref.isEmpty()) {
                                return null;
                            }
                            String server =
                                    locks.inspect(ref.get().uuid())
                                            .map(
                                                    state ->
                                                            switch (state) {
                                                                case LockState.Owned o ->
                                                                        o.server();
                                                                case LockState.Handoff h -> h.to();
                                                            })
                                            .filter(s -> !s.startsWith("admin-"))
                                            .orElse(null);
                            return new Where(ref.get(), server);
                        },
                        tasks.virtual());
    }
}

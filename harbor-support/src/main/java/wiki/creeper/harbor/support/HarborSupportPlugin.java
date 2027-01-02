package wiki.creeper.harbor.support;

import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.*;
import java.nio.file.*;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.*;
import java.util.function.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.*;

public final class HarborSupportPlugin extends HarborModule {
    private volatile @Nullable Links links;
    private @Nullable SupportApi server;
    private boolean closed;
    private final Map<String, String> messages = new HashMap<>();

    @Override
    public String moduleId() {
        return "support";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        saveDefaultConfig();
        var lines =
                YamlConfiguration.loadConfiguration(
                        Objects.requireNonNull(getTextResource("messages_ko.yml")));
        for (String k : lines.getKeys(false))
            messages.put(k, Objects.requireNonNull(lines.getString(k)));
        int port = getConfig().getInt("port", 40359);
        String guild = Objects.requireNonNull(getConfig().getString("guild-id", ""));
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> {
                            event.registrar()
                                    .register(
                                            Commands.literal("문의")
                                                    .requires(s -> s.getSender() instanceof Player)
                                                    .executes(
                                                            c -> {
                                                                c.getSource()
                                                                        .getSender()
                                                                        .sendMessage(msg("guide"));
                                                                return 1;
                                                            })
                                                    .build());
                            var cmd =
                                    Commands.literal("문의연동")
                                            .requires(s -> s.getSender() instanceof Player)
                                            .executes(
                                                    c ->
                                                            execute(
                                                                    ctx,
                                                                    (Player)
                                                                            c.getSource()
                                                                                    .getSender(),
                                                                    "start"));
                            for (String action : List.of("상태", "해제"))
                                cmd.then(
                                        Commands.literal(action)
                                                .executes(
                                                        c ->
                                                                execute(
                                                                        ctx,
                                                                        (Player)
                                                                                c.getSource()
                                                                                        .getSender(),
                                                                        action)));
                            event.registrar().register(cmd.build());
                        });
        var _ =
                ctx.tasks()
                        .async(
                                () -> {
                                    try {
                                        var dir =
                                                Path.of(
                                                        System.getProperty("user.home"),
                                                        ".config",
                                                        "harbor-support");
                                        var audit = Files.createDirectories(dir.resolve("audit"));
                                        SupportApi.prune(audit);
                                        var file = dir.resolve("bot.token");
                                        if (!Files.exists(file)) {
                                            var bytes = new byte[32];
                                            new SecureRandom().nextBytes(bytes);
                                            Files.writeString(
                                                    file,
                                                    HexFormat.of().formatHex(bytes),
                                                    StandardOpenOption.CREATE_NEW);
                                        }
                                        var state =
                                                new Links(
                                                        dir.resolve("links.json"),
                                                        Clock.systemUTC());
                                        String token = Files.readString(file).trim();
                                        synchronized (this) {
                                            if (closed) return;
                                            server =
                                                    new SupportApi(
                                                            state,
                                                            new Records(
                                                                    ctx.api(), ctx.tasks().main()),
                                                            token,
                                                            guild,
                                                            audit,
                                                            port,
                                                            ctx.tasks().virtual());
                                            links = state;
                                        }
                                        getSLF4JLogger()
                                                .info("문의 API 준비 완료 (loopback, port {})", port);
                                    } catch (Exception e) {
                                        getSLF4JLogger()
                                                .error(
                                                        "문의 API 시작 실패: {}",
                                                        e.getClass().getSimpleName());
                                    }
                                });
    }

    @Override
    protected synchronized void disable() {
        closed = true;
        links = null;
        var http = server;
        if (http != null) http.close();
    }

    private Component msg(String k) {
        return MiniMessage.miniMessage().deserialize(Objects.requireNonNull(messages.get(k)));
    }

    private <T> void background(ModuleContext ctx, Player p, Supplier<T> task, Consumer<T> then) {
        var _ =
                ctx.tasks()
                        .supplyAsync(task)
                        .whenCompleteAsync(
                                (value, error) -> {
                                    if (!p.isOnline()) return;
                                    if (error == null) then.accept(value);
                                    else
                                        p.sendMessage(
                                                msg(
                                                        error.getCause() instanceof Links.Failure f
                                                                ? (f.status == 429
                                                                        ? "limited"
                                                                        : "failed")
                                                                : "offline"));
                                },
                                ctx.tasks().main());
    }

    private int execute(ModuleContext ctx, Player p, String action) {
        var state = links;
        if (state == null) {
            p.sendMessage(msg("offline"));
            return 0;
        }
        var a = new Links.Account(p.getUniqueId(), p.getName());
        var dialogs = ctx.api().dialogs().afterRegistration();
        if (action.equals("start")) {
            dialogs.input(
                    p,
                    msg("title"),
                    List.of(msg("warning")),
                    msg("code"),
                    "",
                    10,
                    false,
                    msg("next"),
                    msg("cancel"),
                    code ->
                            background(
                                    ctx,
                                    p,
                                    () -> state.enter(a, code),
                                    pending -> {
                                        var c = pending.challenge();
                                        var identity =
                                                Component.text(
                                                        "@"
                                                                + c.username()
                                                                + "  ·  "
                                                                + c.owner().discord());
                                        dialogs.confirm(
                                                p,
                                                msg("title"),
                                                List.of(identity, msg("permission")),
                                                msg("approve"),
                                                msg("cancel"),
                                                yes -> {
                                                    if (p.isOnline())
                                                        background(
                                                                ctx,
                                                                p,
                                                                () -> {
                                                                    state.approve(pending, yes);
                                                                    return yes;
                                                                },
                                                                ok -> {
                                                                    if (ok)
                                                                        p.sendMessage(msg("done"));
                                                                });
                                                });
                                    }));
        } else {
            background(
                    ctx,
                    p,
                    () -> state.find(a.player()),
                    found -> {
                        if (found.isEmpty()) {
                            p.sendMessage(msg("not-linked"));
                            return;
                        }
                        var l = found.orElseThrow();
                        String discord = l.owner().discord();
                        var info =
                                msg("linked")
                                        .append(
                                                Component.text(
                                                        discord.substring(discord.length() - 4)));
                        if (action.equals("상태")) {
                            p.sendMessage(info);
                            return;
                        }
                        dialogs.confirm(
                                p,
                                msg("title"),
                                List.of(info, msg("question")),
                                msg("unlink"),
                                msg("cancel"),
                                yes -> {
                                    if (yes && p.isOnline())
                                        background(
                                                ctx,
                                                p,
                                                () -> {
                                                    try {
                                                        state.revoke(l.owner(), l.version());
                                                        return true;
                                                    } catch (IOException e) {
                                                        throw new UncheckedIOException(e);
                                                    }
                                                },
                                                ignored -> p.sendMessage(msg("removed")));
                                });
                    });
        }
        return 1;
    }
}

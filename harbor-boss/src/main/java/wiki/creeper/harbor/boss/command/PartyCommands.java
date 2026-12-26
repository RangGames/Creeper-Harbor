package wiki.creeper.harbor.boss.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.party.PartyActions;
import wiki.creeper.harbor.boss.party.PartyManager;
import wiki.creeper.harbor.boss.party.PartySync;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.PartyService;

/**
 * /party (/파티) create · invite · join · leave · kick · disband · role · promote (docs 20 10.5,
 * permission harbor.party).
 */
public final class PartyCommands {

    private final HarborApi api;
    private final PartyManager parties;
    private final PartyActions actions;
    private final PartySync sync;

    public PartyCommands(
            HarborApi api, PartyManager parties, PartyActions actions, PartySync sync) {
        this.api = api;
        this.parties = parties;
        this.actions = actions;
        this.sync = sync;
    }

    public void register(Commands commands) {
        LiteralArgumentBuilder<CommandSourceStack> root =
                Commands.literal("파티")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission("harbor.party"))
                        .executes(this::info)
                        .then(Commands.literal("만들기").executes(this::create))
                        .then(Commands.literal("초대").then(target().executes(this::invite)))
                        .then(
                                Commands.literal("수락")
                                        .executes(ctx -> join(ctx, false))
                                        .then(
                                                Commands.argument(
                                                                "invite", StringArgumentType.word())
                                                        .executes(ctx -> join(ctx, true))))
                        .then(Commands.literal("거절").executes(this::decline))
                        .then(Commands.literal("나가기").executes(this::leave))
                        .then(Commands.literal("추방").then(target().executes(this::kick)))
                        .then(Commands.literal("해산").executes(this::disband))
                        .then(Commands.literal("위임").then(target().executes(this::promote)))
                        .then(
                                Commands.literal("역할")
                                        .then(
                                                roleArg()
                                                        .executes(ctx -> role(ctx, false))
                                                        .then(
                                                                target().executes(
                                                                                ctx ->
                                                                                        role(
                                                                                                ctx,
                                                                                                true)))));
        commands.register(root.build(), "파티 (보스전)", List.of());
    }

    static RequiredArgumentBuilder<CommandSourceStack, String> roleArg() {
        return Commands.argument("role", StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            for (BossRole r : BossRole.values()) {
                                b.suggest(r.key());
                            }
                            return b.buildFuture();
                        });
    }

    static Optional<BossRole> role(CommandContext<CommandSourceStack> ctx) {
        return Keyed.fromKey(BossRole.class, StringArgumentType.getString(ctx, "role"));
    }

    /**
     * Target player name. Players can be on another server (parties are network-wide), so this is a
     * plain name suggested from this server's players and the executor's party members.
     */
    private RequiredArgumentBuilder<CommandSourceStack, String> target() {
        return Commands.argument("target", StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            String typed = b.getRemaining().toLowerCase(java.util.Locale.ROOT);
                            java.util.Set<String> names = new java.util.TreeSet<>();
                            for (Player online : Bukkit.getOnlinePlayers()) {
                                names.add(online.getName());
                            }
                            if (ctx.getSource().getExecutor() instanceof Player p) {
                                for (UUID u : parties.membersOf(p.getUniqueId())) {
                                    names.add(name(u));
                                }
                            }
                            for (String n : names) {
                                if (n.toLowerCase(java.util.Locale.ROOT).startsWith(typed)) {
                                    b.suggest(n);
                                }
                            }
                            return b.buildFuture();
                        });
    }

    private static String targetName(CommandContext<CommandSourceStack> ctx) {
        return StringArgumentType.getString(ctx, "target");
    }

    /**
     * A member of the executor's party by name (they may be on another server), or a player on this
     * server.
     */
    private Optional<UUID> member(Player p, String name) {
        for (UUID u : parties.membersOf(p.getUniqueId())) {
            if (name(u).equalsIgnoreCase(name)) {
                return Optional.of(u);
            }
        }
        return PartySync.byName(name);
    }

    private int notFound(Player p, String name) {
        api.messages().send(p, "boss.party.not_found", Placeholder.unparsed("player", name));
        return 0;
    }

    private static Player self(CommandContext<CommandSourceStack> ctx) {
        return java.util.Objects.requireNonNull((Player) ctx.getSource().getExecutor());
    }

    private int done(Player p, PartyService.Result r, String okKey, String target) {
        if (r == PartyService.Result.OK) {
            api.messages().send(p, okKey, Placeholder.unparsed("player", target));
            return Command.SINGLE_SUCCESS;
        }
        api.messages().send(p, "boss.party.error." + r.name().toLowerCase(java.util.Locale.ROOT));
        return 0;
    }

    private int info(CommandContext<CommandSourceStack> ctx) {
        Player p = self(ctx);
        Optional<PartyService.Party> party = parties.partyOf(p.getUniqueId());
        if (party.isEmpty()) {
            var from = actions.pendingInvite(p.getUniqueId());
            if (from.isPresent())
                api.messages()
                        .send(
                                p,
                                "boss.party.invited",
                                Placeholder.unparsed("player", name(from.get())));
            else api.messages().send(p, "boss.party.none");
            return Command.SINGLE_SUCCESS;
        }
        api.messages()
                .send(
                        p,
                        "boss.party.header",
                        Placeholder.unparsed("count", String.valueOf(party.get().members().size())),
                        Placeholder.unparsed("max", String.valueOf(PartyService.MAX_MEMBERS)));
        for (UUID u : parties.ordered(p.getUniqueId())) {
            String role = parties.roleOf(u).map(BossRole::key).orElse("none");
            api.messages()
                    .send(
                            p,
                            "boss.party.line",
                            Placeholder.unparsed("player", name(u)),
                            Placeholder.component("role", api.messages().get("boss.role." + role)),
                            Placeholder.unparsed(
                                    "leader", u.equals(party.get().leader()) ? "★" : ""),
                            Placeholder.component(
                                    "online",
                                    Bukkit.getPlayer(u) != null
                                            ? net.kyori.adventure.text.Component.empty()
                                            : api.messages().get("boss.party.offline")));
        }
        return Command.SINGLE_SUCCESS;
    }

    private static String name(UUID u) {
        return PartyActions.name(u);
    }

    private int create(CommandContext<CommandSourceStack> ctx) {
        Player p = self(ctx);
        return done(p, actions.create(p.getUniqueId()), "boss.party.created", p.getName());
    }

    private int invite(CommandContext<CommandSourceStack> ctx) {
        Player p = self(ctx);
        String name = targetName(ctx);
        // The target may be on another server: look them up off the main thread
        var _ =
                sync.findOnline(name)
                        .thenAccept(
                                found -> {
                                    if (!p.isOnline()) {
                                        return;
                                    }
                                    if (found.isEmpty()) {
                                        notFound(p, name);
                                        return;
                                    }
                                    UUID t = found.get();
                                    var _ =
                                            sync.contact(p.getUniqueId(), t)
                                                    .thenAccept(
                                                            ok -> {
                                                                if (!p.isOnline()) return;
                                                                if (!ok) {
                                                                    api.messages()
                                                                            .send(
                                                                                    p,
                                                                                    "boss.party.contact_denied");
                                                                    return;
                                                                }
                                                                done(
                                                                        p,
                                                                        actions.invite(
                                                                                p.getUniqueId(), t),
                                                                        "boss.party.invite_sent",
                                                                        name(t));
                                                            });
                                });
        return Command.SINGLE_SUCCESS;
    }

    private int join(CommandContext<CommandSourceStack> ctx, boolean fromButton) {
        Player p = self(ctx);
        UUID id = p.getUniqueId();
        var invite = parties.invitation(id, System.currentTimeMillis());
        if (invite.isEmpty()
                || (fromButton
                        && !invite.get()
                                .token()
                                .equals(StringArgumentType.getString(ctx, "invite")))) {
            return done(p, PartyService.Result.NO_INVITE, "", "");
        }
        UUID leader = invite.get().from();
        var _ =
                sync.contact(id, leader)
                        .thenAccept(
                                ok -> {
                                    if (!p.isOnline() || api.players().frozen(id)) return;
                                    // A late lookup must never accept or revoke a newer invite.
                                    if (!parties.invitation(id, System.currentTimeMillis())
                                            .equals(invite)) {
                                        api.messages().send(p, "boss.party.error.no_invite");
                                        return;
                                    }
                                    if (!ok) {
                                        sync.decline(id, leader);
                                        api.messages().send(p, "boss.party.contact_denied");
                                        return;
                                    }
                                    done(p, actions.accept(id), "boss.party.joined", name(leader));
                                });
        return Command.SINGLE_SUCCESS;
    }

    private int decline(CommandContext<CommandSourceStack> ctx) {
        Player p = self(ctx);
        UUID id = p.getUniqueId();
        var from = actions.pendingInvite(id);
        if (from.isEmpty()) return done(p, PartyService.Result.NO_INVITE, "", "");
        sync.decline(id, from.get());
        api.messages()
                .send(p, "boss.party.declined", Placeholder.unparsed("player", name(from.get())));
        return Command.SINGLE_SUCCESS;
    }

    private int leave(CommandContext<CommandSourceStack> ctx) {
        Player p = self(ctx);
        return done(p, actions.leave(p.getUniqueId()), "boss.party.left", p.getName());
    }

    private int kick(CommandContext<CommandSourceStack> ctx) {
        Player p = self(ctx);
        Optional<UUID> t = member(p, targetName(ctx));
        if (t.isEmpty()) {
            return notFound(p, targetName(ctx));
        }
        PartyService.Result r = actions.kick(p.getUniqueId(), t.get());
        return done(p, r, "boss.party.kicked", name(t.get()));
    }

    private int disband(CommandContext<CommandSourceStack> ctx) {
        Player p = self(ctx);
        return done(p, actions.disband(p.getUniqueId()), "boss.party.disbanded", p.getName());
    }

    private int promote(CommandContext<CommandSourceStack> ctx) {
        Player p = self(ctx);
        Optional<UUID> t = member(p, targetName(ctx));
        if (t.isEmpty()) {
            return notFound(p, targetName(ctx));
        }
        return done(
                p, actions.promote(p.getUniqueId(), t.get()), "boss.party.promoted", name(t.get()));
    }

    private int role(CommandContext<CommandSourceStack> ctx, boolean other) {
        Player p = self(ctx);
        Optional<BossRole> role = role(ctx);
        if (role.isEmpty()) {
            api.messages().send(p, "boss.role.unknown");
            return 0;
        }
        Optional<UUID> found = other ? member(p, targetName(ctx)) : Optional.of(p.getUniqueId());
        if (found.isEmpty()) {
            return notFound(p, targetName(ctx));
        }
        UUID t = found.get();
        PartyService.Result r = actions.setRole(p.getUniqueId(), t, role.get().partyRole());
        if (r == PartyService.Result.OK) {
            api.messages()
                    .send(
                            p,
                            "boss.party.role_set",
                            Placeholder.unparsed("player", name(t)),
                            Placeholder.component(
                                    "role", api.messages().get("boss.role." + role.get().key())));
            return Command.SINGLE_SUCCESS;
        }
        return done(p, r, "boss.party.role_set", name(t));
    }
}

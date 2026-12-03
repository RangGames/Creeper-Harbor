package wiki.creeper.harbor.npc.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.npc.api.NpcRole;
import wiki.creeper.harbor.npc.content.DialogDef;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.editor.NpcSelection;
import wiki.creeper.harbor.npc.editor.NpcStore;
import wiki.creeper.harbor.npc.entity.NpcManager;

/**
 * Citizens-style in-game NPC placement under /harbor npc (proposed): create · select · move · turn
 * · rename · skin · pose · set/unset fields · copy · remove. Every change is written to the content
 * file and applied by reloading the npc type (see {@link NpcStore}), so it survives restarts.
 * Requires {@value NpcSelection#PERMISSION}. Edits target the selected NPC (select, Shift +
 * left-click, or create/copy).
 */
final class NpcEditCommands {

    /** Records an admin action (admin_log). */
    interface AdminLog {
        void log(CommandSender sender, String action, String target, String detail);
    }

    /** How far select looks for an NPC (blocks, proposed value). */
    private static final int SELECT_RANGE = 8;

    /** Optional fields that unset can remove. */
    private static final List<String> UNSETTABLE =
            List.of(
                    "title",
                    "skin",
                    "pose",
                    "dialog",
                    "dialog_style",
                    "shop",
                    "spawn_flag",
                    "hide_flag",
                    "look_radius",
                    "interact_radius");

    private final HarborApi api;
    private final NpcManager npcs;
    private final Worlds worlds;
    private final NpcStore store;
    private final NpcSelection selection;
    private final Supplier<RequiredArgumentBuilder<CommandSourceStack, Key>> npcArg;
    private final AdminLog adminLog;

    NpcEditCommands(
            HarborApi api,
            NpcManager npcs,
            Worlds worlds,
            NpcStore store,
            NpcSelection selection,
            Supplier<RequiredArgumentBuilder<CommandSourceStack, Key>> npcArg,
            AdminLog adminLog) {
        this.api = api;
        this.npcs = npcs;
        this.worlds = worlds;
        this.store = store;
        this.selection = selection;
        this.npcArg = npcArg;
        this.adminLog = adminLog;
    }

    /** Subcommands to attach under /harbor npc. */
    List<LiteralArgumentBuilder<CommandSourceStack>> build() {
        LiteralArgumentBuilder<CommandSourceStack> set = edit("set");
        setFields().forEach(set::then);
        return List.of(
                edit("create")
                        .then(
                                Commands.argument("id", ArgumentTypes.key())
                                        .executes(ctx -> create(ctx, null))
                                        .then(
                                                Commands.argument(
                                                                "name",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                ctx ->
                                                                        create(
                                                                                ctx,
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "name"))))),
                edit("select")
                        .executes(this::selectLooking)
                        .then(npcArg.get().executes(this::selectNamed)),
                edit("info").executes(this::info),
                edit("movehere")
                        .executes(ctx -> moveHere(ctx, false))
                        .then(Commands.literal("center").executes(ctx -> moveHere(ctx, true))),
                edit("turn")
                        .executes(ctx -> turn(ctx, null))
                        .then(
                                Commands.argument("yaw", FloatArgumentType.floatArg(-360, 360))
                                        .executes(
                                                ctx ->
                                                        turn(
                                                                ctx,
                                                                FloatArgumentType.getFloat(
                                                                        ctx, "yaw")))),
                edit("name").then(greedy("value").executes(ctx -> setText(ctx, "name"))),
                edit("title").then(greedy("value").executes(ctx -> setText(ctx, "title"))),
                edit("skin").then(greedy("value").executes(ctx -> setText(ctx, "skin"))),
                edit("pose").then(poseArg().executes(ctx -> setText(ctx, "pose"))),
                set,
                edit("unset")
                        .then(
                                Commands.argument("field", StringArgumentType.word())
                                        .suggests(
                                                (ctx, b) -> {
                                                    UNSETTABLE.forEach(b::suggest);
                                                    return b.buildFuture();
                                                })
                                        .executes(this::unset)),
                edit("copy")
                        .then(Commands.argument("id", ArgumentTypes.key()).executes(this::copy)),
                edit("remove").then(npcArg.get().executes(this::remove)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> edit(String name) {
        return Commands.literal(name)
                .requires(src -> src.getSender().hasPermission(NpcSelection.PERMISSION));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> greedy(String name) {
        return Commands.argument(name, StringArgumentType.greedyString());
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> poseArg() {
        return Commands.argument("value", StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            Mannequin.validPoses()
                                    .forEach(p -> b.suggest(p.name().toLowerCase(Locale.ROOT)));
                            return b.buildFuture();
                        });
    }

    /** set role|dialog|dialog_style|shop|spawn_flag|hide_flag|look_radius|interact_radius. */
    private List<LiteralArgumentBuilder<CommandSourceStack>> setFields() {
        return List.of(
                Commands.literal("role")
                        .then(
                                Commands.argument("value", StringArgumentType.word())
                                        .suggests(
                                                (ctx, b) -> {
                                                    for (NpcRole r : NpcRole.values()) {
                                                        b.suggest(r.key());
                                                    }
                                                    return b.buildFuture();
                                                })
                                        .executes(ctx -> setText(ctx, "role"))),
                Commands.literal("dialog")
                        .then(idArg(DialogDef.TYPE.name()).executes(ctx -> setId(ctx, "dialog"))),
                Commands.literal("dialog_style")
                        .then(
                                Commands.argument("value", StringArgumentType.word())
                                        .suggests(
                                                (ctx, b) -> {
                                                    for (DialogStyle s : DialogStyle.values()) {
                                                        b.suggest(s.key());
                                                    }
                                                    return b.buildFuture();
                                                })
                                        .executes(ctx -> setText(ctx, "dialog_style"))),
                Commands.literal("shop").then(idArg("shop").executes(ctx -> setId(ctx, "shop"))),
                Commands.literal("spawn_flag")
                        .then(greedy("value").executes(ctx -> setText(ctx, "spawn_flag"))),
                Commands.literal("hide_flag")
                        .then(greedy("value").executes(ctx -> setText(ctx, "hide_flag"))),
                Commands.literal("look_radius")
                        .then(
                                Commands.argument("number", DoubleArgumentType.doubleArg(0, 64))
                                        .executes(ctx -> setNumber(ctx, "look_radius"))),
                Commands.literal("interact_radius")
                        .then(
                                Commands.argument("number", DoubleArgumentType.doubleArg(0, 64))
                                        .executes(ctx -> setNumber(ctx, "interact_radius"))));
    }

    private RequiredArgumentBuilder<CommandSourceStack, Key> idArg(String type) {
        return Commands.argument("value", ArgumentTypes.key())
                .suggests(
                        (ctx, b) -> {
                            api.content().snapshot().ids(type).forEach(id -> b.suggest(yamlId(id)));
                            return b.buildFuture();
                        });
    }

    // ------------------------------------------------------------------ selection

    private int selectLooking(CommandContext<CommandSourceStack> ctx) {
        Player player = player(ctx);
        if (player == null) {
            return 0;
        }
        Entity target = player.getTargetEntity(SELECT_RANGE);
        Optional<NpcId> id = target == null ? Optional.empty() : npcs.npcOf(target);
        if (id.isEmpty()) {
            id = npcs.nearest(player, SELECT_RANGE).map(i -> i.id());
        }
        if (id.isEmpty()) {
            api.messages().send(player, "npc.admin.edit.none_nearby");
            return 0;
        }
        select(player, id.get());
        return Command.SINGLE_SUCCESS;
    }

    private int selectNamed(CommandContext<CommandSourceStack> ctx) {
        Optional<NpcId> id = NpcAdminCommands.npc(ctx).filter(i -> npcs.def(i).isPresent());
        if (id.isEmpty()) {
            api.messages().send(ctx.getSource().getSender(), "npc.admin.unknown_npc");
            return 0;
        }
        select(ctx.getSource().getSender(), id.get());
        return Command.SINGLE_SUCCESS;
    }

    /** Selects and tells the admin (also used by Shift + left-click). */
    void select(CommandSender sender, NpcId id) {
        selection.select(sender, id);
        api.messages()
                .send(
                        sender,
                        "npc.admin.edit.selected",
                        Placeholder.unparsed("id", id.toString()),
                        Placeholder.parsed("name", npcs.def(id).map(NpcDef::name).orElse("")));
    }

    private Optional<NpcId> selected(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<NpcId> id = selection.get(sender).filter(i -> npcs.def(i).isPresent());
        if (id.isEmpty()) {
            api.messages().send(sender, "npc.admin.edit.no_selection");
        }
        return id;
    }

    private int info(CommandContext<CommandSourceStack> ctx) {
        Optional<NpcDef> def = selected(ctx).flatMap(npcs::def);
        if (def.isEmpty()) {
            return 0;
        }
        NpcEditInfo.send(api, npcs, ctx.getSource().getSender(), def.get());
        return Command.SINGLE_SUCCESS;
    }

    // ------------------------------------------------------------------ create · copy · remove

    private int create(CommandContext<CommandSourceStack> ctx, @Nullable String name) {
        Player player = player(ctx);
        if (player == null) {
            return 0;
        }
        Optional<NpcId> id = newId(ctx);
        if (id.isEmpty()) {
            return 0;
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", yamlId(id.get().id()));
        entry.put("name", name == null ? id.get().id().name() : name);
        putServer(entry);
        entry.put("location", spot(Worlds.loc(player), false));
        String raw = id.get().toString();
        var _ =
                store.create(raw, entry)
                        .thenAccept(
                                r -> {
                                    if (report(player, r, raw, "npc.admin.edit.created")) {
                                        selection.select(player, id.get());
                                        adminLog.log(player, "edit.create", raw, r.file());
                                    }
                                });
        return Command.SINGLE_SUCCESS;
    }

    private int copy(CommandContext<CommandSourceStack> ctx) {
        Player player = player(ctx);
        Optional<NpcId> from = selected(ctx);
        if (player == null || from.isEmpty()) {
            return 0;
        }
        Optional<NpcId> to = newId(ctx);
        if (to.isEmpty()) {
            return 0;
        }
        Map<String, Object> location = spot(Worlds.loc(player), false);
        String newId = yamlId(to.get().id());
        String raw = to.get().toString();
        var _ =
                store.copy(
                                from.get().toString(),
                                raw,
                                entry -> {
                                    entry.put("id", newId);
                                    putServer(entry);
                                    if (entry.containsKey("location")) {
                                        entry.put("location", location);
                                    }
                                    return entry;
                                })
                        .thenAccept(
                                r -> {
                                    if (report(player, r, raw, "npc.admin.edit.created")) {
                                        selection.select(player, to.get());
                                        adminLog.log(
                                                player,
                                                "edit.copy",
                                                raw,
                                                from.get() + " " + r.file());
                                    }
                                });
        return Command.SINGLE_SUCCESS;
    }

    private int remove(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<NpcId> id = NpcAdminCommands.npc(ctx);
        if (id.isEmpty()) {
            api.messages().send(sender, "npc.admin.unknown_npc");
            return 0;
        }
        String raw = id.get().toString();
        var _ =
                store.remove(raw)
                        .thenAccept(
                                r -> {
                                    if (report(sender, r, raw, "npc.admin.edit.removed")) {
                                        selection.forget(id.get());
                                        adminLog.log(sender, "edit.remove", raw, r.file());
                                    }
                                });
        return Command.SINGLE_SUCCESS;
    }

    /** The new NPC ID argument ("x" becomes npc/x). */
    private Optional<NpcId> newId(CommandContext<CommandSourceStack> ctx) {
        Optional<HarborId> raw = NpcAdminCommands.harborId(ctx, "id");
        Optional<NpcId> id =
                raw.flatMap(
                                h ->
                                        HarborId.tryParse(
                                                h.namespace()
                                                        + ":"
                                                        + (h.hasPrefix(NpcId.PREFIX)
                                                                ? h.path()
                                                                : NpcId.PREFIX + h.path())))
                        .map(NpcId::new);
        if (id.isEmpty()) {
            api.messages()
                    .send(
                            ctx.getSource().getSender(),
                            "npc.admin.edit.bad_id",
                            Placeholder.unparsed("id", raw.map(HarborId::toString).orElse("?")));
        }
        return id;
    }

    // ------------------------------------------------------------------ field edits

    private int moveHere(CommandContext<CommandSourceStack> ctx, boolean center) {
        Player player = player(ctx);
        Optional<NpcId> id = selected(ctx);
        if (player == null || id.isEmpty()) {
            return 0;
        }
        Map<String, Object> location = spot(Worlds.loc(player), center);
        return change(
                ctx,
                id.get(),
                "movehere",
                String.valueOf(location),
                entry -> {
                    requireLocation(entry);
                    entry.put("location", location);
                    return entry;
                },
                () -> npcs.release(id.get()));
    }

    private int turn(CommandContext<CommandSourceStack> ctx, @Nullable Float yaw) {
        Optional<NpcId> id = selected(ctx);
        if (id.isEmpty()) {
            return 0;
        }
        float value;
        if (yaw != null) {
            value = yaw;
        } else {
            Player player = player(ctx);
            Optional<Location> at = npcs.location(id.get());
            if (player == null || at.isEmpty()) {
                return 0;
            }
            // face the admin: yaw of the vector from the NPC to the player
            Location me = Worlds.loc(player);
            double dx = me.getX() - at.get().getX();
            double dz = me.getZ() - at.get().getZ();
            value = (float) Math.toDegrees(Math.atan2(-dx, dz));
        }
        double normalized = round(((value % 360) + 360) % 360, 10);
        return change(
                ctx,
                id.get(),
                "turn",
                String.valueOf(normalized),
                entry -> {
                    Map<String, Object> location = requireLocation(entry);
                    location.put("yaw", normalized);
                    entry.put("location", location);
                    return entry;
                },
                () -> {});
    }

    private int setText(CommandContext<CommandSourceStack> ctx, String field) {
        String value = StringArgumentType.getString(ctx, "value").strip();
        return set(ctx, field, value);
    }

    private int setId(CommandContext<CommandSourceStack> ctx, String field) {
        Optional<HarborId> id = NpcAdminCommands.harborId(ctx, "value");
        if (id.isEmpty()) {
            return 0;
        }
        return set(ctx, field, yamlId(id.get()));
    }

    private int setNumber(CommandContext<CommandSourceStack> ctx, String field) {
        return set(ctx, field, DoubleArgumentType.getDouble(ctx, "number"));
    }

    private int set(CommandContext<CommandSourceStack> ctx, String field, Object value) {
        Optional<NpcId> id = selected(ctx);
        if (id.isEmpty()) {
            return 0;
        }
        return change(
                ctx,
                id.get(),
                "set." + field,
                String.valueOf(value),
                entry -> {
                    entry.put(field, value);
                    return entry;
                },
                () -> {});
    }

    private int unset(CommandContext<CommandSourceStack> ctx) {
        String field = StringArgumentType.getString(ctx, "field");
        Optional<NpcId> id = selected(ctx);
        if (id.isEmpty()) {
            return 0;
        }
        if (!UNSETTABLE.contains(field)) {
            api.messages()
                    .send(
                            ctx.getSource().getSender(),
                            "npc.admin.edit.bad_field",
                            Placeholder.unparsed("field", field),
                            Placeholder.unparsed("fields", String.join(", ", UNSETTABLE)));
            return 0;
        }
        return change(
                ctx,
                id.get(),
                "unset." + field,
                "",
                entry -> {
                    entry.remove(field);
                    return entry;
                },
                () -> {});
    }

    /** Wanderers stand at schedule candidates and have no location to move. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> requireLocation(Map<String, Object> entry) {
        if (!(entry.get("location") instanceof Map<?, ?> location)) {
            throw new NpcStore.Refused("npc.admin.edit.no_location");
        }
        return new LinkedHashMap<>((Map<String, Object>) location);
    }

    /**
     * Saves a change to the entry and reports the result.
     *
     * @param after runs on the main thread after a successful save
     */
    private int change(
            CommandContext<CommandSourceStack> ctx,
            NpcId id,
            String action,
            String detail,
            UnaryOperator<Map<String, Object>> edit,
            Runnable after) {
        CommandSender sender = ctx.getSource().getSender();
        String raw = id.toString();
        var _ =
                store.edit(raw, edit)
                        .thenAccept(
                                r -> {
                                    if (report(sender, r, raw, "npc.admin.edit.saved")) {
                                        after.run();
                                        adminLog.log(sender, "edit." + action, raw, detail);
                                    }
                                });
        return Command.SINGLE_SUCCESS;
    }

    /** Sends the save result. True when saved. */
    private boolean report(CommandSender sender, NpcStore.Outcome r, String id, String okKey) {
        var idTag = Placeholder.unparsed("id", id);
        switch (r.status()) {
            case OK ->
                    api.messages()
                            .send(sender, okKey, idTag, Placeholder.unparsed("file", r.file()));
            case NOT_FOUND -> api.messages().send(sender, "npc.admin.edit.not_found", idTag);
            case EXISTS -> api.messages().send(sender, "npc.admin.edit.exists", idTag);
            case REFUSED -> api.messages().send(sender, r.detail());
            case INVALID -> {
                api.messages().send(sender, "npc.admin.edit.invalid", idTag);
                r.detail()
                        .lines()
                        .limit(8)
                        .forEach(
                                l ->
                                        api.messages()
                                                .send(
                                                        sender,
                                                        "npc.admin.edit.invalid_line",
                                                        Placeholder.unparsed("line", l)));
            }
        }
        return r.ok();
    }

    // ------------------------------------------------------------------ helpers

    /**
     * NPCs made here stand on this server: lobby writes server: lobby, main leaves the default.
     * Keeps the key order of an existing entry.
     */
    private void putServer(Map<String, Object> entry) {
        if (npcs.here() == ServerRole.LOBBY) {
            entry.put("server", ServerRole.LOBBY.key());
        } else {
            entry.remove("server");
        }
    }

    private static @Nullable Player player(CommandContext<CommandSourceStack> ctx) {
        if (ctx.getSource().getExecutor() instanceof Player p) {
            return p;
        }
        return null;
    }

    /** Content location map {world, x, y, z, yaw} from where the admin stands. */
    private Map<String, Object> spot(Location at, boolean center) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", worlds.id(at.getWorld()));
        m.put("x", center ? at.getBlockX() + 0.5 : round(at.getX(), 100));
        m.put("y", round(at.getY(), 100));
        m.put("z", center ? at.getBlockZ() + 0.5 : round(at.getZ(), 100));
        m.put("yaw", round(((at.getYaw() % 360) + 360) % 360, 10));
        return m;
    }

    static double round(double v, int scale) {
        return Math.round(v * scale) / (double) scale;
    }

    /** ID as written in content (without the default namespace). */
    private static String yamlId(HarborId id) {
        return id.namespace().equals(HarborId.DEFAULT_NAMESPACE) ? id.path() : id.toString();
    }
}

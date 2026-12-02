package wiki.creeper.harbor.shop.cosmetic;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.shop.ShopRuntime;

/**
 * Pet name and who may pet it (proposed). Both are permanent Core player flags, so they follow the
 * player across servers: {@link #NAME_FLAG} holds the name (plain text, shown above the pet),
 * {@link #PRIVATE_FLAG} means only the owner may pet it. The owner changes them with {@code /펫} or
 * by sneak + right clicking their pet (a Dialog menu that also has stay / follow). Main thread
 * only.
 */
public final class PetOptions {

    public static final String NAME_FLAG = "shop/pet_name";
    public static final String PRIVATE_FLAG = "shop/pet_private";

    private final ShopRuntime rt;
    private final PetManager pets;

    PetOptions(ShopRuntime rt, PetManager pets) {
        this.rt = rt;
        this.pets = pets;
    }

    private MessageService msg() {
        return rt.api().messages();
    }

    private FlagService flags() {
        return rt.api().flags();
    }

    /** The pet's name, or null. */
    public @Nullable String name(UUID owner) {
        return flags().playerValue(owner, NAME_FLAG).filter(n -> !n.isBlank()).orElse(null);
    }

    /** Whether players other than the owner may pet it (the default). */
    public boolean othersMayPet(UUID owner) {
        return !flags().hasPlayer(owner, PRIVATE_FLAG);
    }

    /** Trimmed name if valid (1..max characters, no line breaks, control characters or §). */
    private @Nullable String clean(String raw) {
        String name = raw.strip();
        int max = rt.settings().pet().nameMaxLength();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > max) {
            return null;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isISOControl(c) || c == '§') {
                return null;
            }
        }
        return name;
    }

    void setName(Player owner, String raw) {
        String name = clean(raw);
        if (name == null) {
            msg().send(
                            owner,
                            "shop.pet.name_invalid",
                            Placeholder.unparsed(
                                    "max", String.valueOf(rt.settings().pet().nameMaxLength())));
            return;
        }
        if (rt.bannedWords().blocks(name)) {
            msg().send(owner, "shop.pet.name_banned");
            return;
        }
        var _ = flags().setPlayer(owner.getUniqueId(), FlagService.Scope.PERM, NAME_FLAG, name);
        pets.refreshName(owner.getUniqueId());
        msg().send(owner, "shop.pet.name_set", Placeholder.unparsed("name", name));
    }

    void clearName(Player owner) {
        var _ = flags().unsetPlayer(owner.getUniqueId(), NAME_FLAG);
        pets.refreshName(owner.getUniqueId());
        msg().send(owner, "shop.pet.name_cleared");
    }

    void setOthersMayPet(Player owner, boolean allow) {
        UUID uuid = owner.getUniqueId();
        var _ =
                allow
                        ? flags().unsetPlayer(uuid, PRIVATE_FLAG)
                        : flags().setPlayer(uuid, FlagService.Scope.PERM, PRIVATE_FLAG);
        msg().send(owner, allow ? "shop.pet.others_on" : "shop.pet.others_off");
    }

    // ------------------------------------------------------------------ menu

    /** The owner's pet menu: stay / follow, name, unname, who may pet it. */
    void openMenu(Player owner) {
        UUID uuid = owner.getUniqueId();
        if (!pets.hasPet(uuid)) {
            msg().send(owner, "shop.pet.no_pet");
            return;
        }
        boolean staying = pets.staying(uuid);
        String name = name(uuid);
        boolean others = othersMayPet(uuid);
        List<Dialogs.Choice> choices = new ArrayList<>();
        List<Consumer<Player>> actions = new ArrayList<>();
        add(
                choices,
                actions,
                staying ? "shop.pet.choice_follow" : "shop.pet.choice_stay",
                staying ? "shop.pet.tip_follow" : "shop.pet.tip_stay",
                p -> pets.toggleStay(p));
        add(choices, actions, "shop.pet.choice_name", "shop.pet.tip_name", this::askName);
        if (name != null) {
            add(choices, actions, "shop.pet.choice_unname", "shop.pet.tip_unname", this::clearName);
        }
        add(
                choices,
                actions,
                others ? "shop.pet.choice_others_on" : "shop.pet.choice_others_off",
                "shop.pet.tip_others",
                p -> setOthersMayPet(p, !others));
        Component body =
                name == null
                        ? msg().get("shop.pet.menu_no_name")
                        : msg().get("shop.pet.menu_name", Placeholder.unparsed("name", name));
        rt.api()
                .dialogs()
                .choose(
                        owner,
                        msg().get("shop.pet.menu_title"),
                        List.of(body),
                        choices,
                        1,
                        200,
                        index -> {
                            if (index >= 0 && index < actions.size() && owner.isOnline()) {
                                actions.get(index).accept(owner);
                            }
                        });
    }

    private void add(
            List<Dialogs.Choice> choices,
            List<Consumer<Player>> actions,
            String label,
            String tip,
            Consumer<Player> action) {
        choices.add(new Dialogs.Choice(msg().get(label), msg().get(tip)));
        actions.add(action);
    }

    private void askName(Player owner) {
        int max = rt.settings().pet().nameMaxLength();
        String current = name(owner.getUniqueId());
        rt.api()
                .dialogs()
                .input(
                        owner,
                        msg().get("shop.pet.name_title"),
                        List.of(),
                        msg().get(
                                        "shop.pet.name_label",
                                        Placeholder.unparsed("max", String.valueOf(max))),
                        current == null ? "" : current,
                        max,
                        false,
                        msg().get("shop.pet.name_confirm"),
                        msg().get("shop.pet.name_cancel"),
                        input -> setName(owner, input));
    }

    // ------------------------------------------------------------------ command

    /** {@code /펫}: the pet menu. {@code /펫 이름 <이름>}, {@code /펫 이름지우기}, {@code /펫 교감 허용|금지}. */
    public LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("펫")
                .requires(
                        src ->
                                src.getExecutor() instanceof Player
                                        && src.getSender().hasPermission("harbor.shop"))
                .executes(ctx -> run(ctx, this::openMenu))
                .then(
                        Commands.literal("이름")
                                .then(
                                        Commands.argument("name", StringArgumentType.greedyString())
                                                .executes(
                                                        ctx ->
                                                                run(
                                                                        ctx,
                                                                        p ->
                                                                                setName(
                                                                                        p,
                                                                                        StringArgumentType
                                                                                                .getString(
                                                                                                        ctx,
                                                                                                        "name"))))))
                .then(Commands.literal("이름지우기").executes(ctx -> run(ctx, this::clearName)))
                .then(
                        Commands.literal("교감")
                                .then(
                                        Commands.literal("허용")
                                                .executes(
                                                        ctx ->
                                                                run(
                                                                        ctx,
                                                                        p ->
                                                                                setOthersMayPet(
                                                                                        p, true))))
                                .then(
                                        Commands.literal("금지")
                                                .executes(
                                                        ctx ->
                                                                run(
                                                                        ctx,
                                                                        p ->
                                                                                setOthersMayPet(
                                                                                        p,
                                                                                        false)))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, Consumer<Player> action) {
        if (ctx.getSource().getExecutor() instanceof Player p) {
            action.accept(p);
        }
        return Command.SINGLE_SUCCESS;
    }
}

package wiki.creeper.harbor.fishing.rod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.EquipmentPayments;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.ChoiceMenu;
import wiki.creeper.harbor.fishing.content.RodSettings;

/**
 * Rod-only enchants at the tackle shop NPC ("8. System design" 6, dialog action {@code
 * fishing:enchant}). Lists the enchant levels the rod in the main hand can still take with their
 * prices ("13. Crafting and shop prices" 5.1, a higher level costs the difference from the current
 * one), confirms, deducts gold (ledger ROD_ENCHANT) and then writes the level to the rod's PDC.
 *
 * <p>The quote and the original slot are rechecked before applying a paid change. Core handles the
 * durable debit intent and a refund if the equipment or session changes.
 */
public final class RodEnchanter {
    private record Offer(RodSettings.Enchant enchant, int current, int target, long price) {}

    private final HarborApi api;
    private final RodParts rods;
    private final Predicate<Player> busy;

    public RodEnchanter(HarborApi api, RodParts rods, Predicate<Player> busy) {
        this.api = api;
        this.rods = rods;
        this.busy = busy;
    }

    /** Returns the message key of the reason when the screen cannot open. */
    public @Nullable String open(Player player) {
        MessageService msg = api.messages();
        PlayerInventory inv = player.getInventory();
        ItemStack rod = inv.getItemInMainHand();
        if (!RodParts.isRod(rod)) {
            return "fishing.rod.enchant.no_rod";
        }
        if (ItemProtection.locked(rod)) return "equipment.locked";
        if (busy.test(player)) {
            return "fishing.rod.busy";
        }
        List<Offer> offers = new ArrayList<>();
        for (RodSettings.Enchant e : rods.settings().enchants().values()) {
            int current = Math.min(rods.level(rod, e.id()), e.maxLevel());
            for (int level = current + 1; level <= e.maxLevel(); level++) {
                offers.add(new Offer(e, current, level, e.upgradePrice(current, level)));
            }
        }
        List<Component> body = new ArrayList<>();
        body.add(
                msg.get(
                        "fishing.rod.menu.rod",
                        Placeholder.component("name", rod.effectiveName())));
        rods.enchants(rod)
                .forEach(
                        (e, level) ->
                                body.add(
                                        msg.get(
                                                "fishing.rod.lore.enchant",
                                                Placeholder.component("name", rods.enchantName(e)),
                                                Placeholder.component(
                                                        "level", rods.levelName(level)))));
        if (offers.isEmpty()) {
            body.add(msg.get("fishing.rod.enchant.maxed"));
            player.sendMessage(
                    Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), body));
            return null;
        }
        body.add(msg.get("fishing.rod.enchant.body"));
        List<Dialogs.Choice> choices = new ArrayList<>();
        for (Offer o : offers) {
            choices.add(
                    new Dialogs.Choice(
                            msg.get(
                                    "fishing.rod.enchant.option",
                                    Placeholder.component("name", rods.enchantName(o.enchant())),
                                    Placeholder.component("level", rods.levelName(o.target())),
                                    Placeholder.unparsed("price", gold(o.price()))),
                            effect(o.enchant(), o.target())));
        }
        choices.add(new Dialogs.Choice(msg.get("fishing.rod.menu.close"), Component.empty()));
        int heldSlot = inv.getHeldItemSlot();
        ItemStack snapshot = rod.clone();
        ChoiceMenu.show(
                api,
                ChoiceMenu.Theme.ROD,
                player,
                msg.get("fishing.rod.enchant.title"),
                body,
                choices,
                index -> {
                    if (index >= 0 && index < offers.size() && player.isOnline()) {
                        confirm(player, heldSlot, snapshot, offers.get(index));
                    }
                });
        return null;
    }

    private void confirm(Player player, int heldSlot, ItemStack snapshot, Offer offer) {
        MessageService msg = api.messages();
        TagResolver tags =
                TagResolver.resolver(
                        Placeholder.component("rod", snapshot.effectiveName()),
                        Placeholder.component("name", rods.enchantName(offer.enchant())),
                        Placeholder.component("level", rods.levelName(offer.target())),
                        Placeholder.unparsed("price", gold(offer.price())));
        api.dialogs()
                .confirm(
                        player,
                        msg.get("fishing.rod.enchant.confirm_title"),
                        List.of(
                                msg.get("fishing.rod.enchant.confirm_body", tags),
                                effect(offer.enchant(), offer.target())),
                        msg.get("fishing.rod.enchant.yes"),
                        msg.get("fishing.rod.enchant.no"),
                        yes -> {
                            if (yes && player.isOnline()) {
                                buy(player, heldSlot, snapshot, offer, tags);
                            }
                        });
    }

    private void buy(
            Player player, int heldSlot, ItemStack snapshot, Offer offer, TagResolver tags) {
        MessageService msg = api.messages();
        if (ItemProtection.locked(snapshot)) {
            msg.send(player, "equipment.locked");
            return;
        }
        if (busy.test(player)) {
            msg.send(player, "fishing.rod.busy");
            return;
        }
        if (!RodParts.isRod(snapshot) || !valid(snapshot, offer)) {
            msg.send(player, "fishing.rod.changed");
            return;
        }
        var applied = snapshot.clone();
        rods.setLevel(applied, offer.enchant().id(), offer.target());
        var _ =
                api.service(EquipmentPayments.class)
                        .orElseThrow()
                        .change(
                                player,
                                heldSlot,
                                snapshot,
                                applied,
                                offer.price(),
                                LedgerReason.ROD_ENCHANT,
                                () -> !busy.test(player) && valid(snapshot, offer))
                        .thenAccept(
                                status -> {
                                    if (!player.isOnline()) return;
                                    String key =
                                            switch (status) {
                                                case OK -> "fishing.rod.enchant.done";
                                                case NO_GOLD -> "fishing.rod.enchant.no_gold";
                                                case CHANGED -> "fishing.rod.changed";
                                                case BUSY -> "equipment.busy";
                                                case REFUNDED -> "equipment.refunded";
                                                case PENDING -> "equipment.pending";
                                                case FAILED -> "fishing.rod.enchant.failed";
                                            };
                                    msg.send(player, key, tags);
                                });
    }

    private boolean valid(ItemStack rod, Offer offer) {
        var enchant = offer.enchant();
        return enchant.equals(rods.settings().enchants().get(enchant.id()))
                && rods.level(rod, enchant.id()) == offer.current()
                && offer.target() > offer.current()
                && offer.target() <= enchant.maxLevel()
                && offer.price() == enchant.upgradePrice(offer.current(), offer.target());
    }

    private Component effect(RodSettings.Enchant e, int level) {
        double v = e.value(level);
        String percent = String.format(Locale.ROOT, "%+.0f", v * 100).replace("-", "−");
        String value =
                (v == Math.rint(v)
                                ? String.format(Locale.ROOT, "%+d", (long) v)
                                : String.format(Locale.ROOT, "%+.2f", v))
                        .replace("-", "−");
        return api.messages()
                .get(
                        "fishing.rod.enchant.desc." + e.id(),
                        Placeholder.unparsed("percent", percent),
                        Placeholder.unparsed("value", value));
    }

    private static String gold(long amount) {
        return String.format(Locale.ROOT, "%,d", amount);
    }
}

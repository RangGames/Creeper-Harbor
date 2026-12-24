package wiki.creeper.harbor.fishing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemGuide;
import wiki.creeper.harbor.fishing.content.FishingBalance;
import wiki.creeper.harbor.fishing.content.FoodBuffs;
import wiki.creeper.harbor.fishing.trap.TrapMath;

record FishingGuide(HarborApi api) implements ItemGuide {
    @Override
    public List<Component> describe(ItemDef def) {
        var msg = api.messages();
        var snap = api.content().snapshot();
        var out = new ArrayList<Component>();
        if (def.type() == ItemDef.Type.TRAP) {
            var spec = TrapMath.Spec.of(def.stats());
            var balance = new FishingBalance(snap.single(Balance.TYPE));
            var time =
                    TrapMath.cycle(
                            balance.trapCycleHours(),
                            spec.cycleMult(),
                            0,
                            balance.trapMinCycleHours());
            out.add(
                    msg.get(
                            "tooltip.trap",
                            Placeholder.unparsed("slots", String.valueOf(spec.slots())),
                            Placeholder.component(
                                    "grade", msg.get("item.grade." + spec.maxGrade().key()))));
            out.add(
                    msg.get(
                            "tooltip.cycle",
                            Placeholder.unparsed("minutes", String.valueOf(time.toMinutes()))));
        } else if (def.type() == ItemDef.Type.FOOD) {
            snap.single(FoodBuffs.TYPE)
                    .of(def.id())
                    .ifPresent(
                            buff -> {
                                for (var effect : buff.effects()) {
                                    var stat = effect.stat().key();
                                    String key = "tooltip.buff." + stat;
                                    if (!msg.has(key)) continue;
                                    String amount =
                                            stat.equals("harvest_ticks_saved")
                                                    ? String.format(
                                                            Locale.ROOT,
                                                            "%.2f",
                                                            effect.value() / 20)
                                                    : String.format(
                                                            Locale.ROOT,
                                                            "%+.0f%%",
                                                            effect.value() * 100);
                                    out.add(msg.get(key, Placeholder.unparsed("amount", amount)));
                                }
                                out.add(
                                        msg.get(
                                                "tooltip.duration",
                                                Placeholder.unparsed(
                                                        "seconds",
                                                        String.valueOf(
                                                                buff.duration().toSeconds()))));
                            });
        }
        return out;
    }
}

package wiki.creeper.harbor.boss.npc;

import java.util.Optional;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.dungeon.DungeonEntry;
import wiki.creeper.harbor.boss.dungeon.DungeonManager;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.npc.api.ActionResult;
import wiki.creeper.harbor.npc.api.ArgCheck;
import wiki.creeper.harbor.npc.api.DialogAction;
import wiki.creeper.harbor.npc.api.DialogArgs;
import wiki.creeper.harbor.npc.api.DialogContext;
import wiki.creeper.harbor.npc.api.DialogService;

/**
 * Dungeon dialog action {@code dungeon:enter <dungeon>} (proposed): the speaker's party enters the
 * dungeon (the deep-sea researcher Morae at the ruin altar, story chapter 6). Loaded only when
 * Harbor-Npc is present.
 */
public final class DungeonDialogActions {

    private DungeonDialogActions() {}

    public static void register(Plugin plugin, DialogService dialogs, DungeonManager dungeons) {
        dialogs.registerAction(
                plugin,
                "dungeon:enter",
                new DialogAction() {
                    @Override
                    public ActionResult run(DialogContext ctx, DialogArgs args) {
                        Optional<DungeonDef> def = dungeons.definition(raw(args));
                        if (def.isEmpty()) {
                            return ActionResult.failMessage("dungeon.cmd.unknown");
                        }
                        DungeonEntry.Result r =
                                dungeons.entry()
                                        .request(ctx.player(), def.get(), DungeonEntry.Source.NPC);
                        if (r == DungeonEntry.Result.STARTED) {
                            return ActionResult.CLOSE;
                        }
                        return ActionResult.failMessage(r.key());
                    }

                    @Override
                    public void validate(DialogArgs args, ArgCheck check) {
                        String raw = raw(args);
                        Optional<HarborId> id =
                                HarborId.tryParse(
                                        raw.contains("/") ? raw : DungeonDef.PREFIX + raw);
                        if (id.isEmpty() || !id.get().hasPrefix(DungeonDef.PREFIX)) {
                            check.error("던전 ID가 필요합니다 (dungeon/…)");
                            return;
                        }
                        if (check.snapshot().get(DungeonDef.TYPE, id.get()).isEmpty()) {
                            check.error("없는 던전입니다: " + id.get());
                        }
                    }
                });
    }

    private static String raw(DialogArgs args) {
        return args.string("dungeon").or(args::value).orElse("");
    }
}

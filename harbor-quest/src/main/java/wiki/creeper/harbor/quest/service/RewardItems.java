package wiki.creeper.harbor.quest.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.RefIds;

/** Simulate stacking on copies. Only overflow is mailed, inside the transaction that records it. */
final class RewardItems {
    private record Receipt(Component name, int count) {
        void show(QuestEngine engine, Player player, String message) {
            try {
                ItemReceipt.show(engine.api.messages(), player, message, name, count);
            } catch (RuntimeException error) {
                engine.log.warn("퀘스트 보상 안내 실패: {} {}", player.getUniqueId(), message, error);
            }
        }
    }

    private record Line(int index, ItemStack sample, int amount) {}

    private final QuestEngine engine;
    private final UUID uuid;
    private final String ref;
    private final List<Line> lines = new ArrayList<>();
    private final List<String> names = new ArrayList<>();

    RewardItems(QuestEngine engine, Player player, QuestDef def, QuestEntry entry) {
        this.engine = engine;
        uuid = player.getUniqueId();
        ref = RefIds.reward(def.id(), entry.season(), entry.progress().cycle());
        int line = 0;
        for (var item : def.rewards().items()) {
            int index = line++;
            // Keep line numbers stable even if the alternate arrival route supplied a tool.
            if (ReoIntro.skipStarter(engine, player, def.id(), item.item())) continue;
            var type = engine.snapshot().get(ItemDef.TYPE, item.item().id()).orElseThrow();
            lines.add(new Line(index, engine.api.items().create(type, 1), item.amount()));
            names.add(item.item() + " x" + item.amount());
        }
        for (var item : def.rewards().furniture()) {
            var stack = engine.api.furniture().furnitureItem(item.furniture()).orElseThrow();
            lines.add(new Line(line++, stack, item.amount()));
            names.add(item.furniture() + " x" + item.amount());
        }
    }

    List<String> names() {
        return List.copyOf(names);
    }

    record Plan(Progress progress, List<SqlConsumer> mail, List<Receipt> posted) {
        void write(Connection c) throws SQLException {
            for (var item : mail) item.accept(c);
        }

        void notifyPosted(QuestEngine engine, UUID uuid) {
            if (mail.isEmpty()) return;
            // A chat or bus failure must never roll back a committed reward or leave a hold open.
            try {
                engine.api.mail().ifPresent(m -> m.notifyArrived(uuid));
            } catch (RuntimeException error) {
                engine.log.warn("퀘스트 우편 도착 알림 실패: {}", uuid, error);
            }
            Player player = Bukkit.getPlayer(uuid);
            if (player != null)
                for (var receipt : posted) receipt.show(engine, player, "receipt.mail");
        }
    }

    /**
     * Recheck on the main thread after SQL. If the bag filled in the meantime, reserve only the
     * additional overflow first. Never overwrite an inventory with a snapshot taken before SQL.
     */
    Plan pack(Player player, Progress progress, boolean deliver) {
        if (lines.isEmpty()) return new Plan(progress, List.of(), List.of());
        var inventory = player.getInventory();
        ItemStack[] original = inventory.getStorageContents();
        Inventory copy = Bukkit.createInventory(null, original.length);
        for (int i = 0; i < original.length; i++) {
            ItemStack stack = original[i];
            if (stack != null) copy.setItem(i, stack.clone());
        }
        var actions = new ArrayList<SqlConsumer>();
        var posted = new ArrayList<Receipt>();
        var inserted = new ArrayList<Receipt>();
        for (var line : lines) {
            int mailed = progress.mailed(line.index());
            int remaining = line.amount() - mailed;
            int kept = 0;
            while (remaining > 0) {
                ItemStack stack = line.sample().clone();
                int part = Math.min(remaining, stack.getMaxStackSize());
                if (part <= 0) throw new IllegalArgumentException("Invalid reward stack limit");
                stack.setAmount(part);
                kept += part;
                for (ItemStack rest : copy.addItem(stack).values()) {
                    int amount = rest.getAmount();
                    kept -= amount;
                    String id = RefIds.mail(ref, line.index(), mailed);
                    actions.add(
                            engine.api.mail().orElseThrow().sendItemInTx(uuid, rest, "quest", id));
                    mailed += amount;
                }
                remaining -= part;
            }
            if (mailed > progress.mailed(line.index())) {
                posted.add(
                        new Receipt(
                                line.sample().effectiveName(),
                                mailed - progress.mailed(line.index())));
                progress = progress.withMailed(line.index(), mailed);
            }
            if (kept > 0) inserted.add(new Receipt(line.sample().effectiveName(), kept));
        }
        if (deliver && actions.isEmpty()) {
            for (int i = 0; i < original.length; i++) {
                var next = copy.getItem(i);
                if (!java.util.Objects.equals(original[i], next)) inventory.setItem(i, next);
            }
            for (var receipt : inserted) receipt.show(engine, player, "receipt.inventory");
        }
        return new Plan(progress, actions, posted);
    }
}

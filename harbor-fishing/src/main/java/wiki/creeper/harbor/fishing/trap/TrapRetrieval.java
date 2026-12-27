package wiki.creeper.harbor.fishing.trap;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MailService;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Trap auto-retrieval: once a day one main server takes a distributed lock, sends the contents of
 * traps not harvested for 7 days via Core MailService, then removes the rows and blocks. Deferred
 * if MailService is missing. Starts on the main thread; DB and mail are async.
 */
final class TrapRetrieval {

    private static final Duration RETRIEVE_LOCK_TTL = Duration.ofHours(20);
    private static final long RETRIEVE_CHECK_TICKS = 20L * 60 * 30;
    private static final int RETRIEVE_BATCH = 200;

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final TrapManager traps;
    private final TrapBlocks blocks;
    private final TrapHarvest harvest;

    TrapRetrieval(
            HarborApi api,
            Tasks tasks,
            Logger log,
            TrapManager traps,
            TrapBlocks blocks,
            TrapHarvest harvest) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.traps = traps;
        this.blocks = blocks;
        this.harvest = harvest;
    }

    void start() {
        var _ = tasks.timer(20L * 60, RETRIEVE_CHECK_TICKS, this::autoRetrieve);
    }

    /** Once a day (one main server): retrieves traps not harvested for 7 days by mail. */
    private void autoRetrieve() {
        if (api.infra().role() != wiki.creeper.harbor.common.config.ServerRole.MAIN) {
            return;
        }
        Optional<MailService> mail = api.mail();
        if (mail.isEmpty()) {
            // Defer if there is no mailbox (Economy) (docs 20 3.8)
            return;
        }
        if (api.locks()
                .tryAcquire("harbor:lock:fishing-trap-retrieve", RETRIEVE_LOCK_TTL)
                .isEmpty()) {
            return;
        }
        int season = traps.season();
        Instant before = Instant.now().minus(Duration.ofDays(traps.balance().trapRetrieveDays()));
        var _ =
                api.database()
                        .async(c -> TrapRepository.stale(c, season, before, RETRIEVE_BATCH))
                        .whenCompleteAsync(
                                (rows, error) -> {
                                    if (error != null) {
                                        log.warn("통발 자동 회수 조회 실패: {}", String.valueOf(error));
                                        return;
                                    }
                                    if (!rows.isEmpty()) {
                                        log.info("통발 자동 회수 {}개", rows.size());
                                    }
                                    retrieveNext(mail.get(), new ArrayList<>(rows));
                                },
                                tasks.main());
    }

    /** Serialize on the main thread and commit all deliveries with removal in one transaction. */
    private void retrieveNext(MailService mail, List<TrapRow> queue) {
        if (queue.isEmpty()) {
            return;
        }
        TrapRow row = queue.removeFirst();
        List<SqlConsumer> letters = new ArrayList<>();
        CompletableFuture<Boolean> removal;
        try {
            prepare(mail, row, letters);
            removal = api.database().async(c -> TrapRepository.retrieve(c, row, letters));
        } catch (RuntimeException e) {
            removal = CompletableFuture.failedFuture(e);
        }
        var _ =
                removal.whenCompleteAsync(
                        (deleted, error) -> {
                            try {
                                if (error != null) {
                                    log.warn(
                                            "통발 자동 회수 실패 ({}): {}",
                                            row.id(),
                                            String.valueOf(
                                                    error instanceof CompletionException ce
                                                            ? ce.getCause()
                                                            : error));
                                } else if (Boolean.TRUE.equals(deleted)) {
                                    blocks.demolish(
                                            row.world(), row.x(), row.y(), row.z(), row.id());
                                    mail.notifyArrived(row.owner());
                                }
                            } finally {
                                retrieveNext(mail, queue);
                            }
                        },
                        tasks.main());
    }

    private void prepare(MailService mail, TrapRow row, List<SqlConsumer> letters) {
        ItemDef trap =
                api.content()
                        .snapshot()
                        .get(ItemDef.TYPE, row.item().id())
                        .orElseThrow(() -> new IllegalStateException("Unknown trap " + row.item()));
        List<ItemStack> extras = new ArrayList<>();
        extras.add(api.items().create(trap, 1));
        List<ItemStack> bait = harvest.refundBaitItems(row.bait());
        if (bait.stream().mapToInt(ItemStack::getAmount).sum() != row.bait()) {
            throw new IllegalStateException("Missing bait refund");
        }
        extras.addAll(bait);
        var owner =
                new wiki.creeper.harbor.common.model.PlayerRef(
                        row.owner(),
                        Optional.ofNullable(Bukkit.getOfflinePlayer(row.owner()).getName())
                                .orElse("?"));
        for (TrapCatch entry : row.contents()) {
            ItemStack stack = harvest.createCatch(owner, entry);
            if (stack == null) {
                throw new IllegalStateException("Unknown catch " + entry.fish());
            }
            String ref = "trap:" + row.id() + ":" + entry.uid();
            letters.add(mail.sendItemInTx(row.owner(), stack, "trap_retrieve", ref));
        }
        for (int i = 0; i < extras.size(); i++) {
            letters.add(
                    mail.sendItemInTx(
                            row.owner(),
                            extras.get(i),
                            "trap_retrieve",
                            "trapbox:" + row.id() + ":" + i));
        }
    }
}

package wiki.creeper.harbor.core.api.mail;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.core.api.MailService;
import wiki.creeper.harbor.core.inventory.InventorySync;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Mailbox (proposed, docs 20 7.4). Item claims commit with the inventory snapshot and gold claims
 * commit with the ledger. Items that do not fit stay in the original mail. Recipients on other
 * servers are notified via harbor:mail.
 *
 * <ul>
 *   <li>Deduplication: (uuid, source, ref_id) is unique. Sending again with the same reference ID
 *       does nothing and succeeds (safe to retry). Not checked when ref_id is null.
 *   <li>Held (HELD): sale proceeds suspected of fraud. Becomes UNCLAIMED automatically once
 *       hold_until passes (auto_release); without hold_until it stays until an admin releases it.
 *   <li>Won and returned auction items are inserted with {@link #insert} in the same transaction as
 *       the auction row change, so an item is only ever in one place at a time.
 * </ul>
 */
public final class MailManager implements MailService, org.bukkit.event.Listener {

    /** Mail arrival notice (harbor:mail, proposed). */
    public record MailNotice(UUID player) {}

    /**
     * One mail. itemData is the Base64 of the serialized ItemStack bytes (deserialized on the main
     * thread).
     */
    record Mail(
            long id,
            String kind,
            @Nullable String itemData,
            long gold,
            String source,
            Instant createdAt,
            boolean held,
            @Nullable Instant holdUntil,
            @Nullable Instant expires,
            @Nullable String sender,
            @Nullable String body) {

        @Nullable ItemStack item() {
            return itemData == null
                    ? null
                    : ItemStack.deserializeBytes(Base64.getDecoder().decode(itemData));
        }
    }

    static final Channel<MailNotice> CHANNEL = new Channel<>("harbor:mail", MailNotice.class);

    /** Auction and hold source codes (source column). */
    public static final String SOURCE_AUCTION_WON = "auction_won";

    public static final String SOURCE_AUCTION_RETURN = "auction_return";
    public static final String SOURCE_AUCTION_HOLD = "auction_hold";

    static final String SELECT = MailRows.SELECT;

    private final HarborApi api;
    private final Tasks tasks;

    public java.util.concurrent.Executor mainExecutor() {
        return tasks.main();
    }

    private final Logger log;
    private final TradeGuard guard;
    private final java.util.function.Predicate<UUID> inventoryReady;

    private final MailDeliveries deliveries;
    final PostOffice post;

    HarborApi api() {
        return api;
    }

    public MailManager(
            HarborApi api,
            Tasks tasks,
            Logger log,
            TradeGuard guard,
            java.util.function.Predicate<UUID> inventoryReady) {
        this.inventoryReady = inventoryReady;
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.guard = guard;
        deliveries = new MailDeliveries(api, tasks, log, inventoryReady);
        post = new PostOffice(this, tasks, log);
    }

    public com.mojang.brigadier.builder.LiteralArgumentBuilder<
                    io.papermc.paper.command.brigadier.CommandSourceStack>
            postCommand() {
        return post.adminCommand();
    }

    public void registerCommands(io.papermc.paper.command.brigadier.Commands commands) {
        post.register(commands);
    }

    @org.bukkit.event.EventHandler
    public void joined(org.bukkit.event.player.PlayerJoinEvent event) {
        post.remind(event.getPlayer());
    }

    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void quit(org.bukkit.event.player.PlayerQuitEvent event) {
        deliveries.quit(event.getPlayer());
    }

    public InventorySync.@Nullable Attachment attachment(Player player) {
        return deliveries.attachment(player);
    }

    public void start() {
        deliveries.start();
        api.bus()
                .subscribe(
                        CHANNEL,
                        envelope ->
                                tasks.main()
                                        .execute(
                                                () -> {
                                                    Player player =
                                                            Bukkit.getPlayer(
                                                                    envelope.payload().player());
                                                    if (player != null) {
                                                        api.messages()
                                                                .send(
                                                                        player,
                                                                        "economy.mail.arrived");
                                                    }
                                                }));
        // Every minute, release mails whose hold expired (safe with several servers: conditional
        // UPDATE)
        var _ =
                tasks.timer(
                        20 * 60,
                        20 * 60,
                        () -> {
                            var _ = tasks.async(this::releaseExpiredHolds);
                        });
    }

    // ------------------------------------------------------------------ writing

    /**
     * Inserts a mail within the caller's transaction (blocking, not on the main thread). Does
     * nothing if the same (recipient, source, reference ID) already exists.
     *
     * @param holdUntil auto-release time when inserted as HELD (null means admin release)
     * @return true if newly inserted, false if it already existed
     */
    public static boolean insert(
            Connection c,
            UUID player,
            int season,
            String kind,
            byte @Nullable [] data,
            long gold,
            String source,
            @Nullable String refId,
            boolean held,
            @Nullable Instant holdUntil)
            throws SQLException {
        return MailRows.insert(c, player, season, kind, data, gold, source, refId, held, holdUntil);
    }

    @Override
    public SqlConsumer sendItemInTx(UUID player, ItemStack item, String source, String refId) {
        byte[] data = item.serializeAsBytes();
        int season = api.infra().season().value();
        return c -> insert(c, player, season, "item", data, 0, source, refId, false, null);
    }

    /** Notifies the recipient after commit (including on other servers). */
    @Override
    public void notifyArrived(UUID player) {
        api.bus().publish(CHANNEL, new MailNotice(player));
    }

    @Override
    public CompletableFuture<Void> sendItem(
            UUID player, ItemStack item, String source, @Nullable String refId) {
        byte[] data = item.serializeAsBytes();
        return send(player, "item", data, 0, source, refId).thenApply(inserted -> null);
    }

    @Override
    public void sendReward(UUID player, ItemStack item, String source, String refId) {
        int season = api.infra().season().value();
        byte[] data = item.serializeAsBytes();
        var name = item.effectiveName();
        int count = item.getAmount();
        var pending = send(player, "item", data, 0, source, refId);
        api.players().holdSession(player, pending);
        var _ =
                pending.whenCompleteAsync(
                        (inserted, error) -> {
                            if (error != null) {
                                // A lost commit response is safe to retry with the same unique
                                // mailbox key.
                                log.warn(
                                        "Reward mail queued for retry: {} {} {}",
                                        player,
                                        source,
                                        refId,
                                        error);
                                api.writeBehind()
                                        .enqueue(
                                                "player:" + player + ":mail:" + source + ":"
                                                        + refId,
                                                c ->
                                                        insert(
                                                                c, player, season, "item", data, 0,
                                                                source, refId, false, null));
                            } else if (Boolean.TRUE.equals(inserted)) {
                                Player online = Bukkit.getPlayer(player);
                                if (online != null)
                                    ItemReceipt.show(
                                            api.messages(), online, "receipt.mail", name, count);
                            }
                        },
                        tasks.main());
    }

    @Override
    public CompletableFuture<Void> sendGold(
            UUID player, long gold, String source, @Nullable String refId) {
        if (gold <= 0) {
            throw new IllegalArgumentException("골드는 0보다 커야 합니다");
        }
        return send(player, "gold", null, gold, source, refId).thenApply(inserted -> null);
    }

    private CompletableFuture<Boolean> send(
            UUID player,
            String kind,
            byte @Nullable [] data,
            long gold,
            String source,
            @Nullable String refId) {
        int season = api.infra().season().value();
        return api.database()
                .async(c -> insert(c, player, season, kind, data, gold, source, refId, false, null))
                .thenApply(
                        inserted -> {
                            if (inserted) {
                                notifyArrived(player);
                            } else {
                                log.debug("이미 보낸 우편이라 건너뜁니다: {} {} {}", player, source, refId);
                            }
                            return inserted;
                        });
    }

    /**
     * Gives items back after commit: into the inventory when online (overflow to the mailbox),
     * otherwise to the mailbox. Main thread.
     *
     * @param refId reference ID used when mailed (deduplication)
     */
    public void giveOrMail(UUID player, List<ItemStack> items, String source, String refId) {
        Player online = Bukkit.getPlayer(player);
        int index = 0;
        for (ItemStack item : items) {
            String ref = refId + ":" + index++;
            // After the server-move snapshot was taken, inventory additions are not saved, so mail
            // it
            if (online != null && online.isOnline() && !api.players().frozen(player)) {
                boolean earned = source.equals("shop_overflow") || source.equals("craft_overflow");
                var remainder =
                        // The shop issues a single priced receipt. Still report mailed remainders
                        // below.
                        source.equals("craft_overflow")
                                ? ItemReceipt.insert(api.messages(), online, item.clone())
                                : online.getInventory().addItem(item.clone());
                for (ItemStack left : remainder.values()) {
                    if (earned) {
                        var name = left.effectiveName();
                        int count = left.getAmount();
                        var _ =
                                sendItem(player, left, source, ref)
                                        .thenRunAsync(
                                                () ->
                                                        ItemReceipt.show(
                                                                api.messages(),
                                                                online,
                                                                "receipt.mail",
                                                                name,
                                                                count),
                                                tasks.main());
                        continue;
                    }
                    var _ = sendItem(player, left, source, ref);
                    api.messages().send(online, "economy.shop.to_mail");
                }
            } else {
                var _ = sendItem(player, item, source, ref);
            }
        }
    }

    @Override
    public CompletableFuture<Integer> unclaimed(UUID player) {
        return api.database()
                .async(
                        c -> {
                            try (PreparedStatement ps =
                                    c.prepareStatement(
                                            "SELECT COUNT(*) FROM mailbox WHERE uuid = ? AND state = 'UNCLAIMED'"
                                                    + LetterStore.LIVE)) {
                                ps.setString(1, player.toString());
                                try (ResultSet rs = ps.executeQuery()) {
                                    return rs.next() ? rs.getInt(1) : 0;
                                }
                            }
                        });
    }

    // ------------------------------------------------------------------ holds

    /** Virtual thread: sets mails whose hold expired to UNCLAIMED and notifies the recipients. */
    void releaseExpiredHolds() {
        try {
            List<UUID> released = api.database().tx(MailRows::releaseExpired);
            released.stream().distinct().forEach(this::notifyArrived);
        } catch (SQLException e) {
            log.warn("보류 우편 해제 실패: {}", String.valueOf(e.getMessage()));
        }
    }

    /**
     * Admin: releases held mails now (reference ID = auction:&lt;auction ID&gt;). Returns the
     * number of released mails.
     */
    public CompletableFuture<Integer> releaseHold(String refId) {
        return api.database()
                .async(
                        c -> {
                            List<UUID> owners = new ArrayList<>();
                            try (PreparedStatement ps =
                                    c.prepareStatement(
                                            "SELECT uuid FROM mailbox WHERE source = ? AND ref_id = ? AND state = 'HELD' FOR UPDATE")) {
                                ps.setString(1, SOURCE_AUCTION_HOLD);
                                ps.setString(2, refId);
                                try (ResultSet rs = ps.executeQuery()) {
                                    while (rs.next()) {
                                        owners.add(UUID.fromString(rs.getString(1)));
                                    }
                                }
                            }
                            try (PreparedStatement ps =
                                    c.prepareStatement(
                                            "UPDATE mailbox SET state = 'UNCLAIMED', hold_until = NULL"
                                                    + " WHERE source = ? AND ref_id = ? AND state = 'HELD'")) {
                                ps.setString(1, SOURCE_AUCTION_HOLD);
                                ps.setString(2, refId);
                                ps.executeUpdate();
                            }
                            return owners;
                        })
                .thenApply(
                        owners -> {
                            owners.forEach(this::notifyArrived);
                            return owners.size();
                        });
    }

    // ------------------------------------------------------------------ screen

    public void open(Player player) {
        post.open(player);
    }

    /**
     * Claim all (proposed): claims non-held mails one by one, oldest first (same CLAIMED
     * transaction). A gift must fit in full, including existing stacks. When finished, reports the
     * claimed and remaining counts and reopens the mailbox. Main thread.
     */
    public void claimAll(Player player) {
        var _ =
                post.load(player.getUniqueId())
                        .thenAccept(mails -> claimNext(player, mails.iterator(), 0, 0));
    }

    private void claimNext(Player player, java.util.Iterator<Mail> it, int got, int left) {
        if (!MailDeliveries.current(player)) {
            return;
        }
        if (guard.busy(player.getUniqueId()) || api.players().frozen(player.getUniqueId())) {
            api.messages().send(player, "economy.busy");
            return;
        }
        while (it.hasNext()) {
            Mail mail = it.next();
            if (mail.held()
                    || (mail.itemData() != null
                            && (!inventoryReady.test(player.getUniqueId())
                                    || !InventorySync.fits(player, mail.item())))) {
                left++;
                continue;
            }
            int g = got;
            int l = left;
            var _ =
                    claim(player, mail, false, false)
                            .thenAccept(
                                    ok -> claimNext(player, it, ok ? g + 1 : g, ok ? l : l + 1));
            return;
        }
        api.messages()
                .send(
                        player,
                        left > 0 ? "economy.mail.claim_all_partial" : "economy.mail.claim_all_done",
                        Placeholder.unparsed("count", String.valueOf(got)),
                        Placeholder.unparsed("left", String.valueOf(left)));
        open(player);
    }

    // ------------------------------------------------------------------ claiming

    /** An automatic reward can only select the recipient's live item by its full key. */
    static Optional<Mail> pendingItem(Connection c, UUID owner, String source, String refId)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        SELECT
                                + " WHERE uuid=? AND source=? AND ref_id=? AND kind='item'"
                                + " AND item_data IS NOT NULL AND state='UNCLAIMED'"
                                + LetterStore.LIVE)) {
            ps.setString(1, owner.toString());
            ps.setString(2, source);
            ps.setString(3, refId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(PostOffice.read(rs)) : Optional.empty();
            }
        }
    }

    // CraftPlayer equality compares UUIDs. A new connection is not the same session.
    @SuppressWarnings("ReferenceEquality")
    private boolean canAutoClaim(Player player) {
        UUID owner = player.getUniqueId();
        return player.isOnline()
                && player == Bukkit.getPlayer(owner)
                && !player.isDead()
                && !api.players().frozen(owner)
                && inventoryReady.test(owner)
                && !guard.busy(owner);
    }

    @Override
    public CompletableFuture<Boolean> autoClaimItem(Player player, String source, String refId) {
        if (!canAutoClaim(player)) return CompletableFuture.completedFuture(false);
        UUID owner = player.getUniqueId();
        return api.database()
                .async(c -> pendingItem(c, owner, source, refId))
                .thenComposeAsync(
                        mail -> {
                            if (mail.isEmpty() || !canAutoClaim(player)) {
                                return CompletableFuture.completedFuture(false);
                            }
                            // Use the same capacity, trade lock and inventory commit as manual
                            // mail.
                            return claim(player, mail.get(), false, false);
                        },
                        tasks.main());
    }

    /**
     * Auto-claim right after winning an auction: claimed at once if the buyer is online and has
     * room; otherwise it stays in the mailbox. Main thread.
     */
    public void autoClaim(Player player, String source, String refId) {
        UUID uuid = player.getUniqueId();
        var _ =
                api.database()
                        .async(
                                c -> {
                                    try (PreparedStatement ps =
                                            c.prepareStatement(
                                                    SELECT
                                                            + " WHERE uuid = ? AND source = ? AND ref_id = ? AND state = 'UNCLAIMED'"
                                                            + LetterStore.LIVE)) {
                                        ps.setString(1, uuid.toString());
                                        ps.setString(2, source);
                                        ps.setString(3, refId);
                                        try (ResultSet rs = ps.executeQuery()) {
                                            return rs.next()
                                                    ? Optional.of(PostOffice.read(rs))
                                                    : Optional.<Mail>empty();
                                        }
                                    }
                                })
                        .thenAcceptAsync(
                                mail -> {
                                    if (mail.isEmpty() || !MailDeliveries.current(player)) {
                                        return;
                                    }
                                    ItemStack item = mail.get().item();
                                    if (item != null && !InventorySync.fits(player, item)) {
                                        ItemReceipt.show(
                                                api.messages(),
                                                player,
                                                "receipt.mail",
                                                item.effectiveName(),
                                                item.getAmount());
                                        return;
                                    }
                                    var _ = claim(player, mail.get(), false, true);
                                },
                                tasks.main());
    }

    /**
     * Claims one mail. The result (whether it was claimed) completes on the main thread.
     *
     * @param reopen reopen the mailbox when finished
     * @param notify send the result message (claim all notifies only once at the end)
     */
    CompletableFuture<Boolean> claim(Player player, Mail mail, boolean reopen, boolean notify) {
        UUID uuid = player.getUniqueId();
        if (!MailDeliveries.current(player) || api.players().frozen(uuid)) {
            return CompletableFuture.completedFuture(false);
        }
        if (mail.held()) {
            api.messages().send(player, "economy.mail.held");
            return CompletableFuture.completedFuture(false);
        }
        ItemStack item = mail.item();
        boolean valid =
                switch (mail.kind()) {
                    case "gold" -> mail.gold() > 0 && item == null;
                    case "item" -> item != null && !item.isEmpty();
                    default -> false;
                };
        if (!valid) {
            if (notify) api.messages().send(player, "economy.mail.failed");
            return CompletableFuture.completedFuture(false);
        }
        if (item != null && !inventoryReady.test(uuid)) {
            if (notify) api.messages().send(player, "economy.mail.sync_pending");
            return CompletableFuture.completedFuture(false);
        }
        if (item != null && !InventorySync.fits(player, item)) {
            if (notify) api.messages().send(player, "economy.mail.full");
            return CompletableFuture.completedFuture(false);
        }
        Optional<TradeGuard.Ticket> ticket = guard.begin(uuid);
        if (ticket.isEmpty()) {
            api.messages().send(player, "economy.busy");
            return CompletableFuture.completedFuture(false);
        }
        CompletableFuture<Boolean> claimed;
        if (mail.kind().equals("gold")) {
            claimed =
                    api.currency()
                            .atomic(
                                    List.of(
                                            new LedgerEntry(
                                                    uuid,
                                                    Currency.GOLD,
                                                    mail.gold(),
                                                    LedgerReason.MAIL_GOLD,
                                                    "mail:" + mail.id())),
                                    c -> LetterStore.claimGold(c, uuid, mail.id(), mail.gold()))
                            .thenApply(r -> r.isOk());
        } else if (item != null) {
            claimed = deliveries.claim(player, mail, item);
        } else {
            claimed = CompletableFuture.completedFuture(false);
        }
        return ticket.get()
                .track(claimed)
                .exceptionally(
                        e -> {
                            log.warn("우편 수령 실패: {} {}", uuid, mail.id(), e);
                            return false;
                        })
                .thenApplyAsync(
                        ok -> {
                            boolean done = Boolean.TRUE.equals(ok);
                            if (done && item == null) MailLog.claimed(uuid, mail, null);
                            if (!MailDeliveries.current(player) || api.players().frozen(uuid))
                                return done;
                            if (notify && !done) {
                                boolean full = item != null && !InventorySync.fits(player, item);
                                api.messages()
                                        .send(
                                                player,
                                                full ? "economy.mail.full" : "economy.mail.failed");
                            } else if (notify && item == null) {
                                api.messages().send(player, "economy.mail.claimed");
                            }
                            if (reopen) {
                                open(player);
                            }
                            return done;
                        },
                        tasks.main());
    }
}

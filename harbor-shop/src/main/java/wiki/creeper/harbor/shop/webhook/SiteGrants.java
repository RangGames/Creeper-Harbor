package wiki.creeper.harbor.shop.webhook;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.pearl.PearlManager;
import wiki.creeper.harbor.shop.pearl.PearlTx;

/** CreeperHarbor grants. Only committed receipts can enter the ACK queue. */
public final class SiteGrants implements AutoCloseable {
    record Grant(String order, WebPearls.Request request) {
        static Grant parse(JsonObject json) {
            String order = json.get("orderId").getAsString();
            String id = json.get("id").getAsString();
            String uuid = json.get("uuid").getAsString().replace("-", "");
            String pearls = json.get("pearls").getAsString();
            if (!order.matches("od_[a-zA-Z0-9_-]{8}")
                    || !id.matches("gr_[a-zA-Z0-9_-]{8}")
                    || !uuid.matches("[0-9a-fA-F]{32}")
                    || !pearls.matches("[1-9][0-9]{0,5}")
                    || Long.parseLong(pearls) > 100000) throw new IllegalArgumentException();
            UUID player =
                    UUID.fromString(
                            uuid.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
            UUID orderKey =
                    UUID.nameUUIDFromBytes(
                            ("creeper.wiki/" + order).getBytes(StandardCharsets.UTF_8));
            return new Grant(
                    order,
                    new WebPearls.Request(player, orderKey, id, Long.parseLong(pearls) * 10));
        }
    }

    interface Work {
        List<Grant> pending(PearlTx tx) throws SQLException;
    }

    @FunctionalInterface
    interface Store {
        List<Grant> commit(Work work) throws SQLException;
    }

    @FunctionalInterface
    interface Transport {
        JsonObject call(String suffix) throws IOException, InterruptedException;
    }

    private java.util.function.IntSupplier season = () -> 1;
    private Consumer<UUID> refundNotice = player -> {};
    private Consumer<UUID> mailNotice = player -> {};
    private boolean connected;
    private final Store db;
    private final Transport api;
    private final Consumer<String> alert;
    private final java.util.concurrent.ScheduledExecutorService worker =
            Executors.newSingleThreadScheduledExecutor(
                    Thread.ofVirtual().name("pearl-grants").factory());

    SiteGrants(Store db, Transport api, Consumer<String> alert) {
        this.db = db;
        this.api = api;
        this.alert = alert;
    }

    /**
     * The optional path is local to this server. Never fall back to a different key on file errors.
     */
    public static String readToken(
            String file, @org.jspecify.annotations.Nullable String environment) throws IOException {
        String token;
        if (file.isBlank()) {
            token = environment == null ? "" : environment;
        } else {
            var path = java.nio.file.Path.of(file);
            if (!path.isAbsolute()
                    || !java.nio.file.Files.isRegularFile(
                            path, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    || java.nio.file.Files.size(path) > 4096) throw new IllegalArgumentException();
            token = java.nio.file.Files.readString(path, StandardCharsets.UTF_8).stripTrailing();
        }
        if (token.length() < 24 || !token.chars().allMatch(c -> c >= 33 && c <= 126))
            throw new IllegalArgumentException();
        return token;
    }

    public static SiteGrants start(ShopRuntime rt, PearlManager pearls, String token) {
        if (token.length() < 24 || token.chars().anyMatch(Character::isWhitespace))
            throw new IllegalArgumentException();
        var client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        var sync =
                new SiteGrants(
                        work -> {
                            var committed = pearls.runBlocking(work::pending);
                            if (!committed.applied().isEmpty())
                                rt.tasks()
                                        .main()
                                        .execute(
                                                () -> {
                                                    pearls.afterCommit(committed);
                                                    var first = committed.changes().getFirst();
                                                    if (first.delta() > 0)
                                                        rt.notifyPlayer(
                                                                first.player(),
                                                                "PEARLS",
                                                                first.delta());
                                                });
                            return committed.value();
                        },
                        suffix -> {
                            var builder =
                                    HttpRequest.newBuilder(
                                                    URI.create(
                                                            "https://www.creeper.wiki/api/grants"
                                                                    + suffix))
                                            .timeout(
                                                    Duration.ofSeconds(
                                                            suffix.contains("/refund/") ? 22 : 12))
                                            .header(
                                                    "User-Agent",
                                                    "CreeperHarbor/1.0 (Play; grant sync)")
                                            .header("Accept", "application/json")
                                            .header("Authorization", "Bearer " + token)
                                            .header("Cache-Control", "no-store");
                            if (!suffix.isEmpty())
                                builder.POST(HttpRequest.BodyPublishers.noBody());
                            var response =
                                    client.send(
                                            builder.build(),
                                            HttpResponse.BodyHandlers.ofString(
                                                    StandardCharsets.UTF_8));
                            if (response.statusCode() != 200)
                                throw new IOException("Grant HTTP " + response.statusCode());
                            return JsonParser.parseString(response.body()).getAsJsonObject();
                        },
                        msg -> rt.tasks().main().execute(() -> rt.alert("web_grants", msg)));
        sync.season = rt::season;
        sync.refundNotice =
                player -> rt.tasks().main().execute(() -> rt.notifyPlayer(player, "WEB_REFUND", 0));
        sync.mailNotice =
                player ->
                        rt.tasks()
                                .main()
                                .execute(
                                        () ->
                                                rt.api()
                                                        .mail()
                                                        .ifPresent(
                                                                mail ->
                                                                        mail.notifyArrived(
                                                                                player)));
        var _ =
                sync.worker.scheduleWithFixedDelay(
                        () -> {
                            try {
                                sync.poll();
                                if (!sync.connected) rt.log().info("웹 후원 지급 목록 인증 확인");
                                sync.connected = true;
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            } catch (Exception failure) {
                                sync.connected = false;
                                rt.paymentWarning();
                                rt.log()
                                        .warn(
                                                "웹 진주 대기열 조회 실패 ({})",
                                                failure.getClass().getSimpleName());
                            }
                        },
                        5,
                        30,
                        TimeUnit.SECONDS);
        return sync;
    }

    static List<Grant> pending(PearlTx tx) throws SQLException {
        var out = new ArrayList<Grant>();
        try (var ps =
                        tx.connection()
                                .prepareStatement(
                                        "SELECT p.detail,r.uuid,r.order_id,r.payment,r.amount_krw FROM web_pearl_receipt r JOIN purchases p ON p.tx_id=CONCAT('web:',r.order_id) WHERE p.detail LIKE 'ACK_PENDING %' AND p.state='GRANTED' ORDER BY p.updated_at LIMIT 100");
                var row = ps.executeQuery()) {
            while (row.next())
                out.add(
                        new Grant(
                                row.getString(1).substring("ACK_PENDING ".length()),
                                new WebPearls.Request(
                                        UUID.fromString(row.getString(2)),
                                        UUID.fromString(row.getString(3)),
                                        row.getString(4),
                                        row.getLong(5))));
        }
        return out;
    }

    static List<Grant> credit(PearlTx tx, Grant grant) throws SQLException {
        var r = grant.request();
        var receipt = WebPearls.execute(tx, "grant", r);
        if (!receipt.state().equals("GRANTED")) throw new IllegalArgumentException();
        try (var ps =
                tx.connection()
                        .prepareStatement(
                                "UPDATE purchases SET detail=? WHERE tx_id=? AND (detail IS NULL OR detail=?)")) {
            ps.setString(1, "ACK_PENDING " + grant.order());
            ps.setString(2, r.ref());
            ps.setString(3, "ACK_PENDING " + grant.order());
            ps.executeUpdate();
        }
        try (var ps =
                tx.connection().prepareStatement("SELECT detail FROM purchases WHERE tx_id=?")) {
            ps.setString(1, r.ref());
            try (var row = ps.executeQuery()) {
                if (!row.next() || !("ACK_PENDING " + grant.order()).equals(row.getString(1)))
                    return List.of();
            }
        }
        return List.of(grant);
    }

    void ack(Grant grant) throws SQLException, IOException, InterruptedException {
        var r = grant.request();
        if (!r.payment().matches("gr_[A-Za-z0-9_-]{8}")) throw new IllegalArgumentException();
        var reply = api.call("/" + r.payment() + "/ack").getAsJsonObject("grant");
        if (!grant.equals(Grant.parse(reply))) throw new IllegalArgumentException();
        String status = reply.get("status").getAsString();
        boolean canceled = status.equals("canceled");
        if (!canceled && !status.equals("delivered")) throw new IllegalArgumentException();
        var delivered =
                db.commit(
                        tx -> {
                            if (canceled) {
                                var receipt = WebPearls.execute(tx, "status", r);
                                if (!receipt.spent()
                                        && receipt.remaining() == receipt.pearls()
                                        && receipt.state().equals("GRANTED"))
                                    WebPearls.execute(tx, "hold", r);
                            }
                            try (var ps =
                                    tx.connection()
                                            .prepareStatement(
                                                    "UPDATE purchases SET detail=? WHERE tx_id=? AND detail=?")) {
                                ps.setString(
                                        1,
                                        (canceled ? "RECOVERY_REQUIRED " : "DELIVERED ")
                                                + grant.order());
                                ps.setString(2, r.ref());
                                ps.setString(3, "ACK_PENDING " + grant.order());
                                if (ps.executeUpdate() != 1 || canceled) return List.of();
                            }
                            try (var ps =
                                    tx.connection()
                                            .prepareStatement(
                                                    "UPDATE web_pearl_receipt SET payment_provider=?,player_name=? WHERE order_id=?")) {
                                ps.setString(1, paymentMethod(reply));
                                ps.setString(
                                        2, displayValue(reply, "player", "[a-zA-Z0-9_]{3,16}"));
                                ps.setString(3, r.order().toString());
                                ps.executeUpdate();
                            }
                            letter(tx, grant, season.getAsInt(), Letter.CREDIT, 0, "");
                            return List.of(grant);
                        });
        if (!delivered.isEmpty()) mailNotice.accept(r.player());
        if (canceled) alert.accept("지급과 취소가 겹쳤습니다. 회수 확인 필요 " + grant.order() + " " + r.payment());
    }

    static String paymentMethod(JsonObject reply) {
        var provider =
                displayValue(
                        reply, "paymentProvider", "bank|payapp|toss|card|phone|naverpay|applepay");
        if ("payapp".equals(provider)) {
            var method = displayValue(reply, "paymentMethod", "card|phone|naverpay|applepay");
            if (!method.isEmpty()) return method;
        }
        return provider;
    }

    private static String displayValue(JsonObject reply, String key, String pattern) {
        var v = reply.get(key);
        if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) return "";
        String text = v.getAsString();
        return text.matches(pattern) ? text : "";
    }

    private enum Letter {
        CREDIT(
                "pearl_receipt",
                "크리퍼 랜드 · 진주 지급 완료",
                "후원해 주셔서 감사합니다!\n결제 금액 %,d원\n진주 %,d개를 지갑에 지급했습니다.\n따로 수령할 필요가 없습니다.\n주문 번호 %s"),
        HOLD(
                "pearl_hold",
                "크리퍼 랜드 · 환불 신청 접수",
                "환불 신청으로 진주를 잠갔습니다.\n결제 금액 %,d원\n잠긴 진주 %,d개는 환불 처리 중 사용할 수 없습니다.\n/진주에서 사용 가능한 수량을 확인하세요.\n주문 번호 %s"),
        REJECTED(
                "pearl_release",
                "크리퍼 랜드 · 환불 신청 거절",
                "관리자가 환불 신청을 거절했습니다.\n거절 사유: %4$s\n결제 금액 %1$,d원\n잠금이 해제되어 진주 %2$,d개를 다시 사용할 수 있습니다.\n주문 번호 %3$s"),
        WITHDRAWN(
                "pearl_release",
                "크리퍼 랜드 · 환불 신청 철회",
                "요청하신 대로 환불 신청을 철회했습니다.\n결제 금액 %,d원\n잠금이 해제되어 진주 %,d개를 다시 사용할 수 있습니다.\n주문 번호 %s"),
        RELEASE(
                "pearl_release",
                "크리퍼 랜드 · 진주 잠금 해제",
                "환불 신청으로 잠긴 진주가 해제되었습니다.\n결제 금액 %,d원\n진주 %,d개를 다시 사용할 수 있습니다.\n주문 번호 %s"),
        REFUND(
                "pearl_refund",
                "크리퍼 랜드 · 환불 완료",
                "후원 결제 환불이 완료되었습니다.\n환불 금액 %,d원\n해당 결제 건의 진주 %,d개를 회수했습니다.\n주문 번호 %s");
        final String source, sender, template;

        Letter(String source, String sender, String template) {
            this.source = source;
            this.sender = sender;
            this.template = template;
        }
    }

    private static Letter releaseLetter(JsonObject job) {
        return switch (displayValue(job, "releaseType", "admin_rejected|user_withdrawn")) {
            case "admin_rejected" -> Letter.REJECTED;
            case "user_withdrawn" -> Letter.WITHDRAWN;
            default -> Letter.RELEASE;
        };
    }

    // Only the public rejection message may appear in the letter. Metadata never gates an unlock.
    static String rejectionReason(JsonObject job) {
        var field = job.get("rejectReason");
        String reason =
                field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                        ? field.getAsString().replaceAll("[\\p{Cc}\\p{Cf}\\p{Z}]+", " ").strip()
                        : "";
        if (reason.isEmpty()) return "등록된 사유가 없습니다. 자세한 내용은 운영진에게 문의해 주세요.";
        return reason.codePointCount(0, reason.length()) > 200
                ? reason.substring(0, reason.offsetByCodePoints(0, 199)) + "…"
                : reason;
    }

    private static void letter(
            PearlTx tx, Grant grant, int currentSeason, Letter type, int attempt, String reason)
            throws SQLException {
        var r = grant.request();
        String body =
                String.format(
                        java.util.Locale.KOREA,
                        type.template,
                        r.won(),
                        r.won() / 10,
                        grant.order(),
                        reason);
        // Hold and release can recur on a new attempt. Preserve the original keys for final
        // receipts.
        String ref =
                type != Letter.CREDIT && type != Letter.REFUND ? r.ref() + ":" + attempt : r.ref();
        try (var ps =
                tx.connection()
                        .prepareStatement(
                                "INSERT INTO mailbox(uuid,season,kind,source,state,letter_sender,letter_body,ref_id) VALUES(?,?,'letter',?,'LETTER',?,?,?)")) {
            ps.setString(1, r.player().toString());
            ps.setInt(2, currentSeason);
            ps.setString(3, type.source);
            ps.setString(4, type.sender);
            ps.setString(5, body);
            ps.setString(6, ref);
            ps.executeUpdate();
        }
    }

    void poll() throws SQLException, IOException, InterruptedException {
        var seen = new HashSet<String>();
        for (var g : db.commit(SiteGrants::pending)) {
            seen.add(g.request().payment());
            try {
                ack(g);
            } catch (IOException | RuntimeException ex) {
                alert.accept("지급 완료 보고 재시도 " + g.order());
            }
        }
        var batch = api.call("");
        if (batch.has("refunds"))
            for (var entry : batch.getAsJsonArray("refunds")) {
                try {
                    var item = entry.getAsJsonObject();
                    var job = SiteRefund.parse(item);
                    var result = new java.util.concurrent.atomic.AtomicReference<String>();
                    var mail =
                            db.commit(
                                    tx -> {
                                        var applied = job.apply(tx);
                                        result.set(applied.result());
                                        if (!applied.newlyRecorded()) return List.of();
                                        if ("spent".equals(applied.result())) {
                                            PearlDiscord.enqueueRefund(
                                                    tx.connection(), job, "SPENT", "");
                                            return List.of();
                                        }
                                        Letter type =
                                                switch (applied.result()) {
                                                    case "held" -> Letter.HOLD;
                                                    case "released" -> releaseLetter(item);
                                                    case "recovered" -> Letter.REFUND;
                                                    default -> throw new IllegalStateException();
                                                };
                                        String reason =
                                                type == Letter.REJECTED
                                                        ? rejectionReason(item)
                                                        : "";
                                        letter(
                                                tx,
                                                job.grant(),
                                                season.getAsInt(),
                                                type,
                                                job.attempt(),
                                                reason);
                                        // The final recovery already has a ledger-backed Discord
                                        // receipt.
                                        if (type != Letter.REFUND)
                                            PearlDiscord.enqueueRefund(
                                                    tx.connection(), job, type.name(), reason);
                                        return List.of(job.grant());
                                    });
                    if (!mail.isEmpty()) {
                        var owner = job.grant().request().player();
                        mailNotice.accept(owner);
                        refundNotice.accept(owner);
                    }
                    var response =
                            api.call(
                                    "/"
                                            + job.grant().request().payment()
                                            + "/refund/"
                                            + job.attempt()
                                            + "/"
                                            + job.action()
                                            + "/"
                                            + result.get());
                    if (!response.get("accepted").getAsBoolean())
                        alert.accept("웹 환불 응답 대조 필요 " + job.grant().order());
                } catch (RuntimeException | IOException | SQLException ex) {
                    alert.accept("웹 환불 처리 확인 필요 (" + ex.getClass().getSimpleName() + ")");
                }
            }
        for (var entry : batch.getAsJsonArray("grants")) {
            try {
                var obj = entry.getAsJsonObject();
                if (!"pending".equals(obj.get("status").getAsString())) continue;
                var grant = Grant.parse(obj);
                if (!seen.add(grant.request().payment())) continue;
                for (var saved : db.commit(tx -> credit(tx, grant))) ack(saved);
            } catch (RuntimeException | IOException | SQLException ex) {
                alert.accept("웹 지급 처리 확인 필요 (" + ex.getClass().getSimpleName() + ")");
            }
        }
    }

    @Override
    public void close() {
        worker.shutdownNow();
    }
}

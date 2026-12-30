package wiki.creeper.harbor.shop.webhook;

import com.google.gson.Gson;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.data.ShopRepository;

/** Play is the sole consumer of committed events from all shared wallets. */
public final class PearlDiscord implements AutoCloseable {
    record Notice(String key, String state, String title, String text, int color) {}

    private static final int GREEN = 0x2BAA8A, BLUE = 0x4689DF, AMBER = 0xED9931;
    private static final Gson JSON = new Gson();
    private final java.util.concurrent.ScheduledExecutorService worker =
            Executors.newSingleThreadScheduledExecutor(
                    Thread.ofVirtual().name("pearl-discord").factory());
    private final HttpClient http =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
    private final ShopRuntime rt;
    private final URI hook;
    private final AtomicBoolean issue = new AtomicBoolean();
    private long nextAlert;
    private long retry;
    private boolean failed;

    public PearlDiscord(ShopRuntime rt, String url) {
        this.rt = rt;
        if (!url.matches("https://discord[.]com/api/webhooks/[0-9]{15,22}/[a-zA-Z0-9_-]{40,200}"))
            throw new IllegalArgumentException();
        hook = URI.create(url + "?wait=true");
        var _ = worker.scheduleWithFixedDelay(this::tick, 2, 5, TimeUnit.SECONDS);
    }

    public void warn() {
        issue.set(true);
    }

    static String reason(String code) {
        return switch (code) {
            case "TOPUP" -> "후원 진주 지급";
            case "SUBSCRIPTION_MONTHLY", "DONOR_MONTHLY" -> "정기 후원 진주 지급";
            case "SHOP_BUY" -> "상점 구매";
            case "SHOP_RETURN" -> "상품 철회 · 진주 복원";
            case "ADMIN_GRANT" -> "관리자 진주 지급";
            case "ADMIN_TAKE" -> "관리자 진주 회수";
            case "REFUND_REVERSAL" -> "후원 환불 · 진주 회수";
            case "CHARGEBACK_REVERSAL" -> "지급 취소 · 미회수분 정산";
            case "CHARGEBACK_RESTORE" -> "지급 취소 철회 · 진주 복원";
            case "GIFT" -> "선물 구매";
            case "PASS_REWARD" -> "패스 보상";
            case "PASS_PREMIUM" -> "프리미엄 패스 구매";
            case "PASS_LEVEL_BUY" -> "패스 레벨 구매";
            case "CHEST_OPEN" -> "보물함 열기";
            case "NAME_CHANGE" -> "이름 변경";
            default -> "진주 변동";
        };
    }

    static String person(@Nullable String name) {
        if (name == null || !name.matches("[a-zA-Z0-9_]{3,16}")) return "게임 계정";
        return name;
    }

    static String number(long n) {
        return String.format(Locale.ROOT, "%,d", n);
    }

    private static String paymentLabel(String provider) {
        return switch (provider) {
            case "payapp" -> "페이앱";
            case "card" -> "신용·체크카드";
            case "phone" -> "휴대폰 결제";
            case "naverpay" -> "네이버페이";
            case "applepay" -> "애플페이";
            case "bank" -> "계좌이체";
            case "toss" -> "토스페이먼츠";
            default -> "미확인";
        };
    }

    static void enqueueRefund(Connection c, SiteRefund job, String kind, String reason)
            throws SQLException {
        var request = job.grant().request();
        var view = ShopRepository.walletView(c, request.player());
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO pearl_refund_outbox(order_id,attempt,event_kind,public_reason,paid,free_balance,held) VALUES(?,?,?,?,?,?,?)")) {
            ps.setString(1, request.order().toString());
            ps.setInt(2, job.attempt());
            ps.setString(3, kind);
            ps.setString(4, reason);
            ps.setLong(5, view.wallet().paid());
            ps.setLong(6, view.wallet().free());
            ps.setLong(7, view.held());
            ps.executeUpdate();
        }
    }

    private static Notice refundNotice(java.sql.ResultSet rs) throws SQLException {
        String kind = rs.getString("event_kind");
        String title =
                switch (kind) {
                    case "HOLD" -> "🟠 환불 신청 접수";
                    case "REJECTED" -> "🔴 환불 신청 · 관리자 거절";
                    case "WITHDRAWN" -> "🔵 환불 신청 · 사용자 철회";
                    case "SPENT" -> "🟠 환불 신청 · 자동 환불 불가";
                    default -> "🔓 진주 잠금 해제";
                };
        long amount = rs.getLong("amount_krw");
        long paid = rs.getLong("paid"),
                free = rs.getLong("free_balance"),
                held = rs.getLong("held");
        var body =
                new StringBuilder("**닉네임**　`")
                        .append(person(rs.getString("nickname")))
                        .append("`")
                        .append("\n**결제 금액**　")
                        .append(number(amount))
                        .append("원")
                        .append("\n**결제 수단**　")
                        .append(paymentLabel(rs.getString("provider")))
                        .append("\n**환불 신청**　")
                        .append(rs.getInt("attempt"))
                        .append("회차 · 진주 ")
                        .append(number(amount / 10))
                        .append("개");
        if ("REJECTED".equals(kind)) {
            body.append("\n**거절 사유**　`")
                    .append(rs.getString("public_reason").replace('`', 'ˋ'))
                    .append("`");
        }
        body.append("\n**처리 상태**　")
                .append(
                        switch (kind) {
                            case "HOLD" -> "🔒 해당 진주 잠금 완료";
                            case "SPENT" -> "사용 이력 또는 잔량 부족 · 잠금 없음";
                            default -> "🔓 잠금 해제 완료";
                        });
        body.append("\n\n**보유 진주**　유료 ")
                .append(number(paid))
                .append("개 · 무료 ")
                .append(number(free))
                .append("개\n**사용 가능**　")
                .append(number(Math.max(0, paid + free - held)))
                .append("개 · 환불 잠금 ")
                .append(number(held))
                .append("개");
        int color =
                switch (kind) {
                    case "REJECTED" -> 0xDF4545;
                    case "SPENT", "HOLD" -> AMBER;
                    default -> BLUE;
                };
        return new Notice("r:" + rs.getLong("id"), kind, title, body.toString(), color);
    }

    static List<Notice> read(Connection c) throws SQLException {
        var out = new ArrayList<Notice>();
        try (var ps =
                        c.prepareStatement(
                                """
                SELECT p.tx_id,p.state,p.amount_krw,p.pearls,u.name,
                  CONCAT(p.state,':',IF(p.tx_id LIKE 'web:%',COALESCE(SUBSTRING_INDEX(p.detail,' ',1),''),''),':',COALESCE(m.refund_hold,0)) AS snapshot,
                  d.observed,p.kind
                FROM purchases p LEFT JOIN pearl_payment m ON p.uuid=m.uuid AND p.tx_id=m.payment_ref
                LEFT JOIN players u ON u.uuid=p.uuid
                LEFT JOIN pearl_discord_delivery d ON d.event_key=CONCAT('p:',p.tx_id)
                WHERE NOT (
                    (p.state='GRANTED' AND p.pearls>0 AND COALESCE(p.detail,'') NOT LIKE 'RECOVERY_REQUIRED %'
                      AND (p.tx_id LIKE 'web:%' OR (COALESCE(m.refund_hold,0)=0 AND COALESCE(d.observed,'') NOT LIKE '%:1'))
                      AND EXISTS (SELECT 1 FROM pearl_ledger l WHERE l.uuid=p.uuid AND l.ref_id=p.tx_id AND l.reason IN ('TOPUP','SUBSCRIPTION_MONTHLY')))
                    OR (p.state='REFUNDED' AND EXISTS (SELECT 1 FROM pearl_ledger l WHERE l.uuid=p.uuid AND l.ref_id=CONCAT('refund:',p.tx_id) AND l.reason='REFUND_REVERSAL'))
                )
                HAVING observed IS NULL OR observed<>snapshot
                ORDER BY p.updated_at,p.tx_id LIMIT 3
                """);
                var rs = ps.executeQuery()) {
            while (rs.next()) {
                String snapshot = rs.getString(6);
                String old = rs.getString(7);
                String title =
                        switch (rs.getString(2)) {
                            case "REFUNDED" -> "후원 환불 완료";
                            case "CHARGEBACK" -> "후원 지급 거절";
                            case "CHARGEBACK_WON" -> "후원 이의 제기 해결";
                            case "HELD" -> "후원 확인 필요";
                            case "GRANTED" -> {
                                if (snapshot.contains(":RECOVERY_REQUIRED:"))
                                    yield "지급과 취소 중복 · 회수 확인 필요";
                                if (snapshot.endsWith(":1")) yield "환불 검토 · 진주 사용 보류";
                                if (old != null && old.endsWith(":1")) yield "진주 사용 보류 해제";
                                if (snapshot.contains(":ACK_PENDING:")) yield "진주 지급 완료 · 웹 보고 대기";
                                yield "subscription".equals(rs.getString(8)) ? "정기 후원 완료" : "후원 완료";
                            }
                            default -> "후원 접수";
                        };
                out.add(
                        new Notice(
                                "p:" + rs.getString(1),
                                snapshot,
                                title,
                                person(rs.getString(5))
                                        + " · "
                                        + number(rs.getLong(3))
                                        + "원 · 진주 "
                                        + number(rs.getLong(4))
                                        + "개",
                                title.endsWith("완료") ? GREEN : AMBER));
            }
        }
        try (var ps =
                        c.prepareStatement(
                                """
            SELECT l.id,l.reason,l.delta,COALESCE(u.name,r.player_name) AS nickname,l.paid_delta,l.balance_after,
              w.paid_balance - COALESCE((SELECT SUM(later.paid_delta) FROM pearl_ledger later
                 WHERE later.uuid=l.uuid AND later.id>l.id),0) AS paid_after,
              p.tx_id,p.amount_krw,p.pearls,p.detail,m.spent,
              COALESCE(NULLIF(r.payment_provider,''),CASE
                WHEN r.payment LIKE 'payapp:%' THEN 'payapp'
                WHEN r.payment LIKE 'bank:%' THEN 'bank' ELSE '' END) AS provider
            FROM pearl_ledger l
            LEFT JOIN players u ON u.uuid=l.uuid
            LEFT JOIN pearl_wallet w ON w.uuid=l.uuid
            LEFT JOIN purchases p ON p.uuid=l.uuid AND p.tx_id=CASE
              WHEN l.reason IN ('TOPUP','SUBSCRIPTION_MONTHLY') THEN l.ref_id
              WHEN l.reason='REFUND_REVERSAL' AND LEFT(l.ref_id,7)='refund:' THEN SUBSTRING(l.ref_id,8) END
            LEFT JOIN web_pearl_receipt r ON r.uuid=l.uuid AND CONCAT('web:',r.order_id)=p.tx_id
            LEFT JOIN pearl_lot lot ON lot.uuid=l.uuid AND lot.source_ref=p.tx_id
            LEFT JOIN pearl_payment m ON m.uuid=l.uuid AND m.payment_ref=lot.payment_ref
            LEFT JOIN pearl_discord_delivery d ON d.event_key=CONCAT('l:',l.id)
            WHERE l.id>(SELECT CAST(observed AS UNSIGNED) FROM pearl_discord_delivery WHERE event_key='ledger-start')
              AND d.event_key IS NULL
              AND COALESCE(p.detail,'') NOT LIKE 'ACK_PENDING %'
              AND COALESCE(p.detail,'') NOT LIKE 'RECOVERY_REQUIRED %'
              AND (l.reason <> 'REFUND_REVERSAL' OR NOT EXISTS (
                SELECT 1 FROM pearl_refund_outbox q WHERE q.order_id=r.order_id))
            ORDER BY l.id LIMIT 4
            """);
                var rs = ps.executeQuery()) {
            while (rs.next()) out.add(ledgerNotice(rs));
        }
        try (var ps =
                        c.prepareStatement(
                                """
            SELECT q.*,r.amount_krw,COALESCE(r.payment_provider,'') AS provider,
                   COALESCE(u.name,r.player_name) AS nickname
            FROM pearl_refund_outbox q
            JOIN web_pearl_receipt r ON r.order_id=q.order_id
            LEFT JOIN players u ON u.uuid=r.uuid
            ORDER BY q.id LIMIT 3
            """);
                var rs = ps.executeQuery()) {
            while (rs.next()) out.add(refundNotice(rs));
        }
        return out;
    }

    private static String signed(long n) {
        return (n > 0 ? "+" : "") + number(n) + "개";
    }

    private static Notice ledgerNotice(java.sql.ResultSet rs) throws SQLException {
        String code = rs.getString("reason");
        long delta = rs.getLong("delta");
        String title = reason(code);
        int color = delta >= 0 ? GREEN : BLUE;
        var body =
                new StringBuilder("**닉네임**　`").append(person(rs.getString("nickname"))).append("`");
        if (rs.getString("tx_id") != null) {
            boolean refund = "REFUND_REVERSAL".equals(code);
            title =
                    refund
                            ? "🔴 후원 환불 완료"
                            : "SUBSCRIPTION_MONTHLY".equals(code) ? "🟢 정기 후원 완료" : "🟢 후원 완료";
            color = refund ? 0xDF4545 : GREEN;
            String method = paymentLabel(rs.getString("provider"));
            body.append(refund ? "\n**환불 금액**　" : "\n**결제 금액**　")
                    .append(number(rs.getLong("amount_krw")))
                    .append("원")
                    .append(refund ? "\n**회수 진주**　" : "\n**지급 진주**　")
                    .append(signed(delta))
                    .append("\n**결제 수단**　")
                    .append(method);
            if (refund) {
                body.append("\n**사용 이력**　")
                        .append(
                                rs.getObject("spent") == null
                                        ? "미확인"
                                        : rs.getBoolean("spent") ? "있음" : "없음")
                        .append("\n**회수 상태**　")
                        .append(-delta == rs.getLong("pearls") ? "✅ 완료" : "⚠️ 일부 회수");
            } else {
                body.append("\n**지급 상태**　✅ 지급 완료");
                // DELIVERED and the receipt letter are committed together.
                String detail = rs.getString("detail");
                if (detail != null
                        && detail.startsWith("DELIVERED ")
                        && rs.getString("tx_id").startsWith("web:"))
                    body.append("\n**우편 발송**　✅ 완료");
            }
        } else body.append("\n**진주 변동**　").append(signed(delta));
        if (rs.getObject("paid_delta") != null) {
            long paid = rs.getLong("paid_delta");
            body.append("\n**변동 내역**　유료 ")
                    .append(signed(paid))
                    .append(" · 무료 ")
                    .append(signed(delta - paid));
        }
        if (rs.getObject("balance_after") != null && rs.getObject("paid_after") != null) {
            long total = rs.getLong("balance_after"), paid = rs.getLong("paid_after");
            body.append("\n\n**거래 후 잔액**　총 ")
                    .append(number(total))
                    .append("개")
                    .append("\n유료 ")
                    .append(number(paid))
                    .append("개 · 무료 ")
                    .append(number(total - paid))
                    .append("개");
        }
        return new Notice("l:" + rs.getLong("id"), "sent", title, body.toString(), color);
    }

    static void mark(Connection c, List<Notice> notices) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO pearl_discord_delivery(event_key,observed) VALUES(?,?) ON DUPLICATE KEY UPDATE observed=VALUES(observed)")) {
            for (var n : notices) {
                if (n.key().startsWith("r:")) continue;
                ps.setString(1, n.key());
                ps.setString(2, n.state());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (var ps = c.prepareStatement("DELETE FROM pearl_refund_outbox WHERE id=?")) {
            for (var n : notices)
                if (n.key().startsWith("r:")) {
                    ps.setLong(1, Long.parseLong(n.key().substring(2)));
                    ps.addBatch();
                }
            ps.executeBatch();
        }
    }

    static String payload(List<Notice> notices) {
        return JSON.toJson(
                Map.of(
                        "allowed_mentions",
                        Map.of("parse", List.of()),
                        "embeds",
                        notices.stream()
                                .map(
                                        n ->
                                                Map.of(
                                                        "title",
                                                        n.title(),
                                                        "description",
                                                        n.text(),
                                                        "color",
                                                        n.color(),
                                                        "footer",
                                                        Map.of("text", "Creeper Land · 후원 시스템")))
                                .toList()));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        if (now < retry) return;
        try {
            List<Notice> batch = rt.api().database().tx(PearlDiscord::read);
            boolean warn = batch.size() < 10 && now >= nextAlert && issue.getAndSet(false);
            if (warn)
                batch.add(
                        new Notice(
                                "ops",
                                "warning",
                                "웹 후원 연동 확인 필요",
                                "지급 대기열 조회 또는 완료 보고에 실패했습니다. Play 서버 로그를 확인해 주세요.",
                                AMBER));
            if (batch.isEmpty()) return;
            try {
                var req =
                        HttpRequest.newBuilder(hook)
                                .timeout(Duration.ofSeconds(10))
                                .header("Content-Type", "application/json")
                                .header("User-Agent", "DiscordBot (https://www.creeper.wiki, 1.0)")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                payload(batch), StandardCharsets.UTF_8))
                                .build();
                var res = http.send(req, HttpResponse.BodyHandlers.discarding());
                if (res.statusCode() / 100 != 2) {
                    long delay =
                            res.headers()
                                    .firstValue("Retry-After")
                                    .map(v -> v.matches("[0-9]{1,6}") ? Long.parseLong(v) : 30L)
                                    .orElse(30L);
                    retry = now + Math.max(delay, 10) * 1000;
                    throw new IOException();
                }
            } catch (Exception failure) {
                if (warn) issue.set(true);
                throw failure;
            }
            if (warn) nextAlert = now + 600000;
            rt.api()
                    .database()
                    .tx(
                            c -> {
                                mark(c, batch);
                                return 0;
                            });
            if (failed) rt.log().info("진주 디스코드 알림 전송 복구");
            failed = false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            retry = Math.max(retry, now + 15000);
            if (!failed)
                rt.log().warn("진주 디스코드 알림 전송 실패, 재시도 예정 ({})", failure.getClass().getSimpleName());
            failed = true;
        }
    }

    @Override
    public void close() {
        worker.shutdownNow();
    }
}

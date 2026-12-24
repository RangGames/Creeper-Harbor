package wiki.creeper.harbor.jobs.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.OfflineAdmin;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.data.JobsRepository;
import wiki.creeper.harbor.jobs.service.JobAdjustments.Operation;
import wiki.creeper.harbor.jobs.service.JobProgression.Progress;

public final class OfflineJobs implements OfflineAdmin {
    private final JobsManager jobs;

    public OfflineJobs(JobsManager jobs) {
        this.jobs = jobs;
    }

    @Override
    public @Nullable Edit prepare(String[] a) {
        if (a.length < 3 || !a[0].equals("jobs")) return null;
        boolean level = a[1].equals("level");
        boolean info = a[1].equals("info");
        if (a[1].equals("reset")) return reset(a);
        if (a[1].equals("tier")) return tier(a);
        if (a[1].equals("cooldown"))
            return (c, id, season, ledger) -> {
                try (var ps =
                        c.prepareStatement(
                                "UPDATE jobs_state SET capstone_used_at=NULL WHERE uuid=? AND season=?")) {
                    ps.setString(1, id.toString());
                    ps.setInt(2, season);
                    ps.executeUpdate();
                    return "궁극기 재사용 대기시간을 초기화했습니다.";
                }
            };
        if (!level && !info && !a[1].equals("exp")) return null;
        var curve = jobs.curve();
        int[] caps = {
            0,
            jobs.levelCap(JobTier.FIRST),
            jobs.levelCap(JobTier.SECOND),
            jobs.levelCap(JobTier.THIRD)
        };
        return progress(a, curve, caps);
    }

    static Edit progress(String[] a, LevelCurve curve, int[] caps) {
        boolean level = a[1].equals("level");
        boolean info = a[1].equals("info");
        var op = info ? Operation.RESET : Operation.valueOf(a[2].toUpperCase(Locale.ROOT));
        long amount = op == Operation.RESET ? 0 : Long.parseLong(a[4]);
        return (c, id, season, ledger) -> {
            try (var ps =
                    c.prepareStatement(
                            "SELECT job_line,job_tier,level,exp FROM player_season WHERE uuid=? AND season=? FOR UPDATE")) {
                ps.setString(1, id.toString());
                ps.setInt(2, season);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) return "이번 시즌에 접속한 기록이 없습니다.";
                    int tier = rs.getInt(2);
                    var before = new Progress(rs.getInt(3), rs.getLong(4), overflow(c, id, season));
                    if (info)
                        return (rs.getString(1) == null ? "기본" : rs.getString(1))
                                + " "
                                + tier
                                + "차 · "
                                + describe(before);
                    int cap = caps[tier];
                    boolean grant = !level && op == Operation.ADD;
                    var next =
                            grant
                                    ? JobProgression.advance(
                                            curve,
                                            before.level(),
                                            before.exp(),
                                            before.overflow(),
                                            amount,
                                            cap)
                                    : JobAdjustments.edit(curve, cap, before, level, op, amount);
                    if (!before.equals(next)) {
                        write(c, id, season, next);
                        if (grant)
                            for (int lv = before.level() + 1; lv <= next.level(); lv++)
                                reward(c, id, season, lv, ledger);
                    }
                    return describe(before) + " → " + describe(next);
                }
            }
        };
    }

    private static Edit tier(String[] a) {
        var tier = JobTier.of(Integer.parseInt(a[3]));
        return (c, id, season, ledger) -> {
            try (var ps =
                    c.prepareStatement(
                            "SELECT job_line FROM player_season WHERE uuid=? AND season=? FOR UPDATE")) {
                ps.setString(1, id.toString());
                ps.setInt(2, season);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) return "이번 시즌 기록이 없습니다.";
                    String key = a.length > 4 ? a[4].toLowerCase(Locale.ROOT) : rs.getString(1);
                    var line =
                            key == null
                                    ? JobLine.EXPLORE
                                    : Keyed.fromKey(JobLine.class, key).orElse(null);
                    if (line == null) return "직업 계열을 확인해 주세요.";
                    JobsRepository.updateJob(
                            c, id, new SeasonId(season), tier == JobTier.FIRST ? null : line, tier);
                    return tier.level() + "차 직업으로 변경했습니다.";
                }
            }
        };
    }

    private Edit reset(String[] a) {
        var nodes = java.util.Map.copyOf(jobs.nodes());
        String scope = a[3];
        return (c, id, season, ledger) -> {
            if (!JobsManager.RESET_SCOPES.contains(scope)) return "초기화 범위를 확인해 주세요.";
            var sid = new SeasonId(season);
            var data = JobsRepository.load(c, id, sid);
            var removed =
                    data.skills().keySet().stream()
                            .filter(
                                    key -> {
                                        var node = nodes.get(key);
                                        boolean common =
                                                node != null
                                                        && node.kind() == SkillNode.Kind.COMMON;
                                        return scope.equals("all")
                                                || scope.equals("common") == common;
                                    })
                            .toList();
            long amount =
                    a.length > 4 && Boolean.parseBoolean(a[4])
                            ? SkillAllocator.pointsIn(nodes, data, n -> removed.contains(n.id()))
                            : 0;
            if (amount > 0)
                ledger.apply(
                        c,
                        new LedgerEntry(
                                id,
                                Currency.MULBINEUL,
                                amount,
                                LedgerReason.SKILL_REFUND,
                                "adm:" + UUID.randomUUID()));
            JobsRepository.deleteNodes(c, id, sid, removed);
            return "스킬 " + removed.size() + "개 초기화 · 환급 " + amount;
        };
    }

    private static String describe(Progress p) {
        return "Lv." + p.level() + " EXP " + p.exp() + " (대기 " + p.overflow() + ")";
    }

    private static long overflow(Connection c, UUID id, int season) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT overflow_exp FROM jobs_state WHERE uuid=? AND season=? FOR UPDATE")) {
            ps.setString(1, id.toString());
            ps.setInt(2, season);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    private static void write(Connection c, UUID id, int season, Progress p) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "UPDATE player_season SET level=?,exp=? WHERE uuid=? AND season=?")) {
            ps.setInt(1, p.level());
            ps.setLong(2, p.exp());
            ps.setString(3, id.toString());
            ps.setInt(4, season);
            ps.executeUpdate();
        }
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO jobs_state(uuid,season,overflow_exp) VALUES(?,?,?) ON DUPLICATE KEY UPDATE overflow_exp=VALUES(overflow_exp)")) {
            ps.setString(1, id.toString());
            ps.setInt(2, season);
            ps.setLong(3, p.overflow());
            ps.executeUpdate();
        }
    }

    // Same idempotency key as JobProgression, in the same transaction as the level change.
    private static void reward(Connection c, UUID id, int season, int lv, LedgerWriter ledger)
            throws SQLException {
        String ref = "lvl:" + season + ":" + id + ":" + lv;
        try (var ps =
                c.prepareStatement(
                        "SELECT 1 FROM ledger WHERE uuid=? AND currency='MULBINEUL' AND reason='LEVEL_UP' AND ref_id=?")) {
            ps.setString(1, id.toString());
            ps.setString(2, ref);
            try (var rs = ps.executeQuery()) {
                if (rs.next()) return;
            }
        }
        ledger.apply(c, new LedgerEntry(id, Currency.MULBINEUL, 1, LedgerReason.LEVEL_UP, ref));
    }
}

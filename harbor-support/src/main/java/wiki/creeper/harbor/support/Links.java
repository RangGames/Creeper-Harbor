package wiki.creeper.harbor.support;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.*;

final class Links {
    record Owner(String guild, String discord) {}

    record Account(UUID player, String name) {}

    record Link(Owner owner, Account account, String version) {}

    record Challenge(String id, Owner owner, String username, String hash, long expires) {}

    record Pending(Challenge challenge, Account account, long deadline) {}

    record Grant(Link link, String ticket, String scope, long expires) {}

    record Code(String value, Challenge challenge) {}

    static final class Failure extends RuntimeException {
        final int status;

        Failure(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private final Clock clock;
    private final Path path;
    private final Gson gson = new Gson();
    private final SecureRandom random = new SecureRandom();
    private final Map<Owner, Link> links = new HashMap<>();
    private final Map<String, Challenge> codes = new HashMap<>();
    private final Map<String, Pending> prompts = new HashMap<>();
    private final Map<String, Account> accepted = new HashMap<>();
    private final Map<String, Grant> sessions = new HashMap<>();
    private final Map<String, Deque<Long>> attempts = new HashMap<>();

    Links(Path path, Clock clock) throws IOException {
        this.clock = clock;
        this.path = path;
        if (Files.exists(path)) {
            var saved = Objects.requireNonNull(gson.fromJson(Files.readString(path), Link[].class));
            for (Link link : saved) {
                if (links.containsKey(link.owner()) || find(link.account().player()).isPresent())
                    throw new IOException("Duplicate account");
                links.put(link.owner(), link);
            }
        }
    }

    private void persist(Map<Owner, Link> next) throws IOException {
        var tmp = Files.createTempFile(path.getParent(), "links", ".tmp");
        try {
            Files.writeString(tmp, gson.toJson(next.values()));
            Files.move(
                    tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            links.clear();
            links.putAll(next);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static String digest(String s) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private long time() {
        return clock.instant().getEpochSecond();
    }

    private void clean() {
        long now = time();
        codes.values().removeIf(c -> c.expires() <= now);
        prompts.values()
                .removeIf(p -> p.deadline() <= now || !codes.containsKey(p.challenge().id()));
        accepted.keySet().retainAll(codes.keySet());
        sessions.values().removeIf(g -> g.expires() <= now);
        attempts.values().removeIf(q -> q.isEmpty() || q.getLast() <= now - 600);
    }

    private void limit(String key, int max) {
        clean();
        var q = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!q.isEmpty() && q.getFirst() <= time() - 600) q.removeFirst();
        if (q.size() >= max) throw new Failure(429, "limited");
        q.addLast(time());
    }

    synchronized Code start(Owner owner, String username) {
        limit("start" + owner, 5);
        if (links.containsKey(owner)) throw new Failure(409, "link_conflict");
        codes.values().removeIf(c -> c.owner().equals(owner));
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        var s = new StringBuilder();
        for (int i = 0; i < 10; i++) s.append(alphabet.charAt(random.nextInt(alphabet.length())));
        String hash = digest(s.toString());
        if (codes.values().stream().anyMatch(c -> c.hash().equals(hash)))
            throw new Failure(503, "retry");
        var c = new Challenge(UUID.randomUUID().toString(), owner, username, hash, time() + 300);
        codes.put(c.id(), c);
        return new Code(s.toString(), c);
    }

    synchronized Pending enter(Account a, String code) {
        limit("player" + a.player(), 5);
        if (find(a.player()).isPresent()) throw new Failure(409, "link_conflict");
        String hash = digest(code.trim().toUpperCase(Locale.ROOT));
        var c =
                codes.values().stream()
                        .filter(v -> v.hash().equals(hash))
                        .findFirst()
                        .orElseThrow(Links::expired);
        if (prompts.containsKey(c.id()) || accepted.containsKey(c.id())) throw expired();
        var p = new Pending(c, a, Math.min(c.expires(), time() + 60));
        prompts.put(c.id(), p);
        return p;
    }

    synchronized void approve(Pending p, boolean yes) {
        clean();
        String id = p.challenge().id();
        if (!prompts.remove(id, p)) throw expired();
        if (yes) accepted.put(id, p.account());
        else codes.remove(id);
    }

    private static Failure expired() {
        return new Failure(410, "expired");
    }

    synchronized Optional<Account> status(Owner owner, String id) {
        clean();
        var c = codes.get(id);
        if (c == null || !owner.equals(c.owner())) throw expired();
        return Optional.ofNullable(accepted.get(id));
    }

    synchronized void cancel(Owner owner, String id) {
        status(owner, id);
        codes.remove(id);
        clean();
    }

    synchronized Link confirm(Owner owner, String id) throws IOException {
        var a = status(owner, id).orElseThrow(() -> new Failure(409, "game_confirmation_required"));
        if (find(a.player()).isPresent() || links.containsKey(owner))
            throw new Failure(409, "link_conflict");
        var l = new Link(owner, a, UUID.randomUUID().toString());
        var next = new HashMap<>(links);
        next.put(owner, l);
        persist(next);
        codes.remove(id);
        accepted.forEach(
                (key, v) -> {
                    if (v.player().equals(a.player())) codes.remove(key);
                });
        prompts.forEach(
                (key, v) -> {
                    if (v.account().player().equals(a.player())) codes.remove(key);
                });
        clean();
        return l;
    }

    synchronized Optional<Link> find(UUID player) {
        return links.values().stream().filter(l -> l.account().player().equals(player)).findFirst();
    }

    synchronized Optional<Link> current(Owner owner) {
        return Optional.ofNullable(links.get(owner));
    }

    private Link checked(Owner owner, String version) {
        return current(owner)
                .filter(l -> l.version().equals(version))
                .orElseThrow(() -> new Failure(403, "link_required"));
    }

    synchronized void revoke(Owner owner, String version) throws IOException {
        var l = checked(owner, version);
        var next = new HashMap<>(links);
        next.remove(owner);
        persist(next);
        sessions.values().removeIf(g -> g.link().equals(l));
    }

    synchronized String issue(Owner owner, String version, String ticket, String scope) {
        limit("session" + owner, 40);
        if (!Set.of("ledger", "quests").contains(scope)) throw new Failure(403, "scope_denied");
        var g = new Grant(checked(owner, version), ticket, scope, time() + 300);
        String token = UUID.randomUUID().toString();
        sessions.put(token, g);
        return token;
    }

    synchronized Grant check(Owner owner, String token, String ticket, String scope) {
        clean();
        var g = sessions.get(token);
        if (g == null) throw expired();
        if (!g.link().owner().equals(owner)
                || !ticket.equals(g.ticket())
                || !scope.equals(g.scope())) throw new Failure(403, "scope_denied");
        checked(owner, g.link().version());
        return g;
    }
}

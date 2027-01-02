package wiki.creeper.harbor.support;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import wiki.creeper.harbor.support.Links.*;

final class SupportApi implements AutoCloseable {
    interface Reader {
        Map<String, Object> read(
                UUID player, String scope, String currency, String key, String session)
                throws Exception;
    }

    private final Links links;
    private final HttpServer server;
    private final Reader reader;
    private final byte[] auth;
    private final Path audit;
    private final Gson gson = new Gson();
    private final Set<Owner> busy = ConcurrentHashMap.newKeySet();
    private final Semaphore slots = new Semaphore(16);
    private final Map<String, Long> requests = new LinkedHashMap<>();
    private final Map<Owner, Long> nextRead = new ConcurrentHashMap<>();
    private final String guild;

    SupportApi(
            Links links,
            Reader reader,
            String token,
            String guild,
            Path audit,
            int port,
            Executor executor)
            throws IOException {
        this.links = links;
        this.reader = reader;
        this.guild = guild;
        this.audit = audit;
        if (token.length() < 40) throw new IllegalArgumentException();
        auth = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        server =
                HttpServer.create(
                        new InetSocketAddress(InetAddress.ofLiteral("127.0.0.1"), port), 32);
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange x) throws IOException {
        try (x) {
            if (!slots.tryAcquire()) {
                send(x, 429, Map.of("error", "limited"));
                return;
            }
            try {
                String header =
                        Objects.toString(x.getRequestHeaders().getFirst("Authorization"), "");
                if (!MessageDigest.isEqual(auth, header.getBytes(StandardCharsets.UTF_8)))
                    throw new Failure(401, "unauthorized");
                String route = x.getRequestURI().getRawPath();
                if (!x.getRequestMethod().equals("POST")
                        || !route.startsWith("/v1/support/")
                        || x.getRequestURI().getRawQuery() != null)
                    throw new Failure(404, "not_found");
                var bytes = x.getRequestBody().readNBytes(4097);
                if (bytes.length > 4096) throw new Failure(413, "too_large");
                var root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
                if (!root.isJsonObject()) throw new Failure(400, "bad_request");
                var values = new HashMap<String, String>();
                for (var e : root.getAsJsonObject().entrySet()) {
                    if (!e.getValue().isJsonPrimitive()
                            || !e.getValue().getAsJsonPrimitive().isString())
                        throw new Failure(400, "bad_request");
                    values.put(e.getKey(), e.getValue().getAsString());
                }
                var result = dispatch(route.substring("/v1/support/".length()), values);
                send(x, 200, result);
            } catch (Failure e) {
                send(x, e.status, Map.of("error", String.valueOf(e.getMessage())));
            } catch (IllegalArgumentException | JsonParseException e) {
                send(x, 400, Map.of("error", "bad_request"));
            } catch (Exception e) {
                send(x, 503, Map.of("error", "unavailable"));
            } finally {
                slots.release();
            }
        }
    }

    private void send(HttpExchange x, int status, Object data) throws IOException {
        byte[] bytes = gson.toJson(data).getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(status, bytes.length);
        x.getResponseBody().write(bytes);
    }

    private static String field(Map<String, String> f, String key, String regex) {
        String s = f.get(key);
        if (s == null || !s.matches(regex)) throw new Failure(400, "bad_" + key);
        return s;
    }

    private static String id(Map<String, String> f, String key) {
        return field(f, key, "[A-Za-z0-9_-]{1,80}");
    }

    private synchronized void reserve(String request) {
        long now = System.currentTimeMillis();
        requests.values().removeIf(v -> v <= now);
        if (requests.size() >= 10000) throw new Failure(429, "limited");
        if (requests.putIfAbsent(request, now + 600000) != null)
            throw new Failure(409, "duplicate_request");
    }

    private synchronized void log(Owner o, String route, String request, String result)
            throws IOException {
        var today = LocalDate.now(ZoneOffset.UTC);
        Files.writeString(
                audit.resolve(today + ".log"),
                Instant.now()
                        + " "
                        + Links.digest(o.toString()).substring(0, 20)
                        + " "
                        + route
                        + " "
                        + Links.digest(request).substring(0, 16)
                        + " "
                        + result
                        + "\n",
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }

    static void prune(Path audit) throws IOException {
        var cutoff = LocalDate.now(ZoneOffset.UTC).minusDays(30) + ".log";
        try (var paths = Files.list(audit)) {
            for (Path p : paths.toList()) {
                String name = p.getFileName().toString();
                if (name.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}\\.log") && name.compareTo(cutoff) < 0)
                    Files.deleteIfExists(p);
            }
        }
    }

    Map<String, Object> dispatch(String route, Map<String, String> f) throws Exception {
        if (route.equals("health") && f.isEmpty()) return Map.of("status", "ok", "version", 1);
        var owner =
                new Owner(
                        field(f, "guild_id", "[1-9][0-9]{5,19}"),
                        field(f, "discord_id", "[1-9][0-9]{5,19}"));
        if (!guild.isEmpty() && !guild.equals(owner.guild())) throw new Failure(403, "wrong_guild");
        var allowed = new HashSet<>(Set.of("guild_id", "discord_id", "request_id"));
        allowed.addAll(
                switch (route) {
                    case "links/start" -> Set.of("username");
                    case "links/confirm", "links/status", "links/cancel" -> Set.of("challenge_id");
                    case "links/revoke" -> Set.of("link_version");
                    case "sessions" -> Set.of("link_version", "scope", "ticket_id");
                    case "ledger" -> Set.of("ticket_id", "session", "currency");
                    case "quests" -> Set.of("ticket_id", "session", "quest_key");
                    default -> throw new Failure(404, "not_found");
                });
        if (!allowed.containsAll(f.keySet())) throw new Failure(400, "unexpected_field");
        String request = id(f, "request_id");
        reserve(request);
        String result = "failed";
        try {
            var data = run(route, f, owner);
            result = "ok";
            return data;
        } catch (Failure e) {
            result = Integer.toString(e.status);
            throw e;
        } finally {
            log(owner, route, request, result);
        }
    }

    private static Map<String, Object> linked(Link l) {
        return Map.of(
                "status", "linked", "player_name", l.account().name(), "link_version", l.version());
    }

    private Map<String, Object> run(String route, Map<String, String> f, Owner owner)
            throws Exception {
        switch (route) {
            case "links/start" -> {
                var code = links.start(owner, field(f, "username", "[a-zA-Z0-9_.]{1,32}"));
                return Map.of(
                        "challenge_id",
                        code.challenge().id(),
                        "code",
                        code.value(),
                        "expires_at",
                        Instant.ofEpochSecond(code.challenge().expires()).toString());
            }
            case "links/status" -> {
                if (!f.containsKey("challenge_id"))
                    return links.current(owner)
                            .map(SupportApi::linked)
                            .orElse(Map.of("status", "unlinked"));
                var a = links.status(owner, id(f, "challenge_id"));
                return a.<Map<String, Object>>map(
                                v -> Map.of("status", "confirm", "player_name", v.name()))
                        .orElse(Map.of("status", "pending"));
            }
            case "links/confirm" -> {
                return linked(links.confirm(owner, id(f, "challenge_id")));
            }
            case "links/cancel" -> {
                links.cancel(owner, id(f, "challenge_id"));
                return Map.of("status", "cancelled");
            }
            case "links/revoke" -> {
                links.revoke(owner, id(f, "link_version"));
                return Map.of("status", "unlinked");
            }
            case "sessions" -> {
                return Map.of(
                        "session",
                        links.issue(
                                owner, id(f, "link_version"), id(f, "ticket_id"), id(f, "scope")),
                        "expires_in",
                        300);
            }
            default -> {
                String session = id(f, "session"), ticket = id(f, "ticket_id");
                var grant = links.check(owner, session, ticket, route);
                String currency =
                        route.equals("ledger") ? field(f, "currency", "gold|mulbineul") : "";
                String key = f.containsKey("quest_key") ? id(f, "quest_key") : "";
                if (!busy.add(owner)) throw new Failure(429, "limited");
                try {
                    long now = System.currentTimeMillis();
                    if (nextRead.getOrDefault(owner, 0L) > now) throw new Failure(429, "limited");
                    nextRead.values().removeIf(v -> v <= now);
                    nextRead.put(owner, now + 1000);
                    var rows =
                            new HashMap<>(
                                    reader.read(
                                            grant.link().account().player(),
                                            route,
                                            currency,
                                            key,
                                            session));
                    rows.put("as_of", Instant.now().toString());
                    rows.put(
                            "status",
                            rows.get("rows") instanceof List<?> list && list.isEmpty()
                                    ? "empty"
                                    : "ok");
                    links.check(owner, session, ticket, route);
                    return rows;
                } finally {
                    busy.remove(owner);
                }
            }
        }
    }
}

package in.cybrixlabs.guard;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Everything the platforms share. Java 8 and the JDK only, so it runs unchanged on every server. */
public final class Guard implements Core {
    private static final long CLEAN_MS = 10 * 60_000L;
    private static final long FLAGGED_MS = 60_000L; // short, so whitelisting a player works within a minute
    private static final int CACHE_MAX = 20_000;
    /** Players reported per address while its verdict is remembered. A crowd of bots on one address must not eat the quota. */
    private static final int PLAYERS_MAX = 3;
    /** More on a flagged address: someone behind it may be whitelisted by name, and only a request can tell. */
    private static final int FLAGGED_PLAYERS_MAX = 10;
    private static final Pattern BY_NAME = Pattern.compile("\"player\"\\s*:\\s*\"whitelisted\"");
    private static final Pattern FLAGGED = Pattern.compile("\"flagged\"\\s*:\\s*(true|false)");
    private static final Pattern SCORE = Pattern.compile("\"score\"\\s*:\\s*(\\d{1,3})");
    private static final Pattern KEY = Pattern.compile("\"key\"\\s*:\\s*\"(cg_[\\w-]{20,100})\"");

    private final File folder;
    private final Consumer<String> info;
    private final Consumer<String> warn;
    private final Map<String, Verdict> cache = new ConcurrentHashMap<>();
    private volatile Map<String, String> config = new HashMap<>();
    private volatile long pausedUntil;

    public Guard(File folder, Consumer<String> info, Consumer<String> warn) {
        this.folder = folder;
        this.info = info;
        this.warn = warn;
        reload();
    }

    private static final class Verdict {
        final boolean flagged;
        final int score;
        /** The player is whitelisted by name, so this says nothing about others on the same address. */
        final boolean byName;
        final long until;
        final Set<UUID> players = ConcurrentHashMap.newKeySet();

        Verdict(boolean flagged, int score, boolean byName) {
            this.flagged = flagged;
            this.score = score;
            this.byName = byName;
            this.until = System.currentTimeMillis() + (flagged ? FLAGGED_MS : CLEAN_MS);
        }
    }

    /** No trustworthy answer. New requests pause for a while, so an outage does not slow down every login. */
    private static final class Unavailable extends Exception {
        final long pauseMs;

        Unavailable(String message, long pauseMs) {
            super(message);
            this.pauseMs = pauseMs;
        }
    }

    /** Reads config.yml, creating it on first run. False when the API key is missing. */
    public boolean reload() {
        Map<String, String> next = new HashMap<>();
        File file = new File(folder, "config.yml");
        try {
            if (!file.exists()) {
                Files.createDirectories(folder.toPath());
                try (InputStream in = Guard.class.getResourceAsStream("/config.yml")) {
                    Files.copy(in, file.toPath());
                }
            }
            next = parse(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            warn.accept("Could not read " + file + ": " + e.getMessage());
        }
        config = next;
        cache.clear();
        pausedUntil = 0;
        if (get("api-key", "").isEmpty()) {
            warn.accept("This server is not linked yet, so nobody is being checked. Get a code at " + url() + "/dashboard/minecraft and run /cybrixguard link <code>");
            return false;
        }
        if (get("api-url", "").startsWith("http://")) warn.accept("api-url is not https, so your API key is sent unencrypted");
        return true;
    }

    /** The config is flat "key: value" YAML. The platforms do not share a YAML library, and this needs none. */
    static Map<String, String> parse(List<String> lines) {
        Map<String, String> out = new HashMap<>();
        for (String line : lines) {
            String s = line.startsWith("\uFEFF") ? line.substring(1).trim() : line.trim();
            int colon = s.indexOf(':');
            if (s.startsWith("#") || colon < 1) continue;
            String value = s.substring(colon + 1).trim();
            char quote = value.isEmpty() ? 0 : value.charAt(0);
            int end = quote == '"' || quote == '\'' ? value.lastIndexOf(quote) : -1;
            if (end > 0) value = value.substring(1, end);
            else value = value.replaceFirst("(^|\\s)#.*$", "").trim();
            out.put(s.substring(0, colon).trim(), value);
        }
        return out;
    }

    private String get(String key, String fallback) {
        String v = config.get(key);
        return v == null || v.isEmpty() ? fallback : v;
    }

    private String message(String key, String fallback) {
        return get(key, fallback).replace("\\n", "\n").replaceAll("&([0-9a-fk-orA-FK-OR])", "\u00a7$1");
    }

    /** Kick message, or null to let the player in, also when there is no answer. Waits for the network: never call it on a main or netty thread. */
    @Override
    public String check(InetAddress address, String player, UUID uuid) {
        if (address == null || address.isLoopbackAddress() || address.isSiteLocalAddress()
            || address.isLinkLocalAddress() || address.isAnyLocalAddress() || get("api-key", "").isEmpty()) return null;
        String ip = address.getHostAddress();
        long now = System.currentTimeMillis();
        String own = ip + ' ' + uuid;
        Verdict mine = cache.get(own);
        if (mine != null && mine.until >= now) return null; // whitelisted by name
        Verdict v = cache.get(ip);
        boolean known = v != null && v.until >= now;
        boolean paused = now < pausedUntil;
        if (!known && paused) return null;
        // A new player on a known address is worth another request, so that the website lists them too.
        if (!known || !paused && uuid != null && v.players.size() < (v.flagged ? FLAGGED_PLAYERS_MAX : PLAYERS_MAX) && !v.players.contains(uuid)) try {
            Verdict next = ask(ip, player, uuid);
            // ponytail: drops the whole cache when full; evict oldest first if a server ever sees 20k addresses in 10 minutes.
            if (cache.size() >= CACHE_MAX) cache.clear();
            if (next.byName) {
                cache.put(own, next);
                return null;
            }
            if (known) next.players.addAll(v.players);
            if (uuid != null) next.players.add(uuid);
            cache.put(ip, next);
            v = next;
        } catch (Unavailable e) {
            pausedUntil = System.currentTimeMillis() + e.pauseMs;
            warn.accept(e.getMessage() + ". Next try in " + e.pauseMs / 1000 + " s, until then players are let in unchecked");
            if (!known) return null;
        }
        if (!v.flagged) return null;
        info.accept("Blocked " + (player == null ? "a player" : player.replaceAll("[^\\w.*-]", "?")) + " (" + ip + "), score " + v.score);
        return message("kick-message", "&cVPNs and proxies are not allowed on this server.");
    }

    private String url() {
        return get("api-url", "https://guard.cybrixlabs.in").replaceAll("/+$", "");
    }

    private HttpURLConnection open(String path) throws IOException {
        int timeout;
        try {
            timeout = Math.max(1, Math.min(20, Integer.parseInt(get("timeout-seconds", "8")))) * 1000;
        } catch (NumberFormatException e) {
            timeout = 8000;
        }
        HttpURLConnection http = (HttpURLConnection) new URL(url() + path).openConnection();
        http.setInstanceFollowRedirects(false); // never carry the key to another host
        http.setConnectTimeout(timeout);
        http.setReadTimeout(timeout);
        http.setRequestProperty("Accept", "application/json");
        http.setRequestProperty("User-Agent", "CybrixGuard-Plugin");
        return http;
    }

    private Verdict ask(String ip, String player, UUID uuid) throws Unavailable {
        HttpURLConnection http = null;
        try {
            http = open("/api/v1/check?ip=" + URLEncoder.encode(ip, "UTF-8")
                + (player == null || uuid == null ? "" : "&player=" + URLEncoder.encode(player, "UTF-8") + "&uuid=" + uuid));
            http.setRequestProperty("Authorization", "Bearer " + get("api-key", ""));

            int status = http.getResponseCode();
            if (status == 400) return new Verdict(false, 0, false); // not a public address
            if (status == 401) throw new Unavailable("CybrixGuard did not accept the API key", 60_000L);
            if (status == 429) throw new Unavailable("Daily CybrixGuard quota used up", 60_000L);
            if (status != 200) throw new Unavailable("CybrixGuard answered with HTTP " + status, 10_000L);

            String body = read(http.getInputStream());
            Matcher flagged = FLAGGED.matcher(body);
            Matcher score = SCORE.matcher(body);
            // An error page also answers 200. Only a real verdict counts.
            if (!flagged.find() || !score.find()) throw new Unavailable("Unexpected answer, check api-url", 10_000L);
            return new Verdict(flagged.group(1).equals("true"), Integer.parseInt(score.group(1)), BY_NAME.matcher(body).find());
        } catch (IOException | RuntimeException e) {
            throw new Unavailable("CybrixGuard not reachable (" + e + ")", 15_000L);
        } finally {
            if (http != null) http.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[2048];
        for (int n; out.size() < 65536 && (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        in.close();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Runs /cybrixguard and returns the reply. May wait for the network, like check(). */
    @Override
    public String command(String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload"))
            return reload() ? "CybrixGuard config reloaded." : "CybrixGuard config reloaded, but this server is not linked. Nobody is being checked.";
        if (args.length == 2 && args[0].equalsIgnoreCase("check")) {
            if (!args[1].matches("[0-9a-fA-F:.]{3,45}")) return "That is not an IP address.";
            try {
                Verdict v = ask(args[1], null, null);
                return args[1] + ": score " + v.score + ", " + (v.flagged ? "flagged" : "clean");
            } catch (Unavailable e) {
                return e.getMessage();
            }
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("link")) return link(args[1]);
        return "Usage: /cybrixguard link <code>, /cybrixguard check <ip>, or /cybrixguard reload";
    }

    /** Swaps the one-time code from the website for an API key and saves that in config.yml. */
    private String link(String code) {
        if (!code.matches("[A-Za-z0-9-]{8,12}")) return "That is not a link code. Get one at " + url() + "/dashboard/minecraft";
        HttpURLConnection http = null;
        String key;
        try {
            http = open("/api/v1/link");
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setRequestProperty("Content-Type", "application/json");
            http.getOutputStream().write(("{\"code\":\"" + code + "\"}").getBytes(StandardCharsets.UTF_8));
            int status = http.getResponseCode();
            if (status == 404) return "That code is wrong or has expired. Get a new one at " + url() + "/dashboard/minecraft";
            if (status == 429) return "Too many attempts. Wait ten minutes.";
            Matcher m = KEY.matcher(status == 200 ? read(http.getInputStream()) : "");
            if (!m.find()) return "CybrixGuard answered with HTTP " + status + ". Check api-url in config.yml.";
            key = m.group(1);
        } catch (IOException | RuntimeException e) {
            return "CybrixGuard not reachable (" + e + ")";
        } finally {
            if (http != null) http.disconnect();
        }
        File file = new File(folder, "config.yml");
        try {
            List<String> lines = file.exists() ? new ArrayList<>(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) : new ArrayList<>();
            lines.removeIf(line -> line.matches("\uFEFF?\\s*api-key\\s*:.*"));
            lines.add("api-key: \"" + key + "\"");
            Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            warn.accept("Could not write " + file + ": " + e);
            return "The code worked, but config.yml could not be saved. Fix that, then get a new code.";
        }
        return reload() ? "This server is linked. Players are now being checked." : "Could not read config.yml after linking. See the console.";
    }
}

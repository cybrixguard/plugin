package in.cybrixlabs.guard;

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.Test;

/** Plain asserts against a fake API on localhost. */
public class GuardTest {
    private final List<String> calls = new ArrayList<>();
    private final List<String> log = new ArrayList<>();
    private volatile int status = 200;
    private volatile String body = "";

    private Guard guard(HttpServer api, String extra) throws IOException {
        File dir = Files.createTempDirectory("cybrixguard").toFile();
        Files.write(new File(dir, "config.yml").toPath(), Arrays.asList(
            "api-key: \"cg_test\"", "api-url: http://127.0.0.1:" + api.getAddress().getPort() + "/  # note", "kick-message: '&cNo: VPNs\\nhere'", extra),
            StandardCharsets.UTF_8);
        return new Guard(dir, log::add, log::add);
    }

    private HttpServer api() throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/api/v1/check", x -> {
            calls.add(x.getRequestURI().getQuery() + " " + x.getRequestHeaders().getFirst("Authorization"));
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(status, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        s.createContext("/api/v1/link", x -> {
            byte[] sent = new byte[100];
            boolean ok = new String(sent, 0, x.getRequestBody().read(sent), StandardCharsets.UTF_8).equals("{\"code\":\"ABCD-2345\"}");
            byte[] b = ("{\"key\":\"cg_" + String.join("", java.util.Collections.nCopies(43, "k")) + "\"}").getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(ok ? 200 : 404, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        s.start();
        return s;
    }

    private static InetAddress ip(String s) throws IOException {
        return InetAddress.getByName(s);
    }

    @Test
    public void testVerdictsAndCache() throws IOException {
        HttpServer api = api();
        Guard g = guard(api, "");
        body = "{\"ip\":\"8.8.8.8\",\"score\":93,\"flagged\":true}";
        assert "\u00a7cNo: VPNs\nhere".equals(g.check(ip("8.8.8.8"), "Steve\n[x]", null)) : g.check(ip("8.8.8.8"), "Steve", null);
        assert calls.equals(Arrays.asList("ip=8.8.8.8 Bearer cg_test")) : calls;
        assert log.get(log.size() - 1).startsWith("Blocked Steve") && !String.join("", log).contains("\n") : log;
        body = "{\"score\": 2, \"flagged\": false}";
        assert g.check(ip("1.1.1.1"), "Alex", null) == null && g.check(ip("1.1.1.1"), "Alex", null) == null;
        assert calls.size() == 2 : "second join must come from the cache";
        for (String local : new String[] {"127.0.0.1", "192.168.1.5", "10.0.0.1", "::1"}) assert g.check(ip(local), "x", null) == null;
        assert g.check(null, "x", null) == null && calls.size() == 2;
        assert g.command(new String[] {"check", "1.1.1.1"}).equals("1.1.1.1: score 2, clean");
        assert g.command(new String[] {"check", "evil.example"}).equals("That is not an IP address.");
        api.stop(0);
    }

    @Test
    public void testOutages() throws IOException {
        HttpServer api = api();
        Guard open = guard(api, "");
        Guard closed = guard(api, "when-unavailable: deny");
        for (int code : new int[] {401, 429, 503, 302, 200}) {
            status = code;
            body = "<html>flagged</html>";
            open.reload();
            closed.reload();
            assert open.check(ip("8.8.4.4"), "x", null) == null : code;
            assert closed.check(ip("8.8.4.4"), "x", null) != null : code;
            int before = calls.size();
            assert closed.check(ip("8.8.4.5"), "x", null) != null && calls.size() == before : "must pause after a failure";
        }
        status = 400;
        closed.reload();
        assert closed.check(ip("100.64.0.1"), "x", null) == null : "not a public address";
        api.stop(0);
        closed.reload();
        assert closed.check(ip("8.8.4.4"), "x", null) != null : "connection refused";
    }

    @Test
    public void testConfig() throws IOException {
        Map<String, String> c = Guard.parse(Arrays.asList("\uFEFFa: \"x: #1\"  # note", "# b: 1", "c: plain # note", "d:", "junk", "e: 'q'"));
        assert c.get("a").equals("x: #1") && c.get("c").equals("plain") && c.get("d").isEmpty() && c.get("e").equals("q") && c.size() == 4 : c;
        File dir = new File(Files.createTempDirectory("cybrixguard").toFile(), "new");
        Guard g = new Guard(dir, log::add, log::add);
        assert new File(dir, "config.yml").exists() && log.get(log.size() - 1).startsWith("This server is not linked");
        assert g.check(ip("8.8.8.8"), "x", null) == null;
    }

    @Test
    public void testPlayers() throws IOException {
        HttpServer api = api();
        Guard g = guard(api, "");
        body = "{\"score\":2,\"flagged\":false}";
        for (int round = 0; round < 2; round++)
            for (int i = 0; i < 50; i++) assert g.check(ip("8.8.8.8"), "Bot" + i, new UUID(1, i)) == null;
        assert calls.size() == 3 : "one busy address must not eat the quota: " + calls.size();
        assert calls.get(1).startsWith("ip=8.8.8.8&player=Bot1&uuid=00000000-0000-0001-0000-000000000001 ") : calls.get(1);
        assert g.check(ip("8.8.4.4"), "A", new UUID(2, 1)) == null;
        status = 503;
        assert g.check(ip("8.8.4.4"), "B", new UUID(2, 2)) == null : "a known answer survives an outage";
        api.stop(0);
    }

    @Test
    public void testLink() throws IOException {
        HttpServer api = api();
        File dir = Files.createTempDirectory("cybrixguard").toFile();
        File file = new File(dir, "config.yml");
        Files.write(file.toPath(), Arrays.asList("# mine", "api-key: \"\"", "api-url: http://127.0.0.1:" + api.getAddress().getPort(), "kick-message: \"Bye\""), StandardCharsets.UTF_8);
        Guard g = new Guard(dir, log::add, log::add);
        assert g.command(new String[] {"link", "\",x"}).startsWith("That is not a link code");
        assert g.command(new String[] {"link", "WRONG-234"}).startsWith("That code is wrong");
        assert g.command(new String[] {"link", "ABCD-2345"}).startsWith("This server is linked");
        List<String> saved = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        assert saved.size() == 4 && saved.get(0).equals("# mine") && saved.contains("kick-message: \"Bye\"") : saved;
        body = "{\"score\":90,\"flagged\":true}";
        assert "Bye".equals(g.check(ip("8.8.8.8"), "x", null));
        assert calls.get(calls.size() - 1).contains("Bearer cg_kkk") : calls;
        api.stop(0);
    }
}

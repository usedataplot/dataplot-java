package io.github.usedataplot.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.Reader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DataPlotTest {
    private static final Gson GSON = new Gson();

    /** A stand-in for the ingestion service: remembers every batch, and answers in turn. */
    private static final class FakeServer {
        final List<List<Map<String, Object>>> batches =
                Collections.synchronizedList(new ArrayList<>());
        final List<String> keys = Collections.synchronizedList(new ArrayList<>());
        final HttpServer http;
        final String host;

        FakeServer(Integer... answers) throws IOException {
            Deque<Integer> left = new ArrayDeque<>(List.of(answers));
            http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            host = "http://127.0.0.1:" + http.getAddress().getPort();
            http.createContext(
                    "/v1/events",
                    exchange -> {
                        String body =
                                new String(
                                        exchange.getRequestBody().readAllBytes(),
                                        StandardCharsets.UTF_8);
                        keys.add(exchange.getRequestHeaders().getFirst("Authorization"));
                        batches.add(maps(GSON.fromJson(body, Map.class).get("events")));
                        int status = left.isEmpty() ? 202 : left.pop();
                        if (status == 429) exchange.getResponseHeaders().add("Retry-After", "0");
                        exchange.sendResponseHeaders(status, 2);
                        exchange.getResponseBody().write("{}".getBytes(StandardCharsets.UTF_8));
                        exchange.close();
                    });
            http.start();
        }

        List<Map<String, Object>> events() {
            synchronized (batches) {
                return batches.stream().flatMap(List::stream).collect(Collectors.toList());
            }
        }

        List<Object> names() {
            return events().stream().map(event -> event.get("event")).collect(Collectors.toList());
        }

        List<Integer> sizes() {
            synchronized (batches) {
                return batches.stream().map(List::size).collect(Collectors.toList());
            }
        }
    }

    private FakeServer server;
    private DataPlotClient client;

    private void start(DataPlotOptions options, Integer... answers) throws IOException {
        server = new FakeServer(answers);
        client = new DataPlotClient(options);
        client.configure(new DataPlotOptions("dp_test", server.host + "/"));
    }

    private void start(Integer... answers) throws IOException {
        start(new DataPlotOptions("dp_test", "http://127.0.0.1:1"), answers);
    }

    @AfterEach
    void stop() {
        if (client != null) client.close();
        if (server != null) server.http.stop(0);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        return (List<Map<String, Object>>) value;
    }

    /** What every SDK sends. See the {@code $comment} in the fixture. */
    @TestFactory
    Stream<DynamicTest> conformance() throws IOException {
        Map<String, Object> fixture;
        try (Reader file =
                Files.newBufferedReader(Path.of("src/test/protocol/fixtures/sdk.json"))) {
            fixture = map(GSON.fromJson(file, Map.class));
        }
        return maps(fixture.get("scenarios")).stream()
                // Whether to record somebody is for your own code to know.
                .filter(scenario -> !scenario.get("calls").toString().contains("optOut"))
                .map(
                        scenario ->
                                DynamicTest.dynamicTest(
                                        (String) scenario.get("name"),
                                        () -> {
                                            stop();
                                            start();
                                            run(scenario);
                                        }));
    }

    private void run(Map<String, Object> scenario) {
        Person person = client.person((String) null);
        for (Map<String, Object> call : maps(scenario.get("calls"))) {
            List<?> args = (List<?>) call.get("args");
            String id = args.isEmpty() ? null : (String) args.get(0);
            Map<String, Object> properties = args.size() < 2 ? null : map(args.get(1));
            switch ((String) call.get("method")) {
                case "track":
                    person.track(id, properties);
                    break;
                case "identify":
                    person.identify(id, properties);
                    break;
                case "group":
                    person.group(id, properties);
                    break;
                default:
                    person.reset();
            }
            if (call.containsKey("mutate")) properties.putAll(map(call.get("mutate")));
        }
        client.flush();
        List<Map<String, Object>> expect = maps(scenario.get("expect"));
        List<Map<String, Object>> events = server.events();
        assertEquals(
                expect.stream().map(event -> event.get("event")).collect(Collectors.toList()),
                server.names());
        Map<String, Object> ids = new HashMap<>();
        for (int index = 0; index < events.size(); index++) {
            Map<String, Object> event = events.get(index);
            check(event, expect.get(index), ids);
            UUID.fromString((String) event.get("event_id"));
            Instant.parse((String) event.get("timestamp"));
            Instant.parse((String) event.get("sent_at"));
            assertEquals("dataplot-java", map(event.get("context")).get("library"));
            assertEquals(DataPlot.VERSION, map(event.get("context")).get("library_version"));
        }
        assertEquals(events.size(), eventIds());
    }

    private int eventIds() {
        return server.events().stream()
                .map(event -> event.get("event_id"))
                .collect(Collectors.toSet())
                .size();
    }

    private static void check(Object actual, Object expected, Map<String, Object> ids) {
        if ("$absent".equals(expected)) {
            assertNull(actual);
        } else if (expected instanceof String
                && ((String) expected).startsWith("$anonymous_id")) {
            assertTrue(actual instanceof String);
            if (!ids.containsKey(expected)) assertFalse(ids.containsValue(actual));
            ids.putIfAbsent((String) expected, actual);
            assertEquals(ids.get(expected), actual);
        } else if (expected instanceof Map) {
            map(expected)
                    .forEach(
                            (name, value) ->
                                    check(actual == null ? null : map(actual).get(name), value, ids));
        } else {
            assertEquals(expected, actual);
        }
    }

    @Test
    void keepsPeopleApart() throws IOException {
        start(new DataPlotOptions("k", "h").context(Map.of("app_version", "1.2.0")));
        Person ada = client.person(Who.user("ada").ip("203.0.113.7").userAgent("Firefox"));
        ada.group("acme");
        client.person("bob").track("b");
        ada.track(Event.named("Invoice paid!").properties(Map.of("amount", 49)));
        client.flush();
        Map<String, Object> second = server.events().get(1);
        assertEquals("bob", second.get("user_id"));
        assertFalse(second.containsKey("anonymous_id"));
        assertFalse(map(second.get("context")).containsKey("group_id"));
        Map<String, Object> third = server.events().get(2);
        assertEquals("invoice_paid", third.get("event"));
        assertEquals(Map.of("amount", 49.0), third.get("properties"));
        assertEquals(
                Map.of(
                        "group_id", "acme",
                        "event_name", "Invoice paid!",
                        "ip", "203.0.113.7",
                        "user_agent", "Firefox",
                        "app_version", "1.2.0",
                        "platform", "server",
                        "library", "dataplot-java",
                        "library_version", DataPlot.VERSION),
                third.get("context"));
    }

    @Test
    void blockedPropertiesDoNotLeave() throws IOException {
        start(new DataPlotOptions("k", "h").blocked("Email"));
        List<Object> contacts = List.of(Map.of("email", "b", "role", "owner"));
        client.person("ada").identify("ada", Map.of("email", "a", "contacts", contacts));
        client.flush();
        assertEquals(
                Map.of("contacts", List.of(Map.of("role", "owner"))),
                server.events().get(0).get("properties"));
    }

    @Test
    void neverThrows() throws IOException {
        start();
        Person person = client.person("ada");
        Map<String, Object> odd = new LinkedHashMap<>();
        odd.put("time", ZonedDateTime.parse("2026-01-02T04:00:00+01:00"));
        odd.put("nan", Double.NaN);
        odd.put("thing", new Object());
        odd.put("text", "\"\\\n\u00e6\ud83d\ude00");
        odd.put("array", new int[] {1, 2});
        odd.put("enum", Thread.State.NEW);
        person.track("odd", odd);
        Map<String, Object> loop = new HashMap<>();
        loop.put("loop", loop);
        person.track("loop", loop);
        person.track("large", Map.of("text", "x".repeat(40_000)));
        person.track("");
        person.track((String) null);
        person.track((Event) null);
        person.track(Event.named(null));
        person.identify(null);
        person.group("x".repeat(201));
        client.configure(new DataPlotOptions().flushAt(-1).timeout(Duration.ZERO));
        client.flush();
        assertEquals(List.of("odd"), server.names());
        Map<String, Object> expected = new HashMap<>();
        expected.put("time", "2026-01-02T03:00:00.000Z");
        expected.put("nan", null);
        expected.put("text", "\"\\\n\u00e6\ud83d\ude00");
        expected.put("array", List.of(1.0, 2.0));
        expected.put("enum", "NEW");
        assertEquals(expected, server.events().get(0).get("properties"));
    }

    private void waitFor(int count) throws InterruptedException {
        for (int i = 0; i < 1000 && server.events().size() < count; i++) Thread.sleep(5);
        assertEquals(count, server.events().size());
    }

    @Test
    void sendsByItself() throws Exception {
        start(new DataPlotOptions("k", "h").flushAt(2).flushInterval(Duration.ofMillis(20)));
        client.person("ada").track("alone");
        waitFor(1);
        client.configure(new DataPlotOptions().flushInterval(Duration.ofHours(1)));
        client.person("ada").track("first");
        client.person("ada").track("second");
        waitFor(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 408, 429})
    void retriesWithTheSameId(int status) throws Exception {
        start(status);
        client.person("ada").track("a");
        client.flush();
        waitFor(2);
        assertEquals(1, eventIds());
    }

    @Test
    void survivesALostConnection() throws IOException {
        start();
        client.configure(new DataPlotOptions(null, "http://127.0.0.1:1"));
        client.person("ada").track("a");
        client.flush();
        client.configure(new DataPlotOptions(null, server.host));
        client.flush();
        assertEquals(List.of("a"), server.names());
    }

    @ParameterizedTest
    @CsvSource({"413, 3 2 1", "401, 3", "402, 3", "400, 3", "302, 3"})
    void answers(int status, String sizes) throws IOException {
        start(status);
        for (int i = 0; i < 3; i++) client.person("ada").track("a");
        client.flush();
        if (status == 402) client.person("ada").track("waits");
        client.flush();
        assertEquals(
                sizes, server.sizes().stream().map(String::valueOf).collect(Collectors.joining(" ")));
        if (status == 401) {
            client.configure(new DataPlotOptions("dp_new", null));
            client.flush();
            assertEquals(List.of("Bearer dp_test", "Bearer dp_new"), server.keys);
        }
    }

    @Test
    void keepsTheNewest() throws IOException {
        start(new DataPlotOptions("k", "h").maxQueueSize(2));
        for (String name : List.of("a", "b", "c")) client.person("ada").track(name);
        client.flush();
        assertEquals(List.of("b", "c"), server.names());
    }

    @Test
    void manyAtOnce() throws Exception {
        start(new DataPlotOptions("k", "h").maxQueueSize(5000));
        IntStream.range(0, 2000).parallel().forEach(i -> client.person("ada").track("a"));
        client.flush();
        assertEquals(2000, server.events().size());
        assertEquals(2000, eventIds());
        assertTrue(new HashSet<>(server.sizes()).stream().allMatch(size -> size <= 500));
    }

    @Test
    void nothingAfterClosing() throws IOException {
        start();
        client.person("ada").track("a");
        client.close();
        client.person("ada").track("late");
        client.flush();
        assertEquals(List.of("a"), server.names());
    }

    @Test
    void theSharedClient() throws IOException {
        DataPlot.person("ada").track("before");
        start();
        DataPlot.initialize("dp_test", server.host);
        DataPlot.person("ada").track("a");
        DataPlot.shutdown();
        assertEquals(List.of("a"), server.names());
    }

    @Test
    void theVersionIsThatOfThePackage() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"));
        assertTrue(pom.contains("<version>" + DataPlot.VERSION + "</version>"));
    }
}

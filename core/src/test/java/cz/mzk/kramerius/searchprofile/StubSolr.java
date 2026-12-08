// A real HTTP server standing in for Solr's /select, so the profile runs its true network path.
// It records the decoded form of the last request and answers with a scripted status and body.
package cz.mzk.kramerius.searchprofile;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

public final class StubSolr implements AutoCloseable {

    public static final String OK_BODY =
            "{\"responseHeader\":{\"status\":0,\"QTime\":87},"
                    + "\"response\":{\"numFound\":1,\"start\":0,"
                    + "\"docs\":[{\"id\":\"uuid:5f2c!p3_c12\"}]}}";

    private final HttpServer server;
    private volatile int status = 200;
    private volatile String body = OK_BODY;
    private volatile CountDownLatch gate = new CountDownLatch(0);
    private final CountDownLatch entered = new CountDownLatch(1);
    private volatile List<Map.Entry<String, String>> lastForm = List.of();
    private volatile String lastContentType;

    public StubSolr() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/solr/newspapers_semantic/select",
                exchange -> {
                    lastContentType = exchange.getRequestHeaders().getFirst("Content-Type");
                    lastForm =
                            decode(
                                    new String(
                                            exchange.getRequestBody().readAllBytes(),
                                            StandardCharsets.UTF_8));
                    entered.countDown();
                    awaitGate();
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders()
                            .set("Content-Type", "application/json;charset=utf-8");
                    exchange.sendResponseHeaders(status, bytes.length);
                    try (OutputStream output = exchange.getResponseBody()) {
                        output.write(bytes);
                    }
                });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/solr/newspapers_semantic";
    }

    public void answer(int answerStatus, String answerBody) {
        status = answerStatus;
        body = answerBody;
    }

    /** Holds every request until the returned latch is released. */
    public CountDownLatch hold() {
        CountDownLatch latch = new CountDownLatch(1);
        gate = latch;
        return latch;
    }

    public CountDownLatch entered() {
        return entered;
    }

    public List<Map.Entry<String, String>> lastForm() {
        return lastForm;
    }

    public String lastContentType() {
        return lastContentType;
    }

    public List<String> lastValues(String name) {
        List<String> values = new ArrayList<>();
        lastForm.stream()
                .filter(entry -> entry.getKey().equals(name))
                .forEach(entry -> values.add(entry.getValue()));
        return values;
    }

    private void awaitGate() {
        try {
            gate.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static List<Map.Entry<String, String>> decode(String form) {
        List<Map.Entry<String, String>> entries = new ArrayList<>();
        for (String pair : form.split("&")) {
            int equals = pair.indexOf('=');
            entries.add(
                    Map.entry(
                            URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8),
                            URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8)));
        }
        return entries;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}

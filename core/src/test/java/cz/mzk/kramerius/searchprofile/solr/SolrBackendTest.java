// SolrBackend against a real HTTP stub: the forced parameters reach Solr, and Solr's answers map
// to statuses.
package cz.mzk.kramerius.searchprofile.solr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.mzk.kramerius.searchprofile.BackendBusyException;
import cz.mzk.kramerius.searchprofile.BackendFailureException;
import cz.mzk.kramerius.searchprofile.BackendTimeoutException;
import cz.mzk.kramerius.searchprofile.InvalidConfigurationException;
import cz.mzk.kramerius.searchprofile.InvalidSearchRequestException;
import cz.mzk.kramerius.searchprofile.ProfileBusyException;
import cz.mzk.kramerius.searchprofile.ProfileProperties;
import cz.mzk.kramerius.searchprofile.SearchResponse;
import cz.mzk.kramerius.searchprofile.StubSolr;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SolrBackendTest {

    private static final String PROFILE = "chunks";
    private static final List<Map.Entry<String, String>> QUERY =
            List.of(Map.entry("q", "povodeň v Brně"), Map.entry("fq", "year:1910"));

    private StubSolr solr;

    @BeforeEach
    void startSolr() throws Exception {
        solr = new StubSolr();
    }

    @AfterEach
    void stopSolr() {
        solr.close();
    }

    @Test
    void passesSolrBodyThroughUnchanged() throws Exception {
        SearchResponse response = backend(properties(solr.url())).select(QUERY);

        assertEquals(200, response.status());
        assertEquals(StubSolr.OK_BODY, response.body()); // Solr's JSON is the contract
    }

    @Test
    void postsUtf8FormWithForcedParameters() throws Exception {
        backend(properties(solr.url())).select(QUERY);

        assertTrue(solr.lastContentType().startsWith("application/x-www-form-urlencoded"));
        assertEquals(List.of("povodeň v Brně"), solr.lastValues("q")); // UTF-8 end to end
        assertEquals(List.of("json"), solr.lastValues("wt"));
        assertEquals(List.of("none"), solr.lastValues("echoParams"));
        assertEquals(List.of("false"), solr.lastValues("expandMacros"));
        assertEquals(List.of("27000"), solr.lastValues("timeAllowed")); // 90 % of the 30 s timeout
    }

    @Test
    void forcedParametersReplaceTheProfilesValues() throws Exception {
        backend(properties(solr.url()))
                .select(
                        List.of(
                                Map.entry("q", "x"),
                                Map.entry("expandMacros", "true"),
                                Map.entry("wt", "xml")));

        assertEquals(List.of("false"), solr.lastValues("expandMacros")); // only the forced value
        assertEquals(List.of("json"), solr.lastValues("wt"));
    }

    @Test
    void solrSyntaxErrorBecomesClientErrorWithSolrMessage() {
        solr.answer(
                400,
                "{\"responseHeader\":{\"status\":400},\"error\":{\"metadata\":[],"
                        + "\"msg\":\"org.apache.solr.search.SyntaxError:"
                        + " Cannot parse 'year:[1900'\","
                        + "\"code\":400}}");

        InvalidSearchRequestException error =
                assertThrows(
                        InvalidSearchRequestException.class,
                        () -> backend(properties(solr.url())).select(QUERY));

        assertEquals(
                "org.apache.solr.search.SyntaxError: Cannot parse 'year:[1900'",
                error.getMessage());
    }

    @Test
    void solrServerErrorStaysInternal() {
        solr.answer(500, "{\"error\":{\"msg\":\"java.lang.OutOfMemoryError at node-3\"}}");

        BackendFailureException error =
                assertThrows(
                        BackendFailureException.class,
                        () -> backend(properties(solr.url())).select(QUERY));

        assertFalse(error.clientMessage().contains("node-3")); // detail goes to the log only
    }

    @Test
    void slowSolrIsGatewayTimeout() {
        Properties properties = properties(solr.url());
        properties.setProperty("search.profile.chunks.timeout.seconds", "1");
        CountDownLatch release = solr.hold();

        try {
            BackendTimeoutException error =
                    assertThrows(
                            BackendTimeoutException.class, () -> backend(properties).select(QUERY));
            assertEquals(504, error.status()); // slow, not broken: the client may retry smaller
        } finally {
            release.countDown();
        }
    }

    @Test
    void overloadedSolrIsServiceUnavailable() {
        solr.answer(503, "{\"error\":{\"msg\":\"no servers hosting shard\"}}");

        BackendBusyException error =
                assertThrows(
                        BackendBusyException.class,
                        () -> backend(properties(solr.url())).select(QUERY));

        assertEquals(503, error.status()); // the same status as the profile's own limit
    }

    @Test
    void unreachableSolrIsBackendFailure() {
        solr.close();

        assertThrows(
                BackendFailureException.class, () -> backend(properties(solr.url())).select(QUERY));
    }

    @Test
    void searchBeyondConcurrencyLimitIsRejected() throws Exception {
        Properties properties = properties(solr.url());
        properties.setProperty("search.profile.chunks.limit.concurrent", "1");
        SolrBackend backend = backend(properties);
        CountDownLatch release = solr.hold();
        CompletableFuture<SearchResponse> first =
                CompletableFuture.supplyAsync(() -> {
                    try {
                        return backend.select(QUERY);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
        assertTrue(solr.entered().await(5, TimeUnit.SECONDS));

        try {
            assertThrows(ProfileBusyException.class, () -> backend.select(QUERY));
        } finally {
            release.countDown();
        }
        assertEquals(200, first.get(5, TimeUnit.SECONDS).status()); // the held search completes
    }

    @Test
    void nonHttpSolrUrlIsAnError() {
        InvalidConfigurationException error =
                assertThrows(
                        InvalidConfigurationException.class,
                        () -> backend(properties("file:///etc/passwd")));

        assertTrue(error.getMessage().contains("must be an http(s) URL"), error.getMessage());
    }

    private static Properties properties(String solrUrl) {
        Properties properties = new Properties();
        properties.setProperty("search.profile.chunks.solr.url", solrUrl);
        return properties;
    }

    private static SolrBackend backend(Properties properties) {
        return SolrBackend.fromConfiguration(new ProfileProperties(PROFILE, properties));
    }
}

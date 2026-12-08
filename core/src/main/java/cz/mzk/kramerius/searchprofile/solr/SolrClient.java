// Sends one /select request as a form POST. A POST because a kNN vector does not fit in a URL. JDK
// HttpClient keeps the core free of dependencies the Kramerius WAR would have to reconcile.
package cz.mzk.kramerius.searchprofile.solr;

import cz.mzk.kramerius.searchprofile.BackendFailureException;
import cz.mzk.kramerius.searchprofile.BackendTimeoutException;
import cz.mzk.kramerius.searchprofile.SearchException;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

final class SolrClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient httpClient;
    private final URI selectUri;
    private final Duration timeout;

    SolrClient(URI selectUri, Duration timeout) {
        this.httpClient =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(CONNECT_TIMEOUT)
                        .build();
        this.selectUri = selectUri;
        this.timeout = timeout;
    }

    /** Solr's status and body; a slow answer times out, any other transport failure fails. */
    SolrAnswer select(List<Map.Entry<String, String>> parameters) throws SearchException {
        HttpRequest request =
                HttpRequest.newBuilder(selectUri)
                        .timeout(timeout)
                        .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(encode(parameters)))
                        .build();
        try {
            HttpResponse<String> response =
                    httpClient.send(
                            request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new SolrAnswer(response.statusCode(), response.body());
        } catch (HttpConnectTimeoutException e) {
            throw new BackendFailureException("search backend unreachable", e);
        } catch (HttpTimeoutException e) {
            throw new BackendTimeoutException("search backend timed out after " + timeout, e);
        } catch (IOException e) {
            throw new BackendFailureException("search backend unavailable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BackendFailureException("search interrupted", e);
        }
    }

    private static String encode(List<Map.Entry<String, String>> parameters) {
        return parameters.stream()
                .map(entry ->
                        URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8)
                                + "="
                                + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    static final class SolrAnswer {

        final int status;
        final String body;

        SolrAnswer(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }
}

// One Solr collection behind a profile: a fixed /select URL, a concurrency limit, a timeout, and
// the parameters every request is forced to carry. A profile decides what it asks; this decides
// how it is sent, so no profile can forget a protection (DESIGN.md, "Solr backend").
package cz.mzk.kramerius.searchprofile.solr;

import cz.mzk.kramerius.searchprofile.BackendBusyException;
import cz.mzk.kramerius.searchprofile.BackendFailureException;
import cz.mzk.kramerius.searchprofile.InvalidConfigurationException;
import cz.mzk.kramerius.searchprofile.InvalidSearchRequestException;
import cz.mzk.kramerius.searchprofile.Json;
import cz.mzk.kramerius.searchprofile.ProfileBusyException;
import cz.mzk.kramerius.searchprofile.ProfileProperties;
import cz.mzk.kramerius.searchprofile.SearchException;
import cz.mzk.kramerius.searchprofile.SearchResponse;
import cz.mzk.kramerius.searchprofile.solr.SolrClient.SolrAnswer;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;

public final class SolrBackend {

    static final int DEFAULT_MAX_CONCURRENT = 16;
    static final int DEFAULT_TIMEOUT_SECONDS = 30;

    private static final Set<String> FORCED_PARAMETERS =
            Set.of("wt", "echoParams", "expandMacros", "timeAllowed");

    private final String profileName;
    private final SolrClient client;
    private final Semaphore permits;
    private final int maxConcurrent;
    private final String timeAllowed;

    private SolrBackend(String profileName, URI selectUri, Duration timeout, int maxConcurrent) {
        this.profileName = profileName;
        this.client = new SolrClient(selectUri, timeout);
        this.permits = new Semaphore(maxConcurrent);
        this.maxConcurrent = maxConcurrent;
        // Solr gives up a little before the agent does, so an abandoned search stops running.
        this.timeAllowed = Long.toString(timeout.toMillis() * 9 / 10);
    }

    /** Reads {@code solr.url}, {@code timeout.seconds} and {@code limit.concurrent}. */
    public static SolrBackend fromConfiguration(ProfileProperties properties) {
        return new SolrBackend(
                properties.profileName(),
                selectUri(properties),
                Duration.ofSeconds(
                        properties.positiveInt("timeout.seconds", DEFAULT_TIMEOUT_SECONDS)),
                properties.positiveInt("limit.concurrent", DEFAULT_MAX_CONCURRENT));
    }

    private static URI selectUri(ProfileProperties properties) {
        String url = properties.requiredNonEmpty("solr.url");
        try {
            URI uri = new URI(url.endsWith("/") ? url : url + "/");
            if (!"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme())) {
                throw new InvalidConfigurationException(
                        "key '"
                                + properties.key("solr.url")
                                + "' must be an http(s) URL, got '"
                                + url
                                + "'");
            }
            return uri.resolve("select");
        } catch (URISyntaxException e) {
            throw new InvalidConfigurationException(
                    "key '" + properties.key("solr.url") + "' is not a valid URL: '" + url + "'");
        }
    }

    /** Sends {@code parameters} plus the forced ones; Solr's JSON comes back unchanged. */
    public SearchResponse select(List<Map.Entry<String, String>> parameters)
            throws SearchException {
        List<Map.Entry<String, String>> solr = withForcedParameters(parameters);

        if (!permits.tryAcquire()) {
            throw new ProfileBusyException(profileName, maxConcurrent);
        }
        try {
            return interpret(client.select(solr));
        } finally {
            permits.release();
        }
    }

    /** The forced values replace any the profile passed, so they are the only ones Solr sees. */
    List<Map.Entry<String, String>> withForcedParameters(
            List<Map.Entry<String, String>> parameters) {
        List<Map.Entry<String, String>> solr = new ArrayList<>();
        for (Map.Entry<String, String> parameter : parameters) {
            if (!FORCED_PARAMETERS.contains(parameter.getKey())) {
                solr.add(parameter);
            }
        }

        solr.add(Map.entry("wt", "json"));
        // The echoed kNN vector alone would add ~12 KB to every response.
        solr.add(Map.entry("echoParams", "none"));
        // Macros run before query parsing: `{${x:!}join …}` becomes `{!join …}` past any check.
        solr.add(Map.entry("expandMacros", "false"));
        solr.add(Map.entry("timeAllowed", timeAllowed));
        return solr;
    }

    /** Solr 400 is the client's error and keeps Solr's message; 503 is load; anything else ours. */
    private SearchResponse interpret(SolrAnswer answer) throws SearchException {
        if (answer.status == 200) {
            return SearchResponse.ok(answer.body);
        }

        if (answer.status == 400) {
            throw new InvalidSearchRequestException(
                    Json.errorMessage(answer.body).orElse("search backend rejected the query"));
        }

        String detail =
                String.format(
                        "search backend answered %d for profile '%s': %s",
                        answer.status, profileName, abbreviate(answer.body));
        if (answer.status == 503) {
            throw new BackendBusyException(detail);
        }

        throw new BackendFailureException(detail);
    }

    private static String abbreviate(String body) {
        return body.length() <= 500 ? body : body.substring(0, 500) + "…";
    }
}

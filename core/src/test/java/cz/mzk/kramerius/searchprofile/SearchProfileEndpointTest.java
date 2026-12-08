// SearchProfileEndpoint: profile selection, and every failure rendered as a Solr-shaped error body.
package cz.mzk.kramerius.searchprofile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SearchProfileEndpointTest {

    private final RecordingProfile recording = new RecordingProfile();
    private final SearchProfileEndpoint endpoint =
            new SearchProfileEndpoint(
                    new SearchProfiles(
                            Map.of(
                                    "chunks",
                                    recording,
                                    "strict",
                                    parameters -> {
                                        throw new InvalidSearchRequestException(
                                                "unsupported parameter 'debugQuery'");
                                    },
                                    "down",
                                    parameters -> {
                                        throw new BackendFailureException(
                                                "solr-3.internal:8983 refused connection");
                                    })));

    @Test
    void passesParametersWithoutProfileToTheProfile() {
        SearchResponse response =
                endpoint.post(
                        SearchParameters.of(
                                Map.of("profile", List.of("chunks"), "q", List.of("x"))));

        assertEquals(RecordingProfile.BODY, response.body());
        assertEquals(List.of("q"), List.copyOf(recording.lastParameters().names()));
    }

    @Test
    void missingProfileIsClientError() {
        SearchResponse response = endpoint.post(SearchParameters.of(Map.of("q", List.of("x"))));

        assertEquals(400, response.status());
        assertTrue(response.body().contains("missing parameter 'profile'"), response.body());
    }

    @Test
    void unknownProfileIsClientError() {
        SearchResponse response =
                endpoint.post(
                        SearchParameters.of(
                                Map.of("profile", List.of("monografie"), "q", List.of("x"))));

        assertEquals(400, response.status());
        assertTrue(response.body().contains("unknown profile 'monografie'"), response.body());
    }

    @Test
    void errorBodyHasSolrShape() {
        SearchResponse response =
                endpoint.post(
                        SearchParameters.of(
                                Map.of("profile", List.of("strict"), "q", List.of("x"))));

        assertEquals(
                "{\"responseHeader\":{\"status\":400,\"QTime\":0},\"error\":{\"code\":400,"
                        + "\"msg\":\"unsupported parameter 'debugQuery'\"}}",
                response.body());
    }

    @Test
    void backendFailureIsBadGatewayWithGenericMessage() {
        SearchResponse response =
                endpoint.post(
                        SearchParameters.of(Map.of("profile", List.of("down"), "q", List.of("x"))));

        assertEquals(502, response.status());
        assertFalse(response.body().contains("solr-3"), response.body()); // no hostnames leak
    }
}

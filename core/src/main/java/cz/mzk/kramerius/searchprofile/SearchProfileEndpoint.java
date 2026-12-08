// The thin controller behind POST /api/client/v7.0/search: selects the profile and maps failures to
// statuses. After the merge, SearchResource's @POST method delegates here (DESIGN.md, "Merging into
// Kramerius").
package cz.mzk.kramerius.searchprofile;

import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class SearchProfileEndpoint {

    public static final String PATH = "/api/client/v7.0/search";
    public static final String PROFILE_PARAMETER = "profile";

    private static final Logger LOGGER = Logger.getLogger(SearchProfileEndpoint.class.getName());

    private final SearchProfiles profiles;

    public SearchProfileEndpoint(SearchProfiles profiles) {
        this.profiles = profiles;
    }

    /** Never throws: every failure becomes an error response. */
    public SearchResponse post(SearchParameters form) {
        try {
            return search(form);
        } catch (SearchException e) {
            logFailure(e);
            return SearchResponse.error(e.status(), e.clientMessage());
        } catch (RuntimeException e) {
            LOGGER.log(Level.SEVERE, "search profile endpoint failed", e);
            return SearchResponse.error(500, "internal error");
        }
    }

    private SearchResponse search(SearchParameters form) throws SearchException {
        Optional<String> name = form.single(PROFILE_PARAMETER);
        if (name.isEmpty()) {
            throw new InvalidSearchRequestException(
                    "missing parameter '"
                            + PROFILE_PARAMETER
                            + "', expected one of "
                            + profiles.names());
        }

        SearchProfile profile =
                profiles.find(name.get())
                        .orElseThrow(() ->
                                new InvalidSearchRequestException(
                                        "unknown profile '"
                                                + name.get()
                                                + "', expected one of "
                                                + profiles.names()));
        return profile.search(form.without(PROFILE_PARAMETER));
    }

    private static void logFailure(SearchException e) {
        if (e instanceof BackendFailureException || e instanceof BackendTimeoutException) {
            LOGGER.log(
                    Level.WARNING,
                    "search profile backend failed: " + e.getMessage(),
                    e.getCause());
            return;
        }

        if (e instanceof ProfileBusyException || e instanceof BackendBusyException) {
            LOGGER.log(Level.INFO, e.getMessage());
            return;
        }

        LOGGER.log(Level.FINE, "search profile request rejected: {0}", e.getMessage());
    }
}

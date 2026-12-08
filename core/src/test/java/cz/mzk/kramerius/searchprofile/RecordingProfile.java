// A test profile that answers a fixed body and remembers what it was asked, so tests of the host
// (registry, endpoint, agent) need no Solr. Shared through core's test jar.
package cz.mzk.kramerius.searchprofile;

public final class RecordingProfile implements SearchProfile {

    public static final String TYPE = "recording";
    public static final String BODY = "{\"response\":{\"numFound\":0,\"docs\":[]}}";

    private volatile SearchParameters lastParameters;

    @Override
    public SearchResponse search(SearchParameters parameters) {
        lastParameters = parameters;
        return SearchResponse.ok(BODY);
    }

    public SearchParameters lastParameters() {
        return lastParameters;
    }

    /** Reads {@code answer}, so tests can tell a read key from an unread one. */
    public static final class Factory implements SearchProfileFactory {

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public SearchProfile create(ProfileProperties properties) {
            properties.optional("answer");
            return new RecordingProfile();
        }
    }
}

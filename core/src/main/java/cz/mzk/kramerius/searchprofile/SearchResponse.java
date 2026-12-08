// What a profile answers: an HTTP status and a JSON body. Framework-neutral, so the agent writes
// it to a servlet response today and a JAX-RS Response after the merge.
package cz.mzk.kramerius.searchprofile;

public final class SearchResponse {

    private final int status;
    private final String body;

    private SearchResponse(int status, String body) {
        this.status = status;
        this.body = body;
    }

    public static SearchResponse ok(String body) {
        return new SearchResponse(200, body);
    }

    /** An error in the same shape Solr uses, so the client parses one format for both. */
    public static SearchResponse error(int status, String message) {
        String body =
                "{\"responseHeader\":{\"status\":"
                        + status
                        + ",\"QTime\":0},"
                        + "\"error\":{\"code\":"
                        + status
                        + ",\"msg\":"
                        + Json.quote(message)
                        + "}}";
        return new SearchResponse(status, body);
    }

    public int status() {
        return status;
    }

    public String body() {
        return body;
    }
}

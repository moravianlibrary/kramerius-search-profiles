// NewspaperSemanticsSearchProfile's policy: the client-spec requests pass, the licence filter is
// added, and everything outside the allowlist is rejected with a message naming the offender.
package cz.mzk.kramerius.searchprofile.newspapers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.mzk.kramerius.searchprofile.InvalidSearchRequestException;
import cz.mzk.kramerius.searchprofile.SearchParameters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class NewspaperSemanticsSearchProfileTest {

    private final NewspaperSemanticsSearchProfile profile =
            Fixtures.profile("http://solr:8983/solr/x");

    @Test
    void fullTextRequestPassesWithLicenceFilter() throws Exception {
        List<Map.Entry<String, String>> solr =
                profile.toSolrParameters(Fixtures.withoutProfile(Fixtures.fullTextForm()));

        assertEquals(
                List.of("kind:(article OR title)", "year:[1900 TO 1915]", "license:public"),
                values(solr, "fq")); // client filters kept, licence filter appended
        assertEquals(List.of("edismax"), values(solr, "defType"));
    }

    @Test
    void knnRequestPassesUnchanged() throws Exception {
        List<Map.Entry<String, String>> solr =
                profile.toSolrParameters(Fixtures.withoutProfile(Fixtures.knnForm()));

        assertEquals(List.of(Fixtures.knnQuery()), values(solr, "q"));
        assertEquals(List.of("edismax"), values(solr, "defType")); // the client's choice, not ours
        assertEquals(List.of("text"), values(solr, "qf"));
    }

    @Test
    void valuesPassAsSent() throws Exception {
        List<Map.Entry<String, String>> solr =
                profile.toSolrParameters(form("q", "x", "rows", "010"));

        assertEquals(List.of("010"), values(solr, "rows"));
    }

    @Test
    void chunkLookupByIdPasses() throws Exception {
        SearchParameters lookup =
                form("q", "*:*", "fq", "id:(\"uuid:a!p1_c1\" OR \"uuid:b!p2_c3\")", "rows", "2");

        List<Map.Entry<String, String>> solr = profile.toSolrParameters(lookup);

        assertEquals(2, values(solr, "fq").size()); // the id filter plus the license filter
    }

    @Test
    void overviewPivotPasses() throws Exception {
        SearchParameters overview =
                form(
                        "q",
                        "*:*",
                        "rows",
                        "0",
                        "facet",
                        "true",
                        "facet.pivot",
                        "periodical_title,year");

        List<Map.Entry<String, String>> solr = profile.toSolrParameters(overview);

        assertEquals(List.of("periodical_title,year"), values(solr, "facet.pivot"));
    }

    @Test
    void missingFieldListDefaultsToReturnFields() throws Exception {
        List<Map.Entry<String, String>> solr = profile.toSolrParameters(form("q", "x"));

        assertEquals(
                List.of(String.join(",", NewspaperCollection.RETURN_FIELDS)),
                values(solr, "fl")); // never Solr's "all"
    }

    @Test
    void rejectsEmptyFieldList() {
        assertRejected("'fl' names no fields", form("q", "x", "fl", " "));
    }

    @Test
    void rejectsUnsupportedParameter() {
        assertRejected("unsupported parameter 'shards'", form("q", "x", "shards", "evil:8983"));
    }

    @Test
    void rejectsJoinInFilter() {
        assertRejected(
                "local parameters",
                form("q", "x", "fq", "{!join fromIndex=search to=id from=id}*:*"));
    }

    @Test
    void rejectsNestedQueryInText() {
        assertRejected("local parameters", form("q", "_query_:\"{!func}div(1,0)\""));
    }

    @Test
    void rejectsMacroBuiltLocalParameters() {
        // Solr expands it to {!join …} and answers from the other collection.
        String join = "{${x:!}join fromIndex=search from=id to=page_uuid}licenses:dnnto";

        assertRejected("macros", form("q", join));
        assertRejected("macros", form("q", "*:*", "fq", join));
    }

    @Test
    void rejectsFieldOutsideReturnList() {
        assertRejected("fl field 'embedding'", form("q", "x", "fl", "id,embedding"));
    }

    @Test
    void rejectsWildcardFieldList() {
        assertRejected("fl field '*'", form("q", "x", "fl", "*"));
    }

    @Test
    void rejectsRowsAboveLimit() {
        assertRejected("'rows' must be in 0..1000", form("q", "x", "rows", "1001"));
    }

    @Test
    void rejectsPagingBeyondDepth() {
        assertRejected(
                "'start' + 'rows' must be at most 1000, got 1100",
                form("q", "x", "start", "900", "rows", "200"));
    }

    @Test
    void depthCountsSolrDefaultRows() {
        assertRejected("got 1005", form("q", "x", "start", "995")); // Solr adds rows=10
    }

    @Test
    void allowsFullDepthInOnePage() throws Exception {
        List<Map.Entry<String, String>> solr =
                profile.toSolrParameters(form("q", "x", "rows", "1000"));

        assertEquals(List.of("1000"), values(solr, "rows"));
    }

    @Test
    void knnTopKUpToDepth() throws Exception {
        String query = "{!knn f=embedding topK=1000}" + Fixtures.vector(1024);

        assertEquals(List.of(query), values(profile.toSolrParameters(form("q", query)), "q"));
        assertRejected("knn topK must be in 1..1000", form("q", query.replace("1000", "1001")));
    }

    @Test
    void rejectsQueryFieldOutsideList() {
        assertRejected("qf field 'entity_person^2'", form("q", "x", "qf", "text entity_person^2"));
    }

    @Test
    void rejectsFacetOnDisallowedField() {
        assertRejected("facet field 'license'", form("q", "x", "facet.field", "license"));
    }

    @Test
    void rejectsDeepPivot() {
        assertRejected(
                "deeper than 2",
                form("q", "x", "facet.pivot", "periodical_title,year,entity_person"));
    }

    @Test
    void rejectsRepeatedSingleValuedParameter() {
        assertRejected(
                "'rows' must be given at most once",
                SearchParameters.of(Map.of("q", List.of("x"), "rows", List.of("1", "2"))));
    }

    private void assertRejected(String expectedMessagePart, SearchParameters parameters) {
        InvalidSearchRequestException error =
                assertThrows(
                        InvalidSearchRequestException.class,
                        () -> profile.toSolrParameters(parameters));
        assertTrue(
                error.getMessage().contains(expectedMessagePart),
                error.getMessage()); // the message names the offending value
    }

    private static SearchParameters form(String... namesAndValues) {
        Map<String, List<String>> form = new LinkedHashMap<>();
        for (int index = 0; index < namesAndValues.length; index += 2) {
            form.computeIfAbsent(namesAndValues[index], name -> new ArrayList<>())
                    .add(namesAndValues[index + 1]);
        }
        return SearchParameters.of(form);
    }

    private static List<String> values(List<Map.Entry<String, String>> solr, String name) {
        return solr.stream()
                .filter(entry -> entry.getKey().equals(name))
                .map(Map.Entry::getValue)
                .collect(Collectors.toList());
    }
}

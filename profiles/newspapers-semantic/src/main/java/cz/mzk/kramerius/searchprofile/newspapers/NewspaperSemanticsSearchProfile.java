// The `newspapers_semantic` profile: the newspaper client's Solr requests against the chunk
// collection (full text, kNN, chunks by id, overview pivot), checked against an allowlist and
// passed through as sent: a wrong request is rejected, never repaired. The limits are code, not
// configuration, so a config change can never loosen them; the fields are in NewspaperCollection.
// Every rule and its
// reason is in DESIGN.md, "Solr policy".
package cz.mzk.kramerius.searchprofile.newspapers;

import static cz.mzk.kramerius.searchprofile.newspapers.NewspaperCollection.FACET_FIELDS;
import static cz.mzk.kramerius.searchprofile.newspapers.NewspaperCollection.LICENSE_FILTER;
import static cz.mzk.kramerius.searchprofile.newspapers.NewspaperCollection.QUERY_FIELDS;
import static cz.mzk.kramerius.searchprofile.newspapers.NewspaperCollection.RETURN_FIELDS;
import static cz.mzk.kramerius.searchprofile.newspapers.NewspaperCollection.VECTOR_DIMENSION;
import static cz.mzk.kramerius.searchprofile.newspapers.NewspaperCollection.VECTOR_FIELD;
import static cz.mzk.kramerius.searchprofile.solr.SolrParameterChecks.bounded;
import static cz.mzk.kramerius.searchprofile.solr.SolrParameterChecks.oneOf;
import static cz.mzk.kramerius.searchprofile.solr.SolrParameterChecks.rejectLocalParameters;
import static cz.mzk.kramerius.searchprofile.solr.SolrParameterChecks.split;

import cz.mzk.kramerius.searchprofile.InvalidSearchRequestException;
import cz.mzk.kramerius.searchprofile.ProfileProperties;
import cz.mzk.kramerius.searchprofile.SearchException;
import cz.mzk.kramerius.searchprofile.SearchParameters;
import cz.mzk.kramerius.searchprofile.SearchProfile;
import cz.mzk.kramerius.searchprofile.SearchProfileFactory;
import cz.mzk.kramerius.searchprofile.SearchResponse;
import cz.mzk.kramerius.searchprofile.solr.KnnQuery;
import cz.mzk.kramerius.searchprofile.solr.SolrBackend;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class NewspaperSemanticsSearchProfile implements SearchProfile {

    public static final String TYPE = "newspapers_semantic";

    static final Set<String> SUPPORTED_PARAMETERS =
            Set.of(
                    "q",
                    "defType",
                    "qf",
                    "q.op",
                    "fq",
                    "rows",
                    "start",
                    "fl",
                    "facet",
                    "facet.field",
                    "facet.pivot",
                    "facet.limit",
                    "facet.mincount");

    // Solr collects start + rows documents, so one cap covers both; topK is the kNN list's depth.
    static final int MAX_DEPTH = 1000;
    static final int MAX_TOP_K = MAX_DEPTH;
    private static final int SOLR_DEFAULT_ROWS = 10;
    static final int MAX_FACET_LIMIT = 500;
    private static final int MAX_QUERY_LENGTH = 2_000;
    private static final int MAX_FILTERS = 20;
    private static final int MAX_FILTER_LENGTH = 32_768;
    private static final int MAX_PIVOT_DEPTH = 2;

    private static final Set<String> QUERY_PARSERS = Set.of("edismax", "dismax", "lucene");
    private static final Set<String> QUERY_OPERATORS = Set.of("AND", "OR");
    private static final String SCORE_FIELD = "score";
    private static final Pattern BOOSTED_FIELD =
            Pattern.compile("([A-Za-z0-9_]+)(\\^\\d+(\\.\\d+)?)?");

    private final SolrBackend backend;

    NewspaperSemanticsSearchProfile(SolrBackend backend) {
        this.backend = backend;
    }

    @Override
    public SearchResponse search(SearchParameters parameters) throws SearchException {
        return backend.select(toSolrParameters(parameters));
    }

    /** The client's parameters unchanged, plus the licence filter; the backend adds the rest. */
    List<Map.Entry<String, String>> toSolrParameters(SearchParameters parameters)
            throws InvalidSearchRequestException {
        rejectUnsupported(parameters);

        List<Map.Entry<String, String>> solr = new ArrayList<>();
        addQuery(parameters, solr);
        addFilters(parameters, solr);
        addPaging(parameters, solr);
        addReturnFields(parameters, solr);
        addFacets(parameters, solr);
        return solr;
    }

    private static void rejectUnsupported(SearchParameters parameters)
            throws InvalidSearchRequestException {
        for (String name : parameters.names()) {
            if (!SUPPORTED_PARAMETERS.contains(name)) {
                throw new InvalidSearchRequestException("unsupported parameter '" + name + "'");
            }
        }
    }

    private static void addQuery(SearchParameters parameters, List<Map.Entry<String, String>> solr)
            throws InvalidSearchRequestException {
        String query =
                parameters
                        .single("q")
                        .orElseThrow(
                                () -> new InvalidSearchRequestException("missing parameter 'q'"));

        if (KnnQuery.isKnn(query)) {
            KnnQuery.check(query, VECTOR_FIELD, VECTOR_DIMENSION, MAX_TOP_K);
        } else {
            checkTextQuery(query);
        }
        solr.add(Map.entry("q", query));

        Optional<String> parser = parameters.single("defType");
        if (parser.isPresent()) {
            solr.add(Map.entry("defType", oneOf("defType", parser.get(), QUERY_PARSERS)));
        }

        Optional<String> operator = parameters.single("q.op");
        if (operator.isPresent()) {
            solr.add(Map.entry("q.op", oneOf("q.op", operator.get(), QUERY_OPERATORS)));
        }

        Optional<String> queryFields = parameters.single("qf");
        if (queryFields.isPresent()) {
            solr.add(Map.entry("qf", checkQueryFields(queryFields.get())));
        }
    }

    private static void checkTextQuery(String query) throws InvalidSearchRequestException {
        if (query.length() > MAX_QUERY_LENGTH) {
            throw new InvalidSearchRequestException(
                    "parameter 'q' is longer than " + MAX_QUERY_LENGTH + " characters");
        }

        rejectLocalParameters("q", query);
    }

    private static String checkQueryFields(String value) throws InvalidSearchRequestException {
        for (String item : split(value)) {
            Matcher matcher = BOOSTED_FIELD.matcher(item);
            if (!matcher.matches() || !QUERY_FIELDS.contains(matcher.group(1))) {
                throw new InvalidSearchRequestException(
                        "qf field '" + item + "' is not allowed, expected one of " + QUERY_FIELDS);
            }
        }

        return value;
    }

    private static void addFilters(
            SearchParameters parameters, List<Map.Entry<String, String>> solr)
            throws InvalidSearchRequestException {
        List<String> filters = parameters.all("fq");
        if (filters.size() > MAX_FILTERS) {
            throw new InvalidSearchRequestException(
                    "at most "
                            + MAX_FILTERS
                            + " 'fq' parameters are allowed, got "
                            + filters.size());
        }

        for (String filter : filters) {
            if (filter.length() > MAX_FILTER_LENGTH) {
                throw new InvalidSearchRequestException(
                        "parameter 'fq' is longer than " + MAX_FILTER_LENGTH + " characters");
            }
            rejectLocalParameters("fq", filter);
            solr.add(Map.entry("fq", filter));
        }

        // Chunks carry OCR text: whatever the client filters, only public works come back.
        solr.add(Map.entry("fq", LICENSE_FILTER));
    }

    private static void addPaging(SearchParameters parameters, List<Map.Entry<String, String>> solr)
            throws InvalidSearchRequestException {
        Optional<String> rows = parameters.single("rows");
        Optional<String> start = parameters.single("start");
        int rowCount = rows.isPresent() ? depth("rows", rows.get()) : SOLR_DEFAULT_ROWS;
        int startCount = start.isPresent() ? depth("start", start.get()) : 0;
        if (startCount + rowCount > MAX_DEPTH) {
            throw new InvalidSearchRequestException(
                    String.format(
                            "'start' + 'rows' must be at most %d, got %d",
                            MAX_DEPTH, startCount + rowCount));
        }

        rows.ifPresent(value -> solr.add(Map.entry("rows", value)));
        start.ifPresent(value -> solr.add(Map.entry("start", value)));
    }

    private static int depth(String name, String value) throws InvalidSearchRequestException {
        return Integer.parseInt(bounded(name, value, 0, MAX_DEPTH));
    }

    private static void addReturnFields(
            SearchParameters parameters, List<Map.Entry<String, String>> solr)
            throws InvalidSearchRequestException {
        Optional<String> fields = parameters.single("fl");
        if (fields.isEmpty()) {
            solr.add(Map.entry("fl", String.join(",", RETURN_FIELDS)));
            return;
        }

        // An empty fl means "every stored field" to Solr.
        if (split(fields.get()).isEmpty()) {
            throw new InvalidSearchRequestException("parameter 'fl' names no fields");
        }
        for (String field : split(fields.get())) {
            if (!SCORE_FIELD.equals(field) && !RETURN_FIELDS.contains(field)) {
                throw new InvalidSearchRequestException(
                        "fl field '"
                                + field
                                + "' is not allowed, expected any of "
                                + RETURN_FIELDS
                                + " or score");
            }
        }
        solr.add(Map.entry("fl", fields.get()));
    }

    private static void addFacets(SearchParameters parameters, List<Map.Entry<String, String>> solr)
            throws InvalidSearchRequestException {
        Optional<String> facet = parameters.single("facet");
        if (facet.isPresent()) {
            solr.add(Map.entry("facet", oneOf("facet", facet.get(), Set.of("true", "false"))));
        }

        for (String field : parameters.all("facet.field")) {
            solr.add(Map.entry("facet.field", facetField(field)));
        }

        for (String pivot : parameters.all("facet.pivot")) {
            solr.add(Map.entry("facet.pivot", checkPivot(pivot)));
        }

        Optional<String> limit = parameters.single("facet.limit");
        if (limit.isPresent()) {
            solr.add(
                    Map.entry(
                            "facet.limit",
                            bounded("facet.limit", limit.get(), 1, MAX_FACET_LIMIT)));
        }

        Optional<String> minimumCount = parameters.single("facet.mincount");
        if (minimumCount.isPresent()) {
            solr.add(
                    Map.entry(
                            "facet.mincount",
                            bounded("facet.mincount", minimumCount.get(), 0, Integer.MAX_VALUE)));
        }
    }

    private static String checkPivot(String pivot) throws InvalidSearchRequestException {
        List<String> fields = List.of(pivot.split(",", -1));
        if (fields.size() > MAX_PIVOT_DEPTH) {
            throw new InvalidSearchRequestException(
                    "facet.pivot '" + pivot + "' is deeper than " + MAX_PIVOT_DEPTH + " fields");
        }

        for (String field : fields) {
            facetField(field);
        }
        return pivot;
    }

    private static String facetField(String field) throws InvalidSearchRequestException {
        if (!FACET_FIELDS.contains(field)) {
            throw new InvalidSearchRequestException(
                    "facet field '" + field + "' is not allowed, expected one of " + FACET_FIELDS);
        }

        return field;
    }

    /** Found by ServiceLoader; reads only the deployment keys of {@link SolrBackend}. */
    public static final class Factory implements SearchProfileFactory {

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public SearchProfile create(ProfileProperties properties) {
            return new NewspaperSemanticsSearchProfile(SolrBackend.fromConfiguration(properties));
        }
    }
}

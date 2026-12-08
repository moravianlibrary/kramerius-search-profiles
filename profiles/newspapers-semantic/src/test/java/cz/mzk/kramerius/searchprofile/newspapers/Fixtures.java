// Shared test fixtures: the `newspapers_semantic` profile as it would sit in
// configuration.properties, and the request bodies from the newspaper client's specification.
package cz.mzk.kramerius.searchprofile.newspapers;

import cz.mzk.kramerius.searchprofile.ProfileProperties;
import cz.mzk.kramerius.searchprofile.SearchParameters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

final class Fixtures {

    static final String PROFILE = "newspapers_semantic";
    static final String RETURN_FIELDS =
            "id,page_uuid,issue_uuid,periodical_title,year," + "issue_date,page_number,boxes,text";

    private Fixtures() {}

    static Properties configuration(String solrUrl) {
        Properties properties = new Properties();
        properties.setProperty("search.profiles", PROFILE);
        properties.setProperty(
                "search.profile.newspapers_semantic.type", NewspaperSemanticsSearchProfile.TYPE);
        properties.setProperty("search.profile.newspapers_semantic.solr.url", solrUrl);
        return properties;
    }

    static NewspaperSemanticsSearchProfile profile(String solrUrl) {
        return (NewspaperSemanticsSearchProfile)
                new NewspaperSemanticsSearchProfile.Factory()
                        .create(new ProfileProperties(PROFILE, configuration(solrUrl)));
    }

    /** The full-text request from the client specification, plus {@code profile}. */
    static Map<String, List<String>> fullTextForm() {
        Map<String, List<String>> form = new LinkedHashMap<>();
        form.put("profile", List.of(PROFILE));
        form.put("q", List.of("povodeň v Brně"));
        form.put("defType", List.of("edismax"));
        form.put("qf", List.of("text"));
        form.put("q.op", List.of("OR"));
        form.put("fq", List.of("kind:(article OR title)", "year:[1900 TO 1915]"));
        form.put("rows", List.of("200"));
        form.put("fl", List.of(RETURN_FIELDS));
        form.put("facet", List.of("true"));
        form.put("facet.field", List.of("entity_person", "periodical_title"));
        form.put("facet.limit", List.of("10"));
        form.put("facet.mincount", List.of("1"));
        return form;
    }

    /** The same request as a kNN query; the spec keeps defType=edismax. */
    static Map<String, List<String>> knnForm() {
        Map<String, List<String>> form = fullTextForm();
        form.put("q", List.of(knnQuery()));
        return form;
    }

    static String knnQuery() {
        return "{!knn f=embedding topK=200}" + vector(NewspaperCollection.VECTOR_DIMENSION);
    }

    static String vector(int dimension) {
        List<String> values = new ArrayList<>(Collections.nCopies(dimension, "0.0123"));
        values.set(0, "-0.0456");
        return "[" + String.join(",", values) + "]";
    }

    static SearchParameters withoutProfile(Map<String, List<String>> form) {
        return SearchParameters.of(form).without("profile");
    }
}

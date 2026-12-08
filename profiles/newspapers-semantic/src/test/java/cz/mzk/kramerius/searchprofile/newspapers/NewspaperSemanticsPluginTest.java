// The profile as a plugin: ServiceLoader finds its factory through the services file, and a
// configured profile sends the client's request to a real HTTP stub Solr.
package cz.mzk.kramerius.searchprofile.newspapers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.mzk.kramerius.searchprofile.InvalidConfigurationException;
import cz.mzk.kramerius.searchprofile.SearchParameters;
import cz.mzk.kramerius.searchprofile.SearchProfileEndpoint;
import cz.mzk.kramerius.searchprofile.SearchProfileFactory;
import cz.mzk.kramerius.searchprofile.SearchProfiles;
import cz.mzk.kramerius.searchprofile.SearchResponse;
import cz.mzk.kramerius.searchprofile.StubSolr;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.ServiceLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NewspaperSemanticsPluginTest {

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
    void servicesFileDeclaresTheFactory() {
        List<String> types = new ArrayList<>();
        ServiceLoader.load(SearchProfileFactory.class)
                .forEach(factory -> types.add(factory.type()));

        assertEquals(List.of(NewspaperSemanticsSearchProfile.TYPE), types);
    }

    @Test
    void fullTextRequestReachesSolrWithLicenceFilter() {
        SearchResponse response =
                endpoint(Fixtures.configuration(solr.url()))
                        .post(SearchParameters.of(Fixtures.fullTextForm()));

        assertEquals(200, response.status());
        assertEquals(StubSolr.OK_BODY, response.body()); // Solr's JSON is the contract
        assertTrue(solr.lastValues("fq").contains("license:public"));
        assertEquals(List.of("false"), solr.lastValues("expandMacros")); // forced by the backend
    }

    @Test
    void knnRequestReachesSolrUnchanged() {
        endpoint(Fixtures.configuration(solr.url())).post(SearchParameters.of(Fixtures.knnForm()));

        assertEquals(List.of(Fixtures.knnQuery()), solr.lastValues("q"));
    }

    @Test
    void unreadFilterKeyIsRejected() {
        Properties properties = Fixtures.configuration(solr.url());
        properties.setProperty("search.profile.newspapers_semantic.filter", "");

        InvalidConfigurationException error =
                assertThrows(InvalidConfigurationException.class, () -> endpoint(properties));

        assertTrue(
                error.getMessage().contains("search.profile.newspapers_semantic.filter"),
                error.getMessage()); // an emptied filter must not look like it lifted the licence
    }

    private static SearchProfileEndpoint endpoint(Properties properties) {
        return new SearchProfileEndpoint(
                SearchProfiles.fromConfiguration(
                        properties, List.of(new NewspaperSemanticsSearchProfile.Factory())));
    }
}

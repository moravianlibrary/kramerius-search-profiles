// KnnQuery: only a field, a bounded topK and a well-formed vector pass the check.
package cz.mzk.kramerius.searchprofile.solr;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.mzk.kramerius.searchprofile.InvalidSearchRequestException;
import org.junit.jupiter.api.Test;

class KnnQueryTest {

    private static final String EMBEDDING = "embedding";
    private static final int DIMENSION = 3;

    @Test
    void acceptsWellFormedQuery() throws Exception {
        KnnQuery.check("{!knn f=embedding topK=50}[0.5, -1e-2,3]", EMBEDDING, DIMENSION, 200);
        KnnQuery.check("{!knn f=embedding}[1,2,3]", EMBEDDING, DIMENSION, 200); // Solr's topK
    }

    @Test
    void rejectsMissingField() {
        assertThrows(
                InvalidSearchRequestException.class,
                () -> KnnQuery.check("{!knn topK=5}[1,2,3]", EMBEDDING, DIMENSION, 200));
    }

    @Test
    void rejectsLeadingWhitespace() {
        assertThrows(
                InvalidSearchRequestException.class, // Solr would not see the local params
                () -> KnnQuery.check(" {!knn f=embedding}[1,2,3]", EMBEDDING, DIMENSION, 200));
    }

    @Test
    void recognisesKnnOnlyByLeadingLocalParams() {
        assertTrue(KnnQuery.isKnn("  {!knn f=embedding}[1]"));
        assertFalse(KnnQuery.isKnn("povodeň {!knn}")); // not at the start: not a knn query
    }

    @Test
    void rejectsOtherVectorField() {
        assertThrows(
                InvalidSearchRequestException.class,
                () -> KnnQuery.check("{!knn f=other}[1,2,3]", EMBEDDING, DIMENSION, 200));
    }

    @Test
    void rejectsTopKAboveLimit() {
        assertThrows(
                InvalidSearchRequestException.class,
                () ->
                        KnnQuery.check(
                                "{!knn f=embedding topK=201}[1,2,3]", EMBEDDING, DIMENSION, 200));
    }

    @Test
    void rejectsUnknownLocalParameter() {
        assertThrows(
                InvalidSearchRequestException.class,
                () ->
                        KnnQuery.check(
                                "{!knn f=embedding preFilter=license:dnnto}[1,2,3]",
                                EMBEDDING,
                                DIMENSION,
                                200));
    }

    @Test
    void rejectsWrongDimension() {
        assertThrows(
                InvalidSearchRequestException.class,
                () -> KnnQuery.check("{!knn f=embedding}[1,2]", EMBEDDING, DIMENSION, 200));
    }

    @Test
    void rejectsNonFiniteComponent() {
        assertThrows(
                InvalidSearchRequestException.class,
                () -> KnnQuery.check("{!knn f=embedding}[1,NaN,3]", EMBEDDING, DIMENSION, 200));
    }

    @Test
    void rejectsTrailingContentAfterVector() {
        assertThrows(
                InvalidSearchRequestException.class,
                () ->
                        KnnQuery.check(
                                "{!knn f=embedding}[1,2,3] OR {!join from=a to=b}x",
                                EMBEDDING,
                                DIMENSION,
                                200));
    }
}

// The fields of the newspaper chunk collection that the profile may touch: what it returns,
// searches, facets on and filters by licence. They mirror the collection's schema, so a field the
// collection lacks fails in Solr (400) instead of passing silently (profile README, "Collection").
package cz.mzk.kramerius.searchprofile.newspapers;

import java.util.List;
import java.util.Set;

final class NewspaperCollection {

    static final String LICENSE_FILTER = "license:public";
    static final List<String> RETURN_FIELDS =
            List.of(
                    "id",
                    "chunk_id",
                    "article_id",
                    "page_uuid",
                    "issue_uuid",
                    "volume_uuid",
                    "periodical_uuid",
                    "periodical_title",
                    "year",
                    "issue_date",
                    "page_number",
                    "page_index",
                    "part_index",
                    "part_count",
                    "kind",
                    "language",
                    "license",
                    "boxes",
                    "text",
                    "entity_person",
                    "entity_org",
                    "entity_place",
                    "entity_work");
    static final Set<String> QUERY_FIELDS = Set.of("text");
    static final Set<String> FACET_FIELDS =
            Set.of(
                    "entity_person",
                    "entity_org",
                    "entity_place",
                    "entity_work",
                    "periodical_title",
                    "year",
                    "kind",
                    "language");
    static final String VECTOR_FIELD = "embedding";
    static final int VECTOR_DIMENSION = 1024;

    private NewspaperCollection() {}
}

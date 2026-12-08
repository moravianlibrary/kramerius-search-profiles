// A named search target with its own policy; the request selects one with `profile=<name>`.
// Implementations decide what they call (DESIGN.md, "Profiles").
package cz.mzk.kramerius.searchprofile;

public interface SearchProfile {

    /** Runs one search; {@code parameters} no longer contain {@code profile}. */
    SearchResponse search(SearchParameters parameters) throws SearchException;
}

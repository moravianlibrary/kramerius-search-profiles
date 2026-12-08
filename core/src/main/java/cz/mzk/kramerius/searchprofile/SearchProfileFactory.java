// A profile type, shipped in a plugin jar and found through
// META-INF/services/cz.mzk.kramerius.searchprofile.SearchProfileFactory. The host matches each
// profile's `type` key against type() (DESIGN.md, "Profile plugins").
package cz.mzk.kramerius.searchprofile;

public interface SearchProfileFactory {

    /** The value of {@code search.profile.<name>.type} this factory builds. */
    String type();

    /**
     * Builds one configured profile. Every key the profile reads must go through {@code
     * properties}: a key under {@code search.profile.<name>.} that nothing read fails startup.
     */
    SearchProfile create(ProfileProperties properties);
}

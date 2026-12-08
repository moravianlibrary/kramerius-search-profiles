// The registry of configured profiles. A profile's `type` picks the factory, which comes from a
// plugin jar (DESIGN.md, "Profile plugins").
package cz.mzk.kramerius.searchprofile;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

public final class SearchProfiles {

    private static final String TYPE_KEY = "type";

    private final Map<String, SearchProfile> profiles;

    public SearchProfiles(Map<String, SearchProfile> profiles) {
        this.profiles = Collections.unmodifiableMap(new LinkedHashMap<>(profiles));
    }

    /**
     * Builds every profile in {@code search.profiles} from the plugins in {@code
     * search.profiles.directory}; any bad definition aborts the lot.
     */
    public static SearchProfiles fromConfiguration(Properties properties) {
        if (ProfileProperties.profileNames(properties).isEmpty()) {
            return new SearchProfiles(Map.of());
        }

        return fromConfiguration(
                properties, ProfilePlugins.load(ProfilePlugins.directory(properties)));
    }

    public static SearchProfiles fromConfiguration(
            Properties properties, Collection<SearchProfileFactory> factories) {
        Map<String, SearchProfileFactory> factoriesByType = indexByType(factories);

        Map<String, SearchProfile> profiles = new LinkedHashMap<>();
        for (String name : ProfileProperties.profileNames(properties)) {
            profiles.put(name, create(new ProfileProperties(name, properties), factoriesByType));
        }
        return new SearchProfiles(profiles);
    }

    private static Map<String, SearchProfileFactory> indexByType(
            Collection<SearchProfileFactory> factories) {
        Map<String, SearchProfileFactory> factoriesByType = new LinkedHashMap<>();
        for (SearchProfileFactory factory : factories) {
            SearchProfileFactory previous = factoriesByType.put(factory.type(), factory);
            if (previous != null) {
                throw new InvalidConfigurationException(
                        "profile type '"
                                + factory.type()
                                + "' is provided twice: by "
                                + ProfilePlugins.origin(previous)
                                + " and by "
                                + ProfilePlugins.origin(factory));
            }
        }
        return factoriesByType;
    }

    private static SearchProfile create(
            ProfileProperties properties, Map<String, SearchProfileFactory> factoriesByType) {
        String type = properties.requiredNonEmpty(TYPE_KEY);
        SearchProfileFactory factory = factoriesByType.get(type);
        if (factory == null) {
            throw new InvalidConfigurationException(
                    "key '"
                            + properties.key(TYPE_KEY)
                            + "' has unknown type '"
                            + type
                            + "', the plugins provide "
                            + factoriesByType.keySet());
        }

        SearchProfile profile = factory.create(properties);
        rejectUnreadKeys(properties, type);
        return profile;
    }

    /** An unread key would look like a restriction while restricting nothing. */
    private static void rejectUnreadKeys(ProfileProperties properties, String type) {
        List<String> unread = properties.unreadKeys();
        if (!unread.isEmpty()) {
            throw new InvalidConfigurationException(
                    "keys " + unread + " are not used by profile type '" + type + "'");
        }
    }

    public Optional<SearchProfile> find(String name) {
        return Optional.ofNullable(profiles.get(name));
    }

    public Set<String> names() {
        return profiles.keySet();
    }

    public boolean isEmpty() {
        return profiles.isEmpty();
    }
}

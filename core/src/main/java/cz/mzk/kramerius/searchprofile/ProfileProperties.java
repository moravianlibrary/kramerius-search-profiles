// Typed, fail-fast reads of one profile's `search.profile.<name>.*` keys. The keys are those
// KConfiguration will read after the merge (ADAPTING-TO-KRAMERIUS.md). It remembers which keys were
// read, so the registry can reject the ones no profile uses.
package cz.mzk.kramerius.searchprofile;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class ProfileProperties {

    public static final String PROFILES_KEY = "search.profiles";
    private static final String PROFILE_PREFIX = "search.profile.";
    // No dots: profile `a` would otherwise own the keys of profile `a.b`.
    private static final Pattern PROFILE_NAME = Pattern.compile("[A-Za-z0-9_-]+");

    private final String profileName;
    private final Properties properties;
    private final Set<String> readSuffixes = new HashSet<>();

    public ProfileProperties(String profileName, Properties properties) {
        this.profileName = profileName;
        this.properties = properties;
    }

    public String profileName() {
        return profileName;
    }

    public String key(String suffix) {
        return PROFILE_PREFIX + profileName + "." + suffix;
    }

    public Optional<String> optional(String suffix) {
        readSuffixes.add(suffix);
        return Optional.ofNullable(properties.getProperty(key(suffix))).map(String::trim);
    }

    /** A key that must be present; an empty value counts as present. */
    public String required(String suffix) {
        return optional(suffix)
                .orElseThrow(() ->
                        new InvalidConfigurationException(
                                "missing required key '" + key(suffix) + "'"));
    }

    public String requiredNonEmpty(String suffix) {
        String value = required(suffix);
        if (value.isEmpty()) {
            throw new InvalidConfigurationException("key '" + key(suffix) + "' must not be empty");
        }

        return value;
    }

    public int positiveInt(String suffix, int defaultValue) {
        Optional<String> value = optional(suffix);
        if (value.isEmpty()) {
            return defaultValue;
        }

        try {
            int parsed = Integer.parseInt(value.get());
            if (parsed <= 0) {
                throw new InvalidConfigurationException(
                        "key '" + key(suffix) + "' must be positive, got '" + value.get() + "'");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new InvalidConfigurationException(
                    "key '" + key(suffix) + "' must be an integer, got '" + value.get() + "'");
        }
    }

    /** This profile's keys that no read has asked for yet, sorted. */
    public List<String> unreadKeys() {
        String prefix = key("");
        return properties.stringPropertyNames().stream()
                .filter(name -> name.startsWith(prefix))
                .filter(name -> !readSuffixes.contains(name.substring(prefix.length())))
                .sorted()
                .collect(Collectors.toList());
    }

    /** Profile names from {@code search.profiles}; empty when the key is absent. */
    public static Set<String> profileNames(Properties properties) {
        Set<String> names = splitList(properties.getProperty(PROFILES_KEY, ""));
        for (String name : names) {
            if (!PROFILE_NAME.matcher(name).matches()) {
                throw new InvalidConfigurationException(
                        "key '"
                                + PROFILES_KEY
                                + "' lists invalid profile name '"
                                + name
                                + "', expected [A-Za-z0-9_-]+");
            }
        }
        return names;
    }

    private static Set<String> splitList(String value) {
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}

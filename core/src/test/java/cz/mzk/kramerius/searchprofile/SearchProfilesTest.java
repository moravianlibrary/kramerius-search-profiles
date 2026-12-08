// Profile configuration: profiles are built by the factory their `type` names, and a bad
// definition fails with a message naming the key.
package cz.mzk.kramerius.searchprofile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SearchProfilesTest {

    private static final List<SearchProfileFactory> FACTORIES =
            List.of(new RecordingProfile.Factory());

    @Test
    void loadsListedProfilesWithTheirFactory() {
        SearchProfiles profiles = SearchProfiles.fromConfiguration(recording("chunks"), FACTORIES);

        assertEquals(Set.of("chunks"), profiles.names());
        assertTrue(profiles.find("chunks").get() instanceof RecordingProfile);
    }

    @Test
    void noProfilesKeyNeedsNoPluginDirectory() {
        assertTrue(SearchProfiles.fromConfiguration(new Properties()).isEmpty());
    }

    @Test
    void listedProfileWithoutPluginDirectoryIsAnError() {
        assertConfigurationError(
                "missing required key 'search.profiles.directory'",
                () -> SearchProfiles.fromConfiguration(recording("chunks")));
    }

    @Test
    void unknownTypeIsAnError() {
        Properties properties = recording("chunks");
        properties.setProperty("search.profile.chunks.type", "elastic");

        assertConfigurationError(
                "unknown type 'elastic', the plugins provide [recording]",
                () -> SearchProfiles.fromConfiguration(properties, FACTORIES));
    }

    @Test
    void keyTheProfileDoesNotReadIsAnError() {
        Properties properties = recording("chunks");
        properties.setProperty("search.profile.chunks.answer", "42");
        properties.setProperty("search.profile.chunks.filter", "license:public");

        assertConfigurationError(
                "keys [search.profile.chunks.filter] are not used",
                () -> SearchProfiles.fromConfiguration(properties, FACTORIES));
    }

    @Test
    void typeProvidedTwiceIsAnError() {
        List<SearchProfileFactory> twice =
                List.of(new RecordingProfile.Factory(), new RecordingProfile.Factory());

        assertConfigurationError(
                "profile type 'recording' is provided twice",
                () -> SearchProfiles.fromConfiguration(recording("chunks"), twice));
    }

    @Test
    void dottedProfileNameIsAnError() {
        Properties properties = new Properties();
        properties.setProperty("search.profiles", "a.b");

        assertConfigurationError(
                "invalid profile name 'a.b'",
                () -> SearchProfiles.fromConfiguration(properties, FACTORIES));
    }

    private static Properties recording(String name) {
        Properties properties = new Properties();
        properties.setProperty("search.profiles", name);
        properties.setProperty("search.profile." + name + ".type", RecordingProfile.TYPE);
        return properties;
    }

    private static void assertConfigurationError(String expectedMessagePart, Runnable action) {
        InvalidConfigurationException error =
                assertThrows(InvalidConfigurationException.class, action::run);
        assertTrue(error.getMessage().contains(expectedMessagePart), error.getMessage());
    }
}

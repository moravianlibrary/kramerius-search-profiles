// Plugin loading: factories come from the jars in the plugin directory, and a broken directory or
// plugin stops startup with a message naming it. The test jars only carry the services file; the
// named class is on the test class path, which is the plugin loader's parent.
package cz.mzk.kramerius.searchprofile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfilePluginsTest {

    private static final String SERVICES_ENTRY =
            "META-INF/services/" + SearchProfileFactory.class.getName();

    @TempDir Path directory;

    @Test
    void findsFactoryDeclaredInPluginJar() throws Exception {
        writePlugin("recording.jar", RecordingProfile.Factory.class.getName());

        List<SearchProfileFactory> factories = ProfilePlugins.load(directory);

        assertEquals(List.of(RecordingProfile.TYPE), types(factories));
    }

    @Test
    void emptyDirectoryProvidesNoTypes() {
        assertTrue(ProfilePlugins.load(directory).isEmpty()); // the jar above is what adds a type
    }

    @Test
    void ignoresFilesThatAreNotJars() throws Exception {
        Path notes = directory.resolve("recording.jar.txt");
        writeJar(notes, RecordingProfile.Factory.class.getName());

        assertTrue(ProfilePlugins.load(directory).isEmpty());
    }

    @Test
    void missingDirectoryIsAnError() {
        InvalidConfigurationException error =
                assertThrows(
                        InvalidConfigurationException.class,
                        () -> ProfilePlugins.load(directory.resolve("absent")));

        assertTrue(error.getMessage().contains("names no directory"), error.getMessage());
    }

    @Test
    void pluginNamingMissingClassIsAnError() throws Exception {
        writePlugin("broken.jar", "cz.example.NoSuchFactory");

        InvalidConfigurationException error =
                assertThrows(
                        InvalidConfigurationException.class, () -> ProfilePlugins.load(directory));

        assertTrue(error.getMessage().contains("NoSuchFactory"), error.getMessage());
    }

    @Test
    void configurationBuildsProfilesFromPluginDirectory() throws Exception {
        writePlugin("recording.jar", RecordingProfile.Factory.class.getName());
        Properties properties = new Properties();
        properties.setProperty("search.profiles", "chunks");
        properties.setProperty("search.profiles.directory", directory.toString());
        properties.setProperty("search.profile.chunks.type", RecordingProfile.TYPE);

        SearchProfiles profiles = SearchProfiles.fromConfiguration(properties);

        assertEquals(List.of("chunks"), List.copyOf(profiles.names()));
    }

    private void writePlugin(String fileName, String factoryClass) throws IOException {
        writeJar(directory.resolve(fileName), factoryClass);
    }

    private static void writeJar(Path jar, String factoryClass) throws IOException {
        try (OutputStream file = Files.newOutputStream(jar);
                JarOutputStream output = new JarOutputStream(file)) {
            output.putNextEntry(new JarEntry(SERVICES_ENTRY));
            output.write((factoryClass + "\n").getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
    }

    private static List<String> types(List<SearchProfileFactory> factories) {
        return factories.stream().map(SearchProfileFactory::type).collect(Collectors.toList());
    }
}

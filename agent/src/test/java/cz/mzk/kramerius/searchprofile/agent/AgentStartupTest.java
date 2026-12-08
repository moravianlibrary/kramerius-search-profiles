// Agent startup: whatever goes wrong while the profiles are built, premain returns and the JVM
// keeps booting, because an exception out of premain aborts it (DESIGN.md, "Fail inert, not
// fatal").
package cz.mzk.kramerius.searchprofile.agent;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import cz.mzk.kramerius.searchprofile.ProfileProperties;
import cz.mzk.kramerius.searchprofile.SearchProfile;
import cz.mzk.kramerius.searchprofile.SearchProfileFactory;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentStartupTest {

    private static final String SERVICES =
            "META-INF/services/" + SearchProfileFactory.class.getName();

    @TempDir Path directory;

    @Test
    void failingPluginLeavesAgentInert() throws Exception {
        Path plugins = Files.createDirectory(directory.resolve("plugins"));
        writePluginJar(plugins.resolve("failing.jar"), FailingFactory.class);
        Path configuration =
                writeConfiguration(
                        "search.profiles=broken",
                        "search.profiles.directory=" + plugins,
                        "search.profile.broken.type=" + FailingFactory.TYPE);

        assertDoesNotThrow(() -> SearchProfileAgent.premain(configuration.toString(), null));
    }

    private Path writeConfiguration(String... lines) throws IOException {
        return Files.write(
                directory.resolve("configuration.properties"),
                String.join("\n", lines).getBytes(StandardCharsets.ISO_8859_1));
    }

    /** The jar only carries the services file; the class is on the test class path. */
    private static void writePluginJar(Path jar, Class<?> factory) throws IOException {
        try (OutputStream file = Files.newOutputStream(jar);
                JarOutputStream output = new JarOutputStream(file)) {
            output.putNextEntry(new ZipEntry(SERVICES));
            output.write(factory.getName().getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
    }

    /** A plugin with a bug: it is found and matched, then fails while creating its profile. */
    public static final class FailingFactory implements SearchProfileFactory {

        static final String TYPE = "failing";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public SearchProfile create(ProfileProperties properties) {
            throw new IllegalStateException("plugin bug");
        }
    }
}

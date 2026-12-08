// Loads profile types from the plugin jars in `search.profiles.directory`: every *.jar directly in
// it, in one class loader whose parent supplies core, through ServiceLoader (DESIGN.md,
// "Profile plugins").
package cz.mzk.kramerius.searchprofile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class ProfilePlugins {

    public static final String DIRECTORY_KEY = "search.profiles.directory";
    private static final String JAR_SUFFIX = ".jar";

    private static final Logger LOGGER = Logger.getLogger(ProfilePlugins.class.getName());

    private ProfilePlugins() {}

    /** The directory named by {@value #DIRECTORY_KEY}; required once any profile is listed. */
    public static Path directory(Properties properties) {
        String value = properties.getProperty(DIRECTORY_KEY, "").trim();
        if (value.isEmpty()) {
            throw new InvalidConfigurationException(
                    "missing required key '"
                            + DIRECTORY_KEY
                            + "' (the directory holding the profile plugin jars)");
        }

        return Paths.get(value);
    }

    /**
     * The factories in {@code directory}'s jars. The class loader is never closed: the profiles it
     * defines live as long as the JVM.
     */
    public static List<SearchProfileFactory> load(Path directory) {
        URLClassLoader loader =
                new URLClassLoader(
                        urls(jars(directory)), SearchProfileFactory.class.getClassLoader());

        List<SearchProfileFactory> factories = new ArrayList<>();
        try {
            for (SearchProfileFactory factory :
                    ServiceLoader.load(SearchProfileFactory.class, loader)) {
                LOGGER.info("search profile type '" + factory.type() + "' from " + origin(factory));
                factories.add(factory);
            }
        } catch (ServiceConfigurationError e) {
            throw new InvalidConfigurationException(
                    "profile plugin in '" + directory + "' is unusable: " + e.getMessage(), e);
        }
        return factories;
    }

    /** Where a factory's class came from, for logs and duplicate-type errors. */
    static String origin(SearchProfileFactory factory) {
        CodeSource source = factory.getClass().getProtectionDomain().getCodeSource();
        String className = factory.getClass().getName();
        return source == null ? className : className + " (" + source.getLocation() + ")";
    }

    private static List<Path> jars(Path directory) {
        if (!Files.isDirectory(directory)) {
            throw new InvalidConfigurationException(
                    "key '" + DIRECTORY_KEY + "' names no directory: '" + directory + "'");
        }

        try (Stream<Path> entries = Files.list(directory)) {
            return entries.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(JAR_SUFFIX))
                    .sorted()
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new InvalidConfigurationException(
                    "cannot list profile plugins in '" + directory + "': " + e.getMessage(), e);
        }
    }

    private static URL[] urls(List<Path> jars) {
        URL[] urls = new URL[jars.size()];
        for (int index = 0; index < jars.size(); index++) {
            try {
                urls[index] = jars.get(index).toUri().toURL();
            } catch (MalformedURLException e) {
                throw new InvalidConfigurationException(
                        "profile plugin path is not a URL: '" + jars.get(index) + "'", e);
            }
        }
        return urls;
    }
}

// Agent entry point. Loads the profiles from configuration.properties, their types from the
// plugin jars in `search.profiles.directory`, and routes POST /api/client/v7.0/search to
// SearchProfileEndpoint. A bad configuration leaves the agent
// inert: one optional feature must never stop Kramerius from booting. See DESIGN.md,
// "How the agent hooks in".
package cz.mzk.kramerius.searchprofile.agent;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import cz.mzk.kramerius.searchprofile.InvalidConfigurationException;
import cz.mzk.kramerius.searchprofile.SearchProfileEndpoint;
import cz.mzk.kramerius.searchprofile.SearchProfiles;
import cz.mzk.kramerius.searchprofile.SearchResponse;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;

public final class SearchProfileAgent {

    static final String TARGET_TYPE = "com.google.inject.servlet.GuiceFilter";
    private static final String TARGET_METHOD = "doFilter";
    private static final String DEFAULT_CONFIGURATION =
            System.getProperty("user.home") + "/.kramerius4/configuration.properties";

    private static final Logger LOGGER = Logger.getLogger(SearchProfileAgent.class.getName());

    /** Null until installed, and again after the servlet bridge proved unusable. */
    private static volatile SearchProfileEndpoint endpoint;

    private SearchProfileAgent() {}

    /** {@code -javaagent:search-profile-agent.jar[=/path/to/configuration.properties]} */
    public static void premain(String argument, Instrumentation instrumentation) {
        start(argument, instrumentation);
    }

    public static void agentmain(String argument, Instrumentation instrumentation) {
        start(argument, instrumentation);
    }

    private static void start(String argument, Instrumentation instrumentation) {
        Path configuration = configurationPath(argument);
        SearchProfiles profiles;
        try {
            profiles = SearchProfiles.fromConfiguration(load(configuration));
        } catch (IOException | InvalidConfigurationException e) {
            String message = "search-profile agent INERT, configuration %s unusable: %s";
            LOGGER.log(Level.SEVERE, String.format(message, configuration, e.getMessage()), e);
            return;
        } catch (RuntimeException | LinkageError e) {
            // A profile plugin's own failure: out of premain it would abort the JVM.
            LOGGER.log(Level.SEVERE, "search-profile agent INERT, a profile plugin failed", e);
            return;
        }

        if (profiles.isEmpty()) {
            LOGGER.info("search-profile agent idle: no profiles in " + configuration);
            return;
        }

        install(instrumentation, new SearchProfileEndpoint(profiles));
        LOGGER.info(
                String.format(
                        "search-profile agent installed on %s (POST %s, profiles=%s)",
                        TARGET_TYPE, SearchProfileEndpoint.PATH, profiles.names()));
    }

    private static Path configurationPath(String argument) {
        if (argument == null || argument.isBlank()) {
            return Paths.get(DEFAULT_CONFIGURATION);
        }

        return Paths.get(argument.trim());
    }

    private static Properties load(Path configuration) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(configuration)) {
            properties.load(input);
        }
        return properties;
    }

    static void install(Instrumentation instrumentation, SearchProfileEndpoint searchEndpoint) {
        endpoint = searchEndpoint;
        new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                // Without a listener Byte Buddy swallows transformation failures, and the agent
                // would look installed while binding nothing.
                .with(AgentBuilder.Listener.StreamWriting.toSystemError().withErrorsOnly())
                .type(named(TARGET_TYPE))
                .transform((builder, type, classLoader, module, protectionDomain) ->
                        builder.visit(
                                Advice.to(GuiceFilterAdvice.class)
                                        .on(named(TARGET_METHOD).and(takesArguments(3)))))
                .installOn(instrumentation);
    }

    /** Called from the inlined advice; {@code true} means the response was written here. */
    public static boolean intercept(Object request, Object response) {
        SearchProfileEndpoint current = endpoint;
        if (current == null) {
            return false;
        }

        ServletExchange exchange;
        try {
            exchange = ServletExchange.of(request, response);
            if (!exchange.isHttp() || !exchange.isPost() || !isEndpointPath(exchange.path())) {
                return false;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            endpoint = null;
            LOGGER.log(Level.SEVERE, "search-profile agent INERT, servlet bridge failed", e);
            return false;
        }

        SearchResponse searchResponse;
        try {
            searchResponse = respond(exchange, current);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.log(Level.SEVERE, "search-profile agent could not read the request", e);
            searchResponse = SearchResponse.error(500, "internal error");
        }

        try {
            exchange.send(searchResponse);
        } catch (ReflectiveOperationException | IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "search-profile agent could not write the response", e);
        }
        return true;
    }

    private static boolean isEndpointPath(String path) {
        return SearchProfileEndpoint.PATH.equals(path)
                || (SearchProfileEndpoint.PATH + "/").equals(path);
    }

    private static SearchResponse respond(ServletExchange exchange, SearchProfileEndpoint current)
            throws ReflectiveOperationException {
        if (!exchange.hasFormBody()) {
            return SearchResponse.error(
                    415, "expected Content-Type application/x-www-form-urlencoded");
        }

        return current.post(exchange.parameters());
    }
}

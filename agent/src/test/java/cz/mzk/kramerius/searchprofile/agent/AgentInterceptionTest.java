// The whole agent path: Byte Buddy inlines the advice into a GuiceFilter, and requests through it
// are either answered by the profile or passed down the chain untouched.
package cz.mzk.kramerius.searchprofile.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.inject.servlet.GuiceFilter;
import cz.mzk.kramerius.searchprofile.RecordingProfile;
import cz.mzk.kramerius.searchprofile.SearchProfileEndpoint;
import cz.mzk.kramerius.searchprofile.SearchProfiles;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.servlet.FilterChain;
import javax.servlet.ServletOutputStream;
import javax.servlet.WriteListener;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AgentInterceptionTest {

    private static final String CONTEXT = "/search";
    private static final String FORM = "application/x-www-form-urlencoded";

    private static final String PROFILE = "chunks";
    private static final String QUERY = "povodeň v Brně";

    private static final RecordingProfile profile = new RecordingProfile();

    @BeforeAll
    static void installAgent() {
        SearchProfileAgent.install(
                ByteBuddyAgent.install(),
                new SearchProfileEndpoint(new SearchProfiles(Map.of(PROFILE, profile))));
    }

    @Test
    void answersSearchPostWithoutReachingJersey() throws Exception {
        Exchange exchange =
                new Exchange(
                        "POST",
                        CONTEXT + SearchProfileEndpoint.PATH,
                        FORM,
                        StandardCharsets.UTF_8.name(),
                        form(QUERY));

        exchange.runThroughGuiceFilter();

        assertFalse(exchange.isChainCalled()); // the agent answered, Jersey never saw it
        assertEquals(200, exchange.status);
        assertEquals(RecordingProfile.BODY, exchange.body());
        assertEquals("application/json;charset=utf-8", exchange.contentType);
    }

    @Test
    void passesGetThrough() throws Exception {
        Exchange exchange =
                new Exchange(
                        "GET",
                        CONTEXT + SearchProfileEndpoint.PATH,
                        null,
                        null,
                        Map.of("q", List.of("x")));

        exchange.runThroughGuiceFilter();

        assertTrue(exchange.isChainCalled()); // GET stays with the existing SearchResource
    }

    @Test
    void passesOtherPostThrough() throws Exception {
        Exchange exchange =
                new Exchange("POST", CONTEXT + "/api/client/v7.0/items", FORM, null, Map.of());

        exchange.runThroughGuiceFilter();

        assertTrue(exchange.isChainCalled());
    }

    @Test
    void ignoresSessionIdPathParameter() throws Exception {
        Exchange exchange =
                new Exchange(
                        "POST",
                        CONTEXT + SearchProfileEndpoint.PATH + ";jsessionid=ABC",
                        FORM,
                        "UTF-8",
                        form(QUERY));

        exchange.runThroughGuiceFilter();

        assertFalse(exchange.isChainCalled());
    }

    @Test
    void rejectsNonFormBody() throws Exception {
        Exchange exchange =
                new Exchange(
                        "POST",
                        CONTEXT + SearchProfileEndpoint.PATH,
                        "application/json",
                        "UTF-8",
                        Map.of());

        exchange.runThroughGuiceFilter();

        assertEquals(415, exchange.status);
    }

    @Test
    void repairsBodyDecodedAsLatin1() throws Exception {
        String latin1 =
                new String(QUERY.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        Exchange exchange =
                new Exchange(
                        "POST", CONTEXT + SearchProfileEndpoint.PATH, FORM, null, form(latin1));

        exchange.runThroughGuiceFilter();

        assertEquals(List.of(QUERY), profile.lastParameters().all("q")); // what Tomcat mangles
    }

    private static Map<String, List<String>> form(String query) {
        Map<String, List<String>> form = new LinkedHashMap<>();
        form.put("profile", List.of(PROFILE));
        form.put("q", List.of(query));
        return form;
    }

    /** A servlet request/response pair backed by dynamic proxies, as Tomcat's facades would be. */
    private static final class Exchange {

        private final AtomicBoolean chainCalled = new AtomicBoolean();
        private final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private final HttpServletRequest request;
        private final HttpServletResponse response;
        int status = 200;
        String contentType;

        Exchange(
                String method,
                String uri,
                String requestContentType,
                String encoding,
                Map<String, List<String>> form) {
            Map<String, String[]> parameters = new HashMap<>();
            form.forEach((name, values) -> parameters.put(name, values.toArray(new String[0])));
            Map<String, Object> answers = new HashMap<>();
            answers.put("getMethod", method);
            answers.put("getRequestURI", uri);
            answers.put("getContextPath", CONTEXT);
            answers.put("getContentType", requestContentType);
            answers.put("getCharacterEncoding", encoding);
            answers.put("getParameterMap", parameters);
            request =
                    (HttpServletRequest)
                            Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {HttpServletRequest.class},
                                    (proxy, invoked, arguments) -> answers.get(invoked.getName()));
            response =
                    (HttpServletResponse)
                            Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {HttpServletResponse.class},
                                    (proxy, invoked, arguments) ->
                                            respond(invoked.getName(), arguments));
        }

        private Object respond(String name, Object[] arguments) {
            if ("setStatus".equals(name)) {
                status = (Integer) arguments[0];
            } else if ("setContentType".equals(name)) {
                contentType = (String) arguments[0];
            } else if ("getOutputStream".equals(name)) {
                return new CapturingOutputStream(output);
            }
            return null;
        }

        void runThroughGuiceFilter() throws Exception {
            FilterChain chain = (chainRequest, chainResponse) -> chainCalled.set(true);
            new GuiceFilter().doFilter(request, response, chain);
        }

        boolean isChainCalled() {
            return chainCalled.get();
        }

        String body() {
            return output.toString(StandardCharsets.UTF_8);
        }
    }

    private static final class CapturingOutputStream extends ServletOutputStream {

        private final ByteArrayOutputStream target;

        CapturingOutputStream(ByteArrayOutputStream target) {
            this.target = target;
        }

        @Override
        public void write(int value) {
            target.write(value);
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setWriteListener(WriteListener listener) {}
    }
}

// One servlet request/response pair, reached by reflection. The agent sits on the system class
// path, which can't see javax.servlet, so the methods are resolved on the HttpServletRequest and
// HttpServletResponse interfaces through the request's own class loader. That also works when a
// Kramerius filter wraps the request in a non-public class. See DESIGN.md,
// "How the agent hooks in".
package cz.mzk.kramerius.searchprofile.agent;

import cz.mzk.kramerius.searchprofile.SearchParameters;
import cz.mzk.kramerius.searchprofile.SearchResponse;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

final class ServletExchange {

    private static final String FORM_CONTENT_TYPE = "application/x-www-form-urlencoded";

    private static volatile ServletMethods cachedMethods;

    private final Object request;
    private final Object response;
    private final ServletMethods methods;

    private ServletExchange(Object request, Object response, ServletMethods methods) {
        this.request = request;
        this.response = response;
        this.methods = methods;
    }

    static ServletExchange of(Object request, Object response) throws ReflectiveOperationException {
        return new ServletExchange(request, response, methodsFor(request));
    }

    /** Resolved once per web-app class loader; Kramerius has one, so this is effectively once. */
    private static ServletMethods methodsFor(Object request) throws ReflectiveOperationException {
        ClassLoader loader = request.getClass().getClassLoader();
        ServletMethods current = cachedMethods;
        if (current != null && current.loader == loader) {
            return current;
        }

        ServletMethods resolved = new ServletMethods(loader);
        cachedMethods = resolved;
        return resolved;
    }

    /** GuiceFilter is typed on ServletRequest; only HTTP exchanges are ours to inspect. */
    boolean isHttp() {
        return methods.requestType.isInstance(request) && methods.responseType.isInstance(response);
    }

    boolean isPost() throws ReflectiveOperationException {
        return "POST".equals(invoke(methods.getMethod, request));
    }

    /** The request path inside the web-app context, without any {@code ;jsessionid=…}. */
    String path() throws ReflectiveOperationException {
        String uri = (String) invoke(methods.getRequestUri, request);
        String contextPath = (String) invoke(methods.getContextPath, request);
        String path = uri.startsWith(contextPath) ? uri.substring(contextPath.length()) : uri;
        int semicolon = path.indexOf(';');
        return semicolon < 0 ? path : path.substring(0, semicolon);
    }

    boolean hasFormBody() throws ReflectiveOperationException {
        String contentType = (String) invoke(methods.getContentType, request);
        return contentType != null
                && contentType.toLowerCase(Locale.ROOT).startsWith(FORM_CONTENT_TYPE);
    }

    @SuppressWarnings("unchecked")
    SearchParameters parameters() throws ReflectiveOperationException {
        SearchParameters parameters =
                SearchParameters.fromArrays(
                        (Map<String, String[]>) invoke(methods.getParameterMap, request));
        boolean isDecodedAsLatin1 = invoke(methods.getCharacterEncoding, request) == null;
        return isDecodedAsLatin1 ? parameters.mapValues(FormCharset::repair) : parameters;
    }

    void send(SearchResponse searchResponse) throws ReflectiveOperationException, IOException {
        byte[] body = searchResponse.body().getBytes(StandardCharsets.UTF_8);
        invoke(methods.setStatus, response, searchResponse.status());
        invoke(methods.setContentType, response, "application/json;charset=utf-8");
        invoke(methods.setContentLength, response, body.length);
        OutputStream output = (OutputStream) invoke(methods.getOutputStream, response);
        output.write(body);
        output.flush();
    }

    private static Object invoke(Method method, Object target, Object... arguments)
            throws ReflectiveOperationException {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw e;
        }
    }

    private static final class ServletMethods {

        final ClassLoader loader;
        final Class<?> requestType;
        final Class<?> responseType;
        final Method getMethod;
        final Method getRequestUri;
        final Method getContextPath;
        final Method getContentType;
        final Method getCharacterEncoding;
        final Method getParameterMap;
        final Method setStatus;
        final Method setContentType;
        final Method setContentLength;
        final Method getOutputStream;

        ServletMethods(ClassLoader loader) throws ReflectiveOperationException {
            this.loader = loader;
            Class<?> request =
                    Class.forName("javax.servlet.http.HttpServletRequest", false, loader);
            Class<?> response =
                    Class.forName("javax.servlet.http.HttpServletResponse", false, loader);
            this.requestType = request;
            this.responseType = response;
            this.getMethod = request.getMethod("getMethod");
            this.getRequestUri = request.getMethod("getRequestURI");
            this.getContextPath = request.getMethod("getContextPath");
            this.getContentType = request.getMethod("getContentType");
            this.getCharacterEncoding = request.getMethod("getCharacterEncoding");
            this.getParameterMap = request.getMethod("getParameterMap");
            this.setStatus = response.getMethod("setStatus", int.class);
            this.setContentType = response.getMethod("setContentType", String.class);
            this.setContentLength = response.getMethod("setContentLength", int.class);
            this.getOutputStream = response.getMethod("getOutputStream");
        }
    }
}

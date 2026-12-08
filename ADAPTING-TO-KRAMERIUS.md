# Adapting to Kramerius

This code runs outside Kramerius, as a Java agent, so several parts reimplement what Kramerius, its
libraries, or Tomcat already provide. When `core` moves into Kramerius (DESIGN.md, "Merging into
Kramerius"), those parts are replaced, not moved. This document lists them. The Kramerius references
are to the [ceskaexpedice/kramerius](https://github.com/ceskaexpedice/kramerius) `master` branch as
of December 2026.

| Here | In Kramerius | Kind |
|---|---|---|
| The agent: Byte Buddy advice on `GuiceFilter` | A `@POST` method on `SearchResource` | Kramerius code |
| `ServletExchange`: servlet types via reflection | JAX-RS parameters (`MultivaluedMap`, `UriInfo`) | Kramerius code |
| `FormCharset`: repairs bodies sent without `charset` | `request-character-encoding` set to UTF-8 | Tomcat / `web.xml` |
| `Json`: hand-written quoting and error parsing | `org.json` | Library |
| `SolrClient`: JDK `HttpClient` | The injected `solr-client` (Apache HttpClient 5) | Library |
| `ProfileProperties`: reads `configuration.properties` itself | `KConfiguration` | Kramerius code |
| No call monitoring | `APICallMonitor`, as `GET` search uses | Kramerius code |
| Static `fq=license:public` | The user's licences from `Provider<User>` | Kramerius code |

What stays as it is: the profile interfaces and registry, the plugin loader, `SolrBackend`'s
forced parameters and concurrency limit, `KnnQuery`, `SolrParameterChecks`, and every profile jar.
They keep their package names, so the same plugin jars work before and after the merge.

## The agent becomes a JAX-RS method

The agent inlines an advice into `GuiceFilter.doFilter` because Jersey has no `@POST` on
`/client/v7.0/search` and the agent cannot add one. Inside Kramerius, the method goes on
`apiNew/client/v70/SearchResource`:

```java
@POST
@Consumes(MediaType.APPLICATION_FORM_URLENCODED)
public Response post(MultivaluedMap<String, String> form, @Context UriInfo uriInfo) {
    SearchResponse result = endpoint.post(SearchParameters.of(merged(form, uriInfo)));
    return Response.status(result.status()).type(JSON_UTF8).entity(result.body()).build();
}
```

`merged` joins the form with the query-string parameters from `@Context UriInfo`, which keeps the
agent's behaviour of reading both. The whole `agent` module goes away with it: `SearchProfileAgent`,
`GuiceFilterAdvice`, `ServletExchange`, `FormCharset`, Byte Buddy and the shaded jar. The filters
(`XSSFilter`, CORS, Keycloak) already run before Jersey, exactly as they run before the advice
today.

`ServletExchange` exists only because a `-javaagent` jar sits on the system class path, which can't
see `javax.servlet`, so it calls the servlet methods by reflection. Jersey hands the method typed
parameters instead.

## Request charset is Tomcat configuration

A form body without a `charset` parameter means UTF-8 (WHATWG URL standard), but Tomcat follows the
older servlet default and decodes it as ISO-8859-1. Kramerius' `search/web/WEB-INF/web.xml` sets no
request encoding, and `XSSFilter` reads every parameter first, so by the time the agent runs the
values are already decoded wrongly. `FormCharset` repairs them afterwards, by guessing.

Kramerius can set the encoding before anything reads the body, in one of these places:

- **The web application:** `<request-character-encoding>UTF-8</request-character-encoding>` in
  `search/web/WEB-INF/web.xml`. The element is part of Servlet 4.0 (Tomcat 9), and the `web.xml`
  declares no version today, so it needs `version="4.0"` with the matching schema.
- **A filter:** Tomcat's `org.apache.catalina.filters.SetCharacterEncodingFilter` with `encoding`
  set to `UTF-8`, mapped before `XSSFilter`.
- **Tomcat itself:** the same `request-character-encoding` element in Tomcat's `conf/web.xml`, or
  the `requestCharacterEncoding` attribute on the `Context`, for every application on the server.

Any of them makes `FormCharset` unnecessary. They change how every Kramerius endpoint reads a form
body sent without a charset, which is the correct reading, but form endpoints other than this one
should be checked once.

The size of a form body is already bounded by Tomcat's `maxPostSize` (2 MB by default). A kNN
query is about 12 KB, so nothing needs to change there.

## JSON goes through `org.json`

`Json` quotes the agent's own error messages and pulls `msg` out of a Solr error body. It exists so
that `core` has no dependencies. Kramerius already depends on `org.json`, and its search resource
uses it, so both operations become library calls: `JSONObject.quote(message)`, and
`new JSONObject(body).optJSONObject("error")` followed by `optString("msg")`.

## Solr is called through the shared HTTP client

`SolrClient` sends the `/select` request with the JDK `HttpClient`, again to keep `core` free of
dependencies. Kramerius has an injected Apache HttpClient 5 for Solr (`@Named("solr-client")
Provider<CloseableHttpClient>`, used by `SolrAccessImplNewIndex`), with its connection pool and
timeouts configured in one place. The profile request becomes an `HttpPost` with a
`UrlEncodedFormEntity` on that client.

`SolrAccess` itself doesn't fit: it is bound to the main index and sends `GET` requests, which can't
carry a kNN vector.

## Configuration comes from `KConfiguration`

The agent runs before Kramerius has loaded its configuration, so `ProfileProperties` reads
`configuration.properties` from disk. Inside Kramerius, `KConfiguration.getInstance()
.getConfiguration()` (Apache Commons Configuration) holds the same keys. `subset("search.profile."
+ name)` gives one profile's keys, and the check that rejects unread keys can keep working from
`getKeys(prefix)`. `SearchProfiles` is then bound in Guice instead of being built by the agent, and
the plugin class loader's parent becomes the web-application class loader.

## Monitoring and licences

`GET` search records each call through `APICallMonitor.start(…)`. The agent records nothing; the
`@POST` method should wrap the call the same way.

The licence filter is a constant, `fq=license:public`, because the agent has no access to the
logged-in user. Inside Kramerius, the filter is built from the user's licences through the injected
`Provider<User>`, so a user with more licences (`dnnto`, for example) sees more.

# Search profiles — design

The reasons behind `POST /search/api/client/v7.0/search`. How to call, configure, build and attach
it is in [README.md](README.md); each profile's rules are in its own README.

## Why a new endpoint

Clients need to search collections other than the main index, kNN included, through Kramerius
rather than straight against Solr. The existing `GET /client/v7.0/search` can't do that:

- **It is hard-wired to the main index** (`@Named("new-index") SolrAccess`).
- **A kNN query doesn't fit in a URL.** A 1024-float vector is ~12 KB of text, plus URL encoding.

So the new endpoint is a `POST` with an `application/x-www-form-urlencoded` body. It takes the same
parameter names as the existing search, plus `profile`.

## Profiles

A **profile** is a named search target with its own policy. The request picks it with
`profile=<name>`. Each profile implements one interface, and each profile *type* ships a factory:

```java
interface SearchProfile {
    SearchResponse search(SearchParameters parameters) throws SearchException;
}

interface SearchProfileFactory {
    String type();                                   // "newspapers_semantic"
    SearchProfile create(ProfileProperties properties);
}
```

**Why code, not config, for the rules.** A profile's field lists, limits and mandatory filter are
constants in its classes (`NewspaperSemanticsSearchProfile`, `NewspaperCollection`). They are
specific to one collection and one client, the compiler and tests cover them, and a config change
can never loosen them. The configuration only switches a profile on and gives what differs per
deployment: the Solr URL, the timeout and the concurrency limit.

**Why unread keys fail startup.** A key under `search.profile.<name>.` that the profile never reads
is an error, not ignored. A `filter=` line in the config would otherwise look like a restriction
while restricting nothing.

## Profile plugins

Profile types are not compiled into the host. Each is a jar in `search.profiles.directory`:

- **Loading.** At startup the host lists `*.jar` directly in the directory (sorted, no recursion),
  opens one `URLClassLoader` over them whose parent is the class loader that holds core, and asks
  `java.util.ServiceLoader` for `SearchProfileFactory`. A jar declares its factory in
  `META-INF/services/cz.mzk.kramerius.searchprofile.SearchProfileFactory`. Each found type is logged
  with the jar it came from.
- **Matching.** `search.profile.<name>.type` must equal one factory's `type()`. An unknown type
  fails startup with the types the plugins provide; a type provided by two jars fails it with both
  jars in the message.
- **What a plugin may use.** Core only, with Maven scope `provided`: the interfaces,
  `ProfileProperties`, the exceptions, and the shared Solr support (`SolrBackend`,
  `SolrParameterChecks`, `KnnQuery`). The plugin jar holds only its own classes (the newspaper one
  is about 10 KB).
- **Why a directory, not the WAR.** A profile can change without a Kramerius release, and other
  libraries can ship their own. It is the same deployment as today's javaagents: drop a jar, change
  values, restart.
- **Where plugins come from.** Only from the configured directory, read once at startup; never from
  a path a request can influence.
- **Why not a class name in the config.** `type=cz.….SomeClass` loaded by reflection would let a
  config line instantiate any class on the class path, and typos would only show at runtime.

## Solr backend

`SolrBackend` (core) is how every Solr profile talks to Solr, so no profile can forget a protection:

- one fixed URL per profile, `<solr.url>/select` only, sent as a form POST;
- forced parameters that replace whatever the profile passed: `wt=json`, `echoParams=none` (so the
  12 KB vector isn't echoed back), `expandMacros=false`, and `timeAllowed` at 90 % of
  `timeout.seconds`, so Solr stops a search about when the agent gives up on it;
- a semaphore per profile (`limit.concurrent`, per pod) answering 503 instead of queueing onto Solr;
- Solr's 400 message passed to the client; a timeout answered 504 and Solr's own 503 answered 503;
  any other failure answered 502. Except for 400, the client gets a short message and the detail
  goes to the log.

## Contract

**Why Solr's JSON, unchanged.** The clients already parse Solr responses, and the profile adds
nothing a client needs. Passing the body through untouched also means the agent parses only Solr's
error message, so core needs no JSON library: that and building the error body take a few lines.

**Why errors in Solr's shape.** The agent's own errors
(`{"responseHeader":…,"error":{"code","msg"}}`) look like Solr's, so a client handles one error
format whether the agent or Solr refused the request. The statuses are listed in
[README.md](README.md#calling-it).

**Why Solr's other statuses become 502.** Only Solr's 400 is about the client's request. A 404 means
`solr.url` names the wrong collection, a 401 or 403 that Solr wants credentials the agent lacks, a
500 that Solr failed: all about the agent's link to Solr. Passed through, they would tell the
client something false, such as that the endpoint doesn't exist. 502 says the server behind the
agent answered badly. Two cases get their own status because the client can act on them: a timeout
is 504 (retry with a smaller request) and Solr's 503 is 503 (retry later).

## Solr policy (server-side, per profile)

The client sends raw Solr parameters, so the endpoint is effectively a Solr proxy. The profile's
policy decides what reaches Solr, and it is **allowlist-only**. The `newspapers_semantic` rules are
listed in [its README](profiles/newspapers-semantic/README.md#policy); this section gives the
reasons.

**Check, never repair.** What the client sends reaches Solr byte for byte, or not at all. An unknown
parameter is rejected, not dropped, and a forbidden value is rejected, not fixed. A request that is
allowed but wrong (say, a kNN query with edismax) goes to Solr as sent and stays the client's to
fix. The server only adds parameters of its own: the licence filter, the default `fl`, and the
backend's forced parameters.

**Why ban `{!…}` local params.** They switch query parsers: `{!join fromIndex=…}` reads another
collection, and `{!frange}` and `{!func}` run arbitrary functions. A field allowlist on `fl` means
nothing if the query itself can reach anywhere.

**Why macros are off.** Solr expands `${name:default}` macros before it parses the query, so
`{${x:!}join fromIndex=search …}` passes a plain `{!` check and still runs as `{!join}`. It answers
from the other collection, which works as a yes/no oracle over its data.
The backend forces `expandMacros=false` and the checks also reject `${`, so neither guard depends on
the other.

**Why kNN is checked as a whole.** The client's `{!knn}` string must match the full shape, from
the first character to the closing `]`: only `f` and `topK` as local params, `f=embedding`,
`topK ≤ 1000`, and exactly 1024 finite floats. `preFilter`, `includeTags`, other knobs and anything
after the vector are rejected. A query that passes is sent as written.

**Why kNN with `defType=edismax` is passed on.** Solr only honours a leading `{!…}` when the default
parser is `lucene` (SOLR-11501), so with edismax Solr searches for the vector as text and answers
with the wrong results. That is a client mistake, not a policy breach: the text search reaches
nothing the policy forbids, so the profile neither rejects nor fixes it.

**Why a mandatory filter.** Chunks carry OCR `text`. The main search deliberately strips `text_ocr`
(`SearchResource.FILTERED_FIELDS`), because full text of licensed works must not leak through
search. The chunk collection carries the licence in `license` (its configset's name; the main index
uses `licenses.facet`), and the profile always adds `fq=license:public`. The collection is meant to
hold public works only; the filter keeps that true if non-public chunks are ever indexed. The
licence is copied at indexing time, so it is only as fresh as the last reindex.

**Why a concurrency cap, and a gateway too.** HNSW search with 1024 dimensions and a deep `topK` is
far more expensive than a term query, and the endpoint is anonymous. The semaphore caps what all
clients together run against Solr at once; per-user or per-IP rate limits belong in the gateway,
which sees real client addresses.

## How the agent hooks in

Byte Buddy inlines an advice into `com.google.inject.servlet.GuiceFilter.doFilter`. It handles the
request only when **all** of these hold:

- the method is `POST`,
- the path inside the context is `/api/client/v7.0/search` (a trailing `/` is allowed),
- at least one profile is configured.

In that case it writes the response and skips the rest of the chain. Every other request passes
through untouched.

- **Why GuiceFilter.** It is the last filter before Jersey (`web.xml`: "Guice, must be last"), so
  XSS, CORS and Keycloak have already run, exactly as for the real resource. Jersey has no `@POST`
  on this path, so nothing existing is shadowed: today the request would get a 405.
- **Servlet types via reflection.** `-javaagent` jars sit on the system class path, which can't see
  `javax.servlet`. The agent resolves the `HttpServletRequest` and `HttpServletResponse` interface
  methods through the request's own class loader. No agent class lives in a `cz.incad.*` package,
  so nothing can shadow a Kramerius type.
- **Body charset.** By the time the advice runs, `XSSFilter` has already parsed the form. If the
  request had no `charset`, Tomcat decoded the body as ISO-8859-1. For such requests the agent
  restores every value that is valid UTF-8 when read back as ISO-8859-1 bytes.
- **Fail inert, not fatal.** A broken configuration or a failing plugin is logged as `SEVERE`, and
  the agent then installs nothing: Kramerius boots and the endpoint stays 405. An exception out of
  `premain` would abort the JVM instead. One optional feature must never take
  down the instance.

## Merging into Kramerius

The code is split into Maven modules so the merge is a move, not a rewrite:

| Module | Depends on | On merge |
|---|---|---|
| `core` (`cz.mzk.kramerius.searchprofile`, `….solr`) | JDK only | Move into the `rest` module, **keeping the package names** |
| `agent` (`….agent`) | Byte Buddy, reflection | Delete |
| `profiles/*` | `core`, `provided` | Stay separate plugin jars |

**Why keep the package names.** Plugins are compiled against core's types. Renaming them on merge
would break every plugin jar at once; keeping them lets the same jar run under the agent and under
Kramerius.

What the move replaces with Kramerius code, libraries or Tomcat configuration (the agent itself,
the JSON helper, the HTTP client, the charset repair) is listed in
[ADAPTING-TO-KRAMERIUS.md](ADAPTING-TO-KRAMERIUS.md).

Once merged, leaving `profile` out could fall back to a `default` profile wrapping today's `GET`
behaviour, which would make the old and new search one code path. That fallback is not built now,
because nothing needs it yet.

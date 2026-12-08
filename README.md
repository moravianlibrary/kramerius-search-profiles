# Kramerius search-profile agent

Adds `POST /search/api/client/v7.0/search` to a running Kramerius 7 through a Java agent. The
request picks a named **profile** with `profile=<name>`, and the profile decides what is called and
which parameters it accepts. Profiles are plugin jars loaded from a directory. The core code is
framework-free so it can be merged into Kramerius later, and the same plugin jars keep working
there.

The reasons behind the design are in [DESIGN.md](DESIGN.md). What changes when the code moves into
Kramerius is in [ADAPTING-TO-KRAMERIUS.md](ADAPTING-TO-KRAMERIUS.md).

## Profiles

| Type | Plugin | What it searches |
|---|---|---|
| `newspapers_semantic` | [`profiles/newspapers-semantic`](profiles/newspapers-semantic/README.md) | Newspaper chunks in Solr, full text and kNN |

## Calling it

The body is `application/x-www-form-urlencoded`: `profile=<name>` plus the parameters that profile
defines (see its README). Parameters in the query string are read too.

```sh
curl -s https://<kramerius>/search/api/client/v7.0/search \
  -H 'Content-Type: application/x-www-form-urlencoded; charset=UTF-8' \
  --data-urlencode profile=<name> --data-urlencode 'q=…'
```

A Solr-backed profile answers with Solr's JSON, unchanged. Errors use Solr's error shape, so a
client parses one format:

```json
{"responseHeader":{"status":400,"QTime":0},"error":{"code":400,"msg":"unsupported parameter 'shards'"}}
```

| Status | When |
|---|---|
| 400 | Missing or unknown profile, a parameter the profile does not allow, or Solr rejected the query |
| 415 | Body is not `application/x-www-form-urlencoded` |
| 500 | An unexpected error in the agent or a profile |
| 502 | Solr unreachable, or answered anything but 200, 400 or 503 |
| 503 | The profile is at its concurrency limit, or Solr answered 503 |
| 504 | Solr took longer than the profile's `timeout.seconds` |

## Configuration

Keys go into Kramerius' `configuration.properties`. The agent reads
`~/.kramerius4/configuration.properties` unless you pass a different path as the agent argument.
[`configuration.example.properties`](configuration.example.properties) has a complete example.

| Key | Required | Default | Meaning |
|---|---|---|---|
| `search.profiles` | – | none | Comma-separated profile names (`[A-Za-z0-9_-]+`). Absent means the agent stays idle. |
| `search.profiles.directory` | with profiles | | Directory holding the profile plugin jars |
| `search.profile.<name>.type` | yes | | A type a plugin provides (see [Profiles](#profiles)) |

Solr-backed profiles also read these:

| Key | Required | Default | Meaning |
|---|---|---|---|
| `search.profile.<name>.solr.url` | yes | | Collection base URL; `/select` is appended |
| `search.profile.<name>.limit.concurrent` | no | 16 | Searches in flight per profile and pod; beyond that, 503 |
| `search.profile.<name>.timeout.seconds` | no | 30 | Solr request timeout; Solr's `timeAllowed` is 90 % of it |

Any other `search.profile.<name>.*` key fails startup, so a key like `filter` can't look like it
changes the profile's rules. Those rules are in the profile's code.

## Build

```sh
make check   # version drift + format + lint + tests + jar smoke tests
make format  # google-java-format (AOSP style); `make format-check` only reports
make lint    # checkstyle.xml: file/method length, nesting, complexity, braces
make build   # -> agent/target/search-profile-agent-<VERSION>.jar
             #    profiles/*/target/search-profile-*-<VERSION>.jar
```

| Module | Output | What it is |
|---|---|---|
| `core` | (inside the agent jar) | Interfaces, registry, plugin loader, shared Solr support |
| `agent` | `search-profile-agent-<VERSION>.jar` | The `-javaagent`: core plus the `GuiceFilter` hook |
| `profiles/*` | `search-profile-<profile>-<VERSION>.jar` | One profile plugin each |

The tests cover the plugin loader, the registry, the Solr backend against a real HTTP stub Solr, and
each profile's policy. They also run the whole agent path: Byte Buddy attaches in-process, the
advice is inlined into a stand-in `GuiceFilter`, and requests either get answered or pass down the
chain. `make smoke` starts a JVM with the built agent and loads the built plugin jars from a
directory.

## Writing a profile

A profile type is a jar with:

- a `SearchProfileFactory` whose `type()` is the value of `search.profile.<name>.type`, and whose
  `create(ProfileProperties)` returns the `SearchProfile`;
- `META-INF/services/cz.mzk.kramerius.searchprofile.SearchProfileFactory` naming that factory;
- `search-profile-core` as a `provided` dependency, so the jar holds only the profile's own classes.

A Solr-backed profile checks the client's parameters and hands them to `SolrBackend`, which owns the
URL, timeout, concurrency limit and forced parameters. `profiles/newspapers-semantic` is a complete
example.

## Attach

Start Tomcat with the agent, put the plugin jars in `search.profiles.directory`, and add the
profile keys to `configuration.properties` (see [Configuration](#configuration)):

```sh
CATALINA_OPTS="$CATALINA_OPTS -javaagent:/path/to/search-profile-agent-<VERSION>.jar"
```

On Kubernetes, mount the agent jar and the plugin directory into the public Kramerius pods and add
the `-javaagent` flag to their JVM options.

### With kramerius-helm-chart

[kramerius-helm-chart](https://github.com/rrandiak/kramerius-helm-chart) adds the `-javaagent` flag
for each `javaagents` entry, mounts other volumes through `extraMounts`, and appends
`configurationPropertiesExtra` to `configuration.properties`:

```yaml
krameriusPublic:
  javaagents:
    - jarFile: "search-profile-agent-<VERSION>.jar"
  extraMounts:
    - name: search-profiles
      mountPath: /root/.kramerius4/search-profiles
      type: nfs
      nfsPath: <export>/search-profiles
      readOnly: true
  config:
    configurationPropertiesExtra: |
      search.profiles=<name>
      search.profiles.directory=/root/.kramerius4/search-profiles
      search.profile.<name>.type=<type>
      search.profile.<name>.solr.url=http://<solr-host>:8983/solr/<collection>
```

Look for these lines at startup:

```
INFO: search profile type 'newspapers_semantic' from cz.mzk.kramerius.searchprofile.newspapers.NewspaperSemanticsSearchProfile$Factory (file:/root/.kramerius4/search-profiles/search-profile-newspapers-semantic-<VERSION>.jar)
INFO: search-profile agent installed on com.google.inject.servlet.GuiceFilter (POST /api/client/v7.0/search, profiles=[newspapers_semantic])
```

or one of these:

```
INFO: search-profile agent idle: no profiles in /root/.kramerius4/configuration.properties
SEVERE: search-profile agent INERT, configuration … unusable: keys [search.profile.newspapers_semantic.filter] are not used by profile type 'newspapers_semantic'
SEVERE: search-profile agent INERT, a profile plugin failed
```

A bad configuration or a failing plugin never stops Kramerius from booting: the endpoint simply
stays 405. Backend
failures are logged as `WARNING` with Solr's detail, while the client only sees a short message
such as `search backend failed`.

## License

[GPL-3.0](LICENSE), the same license as Kramerius.

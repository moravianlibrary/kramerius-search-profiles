# Changelog

All notable changes to this project are documented here, in
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) format; versions follow SemVer.

## [0.1.0] - 2026-12-08

### Added

- `POST /search/api/client/v7.0/search` with `profile=<name>`, installed by a Byte Buddy advice on
  `GuiceFilter.doFilter`. A bad configuration or a failing plugin leaves the agent inert and
  Kramerius booting.
- Profile plugins: profile types are jars in `search.profiles.directory`, found through
  `ServiceLoader` and `SearchProfileFactory`. A type provided twice, or an unknown type, fails
  startup.
- Profiles configured through `search.profile.<name>.*` keys (`type`, `solr.url`,
  `limit.concurrent`, `timeout.seconds`); any other key under a profile fails startup.
- `newspapers_semantic` profile plugin (`search-profile-newspapers-semantic-<VERSION>.jar`):
  allowlist policy that passes requests on as sent and rejects what it forbids, row/topK/facet caps
  and `fq=license:public`, all in code.
- Shared Solr backend: per-profile concurrency limit, and `wt=json`, `echoParams=none`,
  `expandMacros=false` and `timeAllowed` (90 % of `timeout.seconds`) forced on every request. Solr's
  400 reaches the client with its message; a timeout is 504, Solr's 503 is 503, anything else 502.
- Maven modules `core`, `agent` and `profiles/newspapers-semantic`.

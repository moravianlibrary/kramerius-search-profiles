# `newspapers_semantic` profile

A profile plugin for the [search-profile agent](../../README.md). It serves the semantic newspaper
client: full-text and vector (kNN) queries against a Solr collection of newspaper **chunks**, where
one document is one passage of an article on one page. The limits are constants in
`NewspaperSemanticsSearchProfile` and the fields in `NewspaperCollection`, not configuration. The
reasons are in [DESIGN.md](../../DESIGN.md), "Solr policy".

Output: `search-profile-newspapers-semantic-<VERSION>.jar`, which goes into
`search.profiles.directory`.

## Configuration

```properties
search.profile.newspapers_semantic.type=newspapers_semantic
search.profile.newspapers_semantic.solr.url=http://<solr-host>:8983/solr/<collection>
search.profile.newspapers_semantic.limit.concurrent=16
search.profile.newspapers_semantic.timeout.seconds=30
```

The profile reads only the backend keys described in the [root
README](../../README.md#configuration).

## Calling it

```sh
curl -s https://<kramerius>/search/api/client/v7.0/search \
  -H 'Content-Type: application/x-www-form-urlencoded; charset=UTF-8' \
  --data-urlencode profile=newspapers_semantic \
  --data-urlencode 'q=povodeň v Brně' -d defType=edismax -d qf=text -d q.op=OR \
  --data-urlencode 'fq=kind:(article OR title)' --data-urlencode 'fq=year:[1900 TO 1915]' \
  -d rows=200 -d fl=id,page_uuid,periodical_title,year,issue_date,page_number,boxes,text \
  -d facet=true -d facet.field=entity_person -d facet.limit=10 -d facet.mincount=1
```

For kNN, `q` becomes `{!knn f=embedding topK=200}[…1024 floats…]` and `defType` is left out (see
below). The response is Solr's JSON, unchanged.

What the client should know:

- **Requests are passed on as sent, never repaired.** A parameter or value outside the policy below
  is a 400 that names it; any other mistake reaches Solr as sent.
- **kNN needs the `lucene` parser on Solr's side.** `defType` is passed on as sent. With
  `defType=edismax`, Solr silently runs the `{!knn}` query as a text search for
  `knn f embedding topk 0.01 …`, so send kNN without `defType`.
- **`fq=license:public` is always added**, on top of the client's own filters.
- **Without `fl`, all allowed return fields are used.**

## Policy

Only these parameters are accepted, each at most once except `fq`, `facet.field` and `facet.pivot`:

| Parameter | Rule |
|---|---|
| `q` | Required. Text of at most 2,000 characters, or a `{!knn f=embedding}[…]` query (`topK` optional). No other `{!…}` local params, no `_query_` and no `${…}`. |
| `defType` | `edismax`, `dismax` or `lucene` |
| `qf` | `text`, optional `^boost` |
| `q.op` | `AND` / `OR` |
| `fq` | At most 20, each at most 32,768 characters. No `{!…}`, no `_query_` and no `${…}`. |
| `fl` | Subset of the return fields below, plus `score`. Defaults to all of them when absent. Not empty, no `*`, never `embedding`. |
| `rows`, `start` | `start + rows` at most 1000; an absent `rows` counts as Solr's default of 10 |
| `facet`, `facet.field`, `facet.pivot`, `facet.limit`, `facet.mincount` | `facet` is `true` or `false`. Facet fields below. Pivot depth at most 2. `facet.limit` `1..500`, `facet.mincount` `0` or more. |

A kNN query must match the whole shape: only `f` and `topK` as local params, `f=embedding`,
`1 ≤ topK ≤ 1000`, exactly 1024 finite floats, and nothing after the closing `]`.

## Collection

The profile expects these fields in the collection:

| Use | Fields |
|---|---|
| Return (`fl`) | `id`, `chunk_id`, `article_id`, `page_uuid`, `issue_uuid`, `volume_uuid`, `periodical_uuid`, `periodical_title`, `year`, `issue_date`, `page_number`, `page_index`, `part_index`, `part_count`, `kind`, `language`, `license`, `boxes`, `text`, `entity_person`, `entity_org`, `entity_place`, `entity_work` |
| Full text (`qf`) | `text` |
| Facets | `entity_person`, `entity_org`, `entity_place`, `entity_work`, `periodical_title`, `year`, `kind`, `language` |
| kNN | `embedding`: a dense vector of 1024 dimensions |
| Licence filter | `license`, with `public` for works anyone may read |

A field the collection lacks makes Solr answer 400 (undefined field), so a mismatch fails loudly
instead of returning wrong data.

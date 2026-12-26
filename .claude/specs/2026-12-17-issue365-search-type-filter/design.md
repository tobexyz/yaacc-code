# Design: search with a media type filter (#365)

## Pure part (JVM tests first)

**`SearchMediaType`** (new, `de.yaacc.upnp.search`, pure Java; an enum):

| value | `code()` (stored, in the position id) | `upnpClass()` |
|---|---|---|
| `ALL` | `all` | none |
| `MUSIC` | `music` | `object.item.audioItem` |
| `VIDEO` | `video` | `object.item.videoItem` |
| `IMAGE` | `image` | `object.item.imageItem` |

`static SearchMediaType fromCode(String)` (unknown, null, empty give `ALL`: an old or hand-edited preference can never break a search). The classes are constants of the UPnP ContentDirectory
(`derivedfrom` includes the subclasses `audioItem.musicTrack`, `audioItem.audioBroadcast`, `videoItem.movie`, `imageItem.photo` ...).

**`SearchCriteria`** (extended):
- `static boolean supportsClassFilter(String capabilities)`: the answer of `GetSearchCapabilities` lists `upnp:class` (trimmed, case-insensitive like `usableProperties`) or `*`.
- `build(freeText, properties, SearchMediaType)` / `buildAnyCase(..., type)`: the text condition as today, with the class condition **in front**: `upnp:class derivedfrom "<class>" and <text>`. The text condition is already
  grouped in parentheses per word when it has an `or`; with one property and one spelling a word is a single relation, so only `and` is present and the precedence (and before or) is safe.
  The class value is a constant of the enum, never typed text: it needs no escaping, and the existing `escape` stays for the words. `ALL` returns the old string unchanged (A1).
  The two old signatures stay (they call the new ones with `ALL`) so the old tests keep their meaning.

**`SearchPosition`** (extended): `objectId(text, type)` is `yaacc-search:` + (for a type other than `ALL`: `<code>\n`) + text; `type(objectId)` gives the type (`ALL` for an id without a code, so an id of the
old form still parses); `text(objectId)` strips the code. The separator is a newline: `SearchCriteria.words/normalized` never produce one (whitespace splits words, control characters are dropped), so no typed text can imitate a code.
`objectId(text)` stays and means `ALL`.

## Client

**`UpnpClient`**:
- `searchProperties(device, service)` already reads `GetSearchCapabilities` once per device and keeps the list. It keeps the raw answer's one more fact next to it: `Map<String, Boolean> classFilterByDevice`
  (the same lookup, same cache, same "not remembered when nothing arrived" rule), and `public boolean supportsMediaTypeFilter(Device)` (blocking like `supportsSearch`, off the main thread).
- `searchSync(device, freeText, type, first, max)`: a new overload, the old `searchSync(device, freeText, first, max)` calls it with `ALL`. The type is applied only if `supportsMediaTypeFilter` (A4) and is then
  part of every level (`criteriaFor(level, freeText, properties, type)`) and of the key of `searchLevels` (A3: device + text + type).
- The route from a position: `browseSync`'s existing branch for `SearchPosition.isSearch(pos.getObjectId())` passes `SearchPosition.type(id)` and `text(id)`.

**`ContentListFragment`**:
- `showSearchDialog` adds below the words field a small **single-choice group** (4 radio buttons; a `RadioGroup` is focusable by the D-pad and by TalkBack, and survives a large font because it wraps vertically),
  preselected with the remembered choice. While the capabilities are being read (a worker thread started by the dialog, result delivered to the UI thread if the dialog is still showing) the three typed
  buttons are disabled; if the server cannot filter they stay disabled and a hint line under the group says so (`search_type_not_supported`), the selection falls back to *Everything* (and the
  remembered choice is **not** overwritten by the fallback: only a tap writes it).
- `startSearch(typed, type)` builds the position `SearchPosition.objectId(text, type)`; the title is `search_results_title` for `ALL` and `search_results_title_typed` ("Search: %1$s (%2$s)") with the name of the type otherwise.
- The preference key is a plain string constant of the fragment next to the other browse preferences (no new settings screen: it is a dialog choice, like the sort mode).

## Layout and strings

- No XML layout is needed: the dialog content is built in code today (a vertical `LinearLayout`); the `RadioGroup` is added to it with the same 16 dp margins.
- New strings, 7 locales (values, de, es, fr, nl, pt, zh): `search_type_all` (Everything), `search_type_music` (Music), `search_type_video` (Videos), `search_type_image` (Pictures),
  `search_type_not_supported` (This server cannot limit a search to a kind of content.), `search_results_title_typed`. Existing words of the app are reused where there is one (the browse
  layout already has *Music*, *Videos*, *Pictures* as folder names on the YAACC server; the strings of the dialog are separate so that a rename of a folder never changes the dialog).

## Server side (YAACC's own server)

Nothing to change: `ContentSearch.capabilities()` lists `upnp:class` and `SearchSql.classRelation` evaluates `derivedfrom` against the class of each source as a constant (`object.item.audioItem.musicTrack`,
`object.item.videoItem`, `object.item.imageItem.photo`). A guard test on `SearchSql` pins that a typed criteria leaves only the matching source (A5). For videos the class of the YAACC source is exactly
`object.item.videoItem`, so `derivedfrom videoItem` holds (the rule is `equals || startsWith(value + ".")`).

## Risks

- A server that lists `upnp:class` but does not support `derivedfrom` (it knows `=` only) answers with a ContentDirectory error or an empty result, so every typed search on it fails or finds nothing.
  There is no guess per server: the existing failure message is shown and the user chooses *Everything*. A report of such a server decides about a per-server rule (open point 3 of `decisions.md`).
- The remembered choice makes a later search look "short" (a user who forgot that *Music* is set). Mitigations: the type is in the title of the results folder (G3), and the dialog opens with the choice visible.
- The retry levels are keyed by device and text; the type in the key prevents a "Music" form from being reused for an "Everything" search of the same words.

## Fields to look in (2026-12-26)

- `SearchField` (pure enum): `TITLE`, `ARTIST`, `ALBUM`, `OTHER`, each with a stable code and its properties; together exactly `SearchCriteria.PROPERTIES` (a test pins it). `SearchFields` (pure, immutable): a non-empty set,
  `ALL`, `fromCode`/`code` (fixed order, unknown parts left out, nothing usable means `ALL`), `restrict(usable)` (the chosen properties in the order of the server's list), `searchableOn(usable)`, `resolve(usable)`
  (the choice as it is really searched; `ALL` when that is everything the server can search).
- Position id: `yaacc-search:<kind>[:<fields>]\n<text>`; no kind and all fields is still `yaacc-search:<text>`, a kind alone is still `yaacc-search:<kind>\n<text>`. `SearchPosition.fields(id)`.
- `UpnpClient.searchSync(device, text, kind, fields, first, max)` resolves the fields against the server's properties and passes only the chosen ones to `SearchCriteria.form` (the form code is unchanged); the key of
  `searchLevels` has the fields code. `UpnpClient.searchableProperties(device)` (blocking, cached with the capabilities) feeds the dialog and `startSearch`.
- `ContentListFragment`: boxes below the kind (inside a `ScrollView`: more rows), the last box can not be cleared, the choice is remembered by taps only (`search_fields`), disabled boxes after the worker has asked the server,
  the title lists the limits.

## Kinds as boxes (2026-12-26)

- `SearchMediaType` loses `ALL` (it is the single kinds now); `SearchMediaTypes` (pure, immutable) is the choice: `MUSIC`, `VIDEO`, `IMAGE`, `ALL`, `DEFAULT = MUSIC`, `of`, `fromCode` (missing/unknown means `ALL`, old `all` valid), `fromPreference` (missing/unknown means `DEFAULT`),
  `classes()`, `usedWhen(Boolean)`. `SearchFields` gets `DEFAULT = {TITLE}` and `fromPreference` the same way.
- `SearchCriteria` takes `SearchMediaTypes`: no condition for `ALL`/null, one class, or the classes in brackets joined by `or`, then ` and ` and the words. `SearchPosition.types(id)` (the old `type`); the id is `<kinds>[:<fields>]\n<text>`, `all` stands for every kind when fields follow.
- `ContentListFragment`: the kinds are `CheckBox`es in the order *Search for* (kinds), *Search in* (fields); `noneChecked` keeps the last box; for a server that can not filter the kind boxes are cleared and disabled (the stored choice is kept).

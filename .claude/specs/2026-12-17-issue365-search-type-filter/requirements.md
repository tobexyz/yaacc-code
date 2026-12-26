# Search with a media type filter (#365)

Status: spec for the owner to confirm; nothing built yet. Written 2026-12-17 on the branch `feat/issue365-search-mime-filter`, which starts from `feat/issue350-dpad`
(the layout work of #350 is not merged yet; this branch touches none of its files except the search dialog and `ContentListFragment`).

## The report

Issue 365 (tobexyz, 2026-12-16, no comments, no labels), "search with media type filter": "The current search behaviour may cause large long query times on large databases.
A mime type filter would be helpful to limit the query a bit."

## What the search does today (#336, read in the code of the branch)

- The magnifier in the folder header (`ContentListFragment.showSearchDialog`) asks for words. `startSearch` pushes a position `yaacc-search:<words>` (`SearchPosition`).
- `UpnpClient.searchSync` builds the criteria with `SearchCriteria` (every word must be found in at least one of the properties the server lists in `GetSearchCapabilities`:
  title, artist, album, creator, genre, description) and sends `Search(ContainerID 0, criteria, Filter *, ...)`. A search that finds nothing is repeated in up to **three forms**
  (all properties, the title alone, the title in every spelling of the words), so one "nothing found" costs three queries on the server.
- Nothing limits the kind of object that is searched: the server looks in music, videos, images and (on servers that list them) folders alike. On a server with some 100 000
  files and a `LIKE '%word%'` on several columns that is the long query of the issue.
- YAACC's own server answers searches too (`ContentSearch`): it lists `upnp:class` in its capabilities and treats the class of a source as a constant, so a class condition
  switches whole sources (music / videos / images) off before any query runs.

## Decision of the analysis: what "media type" means

A **media type** here is the UPnP **class** of the object (`upnp:class derivedfrom "object.item.audioItem"`), not the MIME type of the file:

- It is the standard way of a ContentDirectory to narrow a search, a search-capable server has to evaluate `upnp:class`, and it is cheap for servers (an indexed or constant column, or a table choice).
- A MIME type is in `res@protocolInfo` (`http-get:*:audio/mpeg:*`), a property that almost no server lists as searchable; a `contains "audio/"` on it would be refused, or be the slow
  string scan the issue wants to avoid. `object.item.audioItem` / `videoItem` / `imageItem` are what a user means by music, videos and pictures.
- Where a server does not list `upnp:class` as searchable the filter is not offered (see G4); it is never faked on the phone, because filtering after the answer would not shorten any query.

## Goals

- **G1.** The search dialog offers the kind of content to look for: **Everything** (as today), **Music**, **Videos**, **Pictures**. The choice is sent to the server inside the criteria
  (`upnp:class derivedfrom "object.item.audioItem" and (...words...)`), so the server limits the query itself.
- **G2.** The filter holds for **every form** of the search (the three levels of the empty-result retry) and for every page of the result (paging asks the same).
- **G3.** The results folder says what was searched (title of the position, e.g. *Search: beatles help (Music)*), so that a list that looks short is understood.
- **G4.** A server that does not list `upnp:class` in its search capabilities (and not `*`) cannot filter: the dialog shows the choice, but only *Everything* is selectable, with a
  line that says why. The words are searched as before. The server is asked once, in the background, while the dialog opens (as `supportsSearch` is today); until the answer is there
  the choice is not selectable.
- **G5.** The last choice is remembered (app preference), default *Everything*, so that a user who always looks for music does not have to tap it again. (A search never starts without the user pressing *Search*.)
- **G6.** Nothing else changes: same dialog layout otherwise, same words rules, same paging, same results folder, no new permission, no change to the other layouts.

## Non-goals

- Searching for folders / albums / artists (`object.container`), playlists or a MIME-type search (`res@protocolInfo`): see the open points of `decisions.md`.
- Limiting the search to the folder the user is in (the search starts at the root of the server as today; the folder scope is a different request).
- A client-side filter for servers that cannot filter (see above).
- Making the three-level retry cheaper or off (it is the owner's earlier decision of #336; the filter makes each of its queries smaller).
- A change of the server side (`ContentSearch`): it already evaluates the class condition; a test pins that.

## Acceptance criteria

- **A1.** Music chosen: the `Search` action carries `upnp:class derivedfrom "object.item.audioItem" and (dc:title contains "x" or ...)`; the same for videos (`object.item.videoItem`) and pictures (`object.item.imageItem`). Everything chosen: the criteria are exactly what they were before this change (byte for byte).
- **A2.** The class condition comes first and ANDs with the whole text condition: `A and (B or C) and (D or E)`; with a single property and word `A and B`; the precedence of the server's parser (and before or) can not turn it into `A and B or C`.
- **A3.** The filter is in every retry form and in the next pages of a result; a result of one filter is never taken for another (the remembered form of the first page is keyed by device, text **and** type).
- **A4.** A server whose capabilities do not list `upnp:class` (nor `*`): only *Everything* can be chosen, the explanation is shown, and a stored choice other than *Everything* is not sent. With `*` or `upnp:class` listed it is offered.
- **A5.** YAACC's own server, asked with each of the three types, returns only that kind (pinned on the pure SQL builder: the other sources become `FALSE`).
- **A6.** The back arrow from a typed search leads to where the search started, as for an untyped one; starting a new search while a result is open replaces it (as today), also when the type differs.
- **A7.** The dialog works with the D-pad / keyboard (the type choice is focusable, the order is words, type, buttons) and with a large font; all new strings exist in the 7 locales.
- **A8.** Existing tests stay green; new tests pin the criteria builder, the position id, the capabilities rule, the dialog wiring and the strings.

## Addendum 2026-12-26: choose the fields to look in (owner's idea after a first try on a large server)

The kind of content did not make the search cheap enough on the owner's server: a whole word still has to be looked for in **six** properties of every row (`LIKE '%word%'` on title, artist, album, creator,
genre, description) and the server counts all hits. A smaller page does not help (the count is the cost); fewer properties do. So the owner asked to select **title, artist or album, or some of them**.

- **G7.** The search dialog offers the fields to look in as boxes: *Title* (`dc:title`), *Artist* (`upnp:artist`), *Album* (`upnp:album`), *Other* (`dc:creator`, `upnp:genre`, `dc:description`). Several can be ticked;
  the last one can not be cleared. Default (nothing stored): all four, i.e. exactly the search of #336 and #365 (no behaviour change until the user unticks something).
- **G8.** Only the ticked properties go into the criteria, in every retry form and every page; the choice is part of the position id and of the key of the remembered form, so a result of one choice is never taken for another.
- **G9.** A field whose properties the server does not list as searchable is disabled and unticked once the server has been asked (as the kinds are); if the stored choice leaves nothing for a server, the search looks in what the
  server can search, never in nothing, never with an error.
- **G10.** The title of the results lists what limits the search (*Search: beatles (Music, Title, Artist)*); nothing is listed when all the fields the server can search are used. The last choice is remembered (tap only).
- **A9.** Title only: the criteria are `dc:title contains "x"` (no `or`, no other property); title and album: `(dc:title contains "x" or upnp:album contains "x")`; all: byte for byte as before.
- **A10.** Old position ids (`yaacc-search:<text>` and `yaacc-search:<kind>\n<text>`) still parse and mean all fields.

## Addendum 2026-12-26 (2): defaults and kinds as boxes (owner)

The owner asked: "default only title and media types also should be selected by checkboxes with music selected".

- **G11.** The kind of content is a **choice of several** (boxes *Music*, *Videos*, *Pictures*) instead of one radio choice. *Everything* is gone as a choice: all three ticked means no limit and sends no class condition (the search is then what it was before #365, which also finds folders and other objects).
  At least one box stays ticked.
- **G12.** Defaults when nothing is stored: kinds **Music**, fields **Title** (G7 said all four). A stored choice is kept (a stored `all` still means every kind / every field).
- **A11.** Several kinds: `(upnp:class derivedfrom "object.item.audioItem" or upnp:class derivedfrom "object.item.videoItem") and <the text>`; one kind as before; all three: the old criteria byte for byte.
- **A12.** A server that can not filter by class: the kind boxes are cleared and disabled with the hint, the search is not limited, the stored choice is not overwritten.
- **A13.** On YAACC's own server two kinds leave exactly the two sources of those kinds (pinned on the SQL builder).

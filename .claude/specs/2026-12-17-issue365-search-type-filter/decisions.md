# Decisions: #365

Taken in the analysis of 2026-12-17 (the owner was not asked yet; each can be changed before or during the build).

1. **Media type = UPnP class (`upnp:class derivedfrom ...`), not the MIME type.** The MIME type is in `res@protocolInfo`, which servers do not list as searchable; the class is standard, cheap and what a user means. See `requirements.md`.
2. **Four choices: Everything, Music, Videos, Pictures.** No folders / playlists in this step (open point 1).
3. **The filter is sent to the server, never faked on the phone.** A server without `upnp:class` in its search capabilities gets only *Everything*, with a visible reason.
4. **The type is part of the search position** (`yaacc-search:<type>\n<text>`), so that paging, the back arrow and the retry levels see it; old ids without a type mean *Everything*.
5. **The last choice is remembered** (preference), default *Everything*; the type is in the title of the results folder so that a short list is understood.
6. **No change on the server side** and **no change of the retry levels.**
7. **Branch:** `feat/issue365-search-mime-filter`, from `feat/issue350-dpad` (owner's request); it carries the 350 commits until the owner merges them.

## Open points for the owner

1. Folders as a fifth choice ("Albums and folders": `upnp:class derivedfrom "object.container"`)? Useful on servers with an album tree, but a container search answers with folders that open instead of play; left out until asked.
2. Should the choice also be a *default in the settings* (so that a user can say "search music only" for good)? The remembered last choice covers it; a setting would be one more switch.
3. Servers that list `upnp:class` but refuse `derivedfrom`: report the server (name, model) and the error; a per-server fallback (`upnp:class = "object.item.audioItem.musicTrack"`) is possible when we know one.
4. Should the retry (three queries when nothing is found) be limited to **one** query when a type is chosen? The filter makes each cheaper; the owner's #336 rule stays unless asked.

## Fields to look in (2026-12-26)

8. **Four boxes, not six.** Title, artist and album are what a user means; creator, genre and description are one box *Other*, because three more boxes would make the dialog a form and each of them is rarely wanted. The default stays all four (no change of behaviour on its own; the owner can ask for a narrower default).
9. **A multiple choice, never empty.** The last box stays ticked; an empty stored value or an unknown code means all fields.
10. **The server decides what is possible**, as for the kind: disabled boxes for properties it does not list; a choice that leaves nothing falls back to what the server can search; a choice that is everything the server can search is the short position id and is not listed in the title.
11. **Retry levels unchanged**: level 1 is the first of the chosen properties, level 2 that one in every spelling. With one chosen property level 1 is skipped (as it is for a server with one property).
12. **Not done here (open for the owner):** a minimum word length, fewer automatic retries and a short `Filter` list instead of `*`; they would cut the load further and are separate changes.

## Defaults and boxes (2026-12-26, owner)

13. **Kinds are boxes, all three = no limit.** The alternative (all three = the union of the three classes) would exclude folders and other objects and add an `or` of three class tests to every query; "no limit" is cheaper for the server and is what the owner's earlier *Everything* meant. Decision 2 (four radio choices) is replaced.
14. **Defaults: Music and Title** (owner's wish: the cheapest search first). This changes what a first search finds compared with #336 (it used to look in six properties of everything): documented in the CHANGELOG; the user ticks more boxes when needed. Decision 8 (default all four) is replaced.
15. **The stored kind is the same preference** (`search_media_type`) with a list of codes; the old single codes (`music`, `video`, `image`, `all`) are valid lists, so nothing is migrated.

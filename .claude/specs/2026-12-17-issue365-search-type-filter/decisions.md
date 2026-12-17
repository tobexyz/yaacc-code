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

# Decisions: settings on sub pages (#377)

## D1 One page per existing block, no regrouping (2027-01-01)

The issue says "move each of the features to their own sub pages". The eight blocks already are the features, so they become the pages. "Appearance" keeps its six entries although the
network interface and the local server name are not about looks; moving them (for example to the UPnP page) is a decision about where users look for things, left to the owner.

## D2 Nested `PreferenceScreen` and the library's callback, not separate activities (2027-01-01)

The nested screen is the supported way; it keeps one XML, one `SettingsFragment`, and the existing `rootKey` parameter. Separate activities would copy the setup code of the fragment.

## D3 The gear opens the page, not the list scrolled (2027-01-01)

On a list of eight rows "scrolled to the Snapcast entry" has no meaning; the gear goes to the page of the feature. Back leaves the settings.

# Design: settings on sub pages (#377)

## Structure

`preference.xml`: each `PreferenceCategory` becomes a nested `PreferenceScreen` with a key, the old category title and a new summary. The library shows a nested screen as a row and
asks the host to open it (`PreferenceFragmentCompat.OnPreferenceStartScreenCallback`). The keys of the entries do not change.

| Screen key | Title (existing string) | Summary (new) |
|---|---|---|
| `screen_appearance` | `settings_category_appearance` | `settings_screen_appearance_summary` |
| `screen_browsing` | `settings_category_browsing` | `settings_screen_browsing_summary` |
| `screen_playing` | `settings_category_playing` | `settings_screen_playing_summary` |
| `screen_fcast` | `settings_fcast_category` | `settings_screen_fcast_summary` |
| `screen_sendspin` | `settings_sendspin_category` | `settings_screen_sendspin_summary` |
| `screen_snapcast` | `settings_snapcast_category` | `settings_screen_snapcast_summary` |
| `screen_upnp_server` | `settings_upnp_server_title` | `settings_screen_upnp_server_summary` |
| `renderer_settings_category` | `settings_category_renderer_settings` | `settings_screen_renderer_summary` |

The renderer screen keeps its old key because `SettingsFragment.populateRendererSettings` finds it by that key; it is now a `PreferenceGroup` (a screen), not a `PreferenceCategory`.

## Navigation

- `SettingsActivity implements PreferenceFragmentCompat.OnPreferenceStartScreenCallback`: a tap creates a `SettingsFragment` with `PreferenceFragmentCompat.ARG_PREFERENCE_ROOT` set to the
  key of the screen, replaces the fragment and adds it to the back stack. The library inflates the whole XML and shows the screen of that key, so every listener that `SettingsFragment`
  sets up by `findPreference` works on the page that has the entry and is skipped (null check, as now) on the others.
- Title: `SettingsFragment.onResume` sets the activity title to the title of its root screen, or to "Settings" on the list. A pure helper decides it (`SettingsTitles`), so the rule is tested.
- The intents of the gears (`snapcastIntent`, `sendspinIntent`) keep their extra. `SnapcastSettingsTarget.screenKey` maps the accepted key to the screen that holds it; the activity opens that
  screen as its first fragment (no list below it: back leaves the settings, as the gear came from outside). The scroll to the entry inside the page stays.

## Risks

- A dependency across two screens would silently not work: test S5 walks the XML.
- The dynamic renderer screen is empty until filled: a nested screen without children does not navigate, but the fill adds the "no renderers" note at once, so it always has a child.
- Tests that cut the XML at `</PreferenceCategory>` (Snapcast entries, order and wording) now cut at `</PreferenceScreen>`: the blocks are the same, only the end tag differs.

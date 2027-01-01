# Settings on sub pages (#377)

Written 2027-01-01 on the branch `feat/issue377` (from `develop`).

## The report

Issue 377 (veganomy, no comments, no labels), "refine settings page": "Settings is currently a long list of configuration with separators. Move each of the features to their
own sub pages, so that it looks less cluttered."

## What the settings are today

`res/xml/preference.xml` is one `PreferenceScreen` with eight `PreferenceCategory` blocks, 63 entries in all: Appearance, Media browsing, Media playing, FCast, Sendspin, Snapcast,
UPnP server and networking, and the dynamic "Renderer Settings" (one entry per discovered UPnP renderer). `SettingsFragment` already takes a `rootKey`, but nothing uses it.

## Requirements

- **S1** The first page of the settings lists one row per feature, each with its title and a one line summary. It has no switch or input of its own.
- **S2** A row opens a sub page with the entries of that feature, exactly those that were in its block before. Back returns to the list.
- **S3** The title bar shows the name of the sub page, and "Settings" on the list. This holds after a rotation and after returning from a dialog.
- **S4** Nothing is lost or renamed: every key of the old page exists once, with the same type, default and dependency. Stored values keep working, no migration.
- **S5** A dependency never leaves its sub page (the library resolves `android:dependency` inside the shown screen only).
- **S6** The gear of the Snapcast and Sendspin rows on the first page of the app opens the sub page of that feature directly (it opened the long list scrolled to the section before).
- **S7** The dynamic renderer list keeps working on its sub page (entries are added when the page opens, the "none discovered" note stays).
- **S8** The new texts (one summary per sub page) exist in all seven languages.

## Out of scope

- Changing the order, wording or defaults of any entry (the owner decides defaults).
- Merging or splitting features (e.g. a separate "Network" page): the eight blocks stay the eight pages. A follow-up can regroup them.
- A two pane layout on tablets.

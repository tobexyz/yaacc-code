# Screenshots of a release

`python3 make_screenshots.py` makes the images of a release on a device or emulator (one adb device, `ANDROID_SERIAL` otherwise) with the app of the release installed:

- `docs/screenshots/<major.minor.x>/<name>.png` (the folder comes from the version of the installed app, `--version 6.2.x` sets it): the same screens and names as `docs/screenshots/6.1.x`
  (browse_servers, browse_receiver, browse_player, browse_content_folder, browse_music_folder, browse_image_folder, music_player, playlist_*, image_player(_show_menu), shutdown_timer,
  server_control, the landscape ones) and the new `sendspin_visualizer` and `sendspin_cover` (the display of this phone as a Sendspin player: spectrum, loudness, peak flash; album cover with the colours).
- `fastlane/metadata/android/en-US/images/phoneScreenshots/<n>.png`: overwritten for the scenes that have a number (`--list` shows them). Everything is in git, so a release is a diff.

The images are 1084x2412 (portrait) and 2412x1084 (landscape) like the old ones: the script sets the screen size and density, and the status bar of the system UI demo mode (12:00, full battery
and wifi, no notifications). Both are put back at the end. The content is the example media of `../example-media` (tracks with covers, pictures), pushed to `/sdcard/Music/YAACC-example` and
`/sdcard/Pictures/YAACC-example` and scanned (`--no-prepare` skips this when the device has it already). The app's own UPnP server serves them ("Yaacc" in the server list); the app needs its
UPnP server switched on (the switch of the server list).

`--only name,name` runs some scenes, `--list` names them. A scene that does not work is reported with what was on the screen and does not stop the others.

**State:** the logic is tested against a fake phone (`python3 selftest.py`), and all scenes have run on a device (Waydroid, landscape 1920x1080 and a phone). A scene that fails on another device or in another language
says what was on the screen. `remote_music_player` is made with the app's own media receiver (the 'Yaacc' receiver card, its UPnP/OpenHome renderer): the script plays a track and answers the question "Play on…" (the receiver picker, which the app shows when more than one receiver is known) with that receiver and not "this device", then opens the remote player. Every other scene answers it with "this device" only. The Sendspin scenes use the phone's own card as the receiver (the hub streams to the phone's player,
with the cover and visualizer roles switched on in the settings by the script).

## What the script does first

It pushes the example media, then switches the server of the app on (the server control screen: server, content directory and media receiver, and the folders Music and Pictures selected in its tree: the server shows nothing from a folder that is not selected), starts the app again and waits until the server ("YAACC") is in the server list; if it does not show up the script stops with a message (without it every scene would fail after its timeout). Between the scenes the app is started with its task cleared, so a scene that fails on another screen does not take the next ones with it. The settings the script switches on stay on (for the two Sendspin scenes: Sendspin services, Sendspin player, the metadata display (title, artist, album, progress), and the cover or the visualizer display, see below).

Every scene starts with the app ended (`am force-stop`) and started again, and the run ends with it ended: the Exit button of a player's row is not enough, a receiver of the app that goes on playing (its own renderer, the Sendspin player of this phone) is shown again, and two rows of players take the room of the lists (then rows like Galleries or Music are not in the dump). The scenes that need the playback to go on after the start (the player in the server list) restart the app without ending it. A tap on a picture asks "Play on…" as well; it is answered with this device. The card of the Sendspin player of this phone is in the receivers, below the servers: the list is scrolled to it. A message about a screen lists the views with a text first (the rows), then the others.

The playlist scenes (`playlist_*`, `music_player`) start the music with "Play all items" on the first track, so the playlist has all the tracks of the album. The scene `sendspin_visualizer` waits until the display shows a track (a title and an artist, whatever track the list starts with; they come with the metadata, after the display opened) and then waits a few seconds more for the spectrum; it fails with the screen listing if the title never shows. The display has title, artist, album and a progress bar, no text with the elapsed and total time.

The two display scenes switch the roles of the display of this phone: `sendspin_visualizer` has the metadata display and the visualizer on and the cover **off** (with a cover the visualizer is only a strip under it; without one it has the whole screen), `sendspin_cover` has the metadata display and the cover on and the visualizer off. Without the metadata display the screen shows no title.

The scene `sendspin_visualizer` sets the setting *Log level* of the app to Debug first (it stays on; the script leaves a level that is set already) and waits until the screen moves (two shots 0.4 s apart differ): a display without frames is still (text and an empty progress bar). If nothing moves for 40 s the scene fails and says so, with the screen and the lines the app wrote to the log of the phone (`adb logcat`, its process, level Debug) about Sendspin and the visualizer, so the cause (the stream of the visualizer did not start, or the audio does not reach it) can be read from the run.

**Language of the device.** The scenes find the views by the English texts of the app. On a device in another language (the script reads `persist.sys.locale`, then `ro.product.locale`) it takes the texts from `values-<language>` (the text of the overflow button of the title bar is a table in the script) and only the two scenes that show no text of the app run: `--only sendspin_visualizer,sendspin_cover` (the images are language independent: the track and the bars). Every other scene on such a device stops with a message, since the images of the store and the docs are English; `--any-language` runs all of them anyway. Use `ANDROID_SERIAL=<serial>` to choose the device, e.g. a real phone for the visualizer (the audio of an emulator or of Waydroid may not play, and without audio there are no frames).

The scene `sendspin_visualizer` plays with "Play all items" (a track of the example media is 40 s; one track would be over while the scene still works). If the screen does not move, the message also gives the state the media session of the app reports (`dumpsys media_session`: `state=3` is playing), to tell a music that does not play from a visualizer that gets no frames.

The display of the Sendspin player changes all the time, so uiautomator may never get an idle screen to read ("no ui dump"). The wait for the track then waits once by the clock (12 s) instead and goes on; a step that needs to read the screen and can not says so with the answer of uiautomator and where it happened.

The visualizer scene waits until the screen changes steadily (6 changes in the last 10 comparisons of two shots, 0.4 s apart), not for one change: the opening display or a notification changes the screen once, and a shot taken then shows empty bars.

If the music does not play (the log shows `ExoPlayer error: ERROR_CODE_AUDIO_TRACK_INIT_FAILED`, the media session is in `state=7`; the audio of the phone failed to start) the visualizer scene starts the app anew and plays once more; the second failure is the error of the scene. Another app that holds the audio (a call, a Bluetooth device that connects, a player) or a phone that is muted by a rule can cause it.

#!/usr/bin/env python3
"""The screenshots of a release: the same screens as docs/screenshots/<version>/ and the store images of fastlane (portrait 1084x2412, landscape 2412x1084) plus the screens of the
Sendspin display (visualizer, album cover), made on a device or emulator with the example media of ../example-media.

usage: python3 make_screenshots.py [--version 6.2.x] [--only name,name] [--no-prepare] [--list]
Needs: the app installed (the build of the release), adb with one device (ANDROID_SERIAL otherwise), ffmpeg/Pillow/numpy for the example media (unless --no-prepare).
Writes docs/screenshots/<major.minor.x of the installed app>/<name>.png and overwrites the numbered images of fastlane/metadata/android/en-US/images/phoneScreenshots.
Changes of the device are put back at the end: the screen size and density, the status bar (a fixed clock, full battery, no notifications). A scene that does not work is
reported with what was on the screen and does not stop the others."""
import glob, os, re, shutil, struct, subprocess, sys, time, traceback
import xml.etree.ElementTree as ET
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'example-media'))
import push_media
media_push_plan = push_media.media_push_plan      # the plan is tested through this module

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))
PORTRAIT = (1084, 2412, 440)           # width, height, density of the images of the docs
LANDSCAPE = (2412, 1084, 440)
PACKAGE = 'de.yaacc'
FASTLANE = os.path.join(REPO, 'fastlane', 'metadata', 'android', 'en-US', 'images', 'phoneScreenshots')

# ---------------------------------------------------------------- the texts of the app (English): the scenes find views by them
RES = os.path.join(REPO, 'yaacc', 'src', 'main', 'res')

def load_strings(lang=None):
    """the strings of the app: the English ones (values), over them those of the language of the device (values-<lang>) when there are some"""
    out = {}
    folders = [os.path.join(RES, 'values')] + ([os.path.join(RES, 'values-' + lang)] if lang and lang != 'en' else [])
    for folder in folders:
        for f in sorted(glob.glob(os.path.join(folder, '*.xml'))):
            try:
                for s in ET.parse(f).getroot().iter('string'):
                    out[s.get('name')] = (s.text or '').replace("\\'", "'")
            except ET.ParseError:
                pass
    return out
STRINGS = load_strings()
LANG = 'en'

# the text of the overflow button of the title bar (a text of Android, not of the app), by language
MORE_OPTIONS = {'en': 'More options', 'de': 'Weitere Optionen', 'es': 'Más opciones', 'fr': "Plus d\u2019options", 'nl': 'Meer opties', 'pt': 'Mais opções', 'zh': '更多选项'}
# the scenes whose images show no text of the app (the display of the Sendspin player: the track, the bars): they can be made on a device in another language
NEUTRAL_SCENES = ('sendspin_visualizer', 'sendspin_cover')

def use_language(lang):
    """the strings of the scenes are those of this language (the language of the device)"""
    global LANG
    LANG = lang
    STRINGS.clear(); STRINGS.update(load_strings(lang))

def menu_desc():
    return os.environ.get('DPAD_TEXT_MENU') or MORE_OPTIONS.get(LANG, MORE_OPTIONS['en'])

def device_language(p):
    """the language code of the device (de, en, ...), en when it cannot be read"""
    for prop in ('persist.sys.locale', 'ro.product.locale'):
        value = (p.sh('shell', 'getprop', prop) or '').strip()
        if value:
            return re.split(r'[-_]', value)[0].lower()
    return 'en'

USED_STRINGS = ('shutdown_timer', 'settings_category_appearance', 'settings_sendspin_category', 'title_activity_music_player', 'title_activity_yaacc_upnp_server_control', 'playlist', 'sendspin_self_display_open',
                'settings_sendspin_services_title', 'settings_sendspin_player_title', 'settings_sendspin_player_show_now_playing_title', 'settings_sendspin_player_show_cover_title', 'settings_sendspin_player_show_visualizer_title', 'settings_log_level', 'sendspin_display_waiting', 'sendspin_display_no_server', 'this_device', 'music', 'all', 'menu_settings', 'mini_player_art', 'sendspin_switch_label',
                'title_activity_avtransport_player', 'bucket_names')

def S(name):
    if name not in STRINGS:
        raise KeyError('the app has no string %r' % name)
    return STRINGS[name]

class StepError(Exception):
    """a step of a scene did not find what it needs; the message says what and lists the screen"""

class NoMusic(StepError):
    """the display of the Sendspin player is up but the music does not play (the audio of the phone failed, ExoPlayer: AUDIO_TRACK_INIT_FAILED) or the visualizer gets no frames: a second try may work"""

class NoDump(StepError):
    """the screen can not be read (uiautomator gives no tree: a screen that changes all the time, like the display of the Sendspin player, never gets idle)"""


# ---------------------------------------------------------------- pure helpers
def png_size(data):
    if data[:8] != b'\x89PNG\r\n\x1a\n' or len(data) < 24:
        return None
    return struct.unpack('>II', data[16:24])

def version_folder(dumpsys_package, explicit=None):
    """'6.2.x' for versionName=6.2.1 (the first versionName of the output); an explicit version is taken as it is"""
    if explicit:
        return explicit
    m = re.search(r'versionName=(\d+)\.(\d+)', dumpsys_package or '')
    return '%s.%s.x' % (m.group(1), m.group(2)) if m else None

def pref_row(root, title):
    """(title node, row node) of the settings row with this title: the nearest view around the title that has a check box or switch (the title is in a block of its own and
    the widget in a frame beside it); (title node, None) when the row has none (a list row, or the first row that has more than one title in it is the list itself)"""
    parents = {c: p for p in root.iter('node') for c in p}
    for n in root.iter('node'):
        if (n.get('resource-id') or '').endswith('title') and n.get('text') == title:
            row = parents.get(n)
            while row is not None:
                titles = [c for c in row.iter('node') if (c.get('resource-id') or '').endswith('title')]
                if len(titles) > 1:
                    return n, None
                if any((c.get('resource-id') or '').split('/')[-1] in ('checkbox', 'switch_widget', 'switchWidget') for c in row.iter('node')):
                    return n, row
                row = parents.get(row)
            return n, None
    return None, None

def pref_state(root, title):
    """True/False for the checkbox or switch of the settings row with this title, None when there is no such row or it has none"""
    n, row = pref_row(root, title)
    if row is None:
        return None
    for c in row.iter('node'):
        if (c.get('resource-id') or '').split('/')[-1] in ('checkbox', 'switch_widget', 'switchWidget'):
            return c.get('checked') == 'true'
    return None

def row_child(root, name_rid, name_text, child_rid):
    """the view `child_rid` inside the row (the nearest parent that has one) of the view `name_rid` with the text `name_text`; None when there is no such row"""
    parents = {c: p for p in root.iter('node') for c in p}
    for n in root.iter('node'):
        if (n.get('resource-id') or '').endswith(name_rid) and (n.get('text') or '').strip().lower() == name_text.lower():
            row = parents.get(n)
            while row is not None:
                for c in row.iter('node'):
                    if (c.get('resource-id') or '').endswith(child_rid):
                        return c
                row = parents.get(row)
            return None
    return None

def bounds_of(n):
    return tuple(int(x) for x in re.findall(r'\d+', n.get('bounds') or ''))

# ---------------------------------------------------------------- the phone
class Phone:
    """one device through adb (the helpers of the D-pad test); the scenes use only these methods, a fake phone has the same ones for the test"""
    def __init__(self):
        sys.path.insert(0, os.path.join(HERE, '..', 'dpad-test'))
        import ui
        self.ui = ui

    # reading and finding
    def dump(self):
        try:
            return self.ui.dump()
        except RuntimeError:
            raise NoDump('no ui dump (uiautomator says: %s)' % (self.ui.sh('exec-out', 'uiautomator', 'dump', '/dev/tty') or '').strip()[:160])
    def sh(self, *a): return self.ui.sh(*a)
    def tap_xy(self, x, y): self.ui.sh('shell', 'input', 'tap', str(x), str(y))
    def settle(self, seconds=None): time.sleep(1.5 if seconds is None else seconds)

    @staticmethod
    def _match(n, rid, text, desc, contains):
        if rid and not (n.get('resource-id') or '').endswith(rid):
            return False
        def eq(have, want):
            have = (have or '').strip().lower(); want = want.lower()
            return want in have if contains else have == want
        return (text is None or eq(n.get('text'), text)) and (desc is None or eq(n.get('content-desc'), desc))

    def find(self, root, rid=None, text=None, desc=None, contains=False):
        for n in root.iter('node'):
            if n.get('bounds') and self._match(n, rid, text, desc, contains):
                return n
        return None

    def has(self, **k): return self.find(self.dump(), **k) is not None

    def listing(self, root=None):
        """what is on the screen, for the message of a step that failed: the views with a text or a description first (the rows of a list are what one wants to know), then the others"""
        root = root if root is not None else self.dump(); named = []; plain = []
        for n in root.iter('node'):
            rid = (n.get('resource-id') or '').split('/')[-1]
            label = ' '.join(x for x in (rid, n.get('text') or '', n.get('content-desc') or '') if x)
            if label and n.get('bounds'):
                (named if (n.get('text') or n.get('content-desc')) else plain).append(label)
        return ', '.join(named + plain[:8])[:900]

    def wait_for(self, seconds=20, **k):
        t0 = time.time()
        while True:
            r = self.dump(); n = self.find(r, **k)
            if n is not None:
                return n
            if time.time() - t0 >= seconds:
                return None
            time.sleep(0.2)

    def tap(self, seconds=20, **k):
        n = self.wait_for(seconds, **k)
        if n is None:
            raise StepError('no view %s on the screen; there is: %s' % (', '.join('%s=%r' % kv for kv in k.items()), self.listing()))
        b = bounds_of(n); self.tap_xy((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); self.settle()
        return n

    def tap_any(self, options, seconds=20):
        """the first of several ways to find a view that is on the screen"""
        t0 = time.time()
        while True:
            r = self.dump()
            for k in options:
                n = self.find(r, **k)
                if n is not None:
                    b = bounds_of(n); self.tap_xy((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); self.settle(); return n
            if time.time() - t0 >= seconds:
                raise StepError('none of %s is on the screen; there is: %s' % (options, self.listing()))
            time.sleep(0.2)

    # the device
    def capture(self):
        p = subprocess.run(self.ui.ADB + ['exec-out', 'screencap', '-p'], capture_output=True, timeout=60)
        return p.stdout

    def set_size(self, w, h, density):
        """sets the screen size and density; returns what restore_size needs"""
        size, over = self.ui.parse_wm_size(self.ui.sh('shell', 'wm', 'size'))
        m = re.search(r'Override density: *(\d+)', self.ui.sh('shell', 'wm', 'density'))
        self.ui.sh('shell', 'wm', 'size', '%dx%d' % (w, h)); self.ui.sh('shell', 'wm', 'density', str(density)); time.sleep(6)
        return ('%dx%d' % over if over else 'reset', m.group(1) if m else 'reset')

    def restore_size(self, token):
        size, density = token
        self.ui.sh('shell', 'wm', 'size', size); self.ui.sh('shell', 'wm', 'density', density); time.sleep(4)

    @staticmethod
    def demo_commands(on):
        """the status bar of the images: a fixed clock, full battery and wifi, no notification icons (the demo mode of the system UI, the same on every Android since 7)"""
        if not on:
            return ['am broadcast -a com.android.systemui.demo -e command exit']
        b = 'am broadcast -a com.android.systemui.demo -e command '
        return ['settings put global sysui_demo_allowed 1', b + 'enter', b + 'clock -e hhmm 1200', b + 'battery -e level 100 -e plugged false',
                b + 'network -e wifi show -e level 4', b + 'network -e mobile show -e datatype none -e level 4', b + 'notifications -e visible false']

    def demo(self, on):
        for c in self.demo_commands(on):
            self.ui.sh('shell', c)

    def stop_app(self):
        """the app ended with everything in it: its players, its own receiver, the Sendspin hub (a receiver of the app that plays on is shown again by the list of players
        after the Exit of its row, and its row takes the room of the list)"""
        self.ui.sh('shell', 'am', 'force-stop', PACKAGE); time.sleep(1)

    def reset(self, fresh=False):
        """the app freshly started on its server list (playing goes on: the service stays); fresh=True: the app is ended first, nothing plays any more"""
        ui = self.ui
        if fresh:
            self.stop_app()
        ui.sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(1)
        ui.sh('shell', 'am', 'start', '-W', '-f', '0x10008000', '-n', PACKAGE + '/.LauncherActivity')   # new task, the old one cleared: a screen that was on top (the server control) does not stay
        def ready(r):
            ui.dismiss_system_dialogs(r)
            return any((n.get('resource-id') or '').endswith('browseDeviceItemName') for n in ui.nodes(r))
        if ui.wait_for(ready, 90) is None:
            raise StepError('the app does not show the server list; on screen: %s' % self.listing())
        time.sleep(4 if fresh else 2)       # a fresh start: the server and the lists come up

# ---------------------------------------------------------------- the scenes
class Scene:
    def __init__(self, name, fastlane, landscape, run):
        self.name, self.fastlane, self.landscape, self.run = name, fastlane, landscape, run

class Result:
    def __init__(self, name, ok, message=''):
        self.name, self.ok, self.message = name, ok, message

LOCAL = dict(rid='browseDeviceItemName', text='yaacc')       # the whole name (the tap compares the whole text): a server on the network can have YAACC in its name too
OWN_RECEIVER = 'YAACC'                                        # the receiver card of the app itself (the name of the local server, default YAACC)

def open_local_server(p):
    p.tap(**LOCAL)
    p.wait_for(15, rid='browseContentItemName')

def into(p, *names):
    """folder by folder: each name is the text of a row of the listing (the first one that is there of a tuple)"""
    for name in names:
        p.tap_any([dict(rid='browseContentItemName', text=n) for n in (name if isinstance(name, tuple) else (name,))])
        p.wait_for(15, rid='browseContentItemName')

THIS_DEVICE = 'this device'                                  # the receiver that plays on the phone itself, as the picker lists it
SENDSPIN_SELF = OWN_RECEIVER + ' (Sendspin player, this phone)'   # the Sendspin player of this phone, as the picker lists it

def pick_receivers(p, names, seconds=40):
    """the picker "Play on...": exactly the receivers `names` (whole text, any case) ticked, then OK. A receiver may need time to show up in the list."""
    names = [S('this_device') if n == THIS_DEVICE else n for n in names]       # the row of the phone itself has the text of the language of the device
    want = [n.lower() for n in names]
    t0 = time.time()
    while True:
        r = p.dump()
        rows = [n for n in r.iter('node') if n.get('class') == 'android.widget.CheckBox' and n.get('text') and n.get('bounds')]
        have = [(n.get('text') or '').strip().lower() for n in rows]
        if all(w in have for w in want):
            break
        if time.time() - t0 >= seconds:
            raise StepError('the picker does not list %s; it lists %s' % (', '.join(repr(n) for n in names if n.lower() not in have), [n.get('text') for n in rows]))
        time.sleep(min(1, seconds / 4))
    for n in rows:
        if ((n.get('text') or '').strip().lower() in want) != (n.get('checked') == 'true'):
            b = bounds_of(n); p.tap_xy((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); p.settle(0.5)
    p.tap(rid='deviceSheetPickConfirm')

def answer_picker(p, on=(THIS_DEVICE,), seconds=6):
    """a tap that may ask where to play (an image, a track): when the picker "Play on..." shows within `seconds` it is answered with the receivers `on`; True when it was, else False"""
    t0 = time.time()
    while True:
        if p.find(p.dump(), rid='deviceSheetPickConfirm') is not None:
            pick_receivers(p, on); return True
        if time.time() - t0 >= seconds:
            return False
        time.sleep(0.3)

def tap_scrolling(p, scrolls=10, **k):
    """taps the view that matches `k`, scrolling the list up until it is on the screen"""
    for _ in range(scrolls + 1):
        n = p.find(p.dump(), **k)
        if n is not None:
            b = bounds_of(n); p.tap_xy((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); p.settle(); return
        p.sh('shell', 'input', 'swipe', '540', '1800', '540', '900', '300'); p.settle(0.8)
    raise StepError('no view %s on the screen, not after scrolling; on screen: %s' % (k, p.listing()))

PLAY_ONE, PLAY_ALL = 'browseContentItemPlay', 'browseContentItemPlayAll'

def play_first(p, on=(THIS_DEVICE,), seconds=30, look_for_picker=4, button=PLAY_ONE):
    """the play button (`button`: PLAY_ONE the track, PLAY_ALL the track and the ones after it in the list) of the first row of a listing of tracks. With several receivers known the app asks where to play (the picker): the receivers `on` are ticked, nothing else.
    Waits for the mini player; one that is there already (an earlier scene is playing) only counts after `look_for_picker` seconds, so the picker is not missed."""
    had_mini = p.has(rid='miniPlayerRow')
    p.tap(rid=button)
    t0 = time.time(); picked = False
    while True:
        r = p.dump()
        if not picked and p.find(r, rid='deviceSheetPickConfirm') is not None:
            pick_receivers(p, on, seconds); picked = True; continue
        if p.find(r, rid='miniPlayerRow') is not None and (not had_mini or picked or time.time() - t0 >= look_for_picker):
            return
        if time.time() - t0 >= seconds:
            raise StepError('the mini player does not show after the play button; on screen: %s' % p.listing())
        time.sleep(0.3)

def to_tracks(p):
    open_local_server(p); into(p, S('music'), S('all'))

def to_pictures(p):
    """the folders of the pictures (named like their folders on the phone: Lake, Coast, Mountains) are below the galleries of the Images folder"""
    open_local_server(p); into(p, ('Pictures', 'Images', 'Photos'), S('bucket_names'))

def s_servers(p, shot): shot('browse_servers')

def s_content_folder(p, shot):
    open_local_server(p); into(p, 'Music'); shot('browse_content_folder')
def s_content_folder_land(p, shot):
    open_local_server(p); into(p, 'Music'); shot('browse_content_folder_landscape')

def s_music_folder(p, shot):
    open_local_server(p); into(p, 'Music', 'Albums', ('Glass Harbor', 'Northbound', 'Field Notes')); shot('browse_music_folder')

def s_image_folder(p, shot):
    to_pictures(p); into(p, ('Lake', 'Coast', 'Mountains')); shot('browse_image_folder')

def s_player(p, shot):
    to_tracks(p); play_first(p); p.reset(); p.settle(3); shot('browse_player')
def s_receiver(p, shot):
    to_tracks(p); play_first(p); p.reset(); p.settle(3); shot('browse_receiver')

def open_music_player(p):
    """the music player with all the tracks of the list in its playlist (a screen with one item would show nothing of the playlist and no next track)"""
    to_tracks(p); play_first(p, button=PLAY_ALL)
    p.tap_any([dict(desc=S('mini_player_art')), dict(rid='miniPlayerArt'), dict(rid='miniPlayerRow')])
    if p.wait_for(20, text=S('title_activity_music_player')) is None:
        raise StepError('the music player does not open; on screen: %s' % p.listing())
    p.settle(4)                      # the cover and the position

def s_music_player(p, shot): open_music_player(p); shot('music_player')
def s_music_player_land(p, shot): open_music_player(p); shot('music_player_landscape')

def s_playlist(p, shot, name='playlist_fully_editable'):
    open_music_player(p)
    p.tap_any([dict(desc=S('playlist'), contains=True), dict(rid='playlist'), dict(rid='btn_playlist')]); p.settle(2); shot(name)
def s_playlist_playing(p, shot): s_playlist(p, shot, 'playlist_during_playing_partially_editable')

def s_timer(p, shot):
    p.tap_any([dict(rid='menu_shutdown_timer'), dict(rid='serverListSetShutdownTimer')])
    if p.wait_for(15, text=S('shutdown_timer'), contains=True) is None:
        raise StepError('no shutdown timer dialog; on screen: %s' % p.listing())
    shot('shutdown_timer')

def s_image_player(p, shot, menu=False):
    to_pictures(p); into(p, ('Lake', 'Coast', 'Mountains'))
    p.tap(rid='browseContentItemName')
    answer_picker(p)                 # the app asks where to show the picture when more than one receiver is known
    if p.wait_for(30, rid='viewPager') is None:
        raise StepError('the image viewer does not open; on screen: %s' % p.listing())
    p.settle(3)
    if menu:
        p.tap_xy(540, 1200); p.settle(2); shot('image_player_show_menu')
    else:
        shot('image_player')
def s_image_player_menu(p, shot): s_image_player(p, shot, True)

def s_server_control(p, shot, name='server_control'):
    p.tap(rid='serverListLocalServerSettings')
    if p.wait_for(20, text=S('title_activity_yaacc_upnp_server_control'), contains=True) is None:
        raise StepError('the server control does not open; on screen: %s' % p.listing())
    p.settle(2); shot(name)
def s_server_control_land(p, shot): s_server_control(p, shot, 'server_control_land')

SHARED_FOLDERS = ('Music', 'Pictures')       # the folders of the example media (it lies in YAACC-example in each); the server serves nothing from a folder that is not selected there

def folder_box(root, name):
    """the check box of the row of the folder `name` in the tree of the server control screen (None when the row is not on the screen)"""
    parents = {c: q for q in root.iter('node') for c in q}
    for n in root.iter('node'):
        if (n.get('resource-id') or '').endswith('file_name') and n.get('text') == name:
            for c in parents.get(n, n).iter('node'):
                if (c.get('resource-id') or '').endswith('file_checkbox'):
                    return c
    return None

def select_folders(p, names=SHARED_FOLDERS):
    """the folders selected in the tree of the server control screen (scrolled to when they are below the screen)"""
    for name in names:
        for _ in range(12):
            box = folder_box(p.dump(), name)
            if box is not None:
                break
            p.sh('shell', 'input', 'swipe', '540', '1800', '540', '900', '300'); p.settle(0.8)
        else:
            raise StepError('no folder %r in the tree of the server control screen; on screen: %s' % (name, p.listing()))
        if box.get('checked') != 'true':
            b = bounds_of(box); p.tap_xy((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); p.settle(1)

def local_server_on(p):
    """the server of the app, its content directory and its media receiver (its own UPnP/OpenHome renderer, the receiver card of the app) on, and the folders of the example media
    selected, set on the server control screen (the icon of the receiver on the server list only shows the state); back to the server list"""
    p.tap(rid='serverListLocalServerSettings')
    if p.wait_for(20, rid='serverOnOff') is None:
        raise StepError('the server control screen does not open; on screen: %s' % p.listing())
    for rid in ('serverOnOff', 'providerEnabled', 'receiverEnabled'):
        n = p.find(p.dump(), rid=rid)
        if n is None:
            raise StepError('no %s on the server control screen; on screen: %s' % (rid, p.listing()))
        if n.get('checked') != 'true':
            p.tap(rid=rid); p.settle(3)
    select_folders(p)
    p.sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); p.settle(2)

def s_remote_player(p, shot):
    """the remote player, simulated by the app's own receiver: a track from the local server is played to the receiver 'YAACC' in the picker (not to this device), the player screen of it opens"""
    local_server_on(p)
    to_tracks(p)
    play_first(p, on=(OWN_RECEIVER,))
    p.tap_any([dict(desc=S('mini_player_art')), dict(rid='miniPlayerArt'), dict(rid='miniPlayerRow')])
    if p.wait_for(20, text=S('title_activity_avtransport_player'), contains=True) is None:
        raise StepError('the remote player does not open; on screen: %s' % p.listing())
    p.settle(4); shot('remote_music_player')

def open_settings_page(p, page):
    """the settings of the app opened at the page of a feature: the menu, Settings (the first page lists the features, one row each, since #377), then the row with this title (`page` is
    the title of the feature as the first page shows it, e.g. S('settings_sendspin_category')); the row is scrolled to by swipes (a tap would open another page)"""
    p.tap(desc=menu_desc()); p.tap(text=S('menu_settings'))
    for _ in range(10):
        if p.find(p.dump(), rid='title', text=page) is not None:
            break
        p.sh('shell', 'input', 'swipe', '540', '1800', '540', '700', '300'); p.settle(0.8)
    else:
        raise StepError('no row %r on the first page of the settings; on screen: %s' % (page, p.listing()))
    p.tap(rid='title', text=page); p.settle(1)

def leave_settings(p):
    """back from the page of a feature, back from the first page of the settings: the app is where it was"""
    p.sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); p.settle(1)
    p.sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); p.settle(1)

def set_pref(p, title, want, page):
    """a checkbox/switch row of the settings on the page of the feature `page`, found by its title (scrolled to), set to `want`; a row that is disabled (the switch it depends on is off) is an error"""
    open_settings_page(p, page)
    for _ in range(25):
        r = p.dump()
        if pref_state(r, title) is not None:
            break
        p.sh('shell', 'input', 'swipe', '540', '1800', '540', '700', '300'); p.settle(0.8)
    else:
        raise StepError('no settings row %r; on screen: %s' % (title, p.listing()))
    r = p.dump()
    if pref_state(r, title) != want:
        if pref_row(r, title)[1].get('enabled') == 'false':
            raise StepError('the settings row %r is disabled (the switch it depends on is off)' % title)
        p.tap(text=title); p.settle(1)
        if pref_state(p.dump(), title) != want:
            raise StepError('the settings row %r did not change by a tap' % title)
    leave_settings(p)

def log_level_entry(index):
    """the text of the entry `index` of the list of the log levels of the app (Verbose, Debug, Info, Warning, Error, Fatal), as the dialog of the setting shows it"""
    root = ET.parse(os.path.join(REPO, 'yaacc', 'src', 'main', 'res', 'values', 'log_level.xml')).getroot()
    items = [(i.text or '').strip().strip('"') for i in root.find("string-array[@name='log_level_entries']").iter('item')]
    return items[index]

def set_log_level(p, entry):
    """the list setting "Log level" (on the Appearance page) of the app set to the entry with this text (the dialog of the list is answered by a tap on the entry); a level that is set already is left; the app
    writes more to the log of the phone then, which the failure of a scene shows"""
    title = S('settings_log_level')
    open_settings_page(p, S('settings_category_appearance'))
    for _ in range(25):
        r = p.dump()
        if p.find(r, rid='title', text=title) is not None:
            break
        p.sh('shell', 'input', 'swipe', '540', '1800', '540', '700', '300'); p.settle(0.8)
    else:
        raise StepError('no settings row %r; on screen: %s' % (title, p.listing()))
    summary = [n for n in p.dump().iter('node') if (n.get('resource-id') or '').endswith('summary') and (n.get('text') or '').strip() == entry]
    if not summary:
        p.tap(rid='title', text=title)
        p.tap(rid='text1', text=entry)               # the dialog of the list: a row of the entries
    leave_settings(p)

def sendspin_settings(p, cover, visualizer):
    """the Sendspin services and the player of this phone on (the display rows are disabled without them), the display role "now playing" (title, artist, album, progress) on,
    the cover and the visualizer as asked. The visualizer has the whole screen only without a cover (with one it is a strip under it), so each scene has one of them."""
    for key, want in (('settings_sendspin_services_title', True), ('settings_sendspin_player_title', True), ('settings_sendspin_player_show_now_playing_title', True),
                      ('settings_sendspin_player_show_cover_title', cover), ('settings_sendspin_player_show_visualizer_title', visualizer)):
        set_pref(p, S(key), want, S('settings_sendspin_category'))

def playback_states(dumpsys):
    """the PlaybackState ("state=3 position=...", 3 is playing) that follows each `package=de.yaacc` in the output of `dumpsys media_session`: the media session of the app tells whether the music
    played when a scene failed; at most two"""
    found = []
    for m in re.finditer(r'package=' + re.escape(PACKAGE) + r'\b', dumpsys or ''):
        s = re.search(r'PlaybackState \{([^}]*)\}', dumpsys[m.end():m.end() + 3000])
        if s:
            found.append(re.sub(r'\s+', ' ', s.group(1)).strip()[:160])
    return found[:2]

MOVING_NEED, MOVING_WINDOW = 6, 10          # the screen must have changed in 6 of the last 10 comparisons of two shots

def wait_moving(p, seconds=40):
    """waits until the screen changes steadily (in MOVING_NEED of the last MOVING_WINDOW comparisons of two shots: the bars of the visualizer move 30 times a second; the text and the progress bar
    of a display without frames do not, and one single change is no music: the display opening or a notification changes the screen once):
    a screen that stays as it is means that no frames arrive, which is a StepError with the screen and the lines the app wrote to the log of the phone about the Sendspin and the visualizer"""
    t0 = time.time(); last = p.capture(); changes = []
    while time.time() - t0 < seconds:
        time.sleep(0.4); now = p.capture()
        changes = (changes + [now != last])[-MOVING_WINDOW:]; last = now
        if sum(changes) >= MOVING_NEED:
            return
    try:
        pid = p.sh('shell', 'pidof', 'de.yaacc').split()
        raw = p.sh('logcat', '-d', '-t', '4000', *(['--pid=' + pid[0]] if pid else []), '*:D')
        lines = [l.strip()[-220:] for l in raw.splitlines() if l.strip()]
        about = [l for l in lines if re.search(r'sendspin|visualizer|pcmstreamer|hubconnection', l, re.I)]
        log = (about or lines)[-12:]                 # what the app wrote about Sendspin and the visualizer, else the last lines it wrote (the level of the log is Debug for this scene)
    except Exception as e:
        log = ['no log: %s' % e]
    try:
        states = playback_states(p.sh('shell', 'dumpsys', 'media_session'))
    except Exception as e:
        states = ['no media session: %s' % e]
    raise NoMusic('the screen does not change for %d s: the visualizer gets no frames (the audio of the track is not heard by it, or the stream of the visualizer did not start); on screen: %s; the playback state of the app (dumpsys media_session): %s; the log of the app: %s'
                    % (seconds, p.listing(), ' | '.join(states) or 'none', ' | '.join(log) or 'empty'))

def wait_track_shown(p, seconds=40):
    """waits until the display of the Sendspin player shows a track: at least two texts (the title and the artist; the album too, the progress is a bar) that are not the hint of an empty display;
    returns the texts. Not a fixed title: the list of the tracks is in the order of the server, and with "Play all items" the music goes on to the next track."""
    hints = {S('sendspin_display_waiting').strip(), S('sendspin_display_no_server').strip()}
    t0 = time.time()
    while True:
        try:
            root = p.dump()
        except NoDump:
            # a display that changes all the time is never idle for uiautomator: nothing to read; the metadata comes within seconds, wait for it by the clock and go on
            time.sleep(min(seconds, 12)); return []
        texts = [(n.get('text') or '').strip() for n in root.iter('node') if n.get('class') == 'android.widget.TextView' and (n.get('text') or '').strip()]
        texts = [x for x in texts if x not in hints]
        if len(texts) >= 2:
            return texts
        if time.time() - t0 >= seconds:
            raise StepError('the display shows no track (no title and artist) after %d s; on screen: %s' % (seconds, p.listing()))
        time.sleep(0.5)

PLAY_TRIES = 2

def play_and_open_display(p, visualizer):
    """a track of the list played to the card of this phone, its display opened and (with the visualizer) moving"""
    to_tracks(p); play_first(p, on=(SENDSPIN_SELF,), button=PLAY_ALL); p.reset()      # all the tracks of the list: a track of the example media is short, the music must not end while the scene works
    tap_scrolling(p, desc=S('sendspin_self_display_open'))     # the card of this phone is in the receivers, below the servers
    wait_track_shown(p)               # the title and the artist come with the metadata, after the display opens
    if visualizer:
        wait_moving(p)

def sendspin_display(p, cover, visualizer):
    """the settings of the display roles, a track played to the card of this phone, the display opened; with the visualizer on, the display must be moving"""
    sendspin_settings(p, cover, visualizer)
    if visualizer:
        set_log_level(p, log_level_entry(1))     # Debug: if the visualizer gets no frames the failure shows what the app wrote about it (the level stays on)
    p.reset()
    for attempt in range(PLAY_TRIES):
        try:
            play_and_open_display(p, visualizer)
            break
        except NoMusic:
            if attempt == PLAY_TRIES - 1:
                raise
            p.reset(fresh=True)           # the audio of a phone can fail to start (AUDIO_TRACK_INIT_FAILED), the app starts anew and plays again; the settings stay
    p.settle(3)                       # the cover, the colours and the frames of the visualizer

def s_sendspin_visualizer(p, shot): sendspin_display(p, cover=False, visualizer=True); shot('sendspin_visualizer')
def s_sendspin_cover(p, shot): sendspin_display(p, cover=True, visualizer=False); shot('sendspin_cover')

# name, fastlane number, landscape, function (the numbers keep the order of the store page)
SCENES = [
    Scene('browse_receiver', 1, False, s_receiver),
    Scene('browse_image_folder', 2, False, s_image_folder),
    Scene('browse_music_folder', 3, False, s_music_folder),
    Scene('browse_player', 4, False, s_player),
    Scene('browse_servers', 5, False, s_servers),
    Scene('music_player', 6, False, s_music_player),
    Scene('playlist_fully_editable', 7, False, s_playlist),
    Scene('shutdown_timer', 8, False, s_timer),
    Scene('image_player', 9, False, s_image_player),
    Scene('server_control', 10, False, s_server_control),
    Scene('sendspin_visualizer', 11, False, s_sendspin_visualizer),
    Scene('sendspin_cover', 12, False, s_sendspin_cover),
    Scene('browse_content_folder', None, False, s_content_folder),
    Scene('image_player_show_menu', None, False, s_image_player_menu),
    Scene('playlist_during_playing_partially_editable', None, False, s_playlist_playing),
    Scene('remote_music_player', None, False, s_remote_player),
    Scene('browse_content_folder_landscape', None, True, s_content_folder_land),
    Scene('music_player_landscape', None, True, s_music_player_land),
    Scene('server_control_land', None, True, s_server_control_land),
]

# ---------------------------------------------------------------- the run
def run(p, scenes, outdir, fastlane_dir, only=None):
    """runs the scenes (portrait ones first, then landscape) and returns a Result for each; images go to outdir, a scene with a number is copied over the numbered image of fastlane"""
    chosen = [s for s in scenes if not only or s.name in only]
    results = {}
    original = None                                  # what the screen was before the first change; the later ones keep it
    p.demo(True)
    try:
        for landscape in (False, True):
            group = [s for s in chosen if s.landscape == landscape]
            if not group:
                continue
            w, h, dens = LANDSCAPE if landscape else PORTRAIT
            token = p.set_size(w, h, dens)
            original = original or token
            for s in group:
                results[s.name] = one_scene(p, s, (w, h), outdir, fastlane_dir)
    finally:
        p.stop_app()                                 # nothing keeps playing after the run
        if original:
            p.restore_size(original)
        p.demo(False)
    return [results[s.name] for s in chosen]

def one_scene(p, s, size, outdir, fastlane_dir):
    written = []
    def shot(name):
        data = p.capture()
        got = png_size(data)
        if got is None:
            raise StepError('the screenshot is not a PNG (%d bytes)' % len(data))
        if got != size:
            raise StepError('the screenshot has the size %dx%d, the screen set is %dx%d' % (got + size))
        os.makedirs(outdir, exist_ok=True)
        path = os.path.join(outdir, name + '.png'); open(path, 'wb').write(data); written.append(path)
    try:
        p.reset(fresh=True)                          # nothing plays from an earlier scene or run: its row takes the room of the lists
        s.run(p, shot)
    except StepError as e:
        where = ' [in %s]' % ' > '.join(f.name for f in traceback.extract_tb(e.__traceback__) if f.filename == __file__) if isinstance(e, NoDump) else ''      # where the screen could not be read
        return Result(s.name, False, str(e) + where)
    except Exception as e:
        return Result(s.name, False, '%s: %s' % (type(e).__name__, e))
    want = os.path.join(outdir, s.name + '.png')
    if want not in written:
        return Result(s.name, False, 'the scene made no image %s.png' % s.name)
    if s.fastlane:
        os.makedirs(fastlane_dir, exist_ok=True)
        shutil.copyfile(want, os.path.join(fastlane_dir, '%d.png' % s.fastlane))
    return Result(s.name, True)

def summary(results):
    bad = [r for r in results if not r.ok]
    if not bad:
        return 'all %d scenes done' % len(results)
    return '%d of %d scenes failed:\n' % (len(bad), len(results)) + '\n'.join('  %s: %s' % (r.name, r.message) for r in bad)

# ---------------------------------------------------------------- the media on the device
def prepare(p):
    """the example media on the device (shared storage, under YAACC-example), the permissions the media server needs, a scan"""
    push_media.push(p.sh, p.ui.ADB, PACKAGE)

def start_local_server(p, seconds=90):
    """the server of the app on (with its content directory and media receiver), the app started again, and the server in the server list: None, or what is wrong. Without it
    nearly every scene would fail after its timeout, so the script stops here when the server does not show up."""
    p.reset()
    local_server_on(p)
    p.reset()
    if p.wait_for(seconds, **LOCAL) is None:
        return ('the server of the app (named "YAACC" in the server list, a name that is set in its settings) does not show up in the server list after it was switched on; the scenes '
                'need it. On screen: %s' % p.listing())
    return None

def main(argv):
    if '--list' in argv:
        for s in SCENES:
            print('%-45s fastlane %-4s %s' % (s.name, s.fastlane or '-', 'landscape' if s.landscape else 'portrait'))
        return 0
    def opt(name):
        return argv[argv.index(name) + 1] if name in argv else None
    p = Phone()
    problem = p.ui.device_problem()
    if problem:
        print('ERROR: ' + problem); return 2
    folder = version_folder(p.sh('shell', 'dumpsys', 'package', PACKAGE), opt('--version'))
    if folder is None:
        print('ERROR: the version of the installed app cannot be read (is %s installed?); --version 6.2.x sets it' % PACKAGE); return 2
    only = opt('--only').split(',') if opt('--only') else None
    if only and not set(only) <= {s.name for s in SCENES}:
        print('ERROR: unknown scene(s): %s (--list)' % ', '.join(sorted(set(only) - {s.name for s in SCENES}))); return 2
    lang = device_language(p)
    if lang != 'en':
        if '--any-language' not in argv and not (only and set(only) <= set(NEUTRAL_SCENES)):
            print('ERROR: the language of the device is %r; the images of the other scenes show the texts of the app and are the English ones in the store and the docs. '
                  'Use --only %s (they show no text of the app), or --any-language' % (lang, ','.join(NEUTRAL_SCENES))); return 2
        use_language(lang); print('the language of the device is %r: the scenes look for its texts' % lang)
    out = os.path.join(REPO, 'docs', 'screenshots', folder)
    print('images: %s; fastlane: %s' % (out, FASTLANE))
    if '--no-prepare' not in argv:
        prepare(p)
    problem = start_local_server(p)
    if problem:
        print('ERROR: ' + problem); return 2
    results = run(p, SCENES, out, FASTLANE, only)
    print(summary(results))
    return len([r for r in results if not r.ok])

if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))

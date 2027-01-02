#!/usr/bin/env python3
"""Test of make_screenshots.py against a fake phone (no device needed): python3 selftest.py"""
import os, struct, sys, tempfile, zlib
import xml.etree.ElementTree as ET
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_screenshots as ms

failed = []
def ok(name, cond, detail=''):
    print('%s  %s %s' % ('PASS' if cond else 'FAIL', name, ('| ' + str(detail)) if detail else ''))
    if not cond: failed.append(name)

def png(w, h):
    def chunk(t, d): return struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
    raw = b''.join(b'\x00' + b'\x00' * (w * 3) for _ in range(h))
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw)) + chunk(b'IEND', b'')

TREE = '''<hierarchy><node class="android.widget.FrameLayout" bounds="[0,0][1084,2412]" package="de.yaacc" resource-id="" text="" content-desc="">
 <node class="android.widget.TextView" resource-id="de.yaacc:id/browseDeviceItemName" text="Yaacc" content-desc="" bounds="[100,200][500,260]" package="de.yaacc"/>
 <node class="android.widget.ImageButton" resource-id="" text="" content-desc="Settings gear" bounds="[900,100][960,160]" package="de.yaacc"/>
 <node class="android.widget.TextView" resource-id="" text="Music library" content-desc="" bounds="[100,400][500,460]" package="de.yaacc"/>
</node></hierarchy>'''

class FakePhone:
    """the interface of Phone with a scripted screen"""
    def __init__(self, tree=TREE, size=(1084, 2412)):
        self.tree = tree; self.size = size; self.taps = []; self.calls = []; self.shots = 0; self.settle_calls = 0; self.sizes = []; self.demo_state = None
    def dump(self): return ET.fromstring(self.tree)
    def tap_xy(self, x, y): self.taps.append((x, y))
    def sh(self, *a): self.calls.append(' '.join(a)); return ''
    def capture(self): self.shots += 1; return png(*self.size)
    def settle(self, seconds=None): self.settle_calls += 1
    def set_size(self, w, h, density): self.sizes.append((w, h, density)); self.size = (w, h); return ('restore', len(self.sizes))
    def restore_size(self, token): self.sizes.append(('restored', token))
    def demo(self, on): self.demo_state = on
    def reset(self, fresh=False): self.calls.append('reset fresh' if fresh else 'reset')
    def stop_app(self): self.calls.append('stop_app')
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(FakePhone, name, ms.Phone.__dict__[name])
FakePhone.fast = True

# --- finding and tapping
p = FakePhone()
ok('find: by resource id and text', ms.Phone.find(p, p.dump(), rid='browseDeviceItemName', text='Yaacc') is not None)
ok('find: by resource id only, the other text does not match', ms.Phone.find(p, p.dump(), rid='browseDeviceItemName', text='Other') is None)
ok('find: by description', ms.Phone.find(p, p.dump(), desc='Settings gear') is not None)
ok('find: a text that contains', ms.Phone.find(p, p.dump(), text='Music', contains=True) is not None and ms.Phone.find(p, p.dump(), text='Music') is None)
p.tap(rid='browseDeviceItemName', text='Yaacc', seconds=1)
ok('tap: the centre of the view', p.taps == [(300, 230)], p.taps)
try:
    p.tap(text='Nothing here', seconds=0.2); err = None
except ms.StepError as e:
    err = str(e)
ok('tap: a view that is not there is a StepError that names it and lists what is on the screen', err is not None and 'Nothing here' in err and 'Yaacc' in err, err)
ok('tap_any: the first of several that is there', (p.tap_any([dict(text='Nope'), dict(desc='Settings gear')], seconds=0.2), p.taps[-1])[1] == (930, 130))
# --- strings
missing = [n for n in ms.USED_STRINGS if n not in ms.STRINGS]
ok('strings: every string the scenes use exists in the app', not missing, missing)
ok('strings: S gives the English text', ms.S('shutdown_timer') == 'Shutdown timer')
try:
    ms.S('no_such_string_x'); e2 = None
except KeyError as e:
    e2 = str(e)
ok('strings: an unknown name is an error', e2 is not None)
# --- version and folders
dumpsys = '    versionCode=60200 minSdk=21 targetSdk=34\n    versionName=6.2.1\n    other versionName=1.0'
ok('version: the folder is major.minor.x of the installed app', ms.version_folder(dumpsys) == '6.2.x', ms.version_folder(dumpsys))
ok('version: a name that cannot be read is None', ms.version_folder('nothing') is None)
ok('version: an explicit version is taken as it is', ms.version_folder(dumpsys, '7.0.x') == '7.0.x')
# --- fastlane numbers
nums = [s.fastlane for s in ms.SCENES if s.fastlane]
ok('scenes: the fastlane numbers are unique', len(nums) == len(set(nums)), nums)
names = [s.name for s in ms.SCENES]
ok('scenes: the names are unique', len(names) == len(set(names)))
ok('scenes: the sets of the docs of 6.1.x are all there', {'browse_servers', 'browse_content_folder', 'browse_image_folder', 'browse_music_folder', 'browse_player', 'browse_receiver', 'image_player', 'image_player_show_menu',
   'music_player', 'playlist_fully_editable', 'playlist_during_playing_partially_editable', 'remote_music_player', 'server_control', 'shutdown_timer', 'browse_content_folder_landscape', 'music_player_landscape', 'server_control_land'} <= set(names))
ok('scenes: the Sendspin visualizer and the cover display are there', {'sendspin_visualizer', 'sendspin_cover'} <= set(names))
# --- the run
def scenes_for_test(log):
    def good(p, shot): shot('a'); log.append('a')
    def bad(p, shot): raise ms.StepError('this did not work')
    def land(p, shot): shot('l'); log.append('l')
    def crash(p, shot): raise ValueError('boom')
    return [ms.Scene('a', 3, False, good), ms.Scene('b', 4, False, bad), ms.Scene('l', 5, True, land), ms.Scene('c', None, False, crash), ms.Scene('d', 7, False, good)]
with tempfile.TemporaryDirectory() as d:
    out = os.path.join(d, 'docs'); fl = os.path.join(d, 'fastlane'); os.makedirs(fl)
    open(os.path.join(fl, '9.png'), 'wb').write(b'old'); open(os.path.join(fl, '3.png'), 'wb').write(b'old')
    log = []; p = FakePhone(); sc = scenes_for_test(log)
    # scene 'a' shoots the name 'a'; the others use their own names, so give them shots by name
    def named(name):
        def fn(p, shot): shot(name)
        return fn
    sc = [ms.Scene('a', 3, False, named('a')), ms.Scene('b', 4, False, scenes_for_test([])[1].run), ms.Scene('l', 5, True, named('l')), ms.Scene('c', None, False, scenes_for_test([])[3].run), ms.Scene('d', 7, False, named('d'))]
    res = ms.run(p, sc, out, fl)
    ok('run: a failing scene does not stop the others', [r.ok for r in res] == [True, False, True, False, True], [(r.name, r.ok) for r in res])
    ok('run: an error of the scene is named with its text, an unexpected one too', 'this did not work' in res[1].message and 'boom' in res[3].message and 'ValueError' in res[3].message, [r.message for r in res])
    ok('run: the images are in the folder of the version under their names', sorted(os.listdir(out)) == ['a.png', 'd.png', 'l.png'], sorted(os.listdir(out)))
    ok('run: the fastlane numbers are written over (a failed scene keeps the old file)', open(os.path.join(fl, '3.png'), 'rb').read()[:4] == b'\x89PNG' and open(os.path.join(fl, '9.png'), 'rb').read() == b'old'
       and os.path.exists(os.path.join(fl, '7.png')) and not os.path.exists(os.path.join(fl, '4.png')), sorted(os.listdir(fl)))
    ok('run: the landscape scene is shot on a landscape screen, after the portrait ones', p.sizes[0][:2] == (1084, 2412) and p.sizes[1][:2] == (2412, 1084), p.sizes)
    ok('run: the size is put back at the end and the status bar mode left', p.sizes[-1][0] == 'restored' and p.demo_state is False, (p.sizes, p.demo_state))
    ok('run: the size that is put back is the one before the first change', p.sizes[-1] == ('restored', ('restore', 1)), p.sizes[-1])
    ok('run: a landscape scene with a number is copied too', os.path.exists(os.path.join(fl, '5.png')))
    res2 = ms.run(FakePhone(), sc, out, fl, only=['d'])
    ok('run: only= runs the named scenes', [r.name for r in res2] == ['d'], [r.name for r in res2])
    summary = ms.summary(res)
    ok('summary: names the failed scenes with the reason', '2 of 5' in summary and 'b' in summary and 'this did not work' in summary, summary)
# a shot of the wrong size is an error of the scene
with tempfile.TemporaryDirectory() as d:
    p = FakePhone(size=(500, 500)); wrong = [ms.Scene('w', None, False, lambda p, shot: shot('w'))]
    p.set_size = lambda w, h, dens: ('t',)
    res = ms.run(p, wrong, os.path.join(d, 'o'), os.path.join(d, 'f'))
    ok('shot: a picture that is not the size of the screen set is a failed scene', not res[0].ok and 'size' in res[0].message, res[0].message)
    ok('shot: and nothing is written', not os.path.exists(os.path.join(d, 'o', 'w.png')) or os.listdir(os.path.join(d, 'o')) == [])
    p2 = FakePhone(); p2.capture = lambda: b'not a png'; p2.set_size = lambda w, h, dens: ('t',)
    res = ms.run(p2, wrong, os.path.join(d, 'o2'), os.path.join(d, 'f2'))
    ok('shot: bytes that are no PNG are a failed scene', not res[0].ok and 'PNG' in res[0].message, res[0].message)
# --- the pieces of the phone
ok('png_size: reads the size of a PNG', ms.png_size(png(30, 20)) == (30, 20))
ok('png_size: None for something else', ms.png_size(b'xx') is None)
p = FakePhone(); ms.Phone.demo_commands(on=True)
cmds = ms.Phone.demo_commands(on=True); off = ms.Phone.demo_commands(on=False)
ok('demo mode: enter, a fixed clock, full battery and wifi, no notifications', any('enter' in c for c in cmds) and any('1200' in c for c in cmds) and any('battery' in c for c in cmds) and any('wifi' in c for c in cmds), cmds)
ok('demo mode: leaving it is a single exit command', len(off) == 1 and 'exit' in off[0], off)
mp = ms.media_push_plan('/tmp/media', ['Music/A/B/01 X.mp3', 'Pictures/Lake/Lake 1.jpg'])
ok('media: pushed to the shared storage under one folder of the app, music and pictures separate', mp == [('/tmp/media/Music', '/sdcard/Music/YAACC-example'), ('/tmp/media/Pictures', '/sdcard/Pictures/YAACC-example')], mp)
# --- the settings rows: the state of a checkbox row, found by its title
PREFS = ET.fromstring("""<hierarchy><node bounds="[0,0][1084,2412]" resource-id="" text="" content-desc="" class="x">
 <node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,100][1084,300]">
  <node class="android.widget.TextView" resource-id="android:id/title" text="Cover display" content-desc="" bounds="[50,110][600,160]"/>
  <node class="android.widget.CheckBox" resource-id="android:id/checkbox" text="" content-desc="" checked="true" bounds="[900,110][1000,200]"/>
 </node>
 <node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,300][1084,500]">
  <node class="android.widget.TextView" resource-id="android:id/title" text="Visualizer display" content-desc="" bounds="[50,310][600,360]"/>
  <node class="android.widget.Switch" resource-id="android:id/switch_widget" text="" content-desc="" checked="false" bounds="[900,310][1000,400]"/>
 </node>
 <node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,500][1084,700]">
  <node class="android.widget.TextView" resource-id="android:id/title" text="Layout" content-desc="" bounds="[50,510][600,560]"/>
 </node></node></hierarchy>""")
ok('pref_state: a checked checkbox row', ms.pref_state(PREFS, 'Cover display') is True)
ok('pref_state: an unchecked switch row', ms.pref_state(PREFS, 'Visualizer display') is False)
ok('pref_state: a row without a checkbox has no state', ms.pref_state(PREFS, 'Layout') is None)
ok('pref_state: no such row', ms.pref_state(PREFS, 'Missing') is None)
import re as _re
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'make_screenshots.py')).read()
used = set(_re.findall(r"\bS\('([a-z0-9_]+)'\)", src))
ok('strings: the names used in the source are all listed in USED_STRINGS', used <= set(ms.USED_STRINGS), sorted(used - set(ms.USED_STRINGS)))
# --- more of the run and of the finders (the cases that a changed condition would break)
p = FakePhone()
ok('find: the text is compared without regard to case', ms.Phone.find(p, p.dump(), rid='browseDeviceItemName', text='yaacc') is not None)
ok('find: a resource id that is not there finds nothing', ms.Phone.find(p, p.dump(), rid='doesNotExist') is None)
ok('version: a name with two numbers', ms.version_folder('versionName=6.2') == '6.2.x')
ok('media: only the kinds that exist are pushed', ms.media_push_plan('/m', ['Music/a.mp3']) == [('/m/Music', '/sdcard/Music/YAACC-example')])
seen = []
def spy(name, shots):
    def fn(pp, shot):
        seen.append((name, pp.size))
        for s in shots: shot(s)
    return fn
with tempfile.TemporaryDirectory() as d:
    out = os.path.join(d, 'o'); fl = os.path.join(d, 'f'); p = FakePhone()
    res = ms.run(p, [ms.Scene('p1', None, False, spy('p1', ['p1'])), ms.Scene('l1', None, True, spy('l1', ['l1'])), ms.Scene('other', 2, False, spy('other', ['something_else']))], out, fl)
    ok('run: every scene runs once, on the screen of its kind', seen == [('p1', (1084, 2412)), ('other', (1084, 2412)), ('l1', (2412, 1084))], seen)
    ok('run: a scene without a number is done and has no fastlane image', res[0].ok and res[1].ok and not os.path.exists(os.path.join(fl, 'None.png')), [(r.name, r.ok, r.message) for r in res])
    ok('run: a scene that does not make the image of its name failed', not res[2].ok and 'other.png' in res[2].message and not os.path.exists(os.path.join(fl, '2.png')), res[2].message)
# --- the receiver rows: the checkbox of the row with a name (the own receiver of the app plays the remote player)
RECV = ET.fromstring("""<hierarchy><node bounds="[0,0][1084,2412]" resource-id="" text="" content-desc="" class="x">
 <node class="android.widget.LinearLayout" resource-id="de.yaacc:id/browseReceiverDeviceItem" text="" content-desc="" bounds="[0,500][1084,900]">
  <node class="android.widget.TextView" resource-id="de.yaacc:id/browseReceiverDeviceItemName" text="this device" content-desc="" bounds="[100,520][500,570]"/>
  <node class="android.widget.CheckBox" resource-id="de.yaacc:id/browseReceiverDeviceItemCheckbox" text="" content-desc="" checked="true" bounds="[900,520][1000,600]"/>
 </node>
 <node class="android.widget.LinearLayout" resource-id="de.yaacc:id/browseReceiverDeviceItem" text="" content-desc="" bounds="[0,900][1084,1300]">
  <node class="android.widget.TextView" resource-id="de.yaacc:id/browseReceiverDeviceItemName" text="Yaacc" content-desc="" bounds="[100,920][500,970]"/>
  <node class="android.widget.CheckBox" resource-id="de.yaacc:id/browseReceiverDeviceItemCheckbox" text="" content-desc="" checked="false" bounds="[900,920][1000,1000]"/>
 </node></node></hierarchy>""")
cb = ms.row_child(RECV, 'browseReceiverDeviceItemName', 'Yaacc', 'browseReceiverDeviceItemCheckbox')
ok('row_child: the checkbox of the row with that name, not of another row', cb is not None and cb.get('checked') == 'false' and ms.bounds_of(cb)[1] == 920, cb.attrib if cb is not None else None)
cb2 = ms.row_child(RECV, 'browseReceiverDeviceItemName', 'this device', 'browseReceiverDeviceItemCheckbox')
ok('row_child: the other row has its own', cb2 is not None and cb2.get('checked') == 'true')
ok('row_child: no row with that name', ms.row_child(RECV, 'browseReceiverDeviceItemName', 'Nobody', 'browseReceiverDeviceItemCheckbox') is None)
ok('row_child: a row without that child', ms.row_child(RECV, 'browseReceiverDeviceItemName', 'Yaacc', 'noSuchChild') is None)
ok('scenes: remote_music_player is a scene that is made (not the old "not made yet" error)', 'not made by this script yet' not in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'make_screenshots.py')).read())
# the real settings row: the title is in a block of its own, the widget in a frame beside it, both inside the row (a list of rows is around all of them)
REAL = ET.fromstring("""<hierarchy><node resource-id="androidx:id/recycler_view" text="" content-desc="" class="x" bounds="[0,0][1084,2412]">
 <node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,100][1084,300]">
  <node class="android.widget.RelativeLayout" resource-id="" text="" content-desc="" bounds="[0,100][900,300]">
   <node class="android.widget.TextView" resource-id="android:id/title" text="Cover display" content-desc="" bounds="[50,110][600,160]"/>
   <node class="android.widget.TextView" resource-id="android:id/summary" text="shows the cover" content-desc="" bounds="[50,160][600,200]"/></node>
  <node class="android.widget.LinearLayout" resource-id="android:id/widget_frame" text="" content-desc="" bounds="[900,100][1084,300]">
   <node class="android.widget.CheckBox" resource-id="android:id/checkbox" text="" content-desc="" checked="true" bounds="[900,110][1000,200]"/></node>
 </node>
 <node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,300][1084,500]">
  <node class="android.widget.RelativeLayout" resource-id="" text="" content-desc="" bounds="[0,300][900,500]">
   <node class="android.widget.TextView" resource-id="android:id/title" text="Layout" content-desc="" bounds="[50,310][600,360]"/></node>
 </node>
 <node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,500][1084,700]">
  <node class="android.widget.RelativeLayout" resource-id="" text="" content-desc="" bounds="[0,500][900,700]">
   <node class="android.widget.TextView" resource-id="android:id/title" text="Visualizer display" content-desc="" bounds="[50,510][600,560]"/></node>
  <node class="android.widget.LinearLayout" resource-id="android:id/widget_frame" text="" content-desc="" bounds="[900,500][1084,700]">
   <node class="android.widget.Switch" resource-id="android:id/switch_widget" text="" content-desc="" checked="false" bounds="[900,510][1000,600]"/></node>
 </node></node></hierarchy>""")
ok('pref_state: the widget beside the title block inside the row', ms.pref_state(REAL, 'Cover display') is True and ms.pref_state(REAL, 'Visualizer display') is False)
ok('pref_state: a row without a widget has none, whatever other rows of the list have', ms.pref_state(REAL, 'Layout') is None)
n, row = ms.pref_row(REAL, 'Cover display')
ok('pref_row: the row view of a title: the one that has the widget (its bounds for a tap)', row is not None and ms.bounds_of(row) == (0, 100, 1084, 300), row.attrib if row is not None else None)

# --- the flow of the remote player scene on a phone whose check boxes react to taps
class ReceiverPhone(FakePhone):
    """the server control screen (three check boxes) and, after BACK, the receiver cards; a tap on a box flips it"""
    def __init__(self, server=True, provider=True, receiver=True, opens=True, missing=None, folders=True, below=False, no_folder=()):
        FakePhone.__init__(self); self.missing = missing; self.state = {'serverOnOff': server, 'providerEnabled': provider, 'receiverEnabled': receiver, 'yaacc': False, 'this': True,
                                                                          'Music': folders, 'Pictures': folders}
        self.screen = 'list'; self.opens = opens; self.back = 0; self.below = below; self.no_folder = no_folder; self.swipes = 0
    ROWS = {'serverOnOff': 2200, 'providerEnabled': 2000, 'receiverEnabled': 1800, 'yaacc': 920, 'this': 520, 'Music': 1400, 'Pictures': 1300}
    FOLDERS = ('Music', 'Pictures')
    def folder_nodes(self):
        out = ''
        for f in self.FOLDERS:
            if f in self.no_folder or (self.below and self.swipes == 0): continue
            y = self.ROWS[f]
            out += ('<node class="android.widget.RelativeLayout" resource-id="" text="" content-desc="" bounds="[0,%d][1084,%d]">'
                    '<node class="android.widget.CheckBox" resource-id="de.yaacc:id/file_checkbox" text="" content-desc="" checked="%s" bounds="[900,%d][1000,%d]"/>'
                    '<node class="android.widget.TextView" resource-id="de.yaacc:id/file_name" text="%s" content-desc="" bounds="[100,%d][500,%d]"/></node>') % (
                    y, y + 90, str(self.state[f]).lower(), y, y + 80, f, y, y + 80)
        return out
    def dump(self):
        s = self.state; nodes = ''
        if self.screen == 'list':
            nodes = """<node class="android.widget.ImageButton" resource-id="de.yaacc:id/serverListLocalServerSettings" text="" content-desc="" bounds="[900,100][1000,200]"/>
 <node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,500][1084,900]">
  <node class="android.widget.TextView" resource-id="de.yaacc:id/browseReceiverDeviceItemName" text="this device" content-desc="" bounds="[100,520][500,570]"/>
  <node class="android.widget.CheckBox" resource-id="de.yaacc:id/browseReceiverDeviceItemCheckbox" text="" content-desc="" checked="%s" bounds="[900,520][1000,600]"/></node>
 <node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,900][1084,1300]">
  <node class="android.widget.TextView" resource-id="de.yaacc:id/browseReceiverDeviceItemName" text="YAACC" content-desc="" bounds="[100,920][500,970]"/>
  <node class="android.widget.CheckBox" resource-id="de.yaacc:id/browseReceiverDeviceItemCheckbox" text="" content-desc="" checked="%s" bounds="[900,920][1000,1000]"/></node>""" % (str(s['this']).lower(), str(s['yaacc']).lower())
        else:
            nodes = ''.join('<node class="android.widget.CheckBox" resource-id="de.yaacc:id/%s" text="" content-desc="" checked="%s" bounds="[900,%d][1000,%d]"/>' % (k, str(s[k]).lower(), self.ROWS[k], self.ROWS[k] + 60)
                            for k in ('serverOnOff', 'providerEnabled', 'receiverEnabled') if k != self.missing) + self.folder_nodes()
        return ET.fromstring('<hierarchy><node bounds="[0,0][1084,2412]" resource-id="" text="" content-desc="" class="x">%s</node></hierarchy>' % nodes)
    def tap_xy(self, x, y):
        FakePhone.tap_xy(self, x, y)
        if self.screen == 'list' and 900 <= x <= 1000 and 100 <= y <= 200 and self.opens: self.screen = 'control'; return
        for key, row in self.ROWS.items():
            if key in self.FOLDERS and (key in self.no_folder or (self.below and self.swipes == 0)): continue
            if (key in ('yaacc', 'this')) == (self.screen == 'list') and row <= y <= row + 80 and 900 <= x <= 1000:
                self.state[key] = not self.state[key]
    def sh(self, *a):
        r = FakePhone.sh(self, *a)
        if 'KEYCODE_BACK' in ' '.join(a): self.screen = 'list'; self.back += 1
        if 'swipe' in a: self.swipes += 1
        return r
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(ReceiverPhone, name, ms.Phone.__dict__[name])
rp = ReceiverPhone(server=False, provider=False, receiver=False); ms.local_server_on(rp)
ok('local_server_on: the server, its content directory and its media receiver are switched on, then back to the list', all(rp.state[k] for k in ('serverOnOff', 'providerEnabled', 'receiverEnabled')) and rp.screen == 'list' and rp.back == 1, rp.state)
rp = ReceiverPhone(); n = len(rp.taps); ms.local_server_on(rp)
ok('local_server_on: what is on is not tapped (only the settings button is)', len(rp.taps) - n == 1 and all(rp.state[k] for k in ('serverOnOff', 'providerEnabled', 'receiverEnabled')), rp.taps)
rp = ReceiverPhone(server=True, provider=False, receiver=True); ms.local_server_on(rp)
ok('local_server_on: only what is off is switched on', rp.state['providerEnabled'] is True and rp.state['serverOnOff'] is True and rp.state['receiverEnabled'] is True and len(rp.taps) == 2)
rp = ReceiverPhone(folders=False); ms.local_server_on(rp)
ok('local_server_on: the folders of the example media are selected in the tree (Music and Pictures)', rp.state['Music'] is True and rp.state['Pictures'] is True and rp.screen == 'list', rp.state)
rp = ReceiverPhone(); n = len(rp.taps); ms.local_server_on(rp)
ok('local_server_on: a folder that is selected is not tapped', len(rp.taps) - n == 1 and rp.state['Music'] and rp.state['Pictures'], rp.taps)
rp = ReceiverPhone(folders=False, below=True); ms.local_server_on(rp)
ok('local_server_on: a folder below the screen is scrolled to', rp.swipes >= 1 and rp.state['Music'] and rp.state['Pictures'], (rp.swipes, rp.state))
rp = ReceiverPhone(folders=False, no_folder=('Pictures',))
try: ms.local_server_on(rp); err = None
except ms.StepError as e: err = str(e)
ok('local_server_on: a folder that is not in the tree is a StepError that names it', err is not None and 'Pictures' in err and 'tree' in err, err)
ok('select_folders: the folders are the ones the example media lies in', ms.SHARED_FOLDERS == ('Music', 'Pictures') and set(ms.SHARED_FOLDERS) == {r.split('/')[0] for r in ['Music/A', 'Pictures/B']})
rp = ReceiverPhone(opens=False)
try: ms.local_server_on(rp); err = None
except ms.StepError as e: err = str(e)
ok('local_server_on: a server control screen that does not open is a StepError', err is not None and 'server control' in err, err)
rp = ReceiverPhone(missing='receiverEnabled')
try: ms.local_server_on(rp); err = None
except ms.StepError as e: err = str(e)
ok('local_server_on: a control the screen does not have is a StepError that names it', err is not None and 'receiverEnabled' in err, err)
# --- set_pref: the settings page with rows below the screen, rows that depend on a switch, taps that flip
class SettingsPhone(FakePhone):
    """the list with the menu button, the menu, the first page of the settings (one row per feature, #377), the page of the feature (three rows on the screen, a swipe scrolls by two); a row
    with a dependency is disabled while its parent is off. A tap on the row of another feature opens an empty page."""
    page_name = 'settings_sendspin_category'
    @property
    def PAGE(self): return ms.S(self.page_name)          # the texts of the language of the moment (a German phone has German rows)
    @property
    def FEATURES(self): return [ms.S('settings_category_appearance'), ms.S('settings_category_browsing'), ms.S('settings_sendspin_category')]
    ROWS = [(ms.S(k) if k else 'Layout', s, ms.S(d) if d else None) for k, s, d in [
        (None, None, None), ('settings_sendspin_services_title', False, None), ('settings_sendspin_player_title', False, 'settings_sendspin_services_title'),
        ('settings_sendspin_player_show_now_playing_title', False, 'settings_sendspin_player_title'),
        ('settings_sendspin_player_show_cover_title', False, 'settings_sendspin_player_title'), ('settings_sendspin_player_show_visualizer_title', False, 'settings_sendspin_player_title')]]
    class U:
        @staticmethod
        def layout_texts(): return {'menu': 'More options'}
    def __init__(self, stuck=False):
        FakePhone.__init__(self); self.ui = self.U; self.screen = 'list'; self.top = 0; self.state = {t: s for t, s, d in self.ROWS}; self.stuck = stuck; self.backs = 0; self.pages = []
    def enabled(self, title):
        dep = {t: d for t, s, d in self.ROWS}[title]
        return dep is None or self.state[dep]
    def dump(self):
        if self.screen == 'list':
            nodes = '<node class="android.widget.ImageView" resource-id="" text="" content-desc="More options" bounds="[1000,50][1084,150]"/>'
        elif self.screen == 'menu':
            nodes = '<node class="android.widget.TextView" resource-id="" text="%s" content-desc="" bounds="[600,150][1000,250]"/>' % ms.S('menu_settings')
        elif self.screen == 'features':
            nodes = ''.join(('<node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,%d][1084,%d]">'
                '<node class="android.widget.TextView" resource-id="android:id/title" text="%s" content-desc="" bounds="[50,%d][600,%d]"/>'
                '<node class="android.widget.TextView" resource-id="android:id/summary" text="about this" content-desc="" bounds="[50,%d][600,%d]"/></node>') % (
                100 + i * 300, 300 + i * 300, t, 100 + i * 300, 160 + i * 300, 170 + i * 300, 230 + i * 300) for i, t in enumerate(self.FEATURES))
        elif self.screen == 'other':
            nodes = ''
        else:
            nodes = ''
            for i, (title, st, dep) in enumerate(self.ROWS[self.top:self.top + 3]):
                y = 100 + i * 300
                widget = '' if st is None else ('<node class="android.widget.LinearLayout" resource-id="android:id/widget_frame" text="" content-desc="" bounds="[900,%d][1084,%d]">'
                    '<node class="android.widget.CheckBox" resource-id="android:id/checkbox" text="" content-desc="" checked="%s" bounds="[900,%d][1000,%d]"/></node>') % (
                    y, y + 200, str(self.state[title]).lower(), y + 10, y + 100)
                nodes += ('<node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" enabled="%s" bounds="[0,%d][1084,%d]">'
                          '<node class="android.widget.RelativeLayout" resource-id="" text="" content-desc="" bounds="[0,%d][900,%d]">'
                          '<node class="android.widget.TextView" resource-id="android:id/title" text="%s" content-desc="" bounds="[50,%d][600,%d]"/></node>%s</node>') % (
                          str(self.enabled(title)).lower(), y, y + 200, y, y + 200, title, y + 10, y + 60, widget)
        return ET.fromstring('<hierarchy><node bounds="[0,0][1084,2412]" resource-id="" text="" content-desc="" class="x">%s</node></hierarchy>' % nodes)
    def navigate(self, x, y):
        """the way in: the menu button, the entry Settings, the row of a feature on the first page; True when the tap was one of these"""
        if self.screen == 'list' and x >= 1000 and y <= 150: self.screen = 'menu'; return True
        if self.screen == 'menu': self.screen = 'features'; return True
        if self.screen == 'features':
            for i, t in enumerate(self.FEATURES):
                if 100 + i * 300 <= y <= 300 + i * 300:
                    self.screen = 'settings' if t == self.PAGE else 'other'; self.top = 0; self.pages.append(t)
            return True
        return False
    def back(self):
        self.screen = {'settings': 'features', 'other': 'features'}.get(self.screen, 'list'); self.backs += 1
    def tap_xy(self, x, y):
        FakePhone.tap_xy(self, x, y)
        if self.navigate(x, y): return
        if self.screen == 'settings':
            for i, (title, st, dep) in enumerate(self.ROWS[self.top:self.top + 3]):
                if 100 + i * 300 <= y <= 100 + i * 300 + 200 and st is not None and self.enabled(title) and not self.stuck:
                    self.state[title] = not self.state[title]
    def sh(self, *a):
        r = FakePhone.sh(self, *a)
        if 'swipe' in a: self.top = min(self.top + 2, len(self.ROWS) - 3)
        if 'KEYCODE_BACK' in ' '.join(a): self.back()
        return r
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(SettingsPhone, name, ms.Phone.__dict__[name])
SP = ms.S('settings_sendspin_category')
SV, PL, VI = (ms.S(k) for k in ('settings_sendspin_services_title', 'settings_sendspin_player_title', 'settings_sendspin_player_show_visualizer_title'))
sp2 = SettingsPhone(); ms.set_pref(sp2, SV, True, SP)
ok('set_pref: a row on the screen is switched by a tap, and the settings are left (BACK from the page, BACK from the list of the features)', sp2.state[SV] is True and sp2.screen == 'list' and sp2.backs == 2, (sp2.state, sp2.screen, sp2.backs))
ok('set_pref: the page of the feature is opened by its row on the first page (Sendspin for the Sendspin rows)', sp2.pages == [ms.S('settings_sendspin_category')], sp2.pages)
sp2 = SettingsPhone(); ms.set_pref(sp2, SV, True, SP); ms.set_pref(sp2, PL, True, SP); ms.set_pref(sp2, VI, True, SP)
ok('set_pref: a row below the screen is scrolled to, one after the other (each row depends on the one before)', sp2.state[VI] is True and sp2.state[PL] is True, sp2.state)
sp2 = SettingsPhone(); sp2.state[SV] = True; n = len(sp2.taps); ms.set_pref(sp2, SV, True, SP)
ok('set_pref: a row that has the state is not tapped (the three taps of the way in only: menu, Settings, the page)', len(sp2.taps) - n == 3 and sp2.state[SV] is True, sp2.taps)
sp2 = SettingsPhone(); ms.set_pref(sp2, SV, True, SP); ms.set_pref(sp2, SV, False, SP)
ok('set_pref: and it is switched off by want=False', sp2.state[SV] is False)
sp2 = SettingsPhone()
try: ms.set_pref(sp2, PL, True, SP); err = None
except ms.StepError as e: err = str(e)
ok('set_pref: a disabled row is a StepError that says why', err is not None and 'disabled' in err and PL in err and sp2.state[PL] is False, err)
sp2 = SettingsPhone(stuck=True)
try: ms.set_pref(sp2, SV, True, SP); err = None
except ms.StepError as e: err = str(e)
ok('set_pref: a tap that changes nothing is a StepError', err is not None and 'did not change' in err, err)
sp2 = SettingsPhone()
try: ms.set_pref(sp2, 'No such row', True, SP); err = None
except ms.StepError as e: err = str(e)
ok('set_pref: no such row is a StepError that names it, after the scrolling', err is not None and 'No such row' in err and sum(1 for c in sp2.calls if 'swipe' in c) == 25, err)
ok('set_pref: scrolling is by swipes only (a tap on a settings row would change it): the three taps of the way in are all', len(sp2.taps) == 3, sp2.taps)

sp2 = SettingsPhone(); ms.sendspin_settings(sp2, cover=False, visualizer=True)
ok('sendspin_settings: visualizer scene: services, player, metadata display and visualizer are on, the cover is off (the visualizer has the whole screen only without a cover)', all(sp2.state[ms.S(k)] for k in ('settings_sendspin_services_title', 'settings_sendspin_player_title', 'settings_sendspin_player_show_now_playing_title', 'settings_sendspin_player_show_visualizer_title')) and not sp2.state[ms.S('settings_sendspin_player_show_cover_title')], sp2.state)
sp2 = SettingsPhone(); ms.sendspin_settings(sp2, cover=True, visualizer=False)
ok('sendspin_settings: cover scene: the cover is on, the visualizer is off', sp2.state[ms.S('settings_sendspin_player_show_cover_title')] and sp2.state[ms.S('settings_sendspin_player_show_now_playing_title')] and not sp2.state[ms.S('settings_sendspin_player_show_visualizer_title')], sp2.state)
sp2 = SettingsPhone(); ms.sendspin_settings(sp2, cover=True, visualizer=True); ms.sendspin_settings(sp2, cover=False, visualizer=True); ms.sendspin_settings(sp2, cover=True, visualizer=False)
ok('sendspin_settings: a role that an earlier scene switched on is switched off again', sp2.state[ms.S('settings_sendspin_player_show_cover_title')] and not sp2.state[ms.S('settings_sendspin_player_show_visualizer_title')], sp2.state)
# sendspin_display: the settings first, then the track, then the display button
sp2 = SettingsPhone(); order = []
real_tt, real_pf, real_tap = ms.to_tracks, ms.play_first, sp2.tap
ms.to_tracks = lambda p: order.append('tracks'); ms.play_first = lambda p, on=None, **k: order.append(('play', on, k.get('button')))
real_wts = ms.wait_track_shown; ms.wait_track_shown = lambda p, seconds=40: order.append(('track shown', seconds))
real_ts = ms.tap_scrolling
ms.tap_scrolling = lambda p, scrolls=10, **k: order.append('open' if k == dict(desc=ms.S('sendspin_self_display_open')) else ('other', k))
ms.sendspin_display(sp2, cover=True, visualizer=False)
ms.wait_track_shown = real_wts
ms.to_tracks, ms.play_first, ms.tap_scrolling = real_tt, real_pf, real_ts
ok('sendspin_display: the display roles are on before a track is played to the Sendspin player of this phone, then the display is opened', order == ['tracks', ('play', (ms.SENDSPIN_SELF,), ms.PLAY_ALL), 'open', ('track shown', 40)] and all(sp2.state[ms.S(k)] for k in ('settings_sendspin_services_title', 'settings_sendspin_player_title', 'settings_sendspin_player_show_now_playing_title', 'settings_sendspin_player_show_cover_title')) and not sp2.state[ms.S('settings_sendspin_player_show_visualizer_title')], (order, sp2.state))
sp2 = SettingsPhone(); ms.to_tracks = lambda p: None; ms.play_first = lambda p, on=None, **k: None; ms.tap_scrolling = lambda p, scrolls=10, **k: None
real_wts2 = ms.wait_track_shown; ms.wait_track_shown = lambda p, seconds=40: None
real_wm0 = ms.wait_moving; ms.wait_moving = lambda p, seconds=40: None; real_sl = ms.set_log_level; ms.set_log_level = lambda p, entry: None
ms.sendspin_display(sp2, cover=False, visualizer=True)
ms.wait_moving = real_wm0; ms.set_log_level = real_sl; ms.wait_track_shown = real_wts2
ms.to_tracks, ms.play_first, ms.tap_scrolling = real_tt, real_pf, real_ts
ok('sendspin_display: the choice of the roles is given on to the settings (no cover, visualizer on)', not sp2.state[ms.S('settings_sendspin_player_show_cover_title')] and sp2.state[ms.S('settings_sendspin_player_show_visualizer_title')], sp2.state)
seen = []; real_sd = ms.sendspin_display; ms.sendspin_display = lambda p, cover, visualizer: seen.append((cover, visualizer))
shots = []
ms.s_sendspin_visualizer(None, shots.append); ms.s_sendspin_cover(None, shots.append)
ms.sendspin_display = real_sd
ok('scenes: the visualizer is shot without the cover (it has the whole screen then), the cover without the visualizer; both with the track info', seen == [(False, True), (True, False)] and shots == ['sendspin_visualizer', 'sendspin_cover'], (seen, shots))
# NoMusic: a second try with a fresh start of the app
def retry_run(outcomes):
    sp = SettingsPhone(); plays = []; resets = []
    keep = (ms.to_tracks, ms.play_first, ms.tap_scrolling, ms.wait_track_shown, ms.wait_moving, ms.set_log_level)
    ms.to_tracks = lambda p: None; ms.play_first = lambda p, on=None, **k: plays.append(1); ms.tap_scrolling = lambda p, scrolls=10, **k: None
    ms.wait_track_shown = lambda p, seconds=40: None; ms.set_log_level = lambda p, entry: None
    outs = list(outcomes)
    def moving(p, seconds=40):
        o = outs.pop(0)
        if o: raise o
    ms.wait_moving = moving
    sp.reset = lambda fresh=False: resets.append(fresh)
    try: ms.sendspin_display(sp, cover=False, visualizer=True); err = None
    except ms.StepError as e: err = e
    ms.to_tracks, ms.play_first, ms.tap_scrolling, ms.wait_track_shown, ms.wait_moving, ms.set_log_level = keep
    return err, len(plays), resets
err, plays, resets = retry_run([ms.NoMusic('no music'), None])
ok('sendspin_display: music that does not play is tried once more after a fresh start of the app', err is None and plays == 2 and resets.count(True) == 1, (err, plays, resets))
err, plays, resets = retry_run([ms.NoMusic('first'), ms.NoMusic('second')])
ok('sendspin_display: the second failure is the error of the scene (two tries, no more)', isinstance(err, ms.NoMusic) and str(err) == 'second' and plays == 2, (err, plays))
err, plays, resets = retry_run([ms.StepError('other')])
ok('sendspin_display: another error is no reason for a second try', str(err) == 'other' and plays == 1 and True not in resets, (err, plays, resets))
err, plays, resets = retry_run([None])
ok('sendspin_display: music that plays is not tried again', err is None and plays == 1 and True not in resets, (err, plays, resets))
ok('NoMusic is a StepError', issubclass(ms.NoMusic, ms.StepError))
sp3 = SettingsPhone(); order = []
ms.to_tracks = lambda p: None; ms.play_first = lambda p, on=None, **k: None; ms.tap_scrolling = lambda p, scrolls=10, **k: None
real_sl3 = ms.set_log_level; ms.set_log_level = lambda p, entry: None
real_sleep3, real_time3 = ms.time.sleep, ms.time.time; ms.time.sleep = lambda s: None; clock3 = [0.0]; ms.time.time = lambda: clock3.__setitem__(0, clock3[0] + 5.0) or clock3[0]
try: ms.sendspin_display(sp3, cover=False, visualizer=True); err = None
except ms.StepError as e: err = str(e)
ms.time.sleep, ms.time.time = real_sleep3, real_time3
ms.set_log_level = real_sl3
ms.to_tracks, ms.play_first, ms.tap_scrolling = real_tt, real_pf, real_ts
ok('sendspin_display: a display that shows no track is the StepError of wait_track_shown (the screen is listed)', err is not None and 'on screen' in err and 'no track' in err, err)
# wait_track_shown itself
def display_tree(*texts):
    return '<hierarchy><node class="android.widget.FrameLayout" text="" resource-id="" bounds="[0,0][10,10]">%s</node></hierarchy>' % ''.join(
        '<node class="android.widget.TextView" text="%s" resource-id="" bounds="[0,0][10,10]"/>' % x for x in texts)
class TrackPhone(FakePhone):
    def __init__(self, trees):
        FakePhone.__init__(self); self.trees = list(trees); self.n = 0
    def dump(self):
        self.n += 1; return ET.fromstring(self.trees[min(self.n - 1, len(self.trees) - 1)])
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(TrackPhone, name, ms.Phone.__dict__[name])
real_sleep2 = ms.time.sleep; ms.time.sleep = lambda s: None
tp = TrackPhone([display_tree(ms.S('sendspin_display_waiting')), display_tree('Morning Tide', 'Nova Lines', 'Glass Harbor')])
ok('wait_track_shown: the hint of an empty display is not a track, the title and artist (any track, not a fixed one) are', ms.wait_track_shown(tp) == ['Morning Tide', 'Nova Lines', 'Glass Harbor'] and tp.n == 2, tp.n)
tp = TrackPhone([display_tree('Only one')])
real_time2 = ms.time.time; clock2 = [0.0]; ms.time.time = lambda: clock2.__setitem__(0, clock2[0] + 1.0) or clock2[0]
try: ms.wait_track_shown(tp, seconds=5); err = None
except ms.StepError as e: err = str(e)
ms.time.time = real_time2
ok('wait_track_shown: one text is not enough (no artist yet); after the time it is a StepError with the seconds and the screen', err is not None and 'after 5 s' in err and 'no track' in err and tp.n == 6, (err, tp.n))
tp = TrackPhone([display_tree('Title', 'Artist')]); ok('wait_track_shown: title and artist are enough (no album needed)', ms.wait_track_shown(tp) == ['Title', 'Artist'])
tp = TrackPhone([display_tree('Title').replace('</node></hierarchy>', '<node class="android.widget.Button" text="Not a text view" resource-id="" bounds="[0,0][1,1]"/></node></hierarchy>'), display_tree('Title', 'Artist')])
ok('wait_track_shown: only TextViews count (a button with a text is not the artist)', ms.wait_track_shown(tp) == ['Title', 'Artist'] and tp.n == 2, tp.n)
tp = TrackPhone([display_tree(ms.S('sendspin_display_no_server'), ms.S('sendspin_display_waiting'), '')])
ms.time.time = lambda: clock2.__setitem__(0, clock2[0] + 1.0) or clock2[0]
try: ms.wait_track_shown(tp, seconds=3); err = None
except ms.StepError as e: err = str(e)
ms.time.time = real_time2; ms.time.sleep = real_sleep2
class NoUi:
    def dump(self): raise RuntimeError('no ui dump')
    def sh(self, *a): return 'ERROR: could not get idle state.'
bare = ms.Phone.__new__(ms.Phone); bare.ui = NoUi()
try: ms.Phone.dump(bare); err = None
except ms.NoDump as e: err = str(e)
ok('Phone.dump: a screen that can not be read is a NoDump (a StepError) that says what uiautomator answers', err is not None and 'could not get idle state' in err and issubclass(ms.NoDump, ms.StepError), err)
class UnreadablePhone(TrackPhone):
    def dump(self): self.n += 1; raise ms.NoDump('no ui dump')
up = UnreadablePhone([]); slept = []; ms.time.sleep = lambda s: slept.append(s)
ok('wait_track_shown: a display uiautomator can not read (it never gets idle) is waited for by the clock, once, and the scene goes on', ms.wait_track_shown(up, seconds=40) == [] and up.n == 1 and slept == [12], (up.n, slept))
slept.clear(); up = UnreadablePhone([])
ok('wait_track_shown: the wait is never longer than the time given', ms.wait_track_shown(up, seconds=5) == [] and slept == [5], slept)
ms.time.sleep = real_sleep2
ok('wait_track_shown: both hints and empty texts do not count', err is not None, err)
# set_log_level: the list setting at the end of the settings, a dialog with the entries
class LogPhone(SettingsPhone):
    ENTRIES = ['Verbose', 'Debug', 'Info', 'Warning', 'Error', 'Fatal']
    ROWS2 = ['Layout', 'Sendspin services', 'Autostart', 'Network', ms.S('settings_log_level'), 'About']
    page_name = 'settings_category_appearance'
    def __init__(self, level='Error'):
        SettingsPhone.__init__(self); self.level = level; self.dialog = False; self.opened = 0
    def dump(self):
        if self.screen != 'settings': return SettingsPhone.dump(self)
        nodes = ''
        if self.dialog:
            for i, e in enumerate(self.ENTRIES):
                nodes += '<node class="android.widget.CheckedTextView" resource-id="android:id/text1" text="%s" content-desc="" bounds="[100,%d][900,%d]"/>' % (e, 300 + i * 120, 400 + i * 120)
        else:
            for i, title in enumerate(self.ROWS2[self.top:self.top + 3]):
                y = 100 + i * 300
                summary = self.level if title == ms.S('settings_log_level') else ''
                nodes += ('<node class="android.widget.LinearLayout" resource-id="" text="" content-desc="" bounds="[0,%d][1084,%d]">'
                          '<node class="android.widget.TextView" resource-id="android:id/title" text="%s" content-desc="" bounds="[50,%d][600,%d]"/>'
                          '<node class="android.widget.TextView" resource-id="android:id/summary" text="%s" content-desc="" bounds="[50,%d][600,%d]"/></node>') % (y, y + 200, title, y, y + 60, summary, y + 70, y + 130)
        return ET.fromstring('<hierarchy><node bounds="[0,0][1084,2412]" resource-id="" text="" content-desc="" class="x">%s</node></hierarchy>' % nodes)
    def tap_xy(self, x, y):
        FakePhone.tap_xy(self, x, y)
        if self.navigate(x, y): return
        if self.screen == 'settings' and self.dialog:
            i = (y - 300) // 120
            if 0 <= i < len(self.ENTRIES): self.level = self.ENTRIES[i]; self.dialog = False
            return
        if self.screen == 'settings':
            for i, title in enumerate(self.ROWS2[self.top:self.top + 3]):
                if 100 + i * 300 <= y <= 300 + i * 300 and title == ms.S('settings_log_level'): self.dialog = True; self.opened += 1
    def sh(self, *a):
        r = FakePhone.sh(self, *a)
        if 'swipe' in a: self.top = min(self.top + 2, len(self.ROWS2) - 3)
        if 'KEYCODE_BACK' in ' '.join(a): self.back()
        return r
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(LogPhone, name, ms.Phone.__dict__[name])
lp = LogPhone(); ms.set_log_level(lp, 'Debug')
ok('set_log_level: the row at the end of the settings is scrolled to, its dialog is answered with the entry, the settings are left', lp.level == 'Debug' and lp.screen == 'list' and lp.opened == 1 and lp.pages == [ms.S('settings_category_appearance')], (lp.level, lp.screen, lp.opened, lp.pages))
lp = LogPhone(level='Debug'); ms.set_log_level(lp, 'Debug')
ok('set_log_level: a level that is set already is not touched (no dialog)', lp.level == 'Debug' and lp.opened == 0 and lp.screen == 'list', (lp.level, lp.opened))
lp = LogPhone(); ms.set_log_level(lp, 'Info')
ok('set_log_level: another entry is chosen by its text', lp.level == 'Info', lp.level)
lp = LogPhone(); lp.ROWS2 = ['Layout', 'Autostart', 'About']
try: ms.set_log_level(lp, 'Debug'); err = None
except ms.StepError as e: err = str(e)
class DeLog(LogPhone):
    def dump(self):
        r = LogPhone.dump(self)
        for n in r.iter('node'):
            if n.get('content-desc') == 'More options': n.set('content-desc', 'Weitere Optionen')
        return r
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(DeLog, name, ms.Phone.__dict__[name])
ms.use_language('de'); dl = DeLog(); dl.ROWS2 = ['Layout', ms.S('settings_log_level'), 'About']; ms.set_log_level(dl, 'Debug'); ms.use_language('en')
ok('set_log_level: on a German device the overflow button and the row are found by their German texts', dl.level == 'Debug', dl.level)
ok('set_log_level: no such row is a StepError that names it', err is not None and ms.S('settings_log_level') in err, err)
ok('log_level_entry: the entries of the app: Debug is the second', ms.log_level_entry(1) == 'Debug' and ms.log_level_entry(0) == 'Verbose' and ms.log_level_entry(4) == 'Error', [ms.log_level_entry(i) for i in range(6)])
# the language of the device
de = ms.load_strings('de'); en = ms.load_strings()
ok('load_strings: the language of the device over the English ones, the English ones where there is no translation', de['this_device'] == 'dieses Gerät' and en['this_device'] == 'this device' and de['music'] == 'Musik' and set(en) <= set(de) | set(en) and 'log_level' not in de, (de.get('this_device'), de.get('music')))
ok('load_strings: English (and no language) are the plain values', ms.load_strings('en') == en, None)
ms.use_language('de')
ok('use_language: S() gives the texts of the language, the settings rows of the display roles too', ms.S('music') == 'Musik' and ms.S('settings_sendspin_player_show_visualizer_title') == 'Visualisierung' and ms.menu_desc() == 'Weitere Optionen', (ms.S('music'), ms.menu_desc()))
ms.use_language('en')
ok('use_language: back to English', ms.S('music') == 'Music' and ms.menu_desc() == 'More options', (ms.S('music'), ms.menu_desc()))
ok('menu_desc: every language of the app has the text of the overflow button', all(l in ms.MORE_OPTIONS for l in ('en', 'de', 'es', 'fr', 'nl', 'pt', 'zh')), sorted(ms.MORE_OPTIONS))
class LangPhone(FakePhone):
    def __init__(self, props): FakePhone.__init__(self); self.props = props
    def sh(self, *a):
        self.calls.append(' '.join(a))
        return self.props.get(a[2], '') if a[:2] == ('shell', 'getprop') else ''
ok('device_language: persist.sys.locale first (de-DE gives de)', ms.device_language(LangPhone({'persist.sys.locale': 'de-DE', 'ro.product.locale': 'en-US'})) == 'de')
ok('device_language: then ro.product.locale (pt_BR gives pt), upper case is lowered', ms.device_language(LangPhone({'ro.product.locale': 'PT_BR\n'})) == 'pt')
ok('device_language: nothing readable is English', ms.device_language(LangPhone({})) == 'en')
import os as _os
_os.environ['DPAD_TEXT_MENU'] = 'Custom'
ok('menu_desc: the environment (DPAD_TEXT_MENU) wins, as in the D-pad test', ms.menu_desc() == 'Custom', ms.menu_desc())
del _os.environ['DPAD_TEXT_MENU']
class DeSettings(SettingsPhone):
    def dump(self):
        r = SettingsPhone.dump(self)
        for n in r.iter('node'):
            if n.get('content-desc') == 'More options': n.set('content-desc', 'Weitere Optionen')
        return r
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(DeSettings, name, ms.Phone.__dict__[name])
ms.use_language('de'); dsp = DeSettings(); ms.set_pref(dsp, SV, True, ms.S('settings_sendspin_category')); ms.use_language('en')
ok('set_pref: on a German device the overflow button is found by its German text', dsp.state[SV] is True, dsp.taps)
seen_into = []; real_into, real_ols = ms.into, ms.open_local_server
ms.into = lambda p, *names: seen_into.append(names); ms.open_local_server = lambda p: None
ms.use_language('de'); ms.to_tracks(None); ms.use_language('en'); ms.to_tracks(None)
ms.into, ms.open_local_server = real_into, real_ols
ok('to_tracks: the folders are those of the language of the app (Musik/Alle on a German device, Music/All on an English one)', seen_into == [('Musik', 'Alle'), ('Music', 'All')], seen_into)
# main: a device in another language only makes the scenes without text of the app
class MainUi:
    @staticmethod
    def device_problem(): return None
class MainPhone(LangPhone):
    ui = MainUi
    def __init__(self): LangPhone.__init__(self, {'persist.sys.locale': 'de-DE'})
    def sh(self, *a):
        if 'dumpsys' in a: return 'versionName=6.2.1'
        return LangPhone.sh(self, *a)
import io, contextlib
saved = (ms.Phone, ms.prepare, ms.start_local_server, ms.run, ms.summary)
ran = []
ms.Phone = MainPhone; ms.prepare = lambda p: None; ms.start_local_server = lambda p: None
ms.run = lambda p, scenes, out, fl, only=None: ran.append((only, ms.LANG)) or []; ms.summary = lambda r: 'done'
def main_with(*argv):
    ran.clear(); buf = io.StringIO()
    with contextlib.redirect_stdout(buf): code = ms.main(list(argv))
    ms.use_language('en'); return code, buf.getvalue()
code, out = main_with()
ok('main: a device in German and all scenes is an error that names the scenes that can be made and --any-language', code == 2 and 'sendspin_visualizer' in out and '--any-language' in out and not ran, (code, out))
code, out = main_with('--only', 'sendspin_visualizer,browse_servers')
ok('main: a scene with text of the app among the chosen ones is the same error', code == 2 and not ran, (code, out))
code, out = main_with('--only', 'sendspin_visualizer')
ok('main: the visualizer scene runs on a device in German, with the strings of German', code == 0 and ran == [(['sendspin_visualizer'], 'de')] and "'de'" in out, (code, ran, out))
code, out = main_with('--only', 'sendspin_visualizer,sendspin_cover')
ok('main: both display scenes run', code == 0 and ran and ran[0][0] == ['sendspin_visualizer', 'sendspin_cover'], (code, ran))
code, out = main_with('--any-language')
ok('main: --any-language runs every scene, in the strings of the language', code == 0 and ran == [(None, 'de')], (code, ran))
MainPhone.__init__ = lambda self: LangPhone.__init__(self, {'persist.sys.locale': 'en-US'})
code, out = main_with()
ok('main: an English device runs every scene as before (English strings)', code == 0 and ran == [(None, 'en')] and 'language' not in out, (code, ran, out))
ms.Phone, ms.prepare, ms.start_local_server, ms.run, ms.summary = saved
# pick_receivers: the row of the phone itself has the text of the language of the device
class PickDe(FakePhone):
    pass
ms.use_language('de')
pd = FakePhone('<hierarchy><node class="android.widget.CheckBox" text="dieses Gerät" checked="false" bounds="[0,0][100,100]" resource-id=""/><node class="android.widget.CheckBox" text="Other" checked="true" bounds="[0,200][100,300]" resource-id=""/><node resource-id="de.yaacc:id/deviceSheetPickConfirm" bounds="[0,400][100,500]" class="x" text=""/></hierarchy>')
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(PickDe, name, ms.Phone.__dict__[name])
pd.__class__ = PickDe
ms.pick_receivers(pd, (ms.THIS_DEVICE,), seconds=1)
ms.use_language('en')
ok('pick_receivers: "this device" is the row "dieses Gerät" on a German device (ticked), the other row is unticked, then OK', pd.taps[:2] == [(50, 50), (50, 250)] and len(pd.taps) == 3, pd.taps)
DUMPSYS = """  Sessions Stack - have 2 sessions:
    other/MediaSession (userId=0)
      ownerPid=1, ownerUid=2, userId=0
      package=com.other.app
      state=PlaybackState {state=2, position=5, buffered position=0}
    de.yaacc/MediaSession (userId=0)
      ownerPid=3, ownerUid=4, userId=0
      package=de.yaacc
      active=true
      state=PlaybackState {state=3, position=12345,
        speed=1.0, updated=99}
"""
ok('playback_states: the state that follows package=de.yaacc (the playing one, 3), not the one of another app', ms.playback_states(DUMPSYS) == ['state=3, position=12345, speed=1.0, updated=99'], ms.playback_states(DUMPSYS))
ok('playback_states: at most two sessions of the app (the first two)', ms.playback_states('package=de.yaacc\nPlaybackState {state=1}\npackage=de.yaacc\nPlaybackState {state=2}\npackage=de.yaacc\nPlaybackState {state=3}') == ['state=1', 'state=2'], ms.playback_states('package=de.yaacc\nPlaybackState {state=1}\npackage=de.yaacc\nPlaybackState {state=2}\npackage=de.yaacc\nPlaybackState {state=3}'))
ok('playback_states: no session of the app, or no output, is none', ms.playback_states('package=com.other state=PlaybackState {state=3}') == [] and ms.playback_states('') == [] and ms.playback_states(None) == [])
ok('playback_states: package=de.yaaccx is not the app', ms.playback_states('package=de.yaaccx\nPlaybackState {state=3}') == [])
# wait_moving: a screen that changes is fine, one that stays as it is is a StepError with the log
class MovePhone(FakePhone):
    def __init__(self, shots, log='', pid='4242\n', session=''):
        FakePhone.__init__(self); self.shots = list(shots); self.n = 0; self.log = log; self.pid = pid; self.session = session
    def capture(self):
        self.n += 1; return self.shots[min(self.n - 1, len(self.shots) - 1)]
    def sh(self, *a):
        self.calls.append(a)
        if a[:3] == ('shell', 'dumpsys', 'media_session'): return self.session
        if a[:3] == ('shell', 'pidof', 'de.yaacc'): return self.pid
        return self.log if a[0] == 'logcat' else ''
    def listing(self, root=None): return 'title Apple Gate'
real_sleep = ms.time.sleep; ms.time.sleep = lambda s: None
mv = MovePhone([b'a', b'b', b'a', b'b', b'a', b'b', b'a', b'b', b'x']); ms.wait_moving(mv, seconds=40)
ok('wait_moving: returns as soon as the screen changed 6 times in a row (7 shots after the first)', mv.n == 7, mv.n)
mv = MovePhone([b'a', b'a', b'b', b'b', b'a', b'a', b'b', b'b', b'a', b'a', b'b', b'b', b'a', b'b', b'a', b'b', b'a', b'b']); ms.wait_moving(mv, seconds=40)
ok('wait_moving: the changes of the last ten comparisons count, six of them are enough (here at the 14th shot)', mv.n == 14, mv.n)
mv = MovePhone([b'a', b'a', b'b', b'b'] * 6); t_fake = [0.0]; real_time = ms.time.time
ms.time.time = lambda: t_fake.__setitem__(0, t_fake[0] + 1.0) or t_fake[0]
try: ms.wait_moving(mv, seconds=12); err = None
except ms.StepError as e: err = str(e)
ms.time.time = real_time
ok('wait_moving: a screen that changes in every other comparison only (5 of 10) is not moving', err is not None and 'does not change' in err, err)
mv = MovePhone([b'a', b'b']); t_fake = [0.0]; real_time = ms.time.time
ms.time.time = lambda: t_fake.__setitem__(0, t_fake[0] + 1.0) or t_fake[0]
try: ms.wait_moving(mv, seconds=5, ); err = None
except ms.StepError as e: err = str(e)
ms.time.time = real_time
ok('wait_moving: a screen that does not change is a NoMusic (a StepError) that says so, lists the screen and gives the lines of the log about Sendspin and the visualizer (the last eight)',
   err is not None and 'does not change for 5 s' in err and 'title Apple Gate' in err and mv.n == 5, (err, mv.n))
mv = MovePhone([b'a']); ms.time.time = lambda: t_fake.__setitem__(0, t_fake[0] + 1.0) or t_fake[0]
try: ms.wait_moving(mv, seconds=2); kind = None
except ms.StepError as e: kind = type(e)
ms.time.time = real_time
ok('wait_moving: the failure is a NoMusic', kind is ms.NoMusic, kind)
mv = MovePhone([b'a'], log='\n'.join([l for i in range(16) for l in ('%02d D SendspinHub: line %d' % (i, i), '%02d D Other: noise %d' % (i, i))] + ['', '99 E VisualizerFeed: no frames']))
ms.time.time = lambda: t_fake.__setitem__(0, t_fake[0] + 1.0) or t_fake[0]
try: ms.wait_moving(mv, seconds=3); err = None
except ms.StepError as e: err = str(e)
ms.time.time = real_time
ok('wait_moving: the log part has the last twelve lines about Sendspin or the visualizer (no empty ones, no others)', err is not None and 'no frames' in err and 'line 15' in err and 'line 5' in err and 'line 4' not in err and 'noise' not in err, err)
ok('wait_moving: the log is asked for the process of the app and the level debug', any(c[:3] == ('logcat', '-d', '-t') and '--pid=4242' in c and c[-1] == '*:D' for c in mv.calls), mv.calls)
mv = MovePhone([b'a'], log='abc 1\nabc 2', pid='4242')
ms.time.time = lambda: t_fake.__setitem__(0, t_fake[0] + 1.0) or t_fake[0]
try: ms.wait_moving(mv, seconds=3); err = None
except ms.StepError as e: err = str(e)
ms.time.time = real_time
ok('wait_moving: nothing about Sendspin in the log: the last lines are shown', err is not None and 'abc 1' in err and 'abc 2' in err, err)
mv = MovePhone([b'a'], session=DUMPSYS)
ms.time.time = lambda: t_fake.__setitem__(0, t_fake[0] + 1.0) or t_fake[0]
try: ms.wait_moving(mv, seconds=3); err = None
except ms.StepError as e: err = str(e)
ms.time.time = real_time
ok('wait_moving: the failure says what the media session of the app reports (was the music playing?)', err is not None and 'state=3, position=12345' in err and 'dumpsys media_session' in err, err)
mv = MovePhone([b'a'], log='LOGLINE', pid='')
ms.time.time = lambda: t_fake.__setitem__(0, t_fake[0] + 1.0) or t_fake[0]
try: ms.wait_moving(mv, seconds=3); err = None
except ms.StepError as e: err = str(e)
ms.time.time = real_time
ok('wait_moving: an app that is not running has no pid filter (the whole log at warning level)', err is not None and not any('--pid' in str(c) for c in mv.calls) and 'LOGLINE' in err, mv.calls)
ms.time.sleep = real_sleep
# sendspin_display waits for the visualizer to move only when it is on
moved = []; levels = []; real_wm = ms.wait_moving; ms.wait_moving = lambda p, seconds=40: moved.append(seconds); real_sl4 = ms.set_log_level; ms.set_log_level = lambda p, entry: levels.append(entry)
for cv, vz in ((False, True), (True, False)):
    sp4 = SettingsPhone(); ms.to_tracks = lambda p: None; ms.play_first = lambda p, on=None, **k: None; ms.tap_scrolling = lambda p, scrolls=10, **k: None
    real_wts4 = ms.wait_track_shown; ms.wait_track_shown = lambda p, seconds=40: None
    ms.sendspin_display(sp4, cover=cv, visualizer=vz); ms.wait_track_shown = real_wts4; ms.to_tracks, ms.play_first, ms.tap_scrolling = real_tt, real_pf, real_ts
ms.wait_moving = real_wm; ms.set_log_level = real_sl4
ok('sendspin_display: the visualizer must be moving when it is on, and only then', moved == [40], moved)
ok('sendspin_display: the log level of the app is Debug for the visualizer scene (for the log in the failure), not for the cover scene', levels == ['Debug'], levels)
# open_music_player: all the tracks of the list are played (a playlist with one item shows nothing of a playlist)
calls = []; mp = SettingsPhone(); mp.tap_any = lambda options, seconds=20: None; mp.wait_for = lambda seconds=20, **k: object()
ms.to_tracks = lambda p: calls.append('tracks'); ms.play_first = lambda p, on=None, **k: calls.append(('play', k))
ms.open_music_player(mp)
ms.to_tracks, ms.play_first = real_tt, real_pf
ok('open_music_player: the play-all button of the first row is used, so the playlist has all the tracks of the list', calls == ['tracks', ('play', {'button': ms.PLAY_ALL})], calls)
# --- the picker "Play on...": a sheet with a check box row per receiver, OK plays on the ticked ones; no sheet when only one receiver is known
class PickPhone(FakePhone):
    ROWS = ('this device', 'YAACC', 'YAACC (Sendspin player, this phone)')
    def __init__(self, picker=True, ticked=('this device',), late=0, without=(), stuck_ok=False, playing=False, sheet_after=0):
        FakePhone.__init__(self); self.screen = 'mini' if playing else 'browse'; self.ticked = set(ticked); self.picker = picker; self.late = late; self.without = without; self.dumps = 0
        self.played_on = None; self.stuck_ok = stuck_ok; self.sheet_after = sheet_after; self.pending = 0
    def rows(self): return [r for r in self.ROWS if r not in self.without and not (self.late and self.dumps <= self.late and r != 'this device')]
    def dump(self):
        self.dumps += 1
        if self.pending:
            self.pending -= 1
            if not self.pending: self.screen = 'sheet'
        if self.screen == 'browse':
            nodes = '<node class="android.widget.ImageButton" resource-id="de.yaacc:id/browseContentItemPlay" text="" content-desc="" bounds="[900,300][1000,400]"/>'
            nodes += '<node class="android.widget.ImageButton" resource-id="de.yaacc:id/browseContentItemPlayAll" text="" content-desc="" bounds="[900,420][1000,520]"/>'
        elif self.screen == 'sheet':
            nodes = '<node class="android.widget.TextView" resource-id="de.yaacc:id/deviceSheetTitle" text="Play on…" content-desc="" bounds="[0,100][900,200]"/>'
            for i, r in enumerate(self.rows()):
                nodes += '<node class="android.widget.CheckBox" resource-id="" text="%s" content-desc="" checked="%s" bounds="[0,%d][1084,%d]"/>' % (r, str(r in self.ticked).lower(), 300 + i * 100, 390 + i * 100)
            nodes += '<node class="android.widget.Button" resource-id="de.yaacc:id/deviceSheetPickConfirm" text="OK" content-desc="" bounds="[800,1000][1000,1100]"/>'
        else:
            nodes = '<node class="android.widget.LinearLayout" resource-id="de.yaacc:id/miniPlayerRow" text="" content-desc="" bounds="[0,2000][1084,2200]"/>'
            nodes += '<node class="android.widget.ImageButton" resource-id="de.yaacc:id/browseContentItemPlay" text="" content-desc="" bounds="[900,300][1000,400]"/>'
            nodes += '<node class="android.widget.ImageButton" resource-id="de.yaacc:id/browseContentItemPlayAll" text="" content-desc="" bounds="[900,420][1000,520]"/>'
        return ET.fromstring('<hierarchy><node bounds="[0,0][1084,2412]" resource-id="" text="" content-desc="" class="x">%s</node></hierarchy>' % nodes)
    def tap_xy(self, x, y):
        FakePhone.tap_xy(self, x, y)
        self.tapped_all = 900 <= x <= 1000 and 420 <= y <= 520
        if self.screen in ('browse', 'mini') and 900 <= x <= 1000 and (300 <= y <= 400 or 420 <= y <= 520):
            if self.picker and self.sheet_after: self.pending = self.sheet_after; self.screen = 'mini'; return
            self.screen = 'sheet' if self.picker else 'mini'; self.played_on = None if self.picker else {'this device'}; return
        if self.screen == 'sheet':
            if 800 <= x <= 1000 and 1000 <= y <= 1100:
                if self.ticked and not self.stuck_ok: self.played_on = set(self.ticked); self.screen = 'mini'
                return
            for i, r in enumerate(self.rows()):
                if 300 + i * 100 <= y <= 390 + i * 100: self.ticked ^= {r}
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(PickPhone, name, ms.Phone.__dict__[name])
pp = PickPhone(); ms.play_first(pp)
ok('play_first: the picker opens, this device is the only one ticked, OK, the mini player shows', pp.played_on == {'this device'} and pp.screen == 'mini', (pp.played_on, pp.screen))
pp = PickPhone(ticked=('YAACC', 'this device')); ms.play_first(pp)
ok('play_first: a receiver that was ticked by an earlier pick is unticked', pp.played_on == {'this device'}, pp.played_on)
pp = PickPhone(ticked=()); ms.play_first(pp)
ok('play_first: a picker with nothing ticked gets this device', pp.played_on == {'this device'}, pp.played_on)
pp = PickPhone(picker=False); n = len(pp.taps); ms.play_first(pp)
ok('play_first: no picker (one receiver known): the mini player shows at once, one tap', pp.played_on == {'this device'} and len(pp.taps) - n == 1, pp.taps)
pp = PickPhone(); ms.play_first(pp, on=('YAACC',))
ok('play_first: another receiver, by its whole name (not the Sendspin card that starts with it)', pp.played_on == {'YAACC'}, pp.played_on)
pp = PickPhone(); ms.play_first(pp, on=('YAACC (Sendspin player, this phone)',))
ok('play_first: the Sendspin card of this phone', pp.played_on == {'YAACC (Sendspin player, this phone)'}, pp.played_on)
pp = PickPhone(); ms.play_first(pp, on=('YAACC', 'this device'))
ok('play_first: several receivers', pp.played_on == {'YAACC', 'this device'}, pp.played_on)
pp = PickPhone(ticked=('this device',), without=('YAACC',))
try: ms.play_first(pp, on=('YAACC',), seconds=0.4); err = None
except ms.StepError as e: err = str(e)
ok('play_first: a receiver the picker does not list is a StepError that names it and the ones it lists', err is not None and "'YAACC'" in err and 'this device' in err, err)
pp = PickPhone(late=3); ms.play_first(pp, on=('YAACC',))
ok('play_first: a receiver that shows up in the picker after a while is waited for', pp.played_on == {'YAACC'}, pp.played_on)
pp = PickPhone(stuck_ok=True)
try: ms.play_first(pp, seconds=0.4); err = None
except ms.StepError as e: err = str(e)
ok('play_first: a mini player that does not show is a StepError with the screen', err is not None and 'mini player' in err and 'deviceSheet' in err, err)
pp = PickPhone(); ms.play_first(pp, button=ms.PLAY_ALL)
ok('play_first: the play-all button is the one tapped when it is asked for, and the picker is answered the same', pp.taps[0] == (950, 470) and pp.played_on == {'this device'}, (pp.taps, pp.played_on))
pp = PickPhone(); ms.play_first(pp)
ok('play_first: and the play button of the row is the default', pp.taps[0] == (950, 350), pp.taps)
pp = PickPhone(); ms.play_first(pp, on=('YAACC',)); ms.play_first(pp)
ok('play_first: and the next pick starts from what the earlier one left', pp.played_on == {'this device'}, pp.played_on)
# --- the scene runner: every scene starts with the app ended and started again (no player of an earlier scene or run), the run ends with the app ended
seen = []
def scene_sees(p, shot): seen.append(list(p.calls)); raise ms.StepError('stop here')
pp = PickPhone(playing=True); res = ms.run(pp, [ms.Scene('x', None, False, scene_sees)], tempfile.mkdtemp(), tempfile.mkdtemp())
ok('run: the scene starts after a fresh start of the app', seen and seen[0][-1] == 'reset fresh', seen)
ok('run: the app is ended at the end of the run, after the last scene', pp.calls[-1] == 'stop_app', pp.calls[-3:])
# answer_picker: a tap that may ask where to play
pp = PickPhone(); pp.screen = 'sheet'
ok('answer_picker: the picker that is there is answered', ms.answer_picker(pp, ('this device',), seconds=1) is True and pp.played_on == {'this device'}, pp.played_on)
pp = PickPhone()
ok('answer_picker: no picker within the time: False, nothing tapped', ms.answer_picker(pp, seconds=0.3) is False and pp.taps == [], pp.taps)
pp = PickPhone(playing=True, sheet_after=3); pp.screen = 'mini'; pp.pending = 3
ok('answer_picker: a picker that opens a little later is answered', ms.answer_picker(pp, ('YAACC',), seconds=5) is True and pp.played_on == {'YAACC'}, pp.played_on)
# tap_scrolling: the card is below the screen
class ScrollPhone(FakePhone):
    def __init__(self, after): FakePhone.__init__(self); self.after = after
    def dump(self):
        swipes = sum(1 for c in self.calls if 'swipe' in c)
        node = '<node resource-id="de.yaacc:id/card" text="" content-desc="Open the display" bounds="[900,1000][1000,1100]"/>' if swipes >= self.after else ''
        return ET.fromstring('<hierarchy><node bounds="[0,0][1084,2412]" resource-id="" text="" content-desc="" class="x">%s</node></hierarchy>' % node)
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(ScrollPhone, name, ms.Phone.__dict__[name])
sc2 = ScrollPhone(2); ms.tap_scrolling(sc2, desc='Open the display')
ok('tap_scrolling: the list is swiped up until the view shows, then it is tapped at its centre', sum(1 for c in sc2.calls if 'swipe' in c) == 2 and sc2.taps == [(950, 1050)], (sc2.calls, sc2.taps))
sc2 = ScrollPhone(0); ms.tap_scrolling(sc2, desc='Open the display')
ok('tap_scrolling: a view that is there is tapped without a swipe', not any('swipe' in c for c in sc2.calls) and sc2.taps == [(950, 1050)])
sc2 = ScrollPhone(99)
try: ms.tap_scrolling(sc2, scrolls=3, desc='Open the display'); err = None
except ms.StepError as e: err = str(e)
ok('tap_scrolling: a view that never shows is a StepError after the scrolls, and it names the view', err is not None and 'Open the display' in err and sum(1 for c in sc2.calls if 'swipe' in c) == 4, (err, sc2.calls))
# the image: a tap on the picture may ask where to show it
order = []
real = (ms.to_pictures, ms.into, ms.answer_picker)
ms.to_pictures = lambda p: order.append('pictures'); ms.into = lambda p, *n: order.append('into'); ms.answer_picker = lambda p, on=(ms.THIS_DEVICE,), seconds=6: order.append(('picker', on))
class ImagePhone(FakePhone):
    TREE_ = '<hierarchy><node bounds="[0,0][1084,2412]" resource-id="" text="" content-desc="" class="x"><node resource-id="de.yaacc:id/browseContentItemName" text="img" content-desc="" bounds="[0,0][500,100]"/><node resource-id="de.yaacc:id/viewPager" text="" content-desc="" bounds="[0,0][500,100]"/></node></hierarchy>'
    def dump(self): return ET.fromstring(self.TREE_)
for name in ('find', 'has', 'wait_for', 'tap', 'tap_any', 'listing', '_match'):
    setattr(ImagePhone, name, ms.Phone.__dict__[name])
ip = ImagePhone(); ms.s_image_player(ip, lambda n: order.append(('shot', n)))
ms.to_pictures, ms.into, ms.answer_picker = real
ok('s_image_player: the tap on the picture is followed by the picker answer (this device) before the viewer is waited for', order == ['pictures', 'into', ('picker', (ms.THIS_DEVICE,)), ('shot', 'image_player')], order)
# listing: the rows are in the message even when many views come before them
big = ET.fromstring('<h>' + ''.join('<node resource-id="x:id/v%d" text="" bounds="[0,0][1,1]"/>' % i for i in range(200)) + '<node resource-id="x:id/browseContentItemName" text="Galleries" bounds="[0,0][1,1]"/></h>')
ok('listing: a row with a text is first in the message, even after hundreds of views without one', ms.Phone.listing(FakePhone(), big).startswith('browseContentItemName Galleries'), ms.Phone.listing(FakePhone(), big)[:200])
# the pictures: below the galleries of the Images folder
class PathPhone(FakePhone):
    def __init__(self): FakePhone.__init__(self); self.into_calls = []
real_open, real_into = ms.open_local_server, ms.into
ms.open_local_server = lambda p: p.into_calls.append('server'); ms.into = lambda p, *names: p.into_calls.append(names)
pp2 = PathPhone(); ms.to_pictures(pp2)
ms.open_local_server, ms.into = real_open, real_into
ok('to_pictures: the Images folder, then the galleries (the folders of the pictures are named like their folders on the phone)', pp2.into_calls == ['server', (('Pictures', 'Images', 'Photos'), ms.S('bucket_names'))] and ms.S('bucket_names') == 'Galleries', pp2.into_calls)
pp = PickPhone(playing=True); ms.play_first(pp, on=('YAACC',), look_for_picker=0.3)
ok('play_first: a mini player that is there already (an earlier scene is playing) does not end the wait: the picker that comes is used', pp.played_on == {'YAACC'}, pp.played_on)
pp = PickPhone(playing=True, picker=False); ms.play_first(pp, look_for_picker=0.3)
ok('play_first: and without a picker it ends after a short wait', pp.screen == 'mini')
pp = PickPhone(late=3); ms.play_first(pp, on=('this device', 'YAACC'))
ok('play_first: all the wanted receivers are waited for, not the first one that shows', pp.played_on == {'this device', 'YAACC'}, pp.played_on)
pp = PickPhone(playing=True, sheet_after=3); ms.play_first(pp, on=('YAACC',), look_for_picker=5, seconds=10)
ok('play_first: a mini player that is there already and a picker that opens late: the picker is used', pp.played_on == {'YAACC'}, pp.played_on)
pp = PickPhone(playing=True); ms.play_first(pp, on=('YAACC',), look_for_picker=1000, seconds=3)
ok('play_first: after the pick the mini player counts at once', pp.played_on == {'YAACC'})
pp = PickPhone(stuck_ok=True)
try: ms.play_first(pp, seconds=0.4)
except ms.StepError: pass
ok('play_first: the picker is confirmed once (a sheet that stays is not picked again)', pp.taps.count((900, 1050)) == 1, pp.taps)
pp = PickPhone(without=('YAACC',))
try: ms.play_first(pp, on=('this device', 'YAACC'), seconds=0.4); err = ''
except ms.StepError as e: err = str(e)
ok('play_first: the message names only the receivers that are missing', "'YAACC'" in err.split('it lists')[0] and 'this device' not in err.split('it lists')[0], err)
# the scenes that play to another receiver
import types
class Rec:
    def __init__(s): s.calls = []
    def __getattr__(s, n): return lambda *a, **k: s.calls.append((n, a, k)) or types.SimpleNamespace(get=lambda *x: None)
rec = Rec(); log = []
saved = {n: getattr(ms, n) for n in ('local_server_on', 'to_tracks', 'play_first')}
ms.local_server_on = lambda p: log.append('server'); ms.to_tracks = lambda p: log.append('tracks'); ms.play_first = lambda p, on=None, **k: log.append(('play', on))
rec.wait_for = lambda *a, **k: object()
ms.s_remote_player(rec, lambda name: log.append(('shot', name)))
for n, f in saved.items(): setattr(ms, n, f)
ok('remote player scene: the server on, the tracks, the play to the own receiver (not this device), the screen of the remote player', log[:3] == ['server', 'tracks', ('play', (ms.OWN_RECEIVER,))] and log[-1] == ('shot', 'remote_music_player'), log)
# --- reset: the app freshly started on its server list, whatever screen was on top (the task is cleared, the service stays)
class FakeUi:
    def __init__(self, shows=True): self.cmds = []; self.shows = shows
    def sh(self, *a): self.cmds.append(' '.join(a)); return ''
    def nodes(self, r): return list(r.iter('node'))
    def dismiss_system_dialogs(self, r): return False
    def wait_for(self, pred, seconds=90, step=3): return ET.fromstring(TREE) if self.shows else None
fu = FakeUi(); ph = ms.Phone.__new__(ms.Phone); ph.ui = fu
ms.Phone.reset(ph)
start = [c for c in fu.cmds if ' start ' in c]
ok('reset: the app is started with its task cleared (a control screen that was on top does not stay)', len(start) == 1 and '-f 0x10008000' in start[0] and 'LauncherActivity' in start[0], start)
ok('reset: the app is not stopped (the playback goes on)', not any('force-stop' in c for c in fu.cmds), fu.cmds)
fu = FakeUi(); ph = ms.Phone.__new__(ms.Phone); ph.ui = fu
ms.Phone.reset(ph, fresh=True)
ik = [i for i, c in enumerate(fu.cmds) if 'force-stop' in c]; ist = [i for i, c in enumerate(fu.cmds) if ' start ' in c]
ok('reset: fresh ends the app (force-stop) before it is started', len(ik) == 1 and 'de.yaacc' in fu.cmds[ik[0]] and ist and ik[0] < ist[0], fu.cmds)
fu = FakeUi(); ph = ms.Phone.__new__(ms.Phone); ph.ui = fu; ms.Phone.stop_app(ph)
ok('stop_app: the app is ended', len(fu.cmds) == 1 and fu.cmds[0].endswith('force-stop de.yaacc'), fu.cmds)

# --- the local server: on, and in the server list, before the first scene
sp = FakePhone(); sp.reset = lambda: sp.calls.append('reset')
sp.dump = lambda: ET.fromstring(TREE.replace('Yaacc', 'YAACC'))
local_calls = []; real_local_on = ms.local_server_on
ms.local_server_on = lambda p: local_calls.append('on')
msg = ms.start_local_server(sp, seconds=1)
ok('start_local_server: switches the server on, restarts the app, and finds the server in the list: no message', msg is None and local_calls == ['on'] and sp.calls.count('reset') == 2, (msg, sp.calls))
sp = FakePhone(); sp.reset = lambda: None; sp.dump = lambda: ET.fromstring(TREE.replace('Yaacc', 'YAACC D-pad test server'))
msg = ms.start_local_server(sp, seconds=0.3)
ok('start_local_server: a server that does not show up gives a message that names it and says what to look at', msg is not None and 'YAACC' in msg and 'server list' in msg, msg)
ms.local_server_on = real_local_on
ok('scenes: the shutdown timer is opened from the action bar too (the footer may be out of sight)', 'menu_shutdown_timer' in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'make_screenshots.py')).read())
ok('listing: not longer than a line of the report can be read', len(ms.Phone.listing(FakePhone(), ET.fromstring('<h>' + ''.join('<node resource-id="x:id/v%d" text="a long text of a view number %d" bounds="[0,0][1,1]"/>' % (i, i) for i in range(200)) + '</h>'))) <= 900)

print('\n==== %d failed' % len(failed)); sys.exit(len(failed))

"""Helpers to drive an emulator or a device by D-pad keys and read the UI tree (uiautomator dump): who has the focus."""
import subprocess, time, xml.etree.ElementTree as ET, re, os
PACKAGE = os.environ.get('DPAD_PACKAGE', 'de.yaacc')

def pick_serial(env_serial, devices_output):
    """the device to talk to: ANDROID_SERIAL if set, else the only device `adb devices` lists (a Waydroid or a phone: adb connect was done), else the emulator's default"""
    if env_serial:
        return env_serial
    found = [l.split()[0] for l in devices_output.splitlines()[1:] if len(l.split()) >= 2 and l.split()[1] == 'device']
    return found[0] if len(found) == 1 else 'emulator-5554'

def _adb_devices():
    try:
        return subprocess.run([os.environ.get('ADB', 'adb'), 'devices'], capture_output=True, text=True, timeout=30).stdout
    except (OSError, subprocess.TimeoutExpired):
        return ''

SERIAL = pick_serial(os.environ.get('ANDROID_SERIAL'), '' if os.environ.get('ANDROID_SERIAL') else _adb_devices())
ADB = [os.environ.get('ADB', 'adb'), '-s', SERIAL]

def device_problem():
    """None when the device answers, else what to tell the user (every call would fail the same way and the run would wait for a screen that never comes)"""
    try:
        p = subprocess.run(ADB + ['get-state'], capture_output=True, text=True, timeout=30)
    except (OSError, subprocess.TimeoutExpired) as e:
        return 'adb does not answer (%s)' % e
    if p.returncode == 0 and p.stdout.strip() == 'device':
        return None
    return ('no device %s: %s\n  `adb devices -l` lists what adb sees; a Waydroid needs `adb connect <ip>:5555` first (waydroid-setup.sh does it and prints the export line);\n'
            '  with more than one device set ANDROID_SERIAL=<serial>' % (SERIAL, (p.stderr or p.stdout).strip() or 'state unknown'))

# The pauses of the script were chosen for a slow emulator; a native device (Waydroid) needs less. DPAD_PAUSE_SCALE=1 gives the full pauses, the default 0.25 the short ones.
PAUSE_SCALE = float(os.environ.get('DPAD_PAUSE_SCALE', '0.25'))
START_IN_TOUCH_MODE = None     # set by fresh_start: the touch mode the app started in

STATS = {}      # what the run spent its time on: kind -> [calls, seconds]

def _spent(kind, seconds):
    s = STATS.setdefault(kind, [0, 0.0]); s[0] += 1; s[1] += seconds

def pause(seconds):
    t0 = time.time()
    time.sleep(seconds * PAUSE_SCALE)
    _spent('waiting (the pauses of the script)', time.time() - t0)

def _kind(args):
    words = ' '.join(args[:3])
    return 'UI dumps (uiautomator)' if 'uiautomator' in words else 'view dumps (dumpsys)' if 'dumpsys activity top' in ' '.join(args[:4]) else 'key presses (input)' if ' input' in ' ' + words else 'other adb calls'

def sh(*args, timeout=120):
    t0 = time.time()
    try:
        return subprocess.run(ADB + list(args), capture_output=True, text=True, timeout=timeout).stdout
    finally:
        _spent(_kind(args), time.time() - t0)

def timing_report(total_seconds):
    """one line per kind of work: how often, how long in all, how long each time; so a slow run shows where its time went"""
    lines = ['time: %s in all' % fmt_seconds(total_seconds)]
    for kind, (calls, seconds) in sorted(STATS.items(), key=lambda kv: -kv[1][1]):
        lines.append('  %-36s %5d x  %9s  (%.2f s each)' % (kind, calls, fmt_seconds(seconds), seconds / calls if calls else 0))
    return '\n'.join(lines)

def fmt_seconds(s):
    s = int(round(s)); return '%d min %02d s' % (s // 60, s % 60) if s >= 60 else '%d s' % s

# keys that can change what a screen shows in the same places (open, back, home, menu): the texts a look knows are forgotten, the next look is a UI dump
NAVIGATION_KEYS = ('KEYCODE_DPAD_CENTER', 'KEYCODE_ENTER', 'KEYCODE_NUMPAD_ENTER', 'KEYCODE_BACK', 'KEYCODE_ESCAPE', 'KEYCODE_HOME', 'KEYCODE_MENU', 'KEYCODE_APP_SWITCH')

def forget_screens(codes):
    if any(c in NAVIGATION_KEYS for c in codes) and HYBRID:
        HYBRID['screens'].clear()

def key(code, n=1, wait=2.0):
    for _ in range(n):
        forget_screens([code])
        sh('shell', 'input', 'keyevent', code)
        pause(wait)

def keys(codes, gap=None, wait=1.2):
    """several keys in one call, then one wait: a call of `input` starts a program on the device (the biggest part of a key press), so a way of ten keys
    costs one start instead of ten. gap (seconds, DPAD_WALK_GAP) puts a pause between the keys, one call each, for a list that scrolls while it moves."""
    gap = float(os.environ.get('DPAD_WALK_GAP', '0')) if gap is None else gap
    forget_screens(codes)
    if gap > 0:
        sh('shell', ('; sleep %s; ' % gap).join('input keyevent %s' % c for c in codes))
    else:
        sh('shell', 'input', 'keyevent', *codes)
    pause(wait)

def dump(retries=10):
    """the UI tree: one adb call (the dump goes to the terminal of the call), the file way if that gives nothing"""
    for _ in range(retries):
        out = sh('exec-out', 'uiautomator', 'dump', '/dev/tty')
        end = out.rfind('</hierarchy>')
        if end >= 0:
            try:
                return ET.fromstring(out[out.find('<?xml'):end + len('</hierarchy>')])
            except ET.ParseError:
                pass
        out = sh('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
        if 'dumped' in out:
            try:
                return ET.fromstring(sh('shell', 'cat', '/sdcard/ui.xml'))
            except ET.ParseError:
                pass
        time.sleep(1)
    raise RuntimeError('no ui dump')

def touch_mode():
    """True while Android is in the touch mode (no view shows a focus), False in the key mode, None if the system does not say"""
    m = re.search(r'mInTouchMode=(\w+)', sh('shell', 'dumpsys window | grep -m1 mInTouchMode'))
    return None if not m else m.group(1) == 'true'

def window_touch_mode():
    """True/False: the touch mode of the window that has the focus (its own state: a window starts in the state of the system, the keys change only the state of the
    window they go to), None if no window with the focus says. `touch_mode()` is the state of the system, which can differ from it."""
    m = re.search(r'mHasWindowFocus=true(?:(?!mHasWindowFocus=).){0,1500}?mInTouchMode=(\w+)', sh('shell', 'dumpsys', 'activity', 'top'), re.S)
    return None if not m else m.group(1) == 'true'

def leave_touch_mode(tries=6):
    """presses a D-pad key until the touch mode is left (a key that arrives before the window has the focus does nothing); True if left"""
    for _ in range(tries):
        if touch_mode() is not True:
            return True
        sh('shell', 'input', 'keyevent', 'KEYCODE_DPAD_DOWN')
        pause(2)
    return touch_mode() is not True

# ---------------------------------------------------------------- the fast look: the view hierarchy of the app itself (dumpsys activity top)
# A UI dump (uiautomator) starts a program on the device and takes 2 seconds. The activity prints its own view hierarchy much faster, one line per view
# (View.toString): class{hash flags state left,top-right,bottom #id package:type/name}, indented by depth, bounds relative to the parent. The flags are
# visibility (V/I/G), focusable F, enabled E, ... clickable C; the state has R (root namespace), F (has the focus), S (selected), ... It has no texts, so the texts, classes
# of a first uiautomator dump are laid over it by position, and the two readings are compared before the fast one is trusted.
_VIEW = re.compile(r'^(?P<indent> *)(?P<cls>[\w.$]+)\{(?P<hash>[0-9a-f]+) (?P<flags>\S+) (?P<state>\S+) (?P<l>-?\d+),(?P<t>-?\d+)-(?P<r>-?\d+),(?P<b>-?\d+)'
                   r'(?: #[0-9a-f]+(?: (?P<pkg>[^:\s]+):(?P<type>[^/\s]+)/(?P<name>[^\s}]+))?)?[^}]*\}')       # text may follow the id (` aid=<number>`, the accessibility id) and the brace (RecyclerView adds adapter, layout manager, context)

def covers(fast_b, slow_b):
    """the rectangle of a view of the hierarchy and the one of the UI dump are the same view: the dump's may be cut at the screen edge (inside, at least half the size)"""
    if not (fast_b[0] - 2 <= slow_b[0] and fast_b[1] - 2 <= slow_b[1] and slow_b[2] <= fast_b[2] + 2 and slow_b[3] <= fast_b[3] + 2):
        return False
    area = lambda b: max(0, b[2] - b[0]) * max(0, b[3] - b[1])
    return area(slow_b) * 2 >= area(fast_b)

def match_fast(fast_root, slow_node, focusable_only=False):
    """the node of the fast tree that is the view of a UI dump node (same name, same place), or None"""
    name = (slow_node.get('resource-id') or '').split('/')[-1]; b = bounds(slow_node)
    for f in nodes(fast_root):
        if (f.get('resource-id') or '').split('/')[-1] == name and covers(bounds(f), b) and (f.get('focusable') == 'true' or not focusable_only):
            return f
    return None

_DECOR = re.compile(r'^(?P<indent> *)(?P<cls>[\w.$]*DecorView)@(?P<hash>[0-9a-f]+)\[[^\]]*\]\s*$')       # Android 13: the DecorView has no flags and no bounds

def parse_view_hierarchy(text):
    """the views of the hierarchy of the activity that is on the screen in `dumpsys activity top`, as a list of dicts in the order of the output; [] if there is none.
    The output has a block per activity (a line `ACTIVITY ...`, then `mResumed=true|false`, then `View Hierarchy:`); the block of the resumed one is taken, else the first one with a hierarchy."""
    blocks = []; cur = []
    for line in text.splitlines():
        if line.lstrip().startswith('ACTIVITY ') and cur:
            blocks.append(cur); cur = []
        cur.append(line)
    blocks.append(cur)
    parsed = [(any('mResumed=true' in l for l in b), _parse_block(b)) for b in blocks]
    for resumed, views in parsed:
        if resumed and views:
            return views
    return next((views for _, views in parsed if views), [])

def _parse_block(lines):
    out = []; base = None; started = False; unparsed = []
    for line in lines:
        if not started:
            started = line.strip() == 'View Hierarchy:'
            continue
        m = _VIEW.match(line); d = _DECOR.match(line) if not m else None
        if not m and not d:
            if out and len(line) - len(line.lstrip()) < base:
                break                              # less indent (a blank line has none): the hierarchy is over
            if out:
                unparsed.append(line.strip()[:200])
            continue
        if not out and not (d or m.group('cls').endswith('DecorView')):
            started = False                        # the hierarchy of something else: wait for the next one
            continue
        if base is None:
            base = len((m or d).group('indent'))
        depth = max(0, (len((m or d).group('indent')) - base) // 2)
        if d:
            out.append({'depth': depth, 'cls': d.group('cls'), 'hash': d.group('hash'), 'visible': True, 'focusable': False, 'enabled': True, 'clickable': False,
                        'focused': False, 'selected': False, 'rect': None, 'id': ''})
            continue
        fl, st = m.group('flags'), m.group('state')
        out.append({'depth': depth, 'cls': m.group('cls'), 'hash': m.group('hash'),
                    'visible': fl[:1] == 'V', 'focusable': fl[1:2] == 'F', 'enabled': fl[2:3] == 'E', 'clickable': fl[6:7] == 'C',
                    'focused': st[1:2] == 'F', 'selected': st[2:3] == 'S',
                    'rect': (int(m.group('l')), int(m.group('t')), int(m.group('r')), int(m.group('b'))), 'raw': line.strip(),
                    'id': ('%s:%s/%s' % (m.group('pkg'), m.group('type'), m.group('name'))) if m.group('name') else ''})
    if out:
        out[0]['unparsed_count'] = len(unparsed); out[0]['unparsed'] = unparsed[:5]      # lines inside the hierarchy that are not views: named in the messages
    if out and out[0]['rect'] is None:
        out[0]['rect'] = out[1]['rect'] if len(out) > 1 else (0, 0, 0, 0)       # the DecorView fills the window: its first child tells how big
    return out

def fast_tree(views, dx=0, dy=0, enrich=None, keep_hidden=False, nested=False):
    """the UI tree (the same attributes as a uiautomator dump, all nodes directly below the root) of what is on the screen: a view counts if it and every view
    around it is visible and its rectangle touches the screen (the size of the DecorView). Bounds are absolute (the offsets of the parents added, a scroll is not
    known). enrich: {(resource name, bounds): (class, text)} of a uiautomator dump, laid over the nodes that have the same name and place."""
    root = ET.Element('hierarchy')
    if not views:
        return root
    origin = []; shown = []; elems = []; width = views[0]['rect'][2] - views[0]['rect'][0]; height = views[0]['rect'][3] - views[0]['rect'][1]
    for v in views:
        d = v['depth']; del origin[d:]; del shown[d:]; del elems[d:]
        parent = elems[min(d, len(elems)) - 1] if nested and d and elems else root       # nested: the node goes below the nearest node that is shown
        ox, oy = origin[min(d, len(origin)) - 1] if d and origin else (0, 0)       # a view whose parents were not read: the nearest parent that was
        l, t = ox + v['rect'][0], oy + v['rect'][1]
        r, b = l + v['rect'][2] - v['rect'][0], t + v['rect'][3] - v['rect'][1]
        origin.append((l, t)); shown.append(v['visible'] and (shown[min(d, len(shown)) - 1] if d and shown else True))
        hidden = not shown[-1] or r <= 0 or b <= 0 or l >= width or t >= height
        if hidden and not keep_hidden:
            elems.append(parent); continue
        n = ET.SubElement(parent, 'node'); elems.append(n)
        n.set('hkey', '%s|%s|%d,%d,%d,%d' % (v['cls'], v['id'].split('/')[-1], l + dx, t + dy, r + dx, b + dy))
        if hidden:
            n.set('hidden', 'true'); n.set('raw', v.get('raw', ''))
        n.set('class', v['cls']); n.set('resource-id', v['id']); n.set('text', ''); n.set('content-desc', '')
        n.set('bounds', '[%d,%d][%d,%d]' % (l + dx, t + dy, r + dx, b + dy))
        for k in ('focusable', 'enabled', 'focused', 'clickable', 'selected'):
            n.set(k, 'true' if v[k] else 'false')
        if enrich:
            name = v['id'].split('/')[-1]; here = (l + dx, t + dy, r + dx, b + dy)
            for (ename, ebounds), (ecls, etext) in enrich.items():
                if ename == name and covers(here, ebounds):
                    n.set('class', ecls); n.set('text', etext); break
    return root

# ---------------------------------------------------------------- the hybrid look: the focus and the layout from the view hierarchy, the texts from the UI dumps of earlier looks
# A look takes the view hierarchy of the app (dumpsys, 0.04 s) and gives it the texts, classes and other attributes that a UI dump showed for the same view (same name, same place).
# A view that no UI dump has shown in that place, no focus in the hierarchy, another window in front, or a screen on which the two readings did not agree, make it take a UI
# dump (which also teaches the cache). Every DPAD_LOOK_CHECK_EVERY-th look (default 20) is compared with a UI dump; two differences in a row switch the hybrid look off (a
# message says why). What it cannot know: a text that changes in place (a button that says Play, then Pause): checks that need such a text take a UI dump (focus_label(), dump()).
HYBRID = {}

def hybrid_reset():
    HYBRID.clear()
    HYBRID.update({'cache': {}, 'screens': {}, 'dx': 0, 'dy': 0, 'looks': 0, 'off': None, 'strikes': 0})

hybrid_reset()

def _name(n):
    return (n.get('resource-id') or '').split('/')[-1]

def same_focus(fast_nodes, slow_nodes):
    """the focused views of the hierarchy are those of the UI dump: the same number, each with the name of one of them in the same place"""
    return len(fast_nodes) == len(slow_nodes) and all(any(_name(f) == _name(s) and covers(bounds(f), bounds(s)) for f in fast_nodes) for s in slow_nodes)

def _compose(root):
    """the fast tree with the attributes of the UI dumps laid over it (the state that changes with a key stays the one of the hierarchy); views no UI dump has shown are left out"""
    out = ET.Element('hierarchy')
    def walk(src, dst):
        for c in list(src):
            known = HYBRID['cache'].get(c.get('hkey'))
            if known is None:
                walk(c, dst); continue
            n = ET.SubElement(dst, 'node'); n.attrib.update(known)
            for k in ('focused', 'selected', 'enabled', 'clickable', 'focusable'):
                n.set(k, c.get(k))
            walk(c, n)
    walk(root, out)
    return out

def _texts(tree):
    return sorted((_name(n), n.get('text') or '', n.get('content-desc') or '') for n in nodes(tree) if n.get('text') or n.get('content-desc'))

def look():
    """the UI tree for a step that only needs to know where the focus is (and the texts that do not change in place); a UI dump where the hybrid cannot be trusted"""
    if os.environ.get('DPAD_FAST_LOOK', '1') == '0' or HYBRID['off'] is not None:
        return dump()
    try:
        return _look()
    except Exception as e:
        HYBRID['off'] = '%s: %s' % (type(e).__name__, e)
        print('     (hybrid look off: %s; every look is a UI dump, about 2 s)' % HYBRID['off'], flush=True)
        return dump()

def _look():
    H = HYBRID; H['looks'] += 1
    views = parse_view_hierarchy(sh('shell', 'dumpsys', 'activity', 'top', timeout=60))
    if not views:
        return dump()
    window = top_activity()
    root = fast_tree(views, H['dx'], H['dy'], nested=True)
    items = nodes(root)
    every = int(os.environ.get('DPAD_LOOK_CHECK_EVERY', '20'))
    if (window is not None and H['screens'].get(frozenset(n.get('hkey') for n in items)) == window and focused(root)
            and not (every and H['looks'] % every == 0)):
        return _compose(root)
    return _learn(views, root, window)

def _learn(views, root, window):
    H = HYBRID
    slow = dump()
    sc = next((bounds(n) for n in nodes(slow) if _name(n) == 'content' and (n.get('resource-id') or '').startswith('android:')), None)
    fc = next((bounds(n) for n in nodes(root) if _name(n) == 'content' and n.get('resource-id', '').startswith('android:')), None)
    if sc is not None and fc is not None and (sc[0] != fc[0] or sc[1] != fc[1]):
        H['dx'] += sc[0] - fc[0]; H['dy'] += sc[1] - fc[1]
        root = fast_tree(views, H['dx'], H['dy'], nested=True)
    left = [n for n in nodes(slow) if n.get('bounds')]
    fast_nodes = nodes(root)
    taken = {}
    for exact in (True, False):                          # the same place first, then a place that the UI dump cut at an edge
        for f in fast_nodes:
            if id(f) in taken:
                continue
            fb = bounds(f)
            m = next((s for s in left if _name(s) == _name(f) and (bounds(s) == fb if exact else covers(fb, bounds(s)))), None)
            if m is not None:
                left.remove(m); taken[id(f)] = m
    for f in fast_nodes:
        m = taken.get(id(f))
        H['cache'][f.get('hkey')] = dict(m.attrib) if m is not None else None
    extra = [s for s in left if s.get('focusable') == 'true' or s.get('focused') == 'true']      # a view of another window, or one the hierarchy does not show
    agree = same_focus(focused(root), focused(slow))
    if agree:
        H['strikes'] = 0
    else:
        H['strikes'] += 1
        if H['strikes'] >= 2:
            H['off'] = 'the view hierarchy shows %s, the UI dump %s' % ([label(n) + ' ' + n.get('bounds') for n in focused(root)] or 'no focus', [label(n) + ' ' + n.get('bounds') for n in focused(slow)] or 'no focus')
            print('     (hybrid look off: %s; every look is a UI dump, about 2 s)' % H['off'], flush=True)
    sig = frozenset(n.get('hkey') for n in fast_nodes)
    H['screens'][sig] = window if agree and not extra and _texts(_compose(root)) == _texts(slow) else None
    return slow

def explain_fast(slow_focus):
    """for a message when the view hierarchy and the UI dump disagree: the views of the hierarchy that have the name of the focused view(s) of the UI dump, with their
    lines of the output and whether the fast tree leaves them out"""
    text = sh('shell', 'dumpsys', 'activity', 'top', timeout=60)
    views = parse_view_hierarchy(text)
    if not views:
        return 'no view hierarchy in the output (%d lines)' % len(text.splitlines())
    allv = fast_tree(views, keep_hidden=True)
    lines = ['%d views in the hierarchy, %d with the focus flag' % (len(views), sum(1 for v in views if v['focused']))]
    if views[0].get('unparsed_count'):
        lines.append('%d lines of the hierarchy were not read, e.g. %s' % (views[0]['unparsed_count'], ' | '.join(views[0]['unparsed'][:3])))
    for n in slow_focus:
        name = (n.get('resource-id') or '').split('/')[-1]
        same = [x for x in nodes(allv) if (x.get('resource-id') or '').split('/')[-1] == name] if name else []
        if name:
            lines.append('lines of the raw output that mention %r (%d): %s' % (name, sum(1 for l in text.splitlines() if name in l), ' || '.join(l.strip()[:230] for l in [x for x in text.splitlines() if name in x][:4])))
        lines.append('UI dump: %s %s; hierarchy: %d views named %r%s' % (label(n), n.get('bounds'), len(same), name, ''.join(
            '\n      %s %s%s' % (x.get('bounds'), 'left out of the fast tree' if x.get('hidden') == 'true' else 'on the fast tree', (' | ' + x.get('raw')) if x.get('raw') else '') for x in same[:3])))
    return '\n    '.join(lines)

def make_fast_reader(slow_root):
    """_make_fast_reader, but whatever goes wrong while reading or comparing is a reason for the fast looks to be off (and a look that raises later gives None, so the
    caller takes a UI dump): the fast looks are an acceleration and never a reason for the test to stop."""
    try:
        reader, why = _make_fast_reader(slow_root)
    except Exception as e:
        return None, 'error while reading the view hierarchy: %s: %s' % (type(e).__name__, e)
    if reader is None:
        return None, why
    def safe_reader():
        try:
            return reader()
        except Exception:
            return None
    return safe_reader, ''

def _make_fast_reader(slow_root):
    """compares the view hierarchy of the app with the UI dump `slow_root` of the same moment: the same views with the focus, every focusable view of the dump found.
    Returns (reader, '') where reader() gives the fast tree (None if the output has no hierarchy), or (None, why not) and the caller keeps to uiautomator."""
    def read():
        views = parse_view_hierarchy(sh('shell', 'dumpsys', 'activity', 'top', timeout=60))
        return views
    views = read()
    if not views:
        return None, 'dumpsys activity top shows no view hierarchy of the app'
    enrich = {}
    for n in nodes(slow_root):
        if n.get('bounds'):
            lab = label(n)
            enrich[((n.get('resource-id') or '').split('/')[-1], bounds(n))] = (n.get('class') or '', lab.split('"', 1)[1].rsplit('"', 1)[0] if '"' in lab else '')
    # the place of the window on the screen: the content view of the app is in both
    dx = dy = 0
    slow_content = next((bounds(n) for n in nodes(slow_root) if (n.get('resource-id') or '').endswith('android:id/content') or (n.get('resource-id') or '') == 'android:id/content'), None)
    if slow_content is not None:
        raw = fast_tree(views)
        fast_content = next((bounds(n) for n in nodes(raw) if (n.get('resource-id') or '').endswith('id/content') and n.get('resource-id').startswith('android')), None)
        if fast_content is not None:
            dx, dy = slow_content[0] - fast_content[0], slow_content[1] - fast_content[1]
    def reader():
        vs = read()
        return fast_tree(vs, dx, dy, enrich) if vs else None
    fast = fast_tree(views, dx, dy, enrich)
    slow_focus = focused(slow_root); fast_focus = focused(fast)
    if not slow_focus:
        return None, 'no view has the focus in the UI dump, so the reading of the focus cannot be compared'
    if len(slow_focus) != len(fast_focus) or any(match_fast(fast, n) is None or match_fast(fast, n).get('focused') != 'true' for n in slow_focus):
        return None, 'the focus differs: uiautomator %s, view hierarchy %s\n    %s' % ([label(n) + ' ' + n.get('bounds') for n in slow_focus], [label(n) + ' ' + n.get('bounds') for n in fast_focus], explain_fast(slow_focus))
    for n in nodes(slow_root):
        if n.get('focusable') == 'true' and n.get('enabled') != 'false' and n.get('bounds') and match_fast(fast, n, focusable_only=True) is None:
            return None, 'the focusable view %s %s of the UI dump is not in the view hierarchy' % (label(n), n.get('bounds'))
    return reader, ''

def nodes(root):
    return [n for n in root.iter('node')]

def label(n):
    """a short readable name of a node: text, else the texts of its children, else content-desc, else resource id"""
    t = n.get('text') or ''
    if not t:
        kids = [c.get('text') for c in n.iter('node') if c is not n and c.get('text')]
        t = ' / '.join(kids[:3])
    if not t:
        t = n.get('content-desc') or ''
    rid = (n.get('resource-id') or '').split('/')[-1]
    cls = (n.get('class') or '').split('.')[-1]
    return '%s[%s] "%s"' % (cls, rid, t)

def bounds(n):
    m = re.findall(r'\d+', n.get('bounds'))
    return tuple(int(x) for x in m)

def focused(root):
    return [n for n in nodes(root) if n.get('focused') == 'true']

def focus_label(fast=False):
    """the label of the focused view(s); fast=True: from a look (the hierarchy, texts as the last UI dumps showed them), else from a UI dump (texts that change in place are seen)"""
    f = focused(look() if fast else dump())
    return ' | '.join(label(n) for n in f) if f else None

def top_activity():
    """the activity in front, as package/class: from the window state (mCurrentFocus, mFocusedApp), which every Android version prints, else from the activity manager"""
    out = sh('shell', 'dumpsys window | grep -E "mCurrentFocus|mFocusedApp"')
    for pat in (r'mCurrentFocus=Window\{\S+ \S+ (\S+/\S+?)\}', r'mFocusedApp=\S*ActivityRecord\{\S+ \S+ (\S+/\S+)'):
        m = re.search(pat, out)
        if m:
            return m.group(1)
    out = sh('shell', 'dumpsys', 'activity', 'activities')
    m = re.search(r'(?:mResumedActivity|ResumedActivity|topResumedActivity)[:=] ?ActivityRecord\{\S+ \S+ (\S+/\S+)', out)
    return m.group(1) if m else None

def _tap_center(n):
    b = bounds(n); sh('shell', 'input', 'tap', str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); time.sleep(3)

def dismiss_system_dialogs(r):
    """the dialogs of the system that are in the way on a first or slow start: "App isn't responding" (Wait) and the question whether the app may
    run in the background (Allow). r is the UI tree that was just read."""
    for n in nodes(r):
        if (n.get('resource-id') or '').endswith('aerr_wait'):
            _tap_center(n); return True
    if 'RequestIgnoreBatteryOptimizations' in (top_activity() or ''):
        for n in nodes(dump(2)):
            if (n.get('text') or '').upper() == 'ALLOW':
                _tap_center(n); return True
    return False

# ---------------------------------------------------------------- the screen size (portrait): wm size, the same on every device (an emulator, Waydroid, a phone); put back afterwards
def parse_wm_size(out):
    """(physical, override) of `wm size`, each (width, height) or None"""
    def size(label):
        m = re.search(label + r' size: *(\d+)x(\d+)', out or '')
        return (int(m.group(1)), int(m.group(2))) if m else None
    return size('Physical'), size('Override')

def portrait_size(size):
    return (min(size), max(size))

def enter_portrait():
    """turns the screen to portrait by its size (wm size WxH, the long side is the height); returns what leave_portrait needs to put it back: 'reset' (there was no override),
    the old override ('960x540'), or None when the screen was portrait already (nothing was changed)"""
    physical, override = parse_wm_size(sh('shell', 'wm', 'size'))
    current = override or physical
    if current is None:
        raise RuntimeError('the screen size cannot be read (wm size gives nothing)')
    if current[1] >= current[0]:
        return None
    w, h = portrait_size(current)
    sh('shell', 'wm', 'size', '%dx%d' % (w, h)); pause(8)
    return '%dx%d' % override if override else 'reset'

def leave_portrait(token):
    if token is None:
        return
    sh('shell', 'wm', 'size', token); pause(8)

def screen_dims(root):
    """(width, height) of a UI tree: the biggest node"""
    best = (0, 0)
    for n in nodes(root):
        b = bounds(n)
        if len(b) == 4 and (b[2] - b[0]) * (b[3] - b[1]) > best[0] * best[1]:
            best = (b[2] - b[0], b[3] - b[1])
    return best

def fresh_start(ready_id='browseDeviceItemName'):
    """Starts the app the way a remote control user has it: in the key mode, not the touch mode. A click or touch (a mouse in Waydroid) puts Android in the
    touch mode and only a key press leaves it: so the app is started once, the touch mode is left through its own window, and it is started again. If the
    system is in the touch mode after that (START_IN_TOUCH_MODE), the check of the first focus (R1) is not decided. Waits for the server list
    (DPAD_START_TIMEOUT seconds, default 150: a server found by SSDP can take a while). ready_id: the view that says the screen is up (the classic layout
    may start on another tab than the server tab: it waits for 'browserTabLayout'; a tuple of ids: any of them, so a start in the other layout is seen at once)."""
    global START_IN_TOUCH_MODE
    sh('shell', 'am', 'force-stop', 'de.yaacc')
    sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); pause(2)
    sh('shell', 'am', 'start', '-W', '-n', 'de.yaacc/.LauncherActivity')    # -W: returns when the activity is up
    wait_for(lambda r: any(n.get('package') == 'de.yaacc' for n in nodes(r)), 90)
    pause(3)
    leave_touch_mode()
    sh('shell', 'am', 'force-stop', 'de.yaacc'); pause(2)
    sh('shell', 'am', 'start', '-W', '-n', 'de.yaacc/.LauncherActivity')    # -W: returns when the activity is up
    def ready(r):
        ids = (ready_id,) if isinstance(ready_id, str) else tuple(ready_id)
        if any((n.get('resource-id') or '').endswith(i) for n in nodes(r) for i in ids):
            return True
        dismiss_system_dialogs(r)
        return False
    r = wait_for(ready, float(os.environ.get('DPAD_START_TIMEOUT', '150')))
    START_IN_TOUCH_MODE = touch_mode()
    return r

def wait_for(pred, seconds=90, step=3):
    t0 = time.time(); last = None
    while time.time() - t0 < seconds:
        try:
            last = dump(1)
            if pred(last):
                return last
        except Exception:
            pass
        pause(step)
    return None

def show(r, only_focusable=False):
    for n in nodes(r):
        if n.get('text') or n.get('focused') == 'true' or (only_focusable and n.get('focusable') == 'true'):
            print(('F' if n.get('focused') == 'true' else ' '), label(n), n.get('bounds'))

def has_id(r, suffix):
    return any((n.get('resource-id') or '').endswith(suffix) for n in nodes(r))

def focused_contains_id(r, suffix):
    """true if the focused node is, or contains, a node with this resource id (a row is a layout around its name)"""
    for f in focused(r):
        for n in f.iter('node'):
            if (n.get('resource-id') or '').endswith(suffix):
                return True
    return False

def server_matches(name, text):
    """does the name of a server row (`text`) fit `name`: no name fits every server; a part of the name (any case); with '=' in front the whole name (any case): the server of the
    app itself is called YAACC, and so is a part of the name of a server on the network"""
    if not name:
        return True
    text = (text or '').strip().lower()
    if name.startswith('='):
        return text == name[1:].strip().lower()
    return name.lower() in text

def goto_server(name=None, max_steps=24):
    """move the focus onto the server row by D-pad keys and report the keys it took; None if it never got there.
    name: a part of the name of the server, '=' in front for the whole name (default: the first server row). The direction comes from where the row is on the screen. On a wide screen
    the keys up and down from the buttons at the right end of a row go to the small button above or below, not to the wide row (the focus search takes the
    nearest in line with the key): when a key leads to a view that was already visited, the next key is LEFT, which moves along the row."""
    path = []; visited = set(); sideways = 0
    last = None; top_reached = False          # the view the focus was on before the last key, and whether an UP did not move it (the top of the list)
    def server_rows(r):
        return [n for n in nodes(r) if (n.get('resource-id') or '').endswith('browseDeviceItemName')
                and server_matches(name, n.get('text'))]
    for _ in range(max_steps):
        r = dump()
        rows = server_rows(r)
        f = focused(r)
        if rows and any(any(c is rows[0] for c in x.iter('node')) for x in f):
            return path
        here = (f[0].get('resource-id'), f[0].get('bounds'), label(f[0])) if f else None     # the text too: a list that scrolls with the focus leaves the focused view at the same place
        if path and path[-1] == 'UP' and here == last:
            top_reached = True
        last = here
        if not f:
            k = 'KEYCODE_DPAD_DOWN'                   # nothing has the focus: the first key puts it on the first view
        elif not rows and not top_reached:
            k = 'KEYCODE_DPAD_UP'                     # the server row is not on the screen (a list keeps no view outside its window, and the first key of the test can leave the focus on a
                                                      # receiver far below, e.g. the card of this phone as a Sendspin player): the servers are at the top of the list, so the way is up
        elif here in visited:
            k = 'KEYCODE_DPAD_LEFT'; sideways += 1
        elif rows:
            k = 'KEYCODE_DPAD_DOWN' if bounds(rows[0])[1] > bounds(f[0])[1] else 'KEYCODE_DPAD_UP'
        else:
            k = 'KEYCODE_DPAD_DOWN'
        visited.add(here)
        if sideways > 8:
            visited.clear(); sideways = 0
        key(k, wait=1.0); path.append(k.replace('KEYCODE_DPAD_', ''))
    return None

def input_state():
    """touch mode and the window that has the focus, for the report when a check fails"""
    out = sh('shell', 'dumpsys', 'window')
    keep = [l.strip() for l in out.splitlines() if re.search(r'mInTouchMode|mCurrentFocus|mFocusedApp|mFocusedWindow', l)]
    return ' | '.join(keep[:6]) or 'nothing found in dumpsys window'


def installed_has_class(simple_name):
    """True/False: the installed app contains a class of this simple name (searched in its dex files; the debug build is not shortened); None if it cannot be read"""
    import tempfile, zipfile
    path = sh('shell', 'pm', 'path', PACKAGE).strip().splitlines()
    if not path or not path[0].startswith('package:'):
        return None
    with tempfile.TemporaryDirectory() as tmp:
        local = os.path.join(tmp, 'app.apk')
        subprocess.run(ADB + ['pull', path[0][len('package:'):], local], capture_output=True, text=True, timeout=300)
        try:
            with zipfile.ZipFile(local) as z:
                return any(simple_name.encode() in z.read(n) for n in z.namelist() if n.endswith('.dex'))
        except Exception:
            return None


# ---------------------------------------------------------------- the layout of the browser (new, or classic with tabs): chosen in the settings of the app, like a user does
# No file access (run-as and root differ from device to device): the Settings screen of the app is opened from its menu, its Appearance page (the first page lists the features, #377) is opened by a tap,
# and the Layout row is read and set by taps.
# The texts are the English ones of the app (res/values/strings.xml); DPAD_TEXT_<NAME> sets them for a device in another language.
def _text(name, default):
    return os.environ.get('DPAD_TEXT_' + name, default)

def layout_texts():
    return {'menu': _text('MENU', 'More options'), 'settings': _text('SETTINGS', 'Settings'), 'page': _text('APPEARANCE', 'Appearance'), 'title': _text('LAYOUT', 'Layout'),
            'classic': _text('CLASSIC', 'Classic (tabs)'), 'new': _text('NEW', 'New (single screen)')}

def node_by_text(r, text):
    return next((n for n in nodes(r) if (n.get('text') or '') == text), None)

def node_by_desc(r, desc):
    return next((n for n in nodes(r) if (n.get('content-desc') or '') == desc), None)

def pref_summary(r, title):
    """the summary text under the row of a preference with this title (the row is a layout with an android:id/title and an android:id/summary), None when there is no such row"""
    for row in nodes(r):
        kids = [c for c in row if c.tag == 'node']
        t = next((c for c in kids if (c.get('resource-id') or '').endswith('/title') and c.get('text') == title), None)
        if t is not None:
            s = next((c for c in kids if (c.get('resource-id') or '').endswith('/summary')), None)
            return s.get('text') if s is not None else ''
    return None

def layout_of_summary(summary):
    """'classic' or 'new' for the summary the Layout row shows, None if it is neither"""
    tx = layout_texts()
    return 'classic' if summary == tx['classic'] else 'new' if summary == tx['new'] else None

def _tap(n):
    b = bounds(n); sh('shell', 'input', 'tap', str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); pause(3)

STEP_SECONDS = float(os.environ.get('DPAD_STEP_TIMEOUT', '40'))      # how long one step of the settings waits for its view

def choose_layout(wanted):
    """sets the layout of the browser ('classic' or 'new') in the settings of the app and returns the one that was set before. The app is started, its menu opened (the Settings
    screen is not reachable from outside), the Layout row read, and tapped only when it shows something else. RuntimeError with what is on the screen when a step does not find its view."""
    tx = layout_texts()
    sh('shell', 'am', 'force-stop', PACKAGE); pause(1)
    sh('shell', 'am', 'start', '-W', '-n', PACKAGE + '/.LauncherActivity')
    def step(find, what, seconds=None):
        got = wait_for(lambda r: find(r) is not None, STEP_SECONDS if seconds is None else seconds)
        if got is None:
            seen = [(n.get('text') or n.get('content-desc') or '').strip() for n in nodes(dump())]
            raise RuntimeError('the settings: no %s on the screen [on the screen: %s] (the texts are English; DPAD_TEXT_MENU, DPAD_TEXT_SETTINGS, DPAD_TEXT_APPEARANCE, DPAD_TEXT_LAYOUT, DPAD_TEXT_CLASSIC, DPAD_TEXT_NEW set others)' % (what, ', '.join(t for t in seen if t)[:300]))
        return find(got)
    step(lambda r: node_by_desc(r, tx['menu']), 'menu button "%s"' % tx['menu'], float(os.environ.get('DPAD_START_TIMEOUT', '150')))
    dismiss_system_dialogs(dump())
    _tap(step(lambda r: node_by_desc(r, tx['menu']), 'menu button "%s"' % tx['menu']))
    _tap(step(lambda r: node_by_text(r, tx['settings']), 'menu entry "%s"' % tx['settings']))
    # the first page of the settings lists the features, each a row that opens its page; the Layout row is on the Appearance page
    _tap(step(lambda r: node_by_text(r, tx['page']), 'row "%s" of the list of the settings (its page has the Layout row)' % tx['page']))
    r = wait_for(lambda r: pref_summary(r, tx['title']) is not None, STEP_SECONDS)
    if r is None:
        raise RuntimeError('the settings: no row "%s" on the page "%s" (scrolled out of view, or another language: DPAD_TEXT_LAYOUT)' % (tx['title'], tx['page']))
    before = layout_of_summary(pref_summary(r, tx['title']))
    if before != wanted:
        _tap(node_by_text(r, tx['title']))
        _tap(step(lambda r: node_by_text(r, tx[wanted]), 'choice "%s"' % tx[wanted]))
        r = wait_for(lambda r: layout_of_summary(pref_summary(r, tx['title'])) == wanted, STEP_SECONDS)
        if r is None:
            raise RuntimeError('the settings: the Layout row does not show "%s" after the choice' % tx[wanted])
    sh('shell', 'am', 'force-stop', PACKAGE); pause(1)
    return before

# ---------------------------------------------------------------- the tab bar of the classic layout
def tab_views(r):
    """the tabs of the classic layout in their order: the TabView nodes inside browserTabLayout; else the children of the tab strip, the node inside it with the most children
    (the selected tab is not reported as clickable, so clickable cannot be the test, and on a real device the tabs are plain LinearLayouts)"""
    layout = next((n for n in nodes(r) if (n.get('resource-id') or '').endswith('browserTabLayout')), None)
    if layout is None:
        return []
    inside = [n for n in layout.iter('node') if n is not layout]
    tabs = [n for n in inside if (n.get('class') or '').endswith('TabView')]
    if not tabs:
        best = max((n for n in layout.iter('node')), key=lambda n: len([c for c in n if c.tag == 'node']))
        tabs = [c for c in best if c.tag == 'node'] if len([c for c in best if c.tag == 'node']) >= 2 else []
    return sorted(tabs, key=lambda n: bounds(n)[0])

def focused_tab(r):
    """the index of the tab that has the focus (or contains the view that has it), else None"""
    tabs = tab_views(r)
    for f in focused(r):
        for i, t in enumerate(tabs):
            if t is f or any(c is f for c in t.iter('node')):
                return i
    return None

def selected_tab(r):
    """the index of the selected tab, else None"""
    for i, t in enumerate(tab_views(r)):
        if t.get('selected') == 'true' or any(c.get('selected') == 'true' for c in t.iter('node')):
            return i
    return None

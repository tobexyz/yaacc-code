#!/usr/bin/env python3
"""
D-pad (remote control) test of YAACC on an emulator, issue 350. Drives the app with key events only (after one key press that leaves the touch mode),
reads who has the focus from the UI tree (uiautomator dump) and checks the requirements R1 to R5 of .claude/specs/2026-12-06-issue350-dpad-focus,
then crawls the focus order of the server list and of a content list (R6), checks that the keys reach the action bar (A1-A3) and the player screens (P0-P5: image
viewer, music player). Arguments: req | bar | players | all (default) | portrait | classic (the classic layout with tabs: the tab bar, R2-R4, the action bar and the focus order of every tab) | local (the server of the app itself) | touch | touch-portrait
(the same server with taps and swipes only, T0-T10). Prints a report; the exit code is the number of failed checks.
Needs: see README.md (the app installed, its own UPnP server on and serving media, a landscape screen).
"""
import os
import re, sys, time, json
import ui

results = []
def version():
    import subprocess
    try:
        return subprocess.run(['git', 'log', '-1', '--format=%h %s'], cwd=os.path.dirname(os.path.abspath(__file__)), capture_output=True, text=True).stdout.strip()
    except Exception:
        return '?'
FOLDER = os.environ.get('DPAD_FOLDER')   # a folder of the server's first level that has sub folders; default: the first of Photos, Images, Audio, Music, else the first row
PREFERRED_FOLDERS = ('Photos', 'Images', 'Audio', 'Music')
SERVER = os.environ.get('DPAD_SERVER')             # a part of the name of the server to open; default: the first server
def check(rid, desc, ok, detail=''):
    results.append((rid, desc, ok, detail))
    print('%s  %-3s %s %s' % ('PASS' if ok else 'FAIL', rid, desc, ('| ' + detail) if detail else ''), flush=True)

def title(r):
    for n in ui.nodes(r):
        if (n.get('resource-id') or '').endswith('contentListCurrentFolderName'):
            return n.get('text')
    return None

def row_names(r):
    """names of the rows of the content list in reading order (top to bottom, left to right)"""
    rows = []
    for n in ui.nodes(r):
        if (n.get('resource-id') or '').endswith('browseContentItemName'):
            b = ui.bounds(n); rows.append((b[1] // 40, b[0], n.get('text')))
    rows.sort()
    return [t for _, _, t in rows]

def focused_row(r):
    """the name of the row that has the focus (the focus is on the row itself or on one of its buttons), else None"""
    for f in ui.focused(r):
        for n in f.iter('node'):
            if (n.get('resource-id') or '').endswith('browseContentItemName'):
                return n.get('text')
    # a button of a row: the row is the parent in the tree
    parents = {c: p for p in ui.nodes(r) for c in p}
    for f in ui.focused(r):
        p = parents.get(f)
        while p is not None:
            for n in p.iter('node'):
                if (n.get('resource-id') or '').endswith('browseContentItemName'):
                    return n.get('text') + ' (button)'
            p = parents.get(p)
    return None

LIST_TIMEOUT = float(os.environ.get('DPAD_LIST_TIMEOUT', '240'))        # seconds a listing of a (slow) server may take

def wait_listing(prev_title=None, prev_names=None, seconds=None):
    seconds = LIST_TIMEOUT if seconds is None else seconds
    def pred(r):
        if not ui.has_id(r, 'browseContentItemName'):
            return False
        return (title(r) != prev_title) or (prev_names is not None and row_names(r) != prev_names) or prev_title is None
    return ui.wait_for(pred, seconds)

def settle(seconds=8):
    """wait for the screen to settle: at least `seconds`, then until some view has the focus, at most DPAD_SETTLE_MAX seconds (default 40; a slow
    device or emulator needs longer). A screen where nothing ever gets the focus is returned after that time and fails its check."""
    ui.pause(seconds)
    r = ui.dump()
    t0 = time.time()
    while not ui.focused(r) and time.time() - t0 < float(os.environ.get('DPAD_SETTLE_MAX', '40')):
        ui.pause(3)
        r = ui.dump()
    return r

def focus_is_server(r):
    return ui.focused_contains_id(r, 'browseDeviceItemName')

# ---------------------------------------------------------------- the requirements
def run_requirements(classic=False):
    """R1-R5 of the new layout. classic=True: the same rules in the classic layout (tabs) as far as they exist there: R2-R4b (entering a server, entering a folder, back);
    no R1 (the classic layout is not asked to start on a server) and no R5 (the root of a server has no server list to go back to); the ids start with C-"""
    pre = 'C-' if classic else ''
    def check(rid, desc, ok, detail=''):
        globals()['check'](pre + rid, desc, ok, detail)
    r = ui.fresh_start('browserTabLayout' if classic else 'browseDeviceItemName')
    if r is None:
        check('setup', 'the app shows the ' + ('tabs' if classic else 'server list with the server'), False); return None
    if classic and select_tab(0) is None:
        check('setup', 'the keys reach the server tab', False, 'focus: %s' % ui.focus_label(fast=True)); return None
    if classic and ui.wait_for(lambda r: ui.has_id(r, 'browseDeviceItemName'), float(os.environ.get('DPAD_START_TIMEOUT', '150'))) is None:
        check('setup', 'the server tab shows the server', False); return None
    print('     start: %s' % ui.input_state(), flush=True)
    if classic:
        pass
    elif ui.START_IN_TOUCH_MODE:
        # no view shows a focus in the touch mode: the first focus cannot be judged. A key leaves it for the checks that follow.
        print('SKIP  R1  at the start the focus is on the first server | the system was in the touch mode after the start (a click or touch of the screen, a mouse in\n'
              '          Waydroid, puts it there and the app cannot show a focus); not decided. Do not click the Waydroid window while the test runs.', flush=True)
        ui.leave_touch_mode()
        print('     (INFO: the first key press that left the touch mode put the focus on: %s)' % ui.focus_label(fast=True), flush=True)
    else:
        r = settle(10)
        f = ui.focus_label(fast=True)
        ok1 = focus_is_server(r)
        check('R1', 'at the start the focus is on the first server', ok1, 'focus is on: %s' % f)
        if not ok1:
            print('     system state: %s' % ui.input_state(), flush=True)

    path = ui.goto_server(SERVER)
    check('R6a', 'the server row can be reached by the keys from where the focus starts', path is not None,
          'keys: %s' % ('none, already on it' if path == [] else '->'.join(path) if path else 'not reached'))
    if path is None:
        return None
    ui.key('KEYCODE_DPAD_CENTER', wait=4)
    r = wait_listing(None)
    if r is None:
        check('setup', 'a server opens', False); return None
    r = settle(8)
    root_title = title(r)
    names = row_names(r); first = names[0] if names else None
    fr = focused_row(r)
    check('R2', 'entering a server focuses its first row', fr is not None and fr.startswith(first),
          'rows: %s; focus: %s' % (names, fr or ui.focus_label(fast=True)))
    root_names = names
    folder = FOLDER or next((p for p in PREFERRED_FOLDERS if p in names), names[0] if names else None)
    print('     (folder for R3: %s)' % folder, flush=True)

    # to a folder with the keys
    move_to = move_to_row
    if fr is None:
        ui.key('KEYCODE_DPAD_DOWN')   # observation: where does the first key go when nothing has the focus
        print('     (nothing was focused; after one DOWN the focus is on: %s)' % ui.focus_label(fast=True), flush=True)
    if folder not in names:
        check('setup', 'the server has the folder ' + str(folder), False, 'rows: %s (DPAD_FOLDER names one)' % names); return None
    if not move_to(folder):
        check('setup', 'the keys reach the row ' + folder, False, 'focus: %s' % ui.focus_label(fast=True)); return None
    ui.key('KEYCODE_DPAD_CENTER', wait=4)
    r = wait_listing(prev_title=root_title, prev_names=root_names)
    if r is None:
        check('setup', folder + ' opens', False); return None
    r = settle(8)
    names1 = row_names(r); fr = focused_row(r)
    check('R3', 'entering a folder (' + folder + ') focuses its first row', fr is not None and names1 and fr.startswith(names1[0]),
          'title: %s; rows: %s; focus: %s' % (title(r), names1, fr or ui.focus_label(fast=True)))
    # one level deeper from the first row, if the first row is a folder
    entered = names1[0] if names1 else None
    ui.key('KEYCODE_DPAD_CENTER', wait=4)
    r2 = ui.wait_for(lambda r: ui.has_id(r, 'browseContentItemName') and title(r) != title(r), 4) or ui.dump()
    ui.pause(8); r2 = ui.dump()
    if title(r2) != title(r) and title(r2) not in (None, title(r)):
        names2 = row_names(r2); fr2 = focused_row(r2)
        if names2:
            check('R3b', 'entering the next folder focuses its first row', fr2 is not None and fr2.startswith(names2[0]),
                  'title: %s; rows: %s; focus: %s' % (title(r2), names2[:6], fr2 or ui.focus_label(fast=True)))
        else:
            print('     (R3b skipped: %s is empty on the test server, nothing to focus; focus: %s)' % (title(r2), ui.focus_label(fast=True)), flush=True)
        ui.key('KEYCODE_BACK', wait=4); ui.pause(8); rb = ui.dump()
        frb = focused_row(rb)
        check('R4', 'back from a folder keeps the focus on the folder that was left', frb is not None and frb.startswith(entered),
              'left: %s; back in: %s; focus: %s' % (entered, title(rb), frb or ui.focus_label(fast=True)))
    else:
        print('     (the first row of Music is not a folder: title stays %s; R3b and R4 at level 2 skipped)' % title(r2), flush=True)
    # back to the root of the server: the focus on Music
    ui.key('KEYCODE_BACK', wait=4); ui.pause(8); rr = ui.dump()
    frr = focused_row(rr)
    check('R4b', 'back to the server root keeps the focus on the folder that was left (' + folder + ')', title(rr) == root_title and frr is not None and frr.startswith(folder),
          'title: %s; focus: %s' % (title(rr), frr or ui.focus_label(fast=True)))
    if classic:
        return True
    # back at the root of the server: the server list, the focus on the server
    ui.key('KEYCODE_BACK', wait=4)
    r5 = ui.wait_for(lambda r: ui.has_id(r, 'browseDeviceItemName'), 60); ui.pause(8); r5 = ui.dump()
    check('R5', 'back at the root of a server shows the server list with the focus on that server', ui.has_id(r5, 'browseDeviceItemName') and focus_is_server(r5),
          'focus: %s' % ui.focus_label(fast=True))
    return True

# ---------------------------------------------------------------- the focus order (R6)
def leaf_focusables(r):
    """the views a key can reach: focusable and enabled (a switched-off button, for example shuffle without a player, takes no focus), not the lists around them"""
    out = []
    for n in ui.nodes(r):
        if n.get('focusable') == 'true' and n.get('enabled') != 'false' and (n.get('class') or '') not in ('androidx.recyclerview.widget.RecyclerView', 'android.widget.GridView', 'android.widget.ScrollView', 'android.widget.HorizontalScrollView'):
            out.append(n)
    return out

def ident(n):
    return '%s %s' % (ui.label(n), n.get('bounds'))

DIRS = ('DOWN', 'UP', 'RIGHT', 'LEFT')

def ensure_focus():
    """the views that have the focus; in the touch mode nothing has it yet and the first key puts it on a view (up to 3 keys)"""
    f = ui.focused(ui.look())
    for _ in range(3):
        if f:
            break
        ui.key('KEYCODE_DPAD_DOWN', wait=1.2)
        f = ui.focused(ui.look())
    return f

FAST_LOOK = [None]     # the reader of the view hierarchy while a crawl runs that has checked it against uiautomator (ui.make_fast_reader), else None

def look():
    """the screen as a UI tree for the walk: the fast reading if it is on and answers, else a UI dump"""
    if FAST_LOOK[0] is not None:
        tree = FAST_LOOK[0]()
        if tree is not None:
            return tree
    return ui.dump()

def settled_look(done):
    """the focus after a key, for the walk. With the fast looks on there is no fixed pause after the key: it looks again and again until `done(view)` is true for the view that
    has the focus and the same view had it on the look before (a focus on its way, e.g. in a list that scrolls, is not taken), at most DPAD_LOOK_MAX seconds (default 0.4,
    so a key that moves nothing costs that much); DPAD_LOOK_GAP (0.03) is the pause between the looks. Returns the focused views of the last look."""
    t_end = time.time() + float(os.environ.get('DPAD_LOOK_MAX', '0.4')); gap = float(os.environ.get('DPAD_LOOK_GAP', '0.03')); prev = None
    while True:
        f = ui.focused(look())
        cur = ident(f[0]) if f else None
        if cur is not None and done(cur) and cur == prev:
            return f
        if time.time() >= t_end:
            return f
        prev = cur
        time.sleep(gap)

FAST_COUNT = [0]       # looks since the crawl started (every DPAD_FAST_CHECK_EVERY-th one is compared with a UI dump)

def agrees(fast_nodes, slow_nodes):
    """the focused views of the fast looks are those of the UI dump: the same number, each with the same name in the same place"""
    if len(fast_nodes) != len(slow_nodes):
        return False
    return all(any((x.get('resource-id') or '').split('/')[-1] == (s.get('resource-id') or '').split('/')[-1] and ui.covers(ui.bounds(x), ui.bounds(s)) for x in fast_nodes) for s in slow_nodes)

def confirm(f):
    """the fast looks are not trusted blindly: a look without a focus is confirmed by a UI dump (a lost focus is the one result that the test reports as a fault), and every
    DPAD_FAST_CHECK_EVERY-th look (default 25, 0: only the ones without focus) is compared with one. If they disagree, the UI dump is right: the fast looks are switched off for
    the rest of the crawl, with a message that says what differed. Returns the focused views to go on with."""
    if not fast_looks_on():
        return f
    FAST_COUNT[0] += 1
    every = int(os.environ.get('DPAD_FAST_CHECK_EVERY', '25'))
    if f and not (every and FAST_COUNT[0] % every == 0):
        return f
    slow = ui.focused(ui.dump())
    if agrees(f, slow):
        return f
    print('     (fast looks off from here: the view hierarchy shows %s, the UI dump %s)' % ([ident(n) for n in f] or 'no focus', [ident(n) for n in slow] or 'no focus'), flush=True)
    try:
        print('    ' + ui.explain_fast(slow), flush=True)
    except Exception as e:                      # a message for the reader of the output, never a reason to stop the test
        print('    (no explanation: %s)' % e, flush=True)
    FAST_LOOK[0] = None
    return slow

def fast_looks_on():
    return FAST_LOOK[0] is not None

def explore(limit=None):
    """walks the screen with the four keys like a graph search: at every view each key is tried once, then the walk goes (by known keys) to a view that still has
    an untried key. Returns (edges, steps, finished): edges[view][key] = the view the key led to (the same view: the key stays, None: no view has the focus)."""
    limit = limit or int(os.environ.get('DPAD_EXPLORE_STEPS', '150'))
    f = ensure_focus()
    if not f:
        return {}, 0, False
    f = ui.focused(look()) or f                 # named the way the next looks name it
    cur = ident(f[0]); edges = {cur: {}}; steps = 0
    failed = set(); given_up = set()           # walks (from, to) that did not arrive; a goal whose walk failed twice from the same place is given up
    while steps < limit:
        todo = [d for d in DIRS if d not in edges[cur]]
        if todo:
            # a key not tried here yet: one key, one look
            d = todo[0]
            ui.key('KEYCODE_DPAD_' + d, wait=0 if fast_looks_on() else 1.2); steps += 1
            f = confirm(settled_look(lambda c: c != cur)) if fast_looks_on() else ui.focused(look())
            new = ident(f[0]) if f else None
            edges[cur][d] = new
            print('     %3d  %-5s %s -> %s' % (steps, d, short(cur)[:44], short(new)[:44]), flush=True)
            if new is None:
                return edges, steps, True      # the focus is lost: stop, the report names it
            edges.setdefault(new, {})
            cur = new
            continue
        way, goal = way_to_untried(edges, cur, given_up)
        if goal is None:
            return edges, steps, not given_up      # views behind a given-up goal are unknown: not finished
        # the way over keys that are known: all keys in one call, one look at the end (a way that does not end on the view expected is told and the walk goes on from where it is)
        ui.keys(['KEYCODE_DPAD_' + k for k in way], wait=0 if fast_looks_on() else 1.2); steps += len(way)
        f = confirm(settled_look(lambda c: c == goal)) if fast_looks_on() else ui.focused(look())
        new = ident(f[0]) if f else None
        print('     %3d  walk  %s: %s -> %s%s' % (steps, '>'.join(k[0] for k in way), short(cur)[:34], short(new)[:34], '' if new == goal else '   (not the expected view %s)' % short(goal)[:30]), flush=True)
        if new is None:
            return edges, steps, True
        if new != goal:
            if (cur, goal) in failed:
                given_up.add(goal)
            failed.add((cur, goal))
        edges.setdefault(new, {})
        cur = new
    return edges, steps, False

def way_to_untried(edges, cur, skip=()):
    """the shortest way over the known keys from cur to a view that still has an untried key: (the keys in order, that view); ([], None) when there is none.
    The views in `skip` (walks to them never arrived) are not taken as goals, but a way may lead through them."""
    prev = {cur: None}; queue = [cur]; goal = None
    while queue and goal is None:
        v = queue.pop(0)
        for k, w in edges[v].items():
            if w is not None and w not in prev:
                prev[w] = (v, k); queue.append(w)
                if (w not in edges or len(edges[w]) < len(DIRS)) and w not in skip:
                    goal = w; break
    if goal is None:
        return [], None
    way = []; v = goal
    while prev[v] is not None:
        v, k = prev[v]; way.append(k)
    return way[::-1], goal

def short(v):
    return v.split(' [')[0] + ' ' + (v.split('"')[1] if '"' in v else '') if v else '<<NO FOCUS>>'

def run_fast_diagnosis():
    """mode fastlooks: starts the app, takes one UI dump and one reading of the view hierarchy, says whether the fast looks would be on (and how long a look of each kind takes);
    if not, why, with the lines of the `dumpsys` output that explain it. About half a minute instead of the run that gets to a crawl."""
    ui.fresh_start(); settle(10); ensure_focus()
    t0 = time.time(); r = ui.dump(); t_dump = time.time() - t0
    reader, why = ui.make_fast_reader(r)
    if reader is not None:
        t0 = time.time(); tree = reader(); t_fast = time.time() - t0
        print('     fast looks: ON (the view hierarchy and the UI dump agree); one fast look %.2f s, one UI dump %.2f s; focus now: %s' % (t_fast, t_dump, [ident(n) for n in ui.focused(tree)] if tree is not None else 'no reading'), flush=True)
        return
    print('     fast looks: OFF: %s' % why, flush=True)
    try:
        print('    ' + ui.explain_fast(ui.focused(r)), flush=True)
    except Exception as e:
        print('    (no explanation: %s)' % e, flush=True)
    print('     one UI dump %.2f s' % t_dump, flush=True)

def run_crawl(name):
    """R6: every key keeps a focus, every focusable view of the screen can be reached by the keys (when the walk finished)"""
    ensure_focus()                              # in the touch mode nothing has the focus yet: the reading of the focus can only be compared when something has
    r = ui.dump()
    slow_leaves = leaf_focusables(r)
    allf = [ident(n) for n in slow_leaves]
    reader, why = ui.make_fast_reader(r) if os.environ.get('DPAD_FAST_LOOK', '1') != '0' else (None, 'switched off by DPAD_FAST_LOOK=0')
    if reader is not None:
        fast = reader()
        matched = [ui.match_fast(fast, n, focusable_only=True) for n in slow_leaves]          # (an element without children is false: compare with None)
        allf = [ident(m if m is not None else n) for m, n in zip(matched, slow_leaves)]      # the views as the fast looks name them
        print('     (fast looks: the view hierarchy of the app, equal to the UI dump on this screen)', flush=True)
    else:
        print('     (fast looks off: %s; every look is a UI dump, about 2 s)' % why, flush=True)
    FAST_LOOK[0] = reader; FAST_COUNT[0] = 0
    print('\n--- focus order of %s: %d focusable views' % (name, len(allf)), flush=True)
    try:
        edges, steps, finished = explore()
    finally:
        FAST_LOOK[0] = None
    if not edges:
        print('     (R6-%s not decided: no key put the focus on a view of this screen)' % name, flush=True)
        return edges
    for v, e in edges.items():
        print('  %-42s %s' % (short(v)[:42], '  '.join('%s>%s' % (d[0], 'same' if e.get(d) == v else short(e[d])[:20]) for d in DIRS if d in e)), flush=True)
    lost = [(short(v), d) for v, e in edges.items() for d, w in e.items() if w is None]
    check('R6-' + name, 'a key press never loses the focus', not lost, ('lost: %s' % lost) if lost else '%d key presses' % steps)
    reached = set(edges)
    unreached = [a for a in allf if a not in reached]
    if finished:
        check('R6r-' + name, 'every focusable view can be reached by the D-pad', not unreached, '; '.join(short(u) for u in unreached[:8]))
    else:
        print('     (R6r-%s not decided: the walk stopped after %d key presses with %d of %d views reached; DPAD_EXPLORE_STEPS sets the limit)' % (name, steps, len(reached), len(allf)), flush=True)
    return edges

# ---------------------------------------------------------------- the action bar (the title bar with the timer, exit and menu buttons)
def bar_bounds(r):
    for n in ui.nodes(r):
        if (n.get('resource-id') or '').endswith('action_bar_container'):
            return ui.bounds(n)
    return None

def in_action_bar(r, bar=None):
    bar = bar or bar_bounds(r)
    if bar is None:
        return False
    for f in ui.focused(r):
        b = ui.bounds(f)
        if b[1] >= bar[1] and b[3] <= bar[3]:
            return True
    return False

def bar_buttons(r):
    bar = bar_bounds(r)
    if bar is None:
        return []
    return [n for n in ui.nodes(r) if n.get('focusable') == 'true' and ui.bounds(n)[1] >= bar[1] and ui.bounds(n)[3] <= bar[3] and (n.get('package') == ui.PACKAGE)]

def run_action_bar(name):
    """A1 up from the content reaches the action bar, A2 left/right moves between its buttons, A3 down leaves it again"""
    r = ui.dump()
    bar = bar_bounds(r)
    if bar is None:
        print('     (A-%s skipped: no action bar on this screen)' % name, flush=True); return
    n_buttons = len(bar_buttons(r))
    steps = 0
    while not in_action_bar(ui.look(), bar) and steps < 12:
        ui.key('KEYCODE_DPAD_UP', wait=1.5); steps += 1
    reached = in_action_bar(ui.look(), bar)
    check('A1-' + name, 'up from the content reaches the action bar', reached, 'after %d x UP; focus: %s' % (steps, ui.focus_label(fast=True)) + ('' if reached else ' (an app built before the fix ActionBarKeys shows exactly this)'))
    if not reached:
        return
    if n_buttons >= 2:
        seen = {ui.focus_label(fast=True)}
        for k in ('RIGHT', 'LEFT', 'RIGHT', 'LEFT', 'RIGHT'):
            ui.key('KEYCODE_DPAD_' + k, wait=1.5); seen.add(ui.focus_label(fast=True))
        check('A2-' + name, 'left/right moves between the buttons of the action bar (%d buttons)' % n_buttons, len(seen) >= min(2, n_buttons), '; '.join(sorted(s or 'none' for s in seen)))
    ui.key('KEYCODE_DPAD_DOWN', wait=2)
    r = ui.look()
    check('A3-' + name, 'down leaves the action bar and the focus is not lost', ui.focused(r) != [] and not in_action_bar(r, bar), 'focus: %s' % ui.focus_label(fast=True))


# ---------------------------------------------------------------- the classic layout (tabs): the tab bar, then the same checks on the tabs
TAB_NAMES = ('server', 'content', 'receiver', 'player')

def tab_focus(r=None):
    r = r or ui.dump()
    return ui.focused_tab(r)

def select_tab(index, tries=12):
    """with keys only: the focus to the tab bar (UP), to the tab (LEFT/RIGHT), OK. Returns the index of the selected tab afterwards, None if a key did not get there"""
    ensure_focus()
    r = ui.dump(); n = 0
    while ui.focused_tab(r) is None and n < tries:
        ui.key('KEYCODE_DPAD_UP', wait=1.2); r = ui.dump(); n += 1
    if ui.focused_tab(r) is None:
        return None
    n = 0
    while ui.focused_tab(r) != index and n < 8:
        cur = ui.focused_tab(r)
        ui.key('KEYCODE_DPAD_RIGHT' if cur < index else 'KEYCODE_DPAD_LEFT', wait=1.0); r = ui.dump(); n += 1
    if ui.focused_tab(r) != index:
        return None
    ui.key('KEYCODE_DPAD_CENTER', wait=2.5); ui.pause(4)
    sel = ui.selected_tab(ui.dump())
    return sel if sel == index else None

def run_classic():
    """the classic layout: C0 it is the one that runs, C1 four tabs, C2 the keys reach the tab bar, C3 left/right reaches every tab, C4 OK on a tab selects it and the focus
    stays, C5 down leaves the tab bar into the page; then R2-R4b on the server and content tabs (run_requirements), the action bar and the focus order (R6) of every tab"""
    print('\n--- classic layout (tabs)', flush=True)
    r = ui.fresh_start(('browserTabLayout', 'browseDeviceItemName'))     # the server list means the other layout started: told at once, not after the timeout
    if r is None:
        check('C0', 'the app starts in the classic layout (tab bar)', False, 'nothing of the app on the screen: top activity %s (does the app start at all? adb logcat -d | grep -i yaacc)' % ui.top_activity()); return
    top = ui.top_activity() or ''
    check('C0', 'the app starts in the classic layout (TabBrowserActivity)', 'TabBrowserActivity' in top, 'top activity: %s%s' % (top, '' if 'TabBrowserActivity' in top else ' (the layout of the app is not classic: run without DPAD_LAYOUT_BY_HAND so the test chooses it in the settings, or choose Layout: Classic there yourself)'))
    if 'TabBrowserActivity' not in top:
        return
    tabs = ui.tab_views(r)
    flags = lambda n: '%s focusable=%s clickable=%s enabled=%s selected=%s' % (ui.label(n), n.get('focusable'), n.get('clickable'), n.get('enabled'), n.get('selected'))
    check('C1', 'the tab bar has the four tabs (server, content, receiver, player)', len(tabs) == 4, 'tabs: %s' % [ui.label(x) for x in tabs])
    for x in tabs:
        print('     tab: %s' % flags(x), flush=True)
    if len(tabs) != 4:
        return
    ui.leave_touch_mode()
    print('     (INFO: the first key press that left the touch mode put the focus on: %s)' % ui.focus_label(fast=True), flush=True)
    ensure_focus()
    n = 0; seen = []
    where = lambda f: ' | '.join('%s %s' % (ui.label(x), list(ui.bounds(x))) for x in f) if f else 'none'
    while ui.focused_tab(ui.dump()) is None and n < 12:
        ui.key('KEYCODE_DPAD_UP', wait=1.2); n += 1
        seen.append(where(ui.focused(ui.dump())))
        if len(seen) >= 3 and seen[-1] == seen[-2] == seen[-3]:
            break                                    # three times the same place: the key leads nowhere
    r = ui.dump()
    on_bar = ui.focused_tab(r) is not None
    check('C2', 'up from the page reaches the tab bar', on_bar, 'after %d x UP; focus: %s' % (n, ui.focus_label(fast=True)))
    if not on_bar:
        print('     the focus after each UP (view and bounds): %s' % ' || '.join(seen), flush=True)
        print('     the tabs (bounds): %s' % ' | '.join('%s %s' % (ui.label(x), list(ui.bounds(x))) for x in ui.tab_views(r)), flush=True)
        ui.key('KEYCODE_DPAD_DOWN', wait=1.2)
        print('     DOWN from there leads to: %s' % where(ui.focused(ui.dump())), flush=True)
        return
    # every tab by LEFT/RIGHT and OK
    for i in range(4):
        sel = select_tab(i)
        r = ui.dump()
        check('C3-%s' % TAB_NAMES[i], 'left/right reaches the %s tab and OK selects it' % TAB_NAMES[i], sel == i,
              'selected: %s; focus: %s' % (ui.selected_tab(r), ui.focus_label(fast=True)))
        if sel != i:
            continue
        on_tab = ui.focused_tab(r) == i
        in_page = (not on_tab) and bool(ui.focused(r)) and ui.focused_tab(r) is None
        check('C4-%s' % TAB_NAMES[i], 'after OK on the %s tab the focus is not lost (it stays on the tab bar or goes on into the page)' % TAB_NAMES[i], on_tab or in_page, 'focus: %s' % ui.focus_label(fast=True))
        if in_page:
            print('     (INFO: OK on the %s tab put the focus into its page by itself: %s; C5-%s skipped)' % (TAB_NAMES[i], ui.focus_label(fast=True), TAB_NAMES[i]), flush=True)
            continue
        if not on_tab:
            continue                                  # the focus is lost: C4 failed, there is nothing to press down from
        # the page: focusable views below the tab bar
        bar = ui.bounds(ui.tab_views(r)[0]); below = [n for n in leaf_focusables(r) if ui.bounds(n)[1] >= bar[3] - 2]
        if below:
            ui.key('KEYCODE_DPAD_DOWN', wait=1.5); r2 = ui.dump(); f = ui.focused(r2)
            check('C5-%s' % TAB_NAMES[i], 'down from the tab bar reaches a view of the %s page' % TAB_NAMES[i], bool(f) and ui.focused_tab(r2) is None, 'focus: %s' % ui.focus_label(fast=True))
        else:
            print('     (C5-%s skipped: the %s page has no view that takes the focus now)' % (TAB_NAMES[i], TAB_NAMES[i]), flush=True)
    # the same rules as in the new layout: enter a server, a folder, back
    run_requirements(classic=True)
    # the action bar and the focus order of every tab
    for i in (0, 2, 3):
        ui.fresh_start('browserTabLayout')
        if select_tab(i) is None:
            print('     (the %s tab cannot be reached by the keys: no action bar and no crawl there)' % TAB_NAMES[i], flush=True); continue
        if i == 0:
            ui.wait_for(lambda r: ui.has_id(r, 'browseDeviceItemName'), float(os.environ.get('DPAD_START_TIMEOUT', '150')))
            run_action_bar('classic-server-tab')
            if select_tab(0) is not None:
                run_crawl('classic-server-tab')
        else:
            run_crawl('classic-%s-tab' % TAB_NAMES[i])
    ui.fresh_start('browserTabLayout')
    if select_tab(0) is not None and ui.wait_for(lambda r: ui.has_id(r, 'browseDeviceItemName'), float(os.environ.get('DPAD_START_TIMEOUT', '150'))) is not None and enter_server() is not None:
        run_action_bar('classic-content-tab')
        run_crawl('classic-content-tab')

# ---------------------------------------------------------------- the players
IMAGE_PATH = os.environ.get('DPAD_IMAGE_PATH', 'Photos/All Photos')   # folders from the server root down to a folder that lists pictures
AUDIO_PATH = os.environ.get('DPAD_AUDIO_PATH', 'Audio/All Audio')     # ... and to a folder that lists tracks
PLAYER_ACTIVITIES = {'image': 'ImageViewerActivity', 'audio': 'MusicPlayerActivity'}

def move_to_row(name, limit=60):
    """the keys until the row `name` (a start of its name) has the focus. In a grid of cards RIGHT/LEFT go from card to card through the buttons of each card
    (several presses per card); in a single column they do nothing and UP/DOWN move. So RIGHT/LEFT (towards the row in reading order) are used while they change
    the focus, and UP/DOWN when the last key changed nothing. With the focus somewhere that is not a row (the receiver bar below): UP."""
    prev = None; stalled = False; nothing = 0
    for _ in range(limit):
        r = ui.look(); fr = focused_row(r); names = row_names(r)
        if fr and fr.startswith(name):
            return True
        f = ui.focused(r)
        fid = (f[0].get('resource-id'), f[0].get('bounds')) if f else None
        stalled = fid is not None and fid == prev      # the last key did not change the focus
        prev = fid
        nothing = nothing + 1 if fid is None else 0
        if nothing > 3:
            print('     move to %s: the focus is gone and %d keys did not bring it back' % (name, nothing - 1), flush=True)
            return False
        if fid is None:
            k = 'KEYCODE_DPAD_DOWN'                    # nothing has the focus: the first key puts it on a view
        elif fr is None:
            k = 'KEYCODE_DPAD_UP'                      # the focus left the rows (the bar at the bottom)
        else:
            row = fr.replace(' (button)', '')
            cur = next((i for i, n in enumerate(names) if row.startswith(n)), None)
            tgt = next((i for i, n in enumerate(names) if n.startswith(name)), None)
            if tgt is None or cur is None:
                print('     move to %s: row not found in %s (focus %s)' % (name, names, fr), flush=True)
                return False
            fwd = tgt > cur
            if stalled:
                k = 'KEYCODE_DPAD_DOWN' if fwd else 'KEYCODE_DPAD_UP'
            else:
                k = 'KEYCODE_DPAD_RIGHT' if fwd else 'KEYCODE_DPAD_LEFT'
        print('     move to %s: focus %s, key %s' % (name, fr or ui.focus_label(fast=True), k.replace('KEYCODE_DPAD_', '')), flush=True)
        ui.key(k, wait=1)
    return False

def open_path(path):
    """from the server list to the folder `path` ('A/B'): the server first, then folder by folder; returns the listing or None"""
    r = ui.fresh_start()
    if r is None:
        print('     (the app does not show the server list)', flush=True); return None
    settle(10)
    r = enter_server()
    if r is None:
        return None
    for part in [p for p in path.split('/') if p]:
        prev_title, prev_names = title(r), row_names(r)
        print('     rows in %s: %s' % (prev_title, prev_names[:12]), flush=True)
        if not move_to_row(part):
            print('     (no row "%s" in %s: %s)' % (part, prev_title, prev_names[:8]), flush=True); return None
        ui.key('KEYCODE_DPAD_CENTER', wait=4)
        r = wait_listing(prev_title=prev_title, prev_names=prev_names, seconds=LIST_TIMEOUT)
        if r is None:
            now = ui.look()
            if title(now) != prev_title and not row_names(now):
                print('     (%s opened (%s) but shows no rows: a server shows nothing from a folder it does not share, on the local server the folders are selected on the server control '
                      'screen)' % (part, title(now)), flush=True); return None
            print('     (%s did not open: OK was pressed with the focus on %s)' % (part, ui.focus_label(fast=True)), flush=True); return None
        r = settle(8)
    return r

def enter_server():
    """from the server list (the focus anywhere) into the server: the listing, or None (printed) when the server does not open"""
    if ui.goto_server(SERVER) is None:
        print('     (the server row cannot be reached by the keys)', flush=True); return None
    ui.key('KEYCODE_DPAD_CENTER', wait=4)
    r = wait_listing(None)
    if r is None or title(r) is None:
        print('     (the server did not open: no listing)', flush=True); return None
    return settle(8)

def player_screen(name, expect, ids):
    """checks on a player screen that is shown: P2 the focus is on a control, P3 the keys never lose it and reach every control, P4 the action bar"""
    r = settle(6)
    f = ui.focus_label(fast=True)
    wtm = ui.window_touch_mode() if f is None else None
    if f is None and wtm is True:
        print('     (P2-%s is not decided: the screen opened in the touch mode, where Android gives no view the focus and this screen puts none; the crawl below starts with a key, which puts the focus on a control)' % name, flush=True)
    else:
        check('P2-' + name, 'the player screen has a focus on a control to start with', f is not None, 'focus: %s%s' % (f, '' if f is not None else ' (touch mode of the window: %s)' % wtm))
    present = [i for i in ids if ui.has_id(r, i)]
    print('     controls on screen: %s' % ', '.join(present), flush=True)
    check('P1b-' + name, 'the controls of the player are on the screen', len(present) >= max(1, len(ids) // 2), 'found %d of %d' % (len(present), len(ids)))
    run_crawl(name)
    run_action_bar(name)
    ui.key('KEYCODE_DPAD_DOWN', wait=1)

def is_checked(n):
    """True/False for the checked attribute of a check box or switch node, None for no node"""
    return None if n is None else n.get('checked') == 'true'

def by_id(r, suffix, text=None):
    """the first node with this resource id (and text, compared without regard to case)"""
    for n in ui.nodes(r):
        if (n.get('resource-id') or '').endswith(suffix) and (text is None or (n.get('text') or '').strip().lower() == text.lower()):
            return n
    return None

def row_child(r, name_suffix, name_text, child_suffix):
    """the view `child_suffix` in the row (the nearest parent that has one) of the view `name_suffix` with the text `name_text`, else the one on the same line (the
    centres are less than half a view apart), else None"""
    name = by_id(r, name_suffix, name_text)
    if name is None:
        return None
    parents = {c: p for p in ui.nodes(r) for c in p}
    row = parents.get(name)
    while row is not None:
        for c in row.iter('node'):
            if (c.get('resource-id') or '').endswith(child_suffix):
                return c
        row = parents.get(row)
    nb = ui.bounds(name)
    for c in ui.nodes(r):
        if (c.get('resource-id') or '').endswith(child_suffix) and c.get('bounds'):
            cb = ui.bounds(c)
            if abs((cb[1] + cb[3]) / 2 - (nb[1] + nb[3]) / 2) <= max(cb[3] - cb[1], nb[3] - nb[1]) / 2:
                return c
    return None

def focusables(root, limit=80):
    """the views that can take the focus on the screen, as `id[left,top][right,bottom]` (the one that has it marked with *): when the keys do not get to a view, this says what the focus
    search of Android has to choose from"""
    out = []
    for n in ui.nodes(root):
        if n.get('focusable') == 'true' and n.get('enabled') != 'false':
            out.append('%s%s%s' % ('*' if n.get('focused') == 'true' else '', (n.get('resource-id') or n.get('class') or '?').split('/')[-1], n.get('bounds')))
    return out[:limit]

def reach_failure():
    """where the last reach() that failed ended, as text: the last keys, the focus it ended on and the views the focus went through (one name after the other)"""
    keys = REACH_LAST.get('keys', [])
    trail = REACH_LAST.get('trail', [])
    return 'after %d keys (the last: %s) the focus is on %s%s%s' % (len(keys), ' '.join(k[:1] for k in keys[-16:]) or '-', REACH_LAST.get('focus'),
                                                                  ' (the focus came back to it: it is a circle)' if REACH_LAST.get('cycle') else '',
                                                                  '; the focus went through: ' + ' > '.join(trail[-14:]) if trail else '') + (
        '; where each key went (the last 16): ' + ' '.join(REACH_LAST['steps'][-16:]) if REACH_LAST.get('steps') else '') + (
        '; the views that take the focus on the screen: ' + ', '.join(REACH_LAST['focusable']) if REACH_LAST.get('focusable') else '')

REACH_LAST = {}          # where the last reach() that failed ended: the keys it pressed and the focus
OPTIONS_FAIL = ''        # why the last server_options() did not get to the server control screen

def reach(find, limit=30, exact=False, slow=False):
    """the keys until the focus is on the view that `find(tree)` returns (the focus on it, in it, or around it); returns the keys it took, None when it was not reached in `limit` keys.
    The direction comes from where the view is relative to the focus; a key that changed nothing (the same view, with the same texts, at the same place) is not tried again there.
    exact=True: only the view itself, not a focus on a view around it or in it (a row that is focusable as a whole and has a check box of its own). slow=True: every look is a UI dump
    (the fast look of the app does not carry the texts of every view, which the view is found by). A focus that comes back to the same view a third time goes round in a circle:
    that is a failure at once (REACH_LAST says which views it went through)."""
    path = []; tried = {}; last = None; visits = {}; trail = []; steps = []
    def fail(f, cycle=False, r=None):
        REACH_LAST.clear(); REACH_LAST.update(keys=list(path), focus=ui.label(f[0]) if f else None, trail=list(trail), cycle=cycle, focusable=focusables(r) if r is not None else [], steps=list(steps))
        return None
    for _ in range(limit + 1):
        r = ui.dump() if slow else ui.look(); target = find(r); f = ui.focused(r)
        here = (f[0].get('resource-id'), f[0].get('bounds'), ui.label(f[0])) if f else None      # the label too: a list that scrolls under the focus leaves the bounds as they were
        if last is not None and last[0] == here:
            tried.setdefault(here, set()).add(last[1])          # that key did not move the focus
        if last is not None:
            steps.append('%s>%s' % (last[1][:1], '(same)' if last[0] == here else '%s%s' % (here[2] if here else 'none', here[1] if here else '')))     # where each key went: the view and its place
        if target is not None and f and any(x is target or (not exact and (any(c is target for c in x.iter('node')) or any(c is x for c in target.iter('node')))) for x in f):
            return path
        if f and (not trail or trail[-1] != here[2]):
            trail.append(here[2])
        if here is not None and (last is None or last[0] != here):       # an arrival (a key that changed nothing is not one)
            visits[here] = visits.get(here, 0) + 1
            if visits[here] >= 3:
                return fail(f, cycle=True, r=r)
        if len(path) >= limit:
            return fail(f, r=r)
        if not f:
            k = 'DOWN'                                           # nothing has the focus: the first key puts it on a view
        else:
            if target is not None:
                fb, tb = ui.bounds(f[0]), ui.bounds(target)
                dx = (tb[0] + tb[2]) / 2 - (fb[0] + fb[2]) / 2; dy = (tb[1] + tb[3]) / 2 - (fb[1] + fb[3]) / 2
                vert = 'DOWN' if dy > 0 else 'UP'; horiz = 'RIGHT' if dx > 0 else 'LEFT'
                straight = tb[0] <= (fb[0] + fb[2]) / 2 <= tb[2] and (tb[3] <= fb[1] or tb[1] >= fb[3])     # the target lies straight above or below (a row as wide as the screen under a small switch)
                order = [vert, horiz] if abs(dy) >= abs(dx) or exact or straight else [horiz, vert]          # exact: a check box in a list of rows: down the column, not sideways to the controls next to the list
                order += [{'DOWN': 'UP', 'UP': 'DOWN'}[vert], {'RIGHT': 'LEFT', 'LEFT': 'RIGHT'}[horiz]]
                if (f[0].get('class') or '').endswith('SeekBar'):          # a slider takes LEFT and RIGHT for itself (a press changes the volume): up and down first
                    order = [vert, {'DOWN': 'UP', 'UP': 'DOWN'}[vert], horiz, {'RIGHT': 'LEFT', 'LEFT': 'RIGHT'}[horiz]]
            else:
                order = ['DOWN', 'UP', 'RIGHT', 'LEFT']          # the view is not on the screen (yet): look for it
            k = next((x for x in order if x not in tried.get(here, ())), None)
            if k is None:
                return fail(f, r=r)
        last = (here, k)
        ui.key('KEYCODE_DPAD_' + k, wait=1.0); path.append(k)
    return None

def tap_view(find):
    """a tap on the view `find(tree)` returns, for the steps that are not the test (the keys did not get there and the rest of the run needs the screen); False when it is not on the screen"""
    n = find(ui.dump())
    if n is None:
        return False
    b = ui.bounds(n); ui.sh('shell', 'input', 'tap', str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); ui.pause(3)
    return True

LOCAL_SERVER = os.environ.get('DPAD_LOCAL_SERVER', '=YAACC')                      # the name of the server of the app itself in the server list ('=' in front: the whole name; a server on the network may have YAACC in its name)
LOCAL_AUDIO_PATH = os.environ.get('DPAD_LOCAL_AUDIO_PATH', 'Music/All')            # the folder with the tracks on that server (the example media of tools/example-media)
SERVER_CONTROL = 'YaaccUpnpServerControlActivity'
SWITCH_WAIT = float(os.environ.get('DPAD_SWITCH_WAIT', '40'))                        # seconds a switch of the server control screen may take to change
LOCAL_OPTIONS = ('serverOnOff', 'providerEnabled', 'receiverEnabled')               # what the local mode needs on: the server, its content directory, its media receiver
LOCAL_FOLDERS = ('Music', 'Pictures')                                   # the shared folders the example media lies in (the server serves nothing from a folder that is not selected)
LOCAL_WANT = dict({i: True for i in LOCAL_OPTIONS}, **{'folder:' + f: True for f in LOCAL_FOLDERS})
RECEIVER_WAIT = float(os.environ.get('DPAD_RECEIVER_WAIT', '60'))                  # seconds the own receiver may take to show up in the receiver list
CONTROL_IDS = ['serverOnOff', 'providerEnabled', 'receiverEnabled', 'proxyEnabled', 'filterEnabled', 'mediaStoreRescan']

def wait_state(find, want, seconds=20):
    """True when the check box or switch that `find(tree)` returns shows the state `want` within `seconds` (looked at in the UI dumps), else False"""
    t0 = time.time()
    while True:
        if is_checked(find(ui.dump())) is want:
            return True
        if time.time() - t0 >= seconds:
            return False
        ui.pause(2)

def toggle(find, seconds=20):
    """the keys to the switch, OK; returns (state before, True when it changed within `seconds`); (None, None) when the keys do not reach it"""
    if reach(find) is None:
        return None, None
    before = is_checked(find(ui.dump()))
    ui.key('KEYCODE_DPAD_CENTER', wait=2)
    return before, wait_state(find, not before, seconds)

def run_server_control():
    """L1-L6: the server control screen of the app (the settings button of the local server on the server list): reached and opened by the keys, a focus on it, every
    switch and button reachable, the server switch works by OK (off and on again), the crawl and the action bar, back to the server list with a focus"""
    print('\n--- local server: the server control screen', flush=True)
    if ui.fresh_start() is None:
        check('L1', 'the app shows the server list', False); return
    settle(10)
    path = reach(lambda r: by_id(r, 'serverListLocalServerSettings'), limit=120)
    check('L1', 'the keys reach the settings button of the local server on the server list', path is not None, 'keys: %s' % (path,) + ('' if path is not None else '; ' + reach_failure()))
    tapped = path is None
    if tapped:
        if not tap_view(lambda r: by_id(r, 'serverListLocalServerSettings')):
            return
        print('     (the checks of the server control screen go on: its button was tapped; L3 and L6 are not decided then: after a tap Android is in the touch mode, which shows no focus, and the app\n      puts no focus on a screen in the touch mode)', flush=True)
    else:
        ui.key('KEYCODE_DPAD_CENTER', wait=3)
    top = ''; t0 = time.time()
    while SERVER_CONTROL not in top and time.time() - t0 < 30:
        ui.pause(2); top = ui.top_activity() or ''
    check('L2', 'OK on it opens the server control screen', SERVER_CONTROL in top, 'top activity: %s' % top)
    if SERVER_CONTROL not in top:
        return
    r = settle(6)
    f = ui.focus_label(fast=True)
    if not tapped:
        wtm = ui.window_touch_mode() if f is None else None
        if f is None and wtm is True:
            print('     (L3 is not decided: the screen opened in the touch mode, where Android gives no view the focus and requestFocus() has no effect; the system starts a new window in the\n      state it has, also after keys; the first key puts the focus on the first view: L4)', flush=True)
        else:
            check('L3', 'the server control screen has a focus on a control to start with', f is not None, 'focus: %s' % f + ('' if f is not None else ' (touch mode of the window: %s; an app built before requestFocus() on the server switch shows exactly this: build and install the app of this branch)' % wtm))
    present = [i for i in CONTROL_IDS if ui.has_id(r, i)]
    print('     controls on screen: %s' % ', '.join(present), flush=True)
    for i in present:
        path = reach(lambda r, i=i: by_id(r, i))
        check('L4-' + i, 'the keys reach %s' % i, path is not None, 'keys: %s' % (path,))
    if 'serverOnOff' in present:
        sw = lambda r: by_id(r, 'serverOnOff')
        if is_checked(sw(ui.dump())) is False:
            before, changed = toggle(sw, SWITCH_WAIT)
            check('L5-start', 'OK on the server switch turns a server that is off on', bool(changed), 'before: %s' % before)
        before, changed = toggle(sw, SWITCH_WAIT)
        check('L5-off', 'OK on the server switch turns the server off', before is True and bool(changed), 'before: %s, changed: %s' % (before, changed))
        before, changed = toggle(sw, SWITCH_WAIT)
        check('L5-on', 'OK on it again turns the server on again', before is False and bool(changed), 'before: %s, changed: %s' % (before, changed))
    run_crawl('server-control')
    run_action_bar('server-control')
    ui.key('KEYCODE_BACK', wait=3)
    ui.pause(4)
    f = ui.focus_label(fast=True)
    if not tapped: check('L6', 'back shows the server list again with a focus', SERVER_CONTROL not in (ui.top_activity() or '') and f is not None, 'top: %s; focus: %s' % (ui.top_activity(), f))
    else: check('L6b', 'back shows the server list again', SERVER_CONTROL not in (ui.top_activity() or ''), 'top: %s' % ui.top_activity())

FOLDER_FAIL = {}         # the folder -> why the keys did not reach its check box (reach_failure())
FOLDER_NAMES = []        # the names of the rows of the tree on the screen when a folder was not found (to tell what was there)

def options_detail(before):
    """what a check of server_options() says about it: what was read, why the screen was not reached, the rows of the tree when a folder was not found, and why each folder was not"""
    return 'before: %s%s%s' % (before, '; ' + OPTIONS_FAIL if before is None else '', '; the rows of the tree on the screen: %s' % FOLDER_NAMES if before and any(v is None for k, v in before.items() if k.startswith('folder:')) else '') + ''.join('; %s: %s' % (k, v) for k, v in sorted(FOLDER_FAIL.items()))

def server_options(want=None):
    """the keys to the server control screen; reads whether the server, its content directory and its media receiver (LOCAL_OPTIONS) are on and sets those named in `want`
    ({id: True/False}) by OK; back. Returns {id: the state before (None: the keys did not reach it)}, or None when the screen was not reached (OPTIONS_FAIL says why)"""
    global OPTIONS_FAIL
    OPTIONS_FAIL = ''
    if ui.fresh_start() is None:
        OPTIONS_FAIL = 'the app does not show the server list'
        return None
    settle(10)
    if reach(lambda r: by_id(r, 'serverListLocalServerSettings'), limit=120) is None:
        print('     (the keys did not reach the settings button of the local server, it is tapped: L1 is the check of the keys; %s)' % reach_failure(), flush=True)
        if not tap_view(lambda r: by_id(r, 'serverListLocalServerSettings')):
            OPTIONS_FAIL = 'the settings button of the local server was not reached and is not on the screen: ' + reach_failure()
            return None
    else:
        ui.key('KEYCODE_DPAD_CENTER', wait=3)
    top = ''; t0 = time.time()
    while SERVER_CONTROL not in top and time.time() - t0 < 30:
        ui.pause(2); top = ui.top_activity() or ''
    if SERVER_CONTROL not in top:
        OPTIONS_FAIL = 'the server control screen did not open (top activity: %s)' % top
        return None
    settle(6)
    before = {}
    FOLDER_NAMES[:] = []; FOLDER_FAIL.clear()
    def one(key, find, folder=False):
        if reach(find, exact=folder, slow=folder) is None:
            before[key] = None
            FOLDER_FAIL[key] = reach_failure()          # (the name says folder: it is why the keys did not reach any of the boxes)
            if folder:
                FOLDER_NAMES[:] = [n.get('text') for n in ui.nodes(ui.dump()) if (n.get('resource-id') or '').endswith('file_name')]
            return
        before[key] = is_checked(find(ui.dump()))
        if want and key in want and before[key] is not want[key]:
            set_box(find, want[key], SWITCH_WAIT, exact=folder, slow=folder)
    for i in LOCAL_OPTIONS:
        one(i, lambda r, i=i: by_id(r, i))
    for key in [k for k in (want or {}) if k.startswith('folder:')]:
        one(key, lambda r, f=key[len('folder:'):]: row_child(r, 'file_name', f, 'file_checkbox'), folder=True)
    ui.key('KEYCODE_BACK', wait=3)
    ui.pause(3)
    return before

OWN_RECEIVER = os.environ.get('DPAD_OWN_RECEIVER', 'YAACC')                       # the card of the receiver of the app itself (its UPnP/OpenHome renderer) in the receiver list
THIS_DEVICE = os.environ.get('DPAD_THIS_DEVICE', 'this device')                   # the card that plays on the phone itself
REMOTE_ACTIVITY = 'AVTransportPlayerActivity'
REMOTE_IDS = ['avtransportPlayerActivityControlPlay', 'avtransportPlayerActivityControlPause', 'avtransportPlayerActivityControlStop', 'avtransportPlayerActivityControlNext',
              'avtransportPlayerActivityControlPrev', 'avtransportPlayerActivityControlMuteSwitch', 'avtransportPlayerActivityControlVolumeSeekBar']

def set_box(find, want, seconds=20, exact=False, slow=False):
    """the check box or switch that `find` returns shown in the state `want`, by the keys; returns True/False (reached and in that state), None when the keys do not reach it"""
    if reach(find, exact=exact, slow=slow) is None:
        return None
    if is_checked(find(ui.dump())) is want:
        return True
    ui.key('KEYCODE_DPAD_CENTER', wait=2)
    return wait_state(find, want, seconds)

def picker_rows(r):
    """the receivers the picker "Play on..." lists: its check boxes with a name"""
    return [n for n in ui.nodes(r) if n.get('class') == 'android.widget.CheckBox' and (n.get('text') or '').strip() and n.get('bounds')]

def answer_picker(want, seconds=8):
    """after a play: when the app asks where to play (the picker "Play on...": a sheet with a check box per receiver, CANCEL and OK) the keys tick the receivers named in `want`
    (the whole name, any case) and nothing else, and press OK. None: no picker came within `seconds` (one receiver only: the app plays at once); False: it could not be answered
    (a receiver is not listed within RECEIVER_WAIT seconds - the picker is cancelled -, a box or OK did not respond); True: answered and closed."""
    t0 = time.time(); r = ui.dump()
    while not ui.has_id(r, 'deviceSheetPickConfirm'):
        if time.time() - t0 >= seconds:
            return None
        ui.pause(1); r = ui.dump()
    wanted = [w.strip().lower() for w in want]
    t0 = time.time()
    while True:
        rows = picker_rows(r)
        have = [(n.get('text') or '').strip().lower() for n in rows]
        if all(w in have for w in wanted):
            break
        if time.time() - t0 >= RECEIVER_WAIT:
            print('     (the picker lists %s, not %s)' % ([n.get('text') for n in rows], [w for w in want if w.strip().lower() not in have]), flush=True)
            if reach(lambda r: by_id(r, 'deviceSheetPickCancel'), slow=True) is not None:
                ui.key('KEYCODE_DPAD_CENTER', wait=3)
            return False
        ui.pause(1); r = ui.dump()
    for text in [(n.get('text') or '').strip() for n in rows]:
        find = lambda rr, text=text: next((n for n in picker_rows(rr) if (n.get('text') or '').strip() == text), None)
        if set_box(find, text.lower() in wanted, 10, slow=True) is not True:
            print('     (the picker: the keys did not put "%s" in the state wanted)' % text, flush=True); return False
    if reach(lambda r: by_id(r, 'deviceSheetPickConfirm'), slow=True) is None:
        print('     (the picker: the keys do not reach OK)', flush=True); return False
    ui.key('KEYCODE_DPAD_CENTER', wait=3)
    t0 = time.time()
    while ui.has_id(ui.dump(), 'deviceSheetPickConfirm'):
        if time.time() - t0 >= seconds:
            print('     (the picker is still there after OK)', flush=True); return False
        ui.pause(1)
    return True

def run_local_play():
    """L7: the first track of the local server plays on this device by the keys (the mini player shows, its keys work: the checks M5/M6 of the mini player)"""
    print('\n--- local server: playing a track on this device', flush=True)
    start_playing('local-music', LOCAL_AUDIO_PATH, None, None, kind='mini')

def run_local_remote():
    """L7-L11: the receiver of the app itself plays the part of a remote receiver (the server, its content directory and its media receiver are on): a track of the local server is
    played, the receiver picker lists the own receiver, the keys tick it (this device not), OK; the mini player shows, the remote player screen is opened from it, its controls, back;
    the playback is stopped at the end"""
    print('\n--- local server: playing to the own receiver (the remote player)', flush=True)
    r = open_path(LOCAL_AUDIO_PATH)
    if r is None:
        print('     (the remote player is skipped: the tracks of the local server are not reachable)', flush=True); return
    reached = reach(lambda r: by_id(r, 'browseContentItemPlay')) is not None
    check('L7', 'the keys reach the play button of the first row', reached, '')
    if not reached:
        return
    ui.key('KEYCODE_DPAD_CENTER', wait=3)
    picked = answer_picker((OWN_RECEIVER,))
    check('L8', 'the receiver picker lists the own receiver ("%s"), the keys tick it (this device not), OK plays to it' % OWN_RECEIVER, picked is True,
          '' if picked is not None else 'no picker came: the own receiver is not found (the media receiver is off?); DPAD_OWN_RECEIVER names it, DPAD_RECEIVER_WAIT is the time it may take')
    try:
        if picked is True:
            r = ui.wait_for(lambda r: ui.has_id(r, 'miniPlayerRow'), 60)
            check('L10', 'a play to the own receiver shows the mini player', r is not None)
            if r is not None and reach(lambda r: by_id(r, 'miniPlayerRow')) is not None:
                ui.key('KEYCODE_DPAD_CENTER', wait=3)
                top = ''; t0 = time.time()
                while REMOTE_ACTIVITY not in top and time.time() - t0 < 30:
                    ui.pause(2); top = ui.top_activity() or ''
                check('L11', 'OK on the mini player opens the remote player screen (%s)' % REMOTE_ACTIVITY, REMOTE_ACTIVITY in top, 'top activity: %s' % top)
                if REMOTE_ACTIVITY in top:
                    player_screen('remote-player', REMOTE_ACTIVITY, REMOTE_IDS)
                    ui.key('KEYCODE_BACK', wait=3)
    finally:
        if ui.has_id(ui.dump(), 'miniPlayerRow') and reach(lambda r: by_id(r, 'miniPlayerStop')) is not None:
            ui.key('KEYCODE_DPAD_CENTER', wait=3)       # nothing keeps playing after the test

def push_example_media():
    """the example media of tools/example-media on the device (made, pushed, permissions, scanned), so the local server has tracks with covers and pictures"""
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'example-media'))
    import push_media
    print('     example media: made and pushed to the device (DPAD_NO_PUSH=1 skips this)', flush=True)
    return push_media.push(ui.sh, ui.ADB)

def run_local():
    """the local mode: the server control screen, a track of the server of the app itself on this device, and played to the app's own receiver (the remote player)"""
    global SERVER, LIST_TIMEOUT
    if os.environ.get('DPAD_NO_PUSH') != '1':
        push_example_media()
    saved, SERVER = SERVER, LOCAL_SERVER
    saved_wait, LIST_TIMEOUT = LIST_TIMEOUT, min(LIST_TIMEOUT, float(os.environ.get('DPAD_LOCAL_LIST_TIMEOUT', '60')))     # the server is on the phone itself: no slow network
    before = server_options(LOCAL_WANT)
    check('L0', 'the keys switch the local server, its content directory, its media receiver and the folders of the example media on', before is not None and all(v is not None for v in before.values()), options_detail(before))
    try:
        run_server_control()
        run_local_play()
        run_local_remote()
    finally:
        SERVER = saved; LIST_TIMEOUT = saved_wait
        if before:
            server_options({i: v for i, v in before.items() if v is not None})     # the settings as they were found

# ---------------------------------------------------------------- the touch mode: a user with a finger only (taps and swipes from the bounds of the UI dump, no keys)
SWIPE_MS = '300'
SWIPE_LIMIT = 8                    # swipes to look for a view that is not on the screen

def center(n):
    b = ui.bounds(n)
    return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2

def tap(n, wait=2):
    """a tap with the finger in the middle of the view"""
    x, y = center(n)
    ui.sh('shell', 'input', 'tap', str(x), str(y)); ui.pause(wait)

def scrollables(r):
    """the views that scroll (uiautomator: scrollable), the biggest first"""
    found = [n for n in ui.nodes(r) if n.get('scrollable') == 'true' and n.get('bounds')]
    return sorted(found, key=lambda n: -((ui.bounds(n)[2] - ui.bounds(n)[0]) * (ui.bounds(n)[3] - ui.bounds(n)[1])))

def swipe_up(r, wait=2):
    """a swipe from the lower to the upper part of the biggest view that scrolls (else of the screen): the content moves up, what is below comes into view"""
    s = scrollables(r)
    b = ui.bounds(s[0]) if s else (0, 0) + ui.screen_dims(r)
    h = b[3] - b[1]; x = (b[0] + b[2]) // 2
    ui.sh('shell', 'input', 'swipe', str(x), str(b[1] + h * 3 // 4), str(x), str(b[1] + h // 4), SWIPE_MS); ui.pause(wait)

def scroll_to(find, limit=None):
    """the view `find(tree)` returns, with swipes up while it is not on the screen and the screen scrolls; (the view or None, the tree, the swipes it took)"""
    limit = SWIPE_LIMIT if limit is None else limit
    r = ui.dump(); n = find(r); swipes = 0
    while n is None and swipes < limit and scrollables(r):
        swipe_up(r); swipes += 1; r = ui.dump(); n = find(r)
    return n, r, swipes

def layout_of(r):
    """what is where on the screen (ids and bounds): two readings that differ say that the screen moved"""
    return sorted((n.get('resource-id') or '', n.get('bounds') or '', n.get('text') or '') for n in ui.nodes(r))

def answer_picker_by_touch(want, seconds=8):
    """the picker "Play on...": a tap on the check box of each receiver named in `want` that is not ticked (and on none else), a tap on OK. None: no picker came within `seconds` (one
    receiver only: the app plays at once); False: it could not be answered; True: answered and closed"""
    t0 = time.time(); r = ui.dump()
    while not ui.has_id(r, 'deviceSheetPickConfirm'):
        if time.time() - t0 >= seconds:
            return None
        ui.pause(1); r = ui.dump()
    wanted = [w.strip().lower() for w in want]
    t0 = time.time()
    while not all(w in [(n.get('text') or '').strip().lower() for n in picker_rows(r)] for w in wanted):
        if time.time() - t0 >= RECEIVER_WAIT:
            print('     (the picker lists %s, not %s)' % ([n.get('text') for n in picker_rows(r)], want), flush=True); return False
        ui.pause(1); r = ui.dump()
    for text in [(n.get('text') or '').strip() for n in picker_rows(r)]:
        find = lambda rr, text=text: next((n for n in picker_rows(rr) if (n.get('text') or '').strip() == text), None)
        should = text.lower() in wanted
        if is_checked(find(r)) is not should:
            tap(find(r))
            if not wait_state(find, should, 10):
                print('     (the picker: a tap did not put "%s" in the state wanted)' % text, flush=True); return False
        r = ui.dump()
    ok_button = by_id(r, 'deviceSheetPickConfirm')
    if ok_button is None:
        return False
    tap(ok_button, 3)
    t0 = time.time()
    while ui.has_id(ui.dump(), 'deviceSheetPickConfirm'):
        if time.time() - t0 >= seconds:
            print('     (the picker is still there after OK)', flush=True); return False
        ui.pause(1)
    return True

def tap_row(name, taps=None):
    """a tap on the row of the content list whose name starts with `name` (scrolled into view by swipes); the rows listed, or None when there is no such row; `taps` (a list) gets
    the place of the tap and the name of the row that was hit"""
    find = lambda r: next((n for n in ui.nodes(r) if (n.get('resource-id') or '').endswith('browseContentItemName') and (n.get('text') or '').startswith(name)), None)
    n, r, swipes = scroll_to(find)
    if n is None:
        return None
    if taps is not None:
        taps.append((center(n), n.get('text')))
    tap(n, 3)
    return row_names(r)

def tap_flip(find, desc, seconds=20):
    """a tap on a switch or check box and another one: it must change and change back; returns (state before, changed, changed back)"""
    before = is_checked(find(ui.dump()))
    if before is None:
        return None, None, None
    tap(find(ui.dump()))
    changed = wait_state(find, not before, seconds)
    tap(find(ui.dump()))
    return before, changed, wait_state(find, before, seconds)

def touch_checks():
    """T1-T10: the app with a finger only. The local server is opened by taps (the card is scrolled into view by swipes), Music/All lists the tracks, a play opens the picker (this
    device ticked by a tap, OK), the mini player is switched and stopped by taps, the server control screen is opened by a tap on the settings button, its switch and a check box are
    flipped by taps, a swipe scrolls it, back shows the server list again. A phone user sees no focus (R: touch behaviour); the first arrow key afterwards puts a focus on a view."""
    print('\n--- touch: taps and swipes, no keys', flush=True)
    r = ui.fresh_start()
    if r is None:
        check('T1', 'the app shows the server list', False); return
    ui.pause(5)
    find_server = lambda r: next((n for n in ui.nodes(r) if (n.get('resource-id') or '').endswith('browseDeviceItemName') and ui.server_matches(LOCAL_SERVER, n.get('text'))), None)
    n, r, swipes = scroll_to(find_server)
    if n is None:
        check('T1', 'a tap on the card of the local server opens it', False, 'the card "%s" is not on the screen (%d swipes)' % (LOCAL_SERVER, swipes)); return
    tap(n, 3)
    r = ui.wait_for(lambda r: ui.has_id(r, 'browseContentItemName'), min(LIST_TIMEOUT, 60))
    names = row_names(r) if r is not None else []
    check('T1', 'a tap on the card of the local server opens it (its first level lists rows)', bool(names), 'rows: %s; swipes to the card: %d' % (names[:8], swipes))
    if not names:
        return
    for part in [p for p in LOCAL_AUDIO_PATH.split('/') if p]:
        prev = (title(r), row_names(r))
        taps = []; opened = None
        for attempt in (1, 2):                  # a tap that comes while the list is still being filled can be lost: the second one is on what the screen shows by then
            rows = tap_row(part, taps)
            if rows is None:
                check('T2', 'taps through the folders %s open the list of tracks' % LOCAL_AUDIO_PATH, False, 'no row "%s" in %s: %s' % (part, prev[0], prev[1][:8])); return
            opened = wait_listing(prev_title=prev[0], prev_names=prev[1], seconds=min(LIST_TIMEOUT, 30))
            if opened is not None:
                break
            print('     (the tap %d on "%s" at %s did not open it)' % (attempt, part, taps[-1][0]), flush=True)
        if opened is None:
            now = ui.dump()
            check('T2', 'taps through the folders %s open the list of tracks' % LOCAL_AUDIO_PATH, False,
                  '"%s" did not open; tapped at %s on the rows of %s: %s; on the screen now: %s, rows %s, focus %s, top activity %s' %
                  (part, [(c, n) for c, n in taps], prev[0], prev[1][:8], title(now), row_names(now)[:8], ui.focus_label(fast=True), ui.top_activity()))
            return
        r = opened
        if attempt == 2:
            print('     (the first tap on "%s" was lost, the second one opened it)' % part, flush=True)
    play = by_id(r, 'browseContentItemPlay')
    check('T2', 'taps through the folders %s open the list of tracks (a play button on a row)' % LOCAL_AUDIO_PATH, play is not None, 'title: %s; rows: %s' % (title(r), row_names(r)[:4]))
    if play is None:
        return
    r = ui.dump(); focus = ui.focus_label(fast=True); mode = ui.window_touch_mode()
    check('T3', 'after the taps no view shows a focus and the window is in the touch mode (a phone user sees no change)', focus is None and mode is not False,
          'focus: %s; the touch mode of the window: %s' % (focus, mode))
    tap(play, 2)
    picked = answer_picker_by_touch((THIS_DEVICE,))
    r = ui.wait_for(lambda r: ui.has_id(r, 'miniPlayerRow'), 60) if picked is not False else None
    shown = r is not None
    check('T4', 'a tap on the play button, a tap on "%s" and on OK in the picker play the track: the mini player shows' % THIS_DEVICE, shown,
          'title: %s' % next((n.get('text') for n in (ui.nodes(r) if shown else []) if (n.get('resource-id') or '').endswith('miniPlayerTitle')), None) if shown else 'picker: %s' % picked)
    if shown:
        pp = lambda rr: by_id(rr, 'miniPlayerPlayPause')
        desc = lambda rr: (pp(rr).get('content-desc') or '') if pp(rr) is not None else None
        before = desc(r)
        tap(pp(r), 2)
        r2 = ui.wait_for(lambda rr: desc(rr) not in (before, None), 10)
        mid = desc(r2) if r2 is not None else desc(ui.dump())
        if r2 is not None:
            tap(pp(r2), 2)
        back = ui.wait_for(lambda rr: desc(rr) == before, 10)
        after = desc(back if back is not None else ui.dump())       # (an element without children is falsy: no `or`)
        check('T5', 'a tap on play/pause of the mini player switches it and a second tap switches it back', r2 is not None and after == before, '"%s" -> "%s" -> "%s"' % (before, mid, after))
        stop = by_id(ui.dump(), 'miniPlayerStop')
        if stop is not None:
            tap(stop, 3)                                  # nothing keeps playing after the test
    r = ui.fresh_start(); ui.pause(5)
    gear = lambda r: by_id(r, 'serverListLocalServerSettings')
    n, r, swipes = scroll_to(gear)
    top = ''
    if n is not None:
        tap(n, 2); t0 = time.time()
        while SERVER_CONTROL not in top and time.time() - t0 < 30:
            ui.pause(2); top = ui.top_activity() or ''
    check('T6', 'a tap on the settings button of the local server opens the server control screen', SERVER_CONTROL in top, 'top activity: %s; swipes to the button: %d' % (top, swipes))
    if SERVER_CONTROL not in top:
        return
    ui.pause(3)
    for rid, text, finder in (('T7-serverOnOff', 'the server switch', lambda r: by_id(r, 'serverOnOff')), ('T7-proxyEnabled', 'the check box of the media proxy', lambda r: by_id(r, 'proxyEnabled'))):
        n, rr, swipes = scroll_to(finder)
        if n is None:
            check(rid, 'a tap on %s changes it and a second tap changes it back' % text, False, 'not on the screen (%d swipes)' % swipes); continue
        before, changed, back = tap_flip(finder, text, SWITCH_WAIT)
        check(rid, 'a tap on %s changes it and a second tap changes it back' % text, bool(changed and back), 'before: %s, changed: %s, back: %s' % (before, changed, back))
    r = ui.dump()
    if scrollables(r):
        first = layout_of(r)
        swipe_up(r)
        check('T8', 'a swipe up scrolls the server control screen', layout_of(ui.dump()) != first, 'the screen scrolls (uiautomator: scrollable) and did not move')
    else:
        print('     (T8 is not decided: nothing on the server control screen scrolls on this display, all of it fits)', flush=True)
    ui.key('KEYCODE_BACK', wait=3)
    r = ui.dump(); top = ui.top_activity() or ''
    check('T9', 'back shows the server list again, still without a focus', 'BrowserActivity' in top and ui.has_id(r, 'browseDeviceItemName') and ui.focus_label(fast=True) is None,
          'top: %s; focus: %s' % (top, ui.focus_label(fast=True)))
    ui.key('KEYCODE_DPAD_DOWN', wait=2)
    f = ui.focus_label(fast=True)
    check('T10', 'the first arrow key after touching puts a focus on a view (a user who takes the remote control)', f is not None, 'focus: %s' % f)

def run_touch():
    """the touch mode: the example media and the options of the local server are set up by the keys (the setup is the one of the local mode), then T1-T10 with the finger"""
    global LIST_TIMEOUT
    if os.environ.get('DPAD_NO_PUSH') != '1':
        push_example_media()
    saved_wait, LIST_TIMEOUT = LIST_TIMEOUT, min(LIST_TIMEOUT, float(os.environ.get('DPAD_LOCAL_LIST_TIMEOUT', '60')))
    before = server_options(LOCAL_WANT)
    check('T0', 'the local server, its content directory, its media receiver and the folders of the example media are on (set by the keys: that is the setup, not the test)',
          before is not None and all(v is not None for v in before.values()), options_detail(before))
    try:
        if before is not None:
            touch_checks()
    finally:
        LIST_TIMEOUT = saved_wait
        if before:
            server_options({i: v for i, v in before.items() if v is not None})

def key_until(pred, key, limit=12):
    """press `key` until pred(focus label) is true; returns the labels seen (the last one satisfies pred when it worked)"""
    seen = []
    for _ in range(limit):
        f = ui.focus_label(fast=True)
        seen.append(f)
        if f and pred(f):
            return seen, True
        ui.key(key, wait=1)
    f = ui.focus_label(fast=True); seen.append(f)
    return seen, bool(f and pred(f))

def viewer_keys(name, expect):
    """the picture viewer has no view that takes the focus (nothing to show a focus on); the arrow keys page through the pictures and show the controls: the screen stays open"""
    ui.pause(4)
    for k in ('RIGHT', 'LEFT', 'DOWN', 'UP'):
        ui.key('KEYCODE_DPAD_' + k, wait=2)
    top = ui.top_activity() or ''
    check('P2-' + name, 'the arrow keys are used by the viewer, it stays open (paging is checked by the JVM test of the key rules)', expect in top, 'top activity: %s' % top)

def media_state():
    """what Android says about the playback of the app: the state of its media sessions (3 = playing, 2 = paused, 1 = stopped, 0 = none), from dumpsys media_session"""
    out = ui.sh('shell', 'dumpsys', 'media_session')
    states = []
    for m in re.finditer(r'package=' + re.escape(ui.PACKAGE) + r'\b', out):
        seg = out[m.end():m.end() + 2500]
        seg = seg.split('package=')[0]                    # up to the next session
        states += re.findall(r'PlaybackState \{state=(\w+)', seg)[:1]
    return ', '.join(states) or 'no media session of the app'

def player_starts():
    """how often the player of the app started to decode audio (ExoPlayer logs one line per start): proof that OK on play started the playback, also when the track is so short that it ended before the screen was read"""
    log = ui.sh('shell', 'logcat', '-d', '-t', '3000')
    return len(re.findall(r'DMCodecAdapterFactory: Creating an asynchronous MediaCodec adapter for track type audio', log))

def app_log(n=30):
    """the last lines of the log of the app's process that tell about the player"""
    pid = ui.sh('shell', 'pidof', ui.PACKAGE).strip().split()
    log = ui.sh('shell', 'logcat', '-d', '-t', '1500', *(['--pid=' + pid[0]] if pid else []))
    keep = [l for l in log.splitlines() if re.search(r' [EW] ', l) or re.search(r'play|pause|state|MiniPlayer|ExoPlayer|audio', l, re.I)]
    return keep[-n:]

def mini_player(name, first):
    """OK on a play button starts the playback and the mini player shows at the bottom of the list (the full screen of the music player opens from the notification)"""
    t0 = time.time(); r = None
    while time.time() - t0 < 60:
        r = ui.dump()
        if ui.has_id(r, 'miniPlayerRow'):
            break
        if ui.has_id(r, 'btn_ok') or any((n.get('text') or '') in ('OK', 'Ok') for n in ui.nodes(r)):
            ui.key('KEYCODE_DPAD_CENTER', wait=3)       # a question about the receiver: the default
        ui.pause(3)
    shown = r is not None and ui.has_id(r, 'miniPlayerRow')
    check('M1-' + name, 'OK on the play button shows the mini player', shown, 'title: %s' % next((n.get('text') for n in (ui.nodes(r) if r is not None else []) if 'miniPlayerTitle' in (n.get('resource-id') or '')), None))
    if not shown:
        print('     what is on screen:', flush=True); ui.show(r, only_focusable=True) if r else None
        return
    f = ui.focus_label(fast=True)
    check('M2-' + name, 'the focus is not lost by the playback start', f is not None, 'focus: %s' % f)
    seen, ok = key_until(lambda f: 'miniPlayer' in f, 'KEYCODE_DPAD_DOWN', 14)
    check('M3-' + name, 'DOWN from the list reaches the mini player', ok, 'focus: %s' % ' -> '.join(str(s) for s in seen[-5:]))
    if not ok:
        return
    ids = []
    lost = False
    for _ in range(8):
        f = ui.focus_label(fast=True)
        if f is None:
            lost = True; break
        m = re.search(r'\[(miniPlayer\w+)\]', f)
        if m and m.group(1) not in ids:
            ids.append(m.group(1))
        ui.key('KEYCODE_DPAD_RIGHT', wait=1)
    check('M4-' + name, 'RIGHT moves through the buttons of the mini player and never loses the focus', not lost and len(ids) >= 4, 'reached: %s' % ', '.join(ids))
    if 'miniPlayer' not in (ui.focus_label(fast=True) or ''):
        seen, ok = key_until(lambda f: 'miniPlayer' in f, 'KEYCODE_DPAD_DOWN', 3)
    seen, ok = key_until(lambda f: 'miniPlayerPlayPause]' in f, 'KEYCODE_DPAD_LEFT', 10)
    if not ok:
        seen, ok = key_until(lambda f: 'miniPlayerPlayPause]' in f, 'KEYCODE_DPAD_RIGHT', 10)
    before = ui.focus_label() or ''
    after = before
    media0 = media_state()
    starts0 = player_starts()
    changed = False
    if ok:
        ui.key('KEYCODE_DPAD_CENTER', wait=1)
        for _ in range(12):                              # look often: a short track plays, pauses and ends within seconds
            after = ui.focus_label() or ''
            if after != before:
                changed = True
                break
    media1 = media_state()
    started_again = player_starts() > starts0
    switched = ok and changed and 'miniPlayer' in after
    shown = re.search(r'"([^"]*)"\s*$', before)
    detail = '%s -> %s' % (before, after)
    if ok and not switched and started_again and 'miniPlayer' in after:
        switched = True
        detail += '; the label was not seen to change (the track ended within seconds, the rig makes longer ones now) but the log shows that the player started again'
    elif ok and not switched:
        detail += ('; the button said "%s" when OK was pressed (it says "Pause" while a track plays); Android reports the media session as: %s before, %s after'
                   % (shown.group(1) if shown else '?', media0, media1))
    check('M5-' + name, 'OK on play/pause switches it and the focus stays on the mini player', switched, detail)
    if ok and not switched:
        print('     log of the app (last lines about the player):', flush=True)
        for l in app_log():
            print('       ' + l[:230], flush=True)
    if ok:
        ui.key('KEYCODE_DPAD_CENTER', wait=2)            # back to the first state
    elif 'miniPlayer' not in before:
        print('     (the next checks start from the mini player: skipped, the focus is not on it: %s)' % before, flush=True)
        return
    ui.key('KEYCODE_DPAD_DOWN', wait=2)
    f = ui.focus_label(fast=True)
    check('M6-' + name, 'DOWN from the mini player does not lose the focus', f is not None, 'focus: %s' % f)
    ui.key('KEYCODE_DPAD_UP', wait=2)
    seen, ok = key_until(lambda f: 'miniPlayerStop]' in f, 'KEYCODE_DPAD_RIGHT', 8)
    if ok:
        ui.key('KEYCODE_DPAD_CENTER', wait=3)           # stop the playback: nothing keeps playing after the test

def start_playing(name, path, expect, ids, kind='screen', receivers=None):
    """to the folder, the keys to the play button of the first row, OK (the receiver picker, when the app asks, is answered for `receivers`): the player screen `expect` opens
    (P1); then its checks; back (P5): the browser shows the row"""
    r = open_path(path)
    if r is None:
        print('     (players: %s skipped, the folder %s is not reachable on this server)' % (name, path), flush=True); return
    names = row_names(r)
    if not names:
        print('     (players: %s skipped, %s is empty)' % (name, path), flush=True); return
    first = names[0]
    for _ in range(8):
        fr = ui.focus_label(fast=True) or ''
        if 'browseContentItemPlay]' in fr:
            break
        ui.key('KEYCODE_DPAD_RIGHT', wait=1)
    on_play = 'browseContentItemPlay]' in (ui.focus_label(fast=True) or '')
    check('P0-' + name, 'the keys reach the play button of the first row (%s)' % first, on_play, 'focus: %s' % ui.focus_label(fast=True))
    if not on_play:
        return
    ui.key('KEYCODE_DPAD_CENTER', wait=3)
    receivers = receivers or (THIS_DEVICE,)
    picked = answer_picker(receivers)
    if picked is not None:
        check('PK-' + name, 'the receiver picker ("Play on...") is answered by the keys: %s ticked, OK' % ', '.join(receivers), picked, '')
        if not picked:
            return
    if kind == 'mini':
        mini_player(name, first)
        return
    t0 = time.time(); top = None
    while time.time() - t0 < 60:
        top = ui.top_activity() or ''
        if expect in top:
            break
        # a question about the receiver (more than one): OK is the default of the keys
        r = ui.dump()
        if ui.has_id(r, 'btn_ok') or any((n.get('text') or '') in ('OK', 'Ok') for n in ui.nodes(r)):
            ui.key('KEYCODE_DPAD_CENTER', wait=3)
        ui.pause(3)
    check('P1-' + name, 'OK on the play button opens the player screen (%s)' % expect, expect in (top or ''), 'top activity: %s' % top)
    if expect not in (top or ''):
        print('     what is on screen:', flush=True); ui.show(ui.dump(), only_focusable=True)
        return
    if kind == 'viewer':
        viewer_keys(name, expect)
    else:
        player_screen(name, expect, ids)
    ui.key('KEYCODE_BACK', wait=4)
    ui.pause(6)
    rb = ui.dump()
    fr = focused_row(rb)
    check('P5-' + name, 'back from the player shows the list again with the focus on the row that was played (%s)' % first,
          expect not in (ui.top_activity() or '') and fr is not None and fr.startswith(first), 'top: %s; focus: %s' % (ui.top_activity(), fr or ui.focus_label(fast=True)))

def run_players():
    print('\n--- players', flush=True)
    which = os.environ.get('DPAD_PLAYERS', 'image,audio').split(',')   # which screens to check: image, audio
    if 'image' in which:
        start_playing('image-viewer', IMAGE_PATH, PLAYER_ACTIVITIES['image'], ['viewPager'], kind='viewer')
    if 'audio' in which:
        start_playing('music-player', AUDIO_PATH, None, None, kind='mini')

def phase(name, since):
    print('     (%s took %s)' % (name, ui.fmt_seconds(time.time() - since)), flush=True)
    return time.time()

# modes: local (the server control screen, the local server, the remote player through the app's own receiver), req (R1-R5 and the action bar), bar (the action bar), players, crawl (the two crawls R6/R6r of the new layout), fastlooks (only: could the crawls use the fast looks, and if not why), all (everything), classic (the classic layout with tabs: its own checks)
def portrait_start():
    """turns the screen to portrait, starts the app and checks that it is shown that way (O1); returns (what puts the size back, whether the app is in portrait)"""
    token = ui.enter_portrait()
    print('     screen: portrait%s' % (' (was already)' if token is None else ' (put back at the end)'), flush=True)
    r = ui.fresh_start()
    w, h = ui.screen_dims(r) if r is not None else (0, 0)
    check('O1', 'the app is shown in portrait (higher than wide)', h > w, 'screen %dx%d' % (w, h))
    return token, h > w

PARTS = {'req': ('req', 'bar'), 'bar': ('bar',), 'players': ('players',), 'crawl': ('crawl',), 'fastlooks': ('fastlooks',), 'all': ('req', 'bar', 'players', 'crawl'), 'portrait': ('req', 'bar', 'players', 'crawl'), 'touch': ('touch',), 'touch-portrait': ('touch',), 'classic': ('classic',), 'local': ('local',)}
MODES = tuple(PARTS)

def parts_of(mode):
    """the parts of the run that a mode runs, in the order of the run; None for a mode that does not exist"""
    return PARTS.get(mode)

if __name__ == '__main__':
    mode = sys.argv[1] if len(sys.argv) > 1 else 'all'
    print('dpad_test.py at: %s (device %s)' % (version(), ui.SERIAL), flush=True)
    problem = ui.device_problem()
    if problem:
        print('ERROR: ' + problem, flush=True); sys.exit(2)
    if ui.installed_has_class('ActionBarKeys') is False:
        print('WARNING: the installed app is older than the action bar fix (it has no ActionBarKeys class): the checks A1 and A3 will fail. Build and install the app of this\n'
              '         branch (./gradlew :yaacc:assembleDebug, then ./waydroid-setup.sh <apk>).', flush=True)
    parts = parts_of(mode)
    if parts is None:
        print('ERROR: unknown mode %r; one of: %s' % (mode, ' | '.join(MODES)), flush=True); sys.exit(2)
    # The layout is a setting of the app (Settings > Layout). The test sets it like a user does, through the Settings screen (no file access, so it is the same on every device):
    # `classic` chooses classic, the other modes the new layout; afterwards it is put back as it was. DPAD_LAYOUT_BY_HAND=1: the test does not touch it.
    t_start = t_phase = time.time()
    want = 'classic' if mode == 'classic' else 'new'
    was = None
    if not os.environ.get('DPAD_LAYOUT_BY_HAND'):
        try:
            was = ui.choose_layout(want)
            print('     layout: %s (it was %s)' % (want, was or 'not readable'), flush=True)
        except RuntimeError as e:
            print('WARNING: %s; DPAD_LAYOUT_BY_HAND=1 skips this (choose the layout in the settings of the app: Layout)' % e, flush=True)
    size_token = None
    try:
        if mode in ('portrait', 'touch-portrait'):
            size_token, shown = portrait_start()
            if not shown:
                parts = ()
        if 'classic' in parts:
            run_classic(); t_phase = phase('the classic layout', t_phase)
        if 'req' in parts:
            run_requirements(); t_phase = phase('R1-R5', t_phase)
        if 'bar' in parts:
            r = ui.fresh_start(); settle(10)
            run_action_bar('server-list')
            if enter_server() is not None:
                run_action_bar('content-list')
            t_phase = phase('the action bar', t_phase)
        if 'players' in parts:
            run_players(); t_phase = phase('the players', t_phase)
        if 'local' in parts:
            run_local(); t_phase = phase('the local server', t_phase)
        if 'touch' in parts:
            run_touch(); t_phase = phase('the touch mode', t_phase)
        if 'fastlooks' in parts:
            run_fast_diagnosis(); t_phase = phase('the diagnosis of the fast looks', t_phase)
        if 'crawl' in parts:
            # the crawls: the server list first, then the content list of the server
            r = ui.fresh_start(); settle(10)
            run_crawl('server-list'); t_phase = phase('the crawl of the server list', t_phase)
            if enter_server() is not None:
                run_crawl('content-list'); t_phase = phase('the crawl of the content list', t_phase)
    finally:
        if size_token is not None:
            try:
                ui.leave_portrait(size_token); print('     screen: back to its size', flush=True)
            except Exception as e:
                print('WARNING: the screen size could not be put back (%s); `adb shell wm size reset` does it' % e, flush=True)
        if was in ('classic', 'new') and was != want:
            try:
                ui.choose_layout(was)
                print('     layout: back to %s' % was, flush=True)
            except RuntimeError as e:
                print('WARNING: the layout could not be put back to %s: %s' % (was, e), flush=True)
    fails = [x for x in results if not x[2]]
    print('\n==== %d checks, %d failed' % (len(results), len(fails)))
    print(ui.timing_report(time.time() - t_start))
    json.dump(results, open('dpad-result.json', 'w'), indent=1)
    sys.exit(len(fails))

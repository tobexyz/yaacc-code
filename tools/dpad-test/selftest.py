#!/usr/bin/env python3
"""Checks the logic of the D-pad test itself on a computer, without a device: the walk of the focus graph (explore) against a simulated screen, the reading of the
tab bar from a UI tree, and the change of the layout preference. python3 selftest.py; the exit code is the number of failed checks."""
import sys, xml.etree.ElementTree as ET
import os, time
os.environ['DPAD_STEP_TIMEOUT'] = '0.2'; os.environ['DPAD_START_TIMEOUT'] = '0.2'      # the simulated screens answer at once: a view that is not there is not waited for
import ui, dpad_test
REAL_OPEN_PATH = dpad_test.open_path
REAL_WAIT_LISTING = dpad_test.wait_listing
REAL_PLAYER_SCREEN = dpad_test.player_screen

failed = []
def ok(name, cond, detail=''):
    print('%s  %s %s' % ('PASS' if cond else 'FAIL', name, detail))
    if not cond:
        failed.append(name)

# ---------------------------------------------------------------- a simulated screen: views with a key map, one view has the focus
class Screen:
    DIRS = {'KEYCODE_DPAD_DOWN': 'D', 'KEYCODE_DPAD_UP': 'U', 'KEYCODE_DPAD_RIGHT': 'R', 'KEYCODE_DPAD_LEFT': 'L'}
    def __init__(self, graph, start=None, drift_every=0, lose_at=(), lag=0):
        self.lag = lag; self.pending = []; self.waits = []; self.looks = 0
        self.graph = graph; self.focus = start; self.dumps = 0; self.calls = 0; self.presses = 0; self.lose_at = lose_at
        self.drift_every = drift_every; self.sent = 0
    def press(self, code):
        self.presses += 1; self.sent += 1
        d = self.DIRS[code]
        if self.focus is None:
            self.focus = next(iter(self.graph)) if d == 'D' else None; return
        nxt = self.graph[self.focus].get(d, self.focus)       # a key that leads nowhere keeps the focus
        if self.drift_every and self.sent % self.drift_every == 0:
            nxt = self.focus                                   # a key that gets lost (a list that scrolls)
        self.focus = None if self.presses in self.lose_at else nxt
    # the functions of ui that the walk uses
    def key(self, code, n=1, wait=2.0):
        self.calls += 1; self.waits.append(wait); self.apply(lambda: self.press(code))
    def keys(self, codes, gap=None, wait=1.2):
        self.calls += 1; self.waits.append(wait)
        for c in codes: self.apply(lambda c=c: self.press(c))
    def apply(self, action):
        if self.lag: self.pending.append([self.lag, action])      # the key takes effect after `lag` looks (a screen that needs time)
        else: action()
    def look(self):
        self.looks += 1; n = self.dumps; r = self.dump(); self.dumps = n; return r
    def dump(self, retries=10):
        self.dumps += 1
        for p in list(self.pending):
            p[0] -= 1
            if p[0] <= 0: self.pending.remove(p); p[1]()
        root = ET.Element('hierarchy')
        for v in self.graph:
            n = ET.SubElement(root, 'node'); n.set('text', v); n.set('class', 'android.widget.Button'); n.set('resource-id', 'de.yaacc:id/' + v)
            n.set('bounds', '[0,0][10,10]'); n.set('focusable', 'true'); n.set('focused', 'true' if v == self.focus else 'false')
        return root

def use(screen):
    dpad_test.ui = type('FakeUi', (), {
        'key': staticmethod(screen.key), 'keys': staticmethod(screen.keys), 'dump': staticmethod(screen.dump), 'look': staticmethod(screen.look),
        'focused': staticmethod(ui.focused), 'nodes': staticmethod(ui.nodes), 'label': staticmethod(ui.label),
        'covers': staticmethod(ui.covers), 'bounds': staticmethod(ui.bounds), 'explain_fast': staticmethod(lambda slow: 'explained')})

def grid(rows, cols):
    """a grid of buttons: every key moves one place, at the edge the key stays"""
    g = {}
    for r in range(rows):
        for c in range(cols):
            e = {}
            if r + 1 < rows: e['D'] = 'v%d%d' % (r + 1, c)
            if r > 0: e['U'] = 'v%d%d' % (r - 1, c)
            if c + 1 < cols: e['R'] = 'v%d%d' % (r, c + 1)
            if c > 0: e['L'] = 'v%d%d' % (r, c - 1)
            g['v%d%d' % (r, c)] = e
    return g

def named(graph):
    """the walk names a view by its label and its bounds (ident): map the names of the graph to those"""
    return {k: 'Button[%s] "%s" %s' % (k, k, '[0,0][10,10]') for k in graph}

def expected_edges(graph, keymap):
    return {keymap[v]: {d: keymap[graph[v].get(d, v)] for d in 'DURL'} for v in graph}

import os
os.environ['DPAD_EXPLORE_STEPS'] = '400'
short_edges = lambda e: {v: {d: w for d, w in dd.items()} for v, dd in e.items()}

# 1. a 3 x 4 grid: the walk finds every view and every key, and walks over the known keys with fewer looks than key presses
g = grid(3, 4); s = Screen(g, start='v00'); use(s)
edges, steps, finished = dpad_test.explore()
keymap = named(g)
want = expected_edges(g, keymap)
ok('walk: finished', finished)
ok('walk: all 12 views found', set(edges) == set(want), '%d views' % len(edges))
FULL = {'D': 'DOWN', 'U': 'UP', 'R': 'RIGHT', 'L': 'LEFT'}
ok('walk: every key of every view is the one of the screen', all(edges[v][FULL[d]] == w for v in edges for d, w in want[v].items()), '')
ok('walk: the steps count the key presses', steps == s.presses, 'steps %d, presses %d' % (steps, s.presses))

g = grid(3, 4); s = Screen(g, start='v00'); use(s)

# 2. a key that gets lost on the way (a list that scrolls): the walk goes on from where it is and still finds everything
g = grid(3, 3); s = Screen(g, start='v00', drift_every=7); use(s)
edges, steps, finished = dpad_test.explore()
ok('drift: the walk finishes and finds every view although some keys get lost', finished and len(edges) == 9, 'finished %s, %d views' % (finished, len(edges)))
ok('drift: the steps count the key presses of the walks too', steps == s.presses, 'steps %d, presses %d' % (steps, s.presses))
ok('drift: a way of several keys is one call and one look (fewer calls and looks than key presses)', s.calls < s.presses and s.dumps < s.presses,
   '%d key presses in %d calls, %d looks' % (s.presses, s.calls, s.dumps))

# 2b. a walk over known keys that ends with no focus: the walk stops there, the loss is told
g = grid(3, 4); s = Screen(g, start='v00', lose_at=(33,)); use(s)
edges, steps, finished = dpad_test.explore()
ok('lost focus on a walk: the walk stops at once', finished and steps == 33 and s.presses == 33, 'steps %d, presses %d' % (steps, s.presses))

# 3. the limit
os.environ['DPAD_EXPLORE_STEPS'] = '5'
g = grid(3, 4); s = Screen(g, start='v00'); use(s)
edges, steps, finished = dpad_test.explore()
ok('limit: the walk stops at the limit and says it is not finished', (not finished) and steps >= 5 and steps <= 5 + 8, 'steps %d' % steps)
os.environ['DPAD_EXPLORE_STEPS'] = '400'

# 4. no focus at the start (touch mode): the first key brings it
g = grid(2, 2); s = Screen(g, start=None); use(s)
edges, steps, finished = dpad_test.explore()
ok('touch mode: the first key puts the focus on a view and the walk goes on', finished and len(edges) == 4, '%d views' % len(edges))

# 5. a focus that is lost ends the walk with the loss in the edges
g = grid(2, 2); g['v00']['R'] = None
s = Screen(g, start='v00'); s.press_orig = s.press
def press(code, s=s):
    s.presses += 1
    d = Screen.DIRS[code]
    nxt = s.graph[s.focus].get(d, s.focus)
    s.focus = nxt
s.press = press; use(s)
edges, steps, finished = dpad_test.explore()
lost = [(v, d) for v, e in edges.items() for d, w in e.items() if w is None]
ok('lost focus: the walk stops and the loss is in the edges', finished and len(lost) == 1, str(lost))

# 6. the way to a view with an untried key
e = {'a': {'DOWN': 'b', 'UP': 'a', 'RIGHT': 'a', 'LEFT': 'a'}, 'b': {'DOWN': 'c', 'UP': 'a', 'RIGHT': 'b', 'LEFT': 'b'}, 'c': {'DOWN': 'c'}}
way, goal = dpad_test.way_to_untried(e, 'a')
ok('way: from a to the view with untried keys', (way, goal) == (['DOWN', 'DOWN'], 'c'), '%s %s' % (way, goal))
e = {'a': {'DOWN': 'b', 'UP': 'a', 'RIGHT': 'a', 'LEFT': 'a'}, 'b': {'DOWN': 'b', 'UP': 'b', 'RIGHT': 'c', 'LEFT': 'a'}, 'c': {'UP': 'd', 'DOWN': 'c', 'RIGHT': 'c', 'LEFT': 'b'}, 'd': {'UP': 'd'}}
way, goal = dpad_test.way_to_untried(e, 'a')
ok('way: the keys are in the order of the walk', (way, goal) == (['DOWN', 'RIGHT', 'UP'], 'd'), '%s %s' % (way, goal))
way, goal = dpad_test.way_to_untried({'a': {d: 'a' for d in dpad_test.DIRS}}, 'a')
ok('way: nothing left to try', (way, goal) == ([], None))

# ---------------------------------------------------------------- the tab bar of the classic layout from a UI tree
TREE = """<hierarchy>
 <node class="android.widget.FrameLayout" resource-id="" bounds="[0,0][1000,600]">
  <node class="android.widget.HorizontalScrollView" resource-id="de.yaacc:id/browserTabLayout" bounds="[0,60][1000,120]">
   <node class="android.widget.LinearLayout" bounds="[0,60][1000,120]">
    <node class="com.google.android.material.tabs.TabLayout$TabView" text="Servers" selected="%s" focused="%s" bounds="[0,60][250,120]" focusable="true"/>
    <node class="com.google.android.material.tabs.TabLayout$TabView" text="Content" selected="%s" focused="%s" bounds="[250,60][500,120]" focusable="true"/>
    <node class="com.google.android.material.tabs.TabLayout$TabView" text="Receivers" selected="false" focused="false" bounds="[500,60][750,120]" focusable="true"/>
    <node class="com.google.android.material.tabs.TabLayout$TabView" text="Players" selected="false" focused="false" bounds="[750,60][1000,120]" focusable="true"/>
   </node>
  </node>
  <node class="android.widget.Button" text="refresh" focused="false" bounds="[0,200][100,260]" focusable="true"/>
 </node>
</hierarchy>"""
r = ET.fromstring(TREE % ('true', 'false', 'false', 'true'))
ok('tabs: four tabs in order', [t.get('text') for t in ui.tab_views(r)] == ['Servers', 'Content', 'Receivers', 'Players'])
ok('tabs: the selected tab', ui.selected_tab(r) == 0)
ok('tabs: the focused tab is not the selected one', ui.focused_tab(r) == 1)
r = ET.fromstring(TREE.replace('focused="true"', 'focused="false"') % ('false', 'false', 'true', 'false'))
ok('tabs: no tab focused', ui.focused_tab(r) is None)
ok('tabs: another tab selected', ui.selected_tab(r) == 1)
ok('tabs: no tab bar on the screen', ui.tab_views(ET.fromstring('<hierarchy><node class="x" bounds="[0,0][1,1]"/></hierarchy>')) == [])
# the focus is on a view inside a tab
r = ET.fromstring(TREE.replace('<node class="com.google.android.material.tabs.TabLayout$TabView" text="Content" selected="%s" focused="%s" bounds="[250,60][500,120]" focusable="true"/>',
    '<node class="com.google.android.material.tabs.TabLayout$TabView" text="Content" selected="%s" focused="false" bounds="[250,60][500,120]" focusable="true"><node class="android.widget.TextView" text="Content" focused="%s" bounds="[260,70][490,110]"/></node>') % ('true', 'false', 'false', 'true'))
ok('tabs: the focus on a view inside a tab counts for the tab', ui.focused_tab(r) == 1)
# without the TabView class: the children of the tab strip are the tabs
r = ET.fromstring(TREE.replace('com.google.android.material.tabs.TabLayout$TabView', 'android.widget.LinearLayout') % ('true', 'false', 'false', 'true'))
ok('tabs: without the TabView class the children of the tab strip are the tabs', len(ui.tab_views(r)) == 4)
# a real screen: plain LinearLayouts with an icon and a text inside, the selected one is not clickable
real_tree = """<hierarchy><node class="android.widget.FrameLayout" bounds="[0,0][1000,600]">
 <node class="android.widget.HorizontalScrollView" resource-id="de.yaacc:id/browserTabLayout" bounds="[0,60][1000,120]">
  <node class="android.widget.LinearLayout" bounds="[0,60][1000,120]">
   <node class="android.widget.LinearLayout" clickable="true" selected="false" bounds="[0,60][250,120]"><node class="android.widget.ImageView" bounds="[10,70][50,110]"/><node class="android.widget.TextView" text="Server" bounds="[60,70][240,110]"/></node>
   <node class="android.widget.LinearLayout" clickable="false" selected="true" bounds="[250,60][500,120]"><node class="android.widget.ImageView" bounds="[260,70][300,110]"/><node class="android.widget.TextView" text="Content" bounds="[310,70][490,110]"/></node>
   <node class="android.widget.LinearLayout" clickable="true" selected="false" bounds="[500,60][750,120]"><node class="android.widget.ImageView" bounds="[510,70][550,110]"/><node class="android.widget.TextView" text="Receiver" bounds="[560,70][740,110]"/></node>
   <node class="android.widget.LinearLayout" clickable="true" selected="false" bounds="[750,60][1000,120]"><node class="android.widget.ImageView" bounds="[760,70][800,110]"/><node class="android.widget.TextView" text="Player" bounds="[810,70][990,110]"/></node>
  </node></node></node></hierarchy>"""
r = ET.fromstring(real_tree)
ok('tabs: the four tabs of a real screen, the selected one not clickable, in order', [ui.label(x).split('"')[1] for x in ui.tab_views(r)] == ['Server', 'Content', 'Receiver', 'Player'] and ui.selected_tab(r) == 1,
   str([ui.label(x) for x in ui.tab_views(r)]))
ok('tabs: a tab layout whose strip has one child is no tab bar', ui.tab_views(ET.fromstring('<hierarchy><node class="x" resource-id="a:id/browserTabLayout" bounds="[0,0][1,1]"><node class="y" bounds="[0,0][1,1]"/></node></hierarchy>')) == [])

# ---------------------------------------------------------------- select_tab on a simulated tab bar: with keys only
class TabScreen:
    def __init__(self, tabs_take_focus=True, start=None, ok_selects=True, ok_loses_focus=False, down_stays=False, ok_enters_page=False, ok_moves_to_next_tab=False):
        self.focus = start; self.selected = 0; self.tabs_take_focus = tabs_take_focus; self.ok_selects = ok_selects
        self.ok_loses_focus = ok_loses_focus; self.down_stays = down_stays; self.ok_enters_page = ok_enters_page; self.ok_moves_to_next_tab = ok_moves_to_next_tab
    def key(self, code, n=1, wait=2.0):
        k = code.replace('KEYCODE_DPAD_', '')
        if self.focus is None:
            self.focus = ('tab', self.selected) if self.tabs_take_focus else 'page'; return
        if self.focus == 'page':
            if k == 'UP' and self.tabs_take_focus: self.focus = ('tab', self.selected)
            return
        i = self.focus[1]
        if k == 'DOWN':
            if not self.down_stays: self.focus = 'page'
        elif k == 'RIGHT': self.focus = ('tab', min(3, i + 1))
        elif k == 'LEFT': self.focus = ('tab', max(0, i - 1))
        elif k == 'CENTER' and self.ok_selects:
            self.selected = i
            if self.ok_loses_focus: self.focus = None
            if self.ok_enters_page: self.focus = 'page'
            if self.ok_moves_to_next_tab: self.focus = ('tab', (i + 1) % 4)
    def dump(self, retries=10):
        foc = [self.focus == ('tab', i) for i in range(4)]
        return ET.fromstring(TREE.replace('focused="true"', 'focused="false"').replace('selected="false" focused="false" bounds="[500', 'selected="%s" focused="%s" bounds="[500' % ('%s', '%s')).replace('selected="false" focused="false" bounds="[750', 'selected="%s" focused="%s" bounds="[750' % ('%s', '%s')) %
            tuple(v for i in range(4) for v in (str(self.selected == i).lower(), str(foc[i]).lower())))

real = (ui.key, ui.dump, ui.pause)
real_look = ui.look
def patch(screen):
    ui.key, ui.dump, ui.pause = screen.key, screen.dump, (lambda s: None)
    ui.look = screen.dump
dpad_test.ui = ui
sc = TabScreen(); patch(sc)
ok('select_tab: from the touch mode to the receiver tab by keys only', dpad_test.select_tab(2) == 2 and sc.selected == 2, 'selected %d' % sc.selected)
ok('select_tab: and back to the first tab', dpad_test.select_tab(0) == 0 and sc.selected == 0)
sc = TabScreen(start='page'); patch(sc)
ok('select_tab: from a page (UP first)', dpad_test.select_tab(3) == 3 and sc.selected == 3)
sc = TabScreen(tabs_take_focus=False); patch(sc)
ok('select_tab: tabs that never take the focus are told (None), not looped', dpad_test.select_tab(1) is None and sc.selected == 0)
sc = TabScreen(ok_selects=False); patch(sc)
ok('select_tab: OK that selects nothing is told (None)', dpad_test.select_tab(2) is None)
ui.key, ui.dump, ui.pause = real; ui.look = real_look

# ---------------------------------------------------------------- run_classic on the simulated tab bar (what it asks the rest of the test for is recorded)
class TabScreenWithPage(TabScreen):
    def dump(self, retries=10):
        r = super().dump()
        if self.focus == 'page':
            for n in r.iter('node'):
                if n.get('text') == 'refresh': n.set('focused', 'true')
        return r
def run_classic_on(screen, top='de.yaacc/de.yaacc.browser.TabBrowserActivity'):
    patch(screen); dpad_test.results.clear(); called = []
    saved = {k: getattr(dpad_test, k) for k in ('run_requirements', 'run_action_bar', 'run_crawl', 'enter_server')}
    dpad_test.run_requirements = lambda classic=False: called.append(('requirements', classic))
    dpad_test.run_action_bar = lambda name: called.append(('bar', name))
    dpad_test.run_crawl = lambda name: called.append(('crawl', name))
    dpad_test.enter_server = lambda: True
    s_ui = (ui.fresh_start, ui.top_activity, ui.leave_touch_mode, ui.focus_label, ui.wait_for, ui.look)
    ui.look = lambda: screen.dump()
    ui.fresh_start = lambda ready_id='browseDeviceItemName': screen.dump()
    ui.top_activity = lambda: top
    ui.leave_touch_mode = lambda tries=6: True
    ui.focus_label = lambda fast=False: 'x'
    ui.wait_for = lambda pred, seconds=90, step=3: screen.dump()
    try:
        dpad_test.run_classic()
    finally:
        for k, v in saved.items(): setattr(dpad_test, k, v)
        ui.fresh_start, ui.top_activity, ui.leave_touch_mode, ui.focus_label, ui.wait_for, ui.look = s_ui
    return {r[0]: r[2] for r in dpad_test.results}, called

res, called = run_classic_on(TabScreenWithPage())
want_ids = ['C0', 'C1', 'C2'] + ['%s-%s' % (c, n) for c in ('C3', 'C4', 'C5') for n in dpad_test.TAB_NAMES]
ok('run_classic: every check is made and passes on a screen whose tabs work', all(res.get(i) is True for i in want_ids), str({i: res.get(i) for i in want_ids if res.get(i) is not True}))
ok('run_classic: the same rules as the new layout, the action bar and a crawl of every tab are asked for',
   ('requirements', True) in called and ('bar', 'classic-server-tab') in called and ('bar', 'classic-content-tab') in called
   and {('crawl', 'classic-%s-tab' % n) for n in dpad_test.TAB_NAMES} <= set(called), str(called))
res, called = run_classic_on(TabScreen(tabs_take_focus=False))
ok('run_classic: tabs that never take the focus fail C2 and the run stops there', res.get('C2') is False and 'C3-server' not in res and called == [], str(res))

res, called = run_classic_on(TabScreenWithPage(), top='de.yaacc/de.yaacc.browser.BrowserActivity')
ok('run_classic: the new layout on the screen is told by C0 and nothing else is asked', res.get('C0') is False and 'C1' not in res and called == [], str(res))
class ThreeTabs(TabScreenWithPage):
    def dump(self, retries=10):
        r = super().dump()
        for parent in r.iter('node'):
            for c in list(parent):
                if c.get('text') == 'Players': parent.remove(c)
        return r
res, called = run_classic_on(ThreeTabs())
ok('run_classic: three tabs fail C1 and the run stops there', res.get('C1') is False and 'C2' not in res and called == [], str(res))
res, called = run_classic_on(TabScreenWithPage(ok_selects=False))
ok('run_classic: OK on a tab that selects nothing fails C3 of the other tabs (the first is selected anyway) and skips their C4', all(res.get('C3-' + n) is False for n in dpad_test.TAB_NAMES[1:]) and 'C4-content' not in res and 'C5-content' not in res, str(res))
res, called = run_classic_on(TabScreenWithPage(ok_loses_focus=True))
ok('run_classic: a focus lost by OK on a tab fails C4', all(res.get('C3-' + n) is True and res.get('C4-' + n) is False for n in dpad_test.TAB_NAMES), str(res))
res, called = run_classic_on(TabScreenWithPage(ok_enters_page=True))
ok('run_classic: OK on a tab that goes on into the page passes C4 and skips C5 (the app does it on purpose)', all(res.get('C3-' + n) is True and res.get('C4-' + n) is True and ('C5-' + n) not in res for n in dpad_test.TAB_NAMES), str(res))
res, called = run_classic_on(TabScreenWithPage(ok_moves_to_next_tab=True))
ok('run_classic: OK that moves the focus to another tab is no focus in the page: C4 fails', all(res.get('C4-' + n) is False for n in dpad_test.TAB_NAMES if 'C4-' + n in res) and 'C4-server' in res, str(res))
res, called = run_classic_on(TabScreenWithPage(ok_loses_focus=True))
ok('run_classic: after a lost focus there is no C5 (nothing to press down from)', not any(k.startswith('C5') for k in res), str(res))
import io, contextlib
buf = io.StringIO()
with contextlib.redirect_stdout(buf):
    run_classic_on(TabScreenWithPage(ok_enters_page=True))
ok('run_classic: the focus that went into the page by itself is told as INFO for each tab', buf.getvalue().count('INFO: OK on the') == 4, buf.getvalue()[:200])
class EmptyPage(TabScreenWithPage):
    def dump(self, retries=10):
        r = super().dump()
        for parent in r.iter('node'):
            for c in list(parent):
                if c.get('text') == 'refresh': parent.remove(c)
        return r
res, called = run_classic_on(EmptyPage())
ok('run_classic: a page without a view that takes the focus skips C5 (it is no failure)', 'C5-server' not in res and res.get('C4-server') is True and all(v for v in res.values()), str(res))
res, called = run_classic_on(TabScreenWithPage(down_stays=True))
ok('run_classic: a tab bar that DOWN does not leave fails C5', all(res.get('C5-' + n) is False for n in dpad_test.TAB_NAMES), str(res))
dpad_test.ui = ui
ui.key, ui.dump, ui.pause = real; ui.look = real_look

# ---------------------------------------------------------------- the layout chosen in the Settings screen of the app, on a simulated app
class SettingsApp:
    """main (menu button) -> menu (Settings) -> list (the first page: one row per feature, #377) -> settings (the Appearance page with the Layout row and its summary) -> dialog (the two
    choices); taps are found by the bounds of the views"""
    def __init__(self, layout='new', no_settings_entry=False, taps_ignored=False, no_appearance=False):
        self.layout = layout; self.screen = 'off'; self.taps = []; self.no_settings_entry = no_settings_entry; self.taps_ignored = taps_ignored; self.no_appearance = no_appearance
    ENTRY = {'classic': 'Classic (tabs)', 'new': 'New (single screen)'}
    def node(self, parent, **a):
        n = ET.SubElement(parent, 'node'); [n.set(k.replace('_', '-'), v) for k, v in a.items()]; return n
    def dump(self, retries=10):
        root = ET.Element('hierarchy'); s = self.screen
        if s == 'main':
            self.node(root, class_='android.widget.ImageView', content_desc='More options', bounds='[900,0][1000,50]')
        if s == 'menu' and not self.no_settings_entry:
            self.node(root, class_='android.widget.TextView', text='Settings', bounds='[800,60][1000,110]')
        if s == 'list':
            for i, (t, u) in enumerate((('Appearance', 'Layout, theme, language'), ('media browsing behavior', 'Folders and lists'), ('Sendspin', 'Players'))):
                if t == 'Appearance' and self.no_appearance: continue
                row = self.node(root, class_='android.widget.LinearLayout', bounds='[0,%d][1000,%d]' % (200 + i * 100, 300 + i * 100))
                self.node(row, class_='android.widget.TextView', resource_id='android:id/title', text=t, bounds='[0,%d][1000,%d]' % (200 + i * 100, 250 + i * 100))
                self.node(row, class_='android.widget.TextView', resource_id='android:id/summary', text=u, bounds='[0,%d][1000,%d]' % (250 + i * 100, 300 + i * 100))
        if s in ('settings', 'dialog'):
            row = self.node(root, class_='android.widget.LinearLayout', bounds='[0,200][1000,300]')
            self.node(row, class_='android.widget.TextView', resource_id='android:id/title', text='Layout', bounds='[0,200][1000,250]')
            self.node(row, class_='android.widget.TextView', resource_id='android:id/summary', text=self.ENTRY[self.layout], bounds='[0,250][1000,300]')
            other = self.node(root, class_='android.widget.LinearLayout', bounds='[0,320][1000,420]')
            self.node(other, class_='android.widget.TextView', resource_id='android:id/title', text='Theme', bounds='[0,320][1000,370]')
            self.node(other, class_='android.widget.TextView', resource_id='android:id/summary', text='Dark', bounds='[0,370][1000,420]')
        if s == 'dialog':
            self.node(root, class_='android.widget.CheckedTextView', resource_id='android:id/text1', text='Classic (tabs)', bounds='[100,500][900,550]')
            self.node(root, class_='android.widget.CheckedTextView', resource_id='android:id/text1', text='New (single screen)', bounds='[100,560][900,610]')
        return root
    def sh(self, *args, timeout=120):
        if args[:3] == ('shell', 'am', 'force-stop'): self.screen = 'off'
        elif args[:3] == ('shell', 'am', 'start'): self.screen = 'main'
        elif args[:3] == ('shell', 'input', 'tap'):
            x, y = int(args[3]), int(args[4]); self.taps.append((x, y))
            hit = [n for n in self.dump().iter('node') if n.get('bounds') and ui.bounds(n)[0] <= x <= ui.bounds(n)[2] and ui.bounds(n)[1] <= y <= ui.bounds(n)[3]]
            texts = [n.get('text') or n.get('content-desc') for n in hit]
            if self.screen == 'main' and 'More options' in texts: self.screen = 'menu'
            elif self.screen == 'menu' and 'Settings' in texts: self.screen = 'list'
            elif self.screen == 'list' and 'Appearance' in texts: self.screen = 'settings'
            elif self.screen == 'settings' and 'Layout' in texts: self.screen = 'dialog'
            elif self.screen == 'dialog':
                for k, v in self.ENTRY.items():
                    if v in texts and 'Layout' not in texts:
                        self.screen = 'settings'
                        if not self.taps_ignored: self.layout = k
        return ''

def run_choose(app, wanted):
    real = (ui.sh, ui.dump, ui.pause)
    ui.sh, ui.dump, ui.pause = app.sh, app.dump, (lambda s: None)
    try:
        return ui.choose_layout(wanted)
    finally:
        ui.sh, ui.dump, ui.pause = real

app = SettingsApp('new'); before = run_choose(app, 'classic')
ok('layout: classic is chosen in the settings and the old layout is returned', before == 'new' and app.layout == 'classic' and app.screen == 'off', 'before %s, now %s, screen %s' % (before, app.layout, app.screen))
app = SettingsApp('classic'); before = run_choose(app, 'classic')
ok('layout: already classic: only the menu, the settings and the Appearance page are tapped, nothing is changed', before == 'classic' and app.layout == 'classic' and len(app.taps) == 3, 'taps %d' % len(app.taps))
app = SettingsApp('classic'); before = run_choose(app, 'new')
ok('layout: and back to new', before == 'classic' and app.layout == 'new')
app = SettingsApp('new', no_settings_entry=True)
try:
    run_choose(app, 'classic'); raised = None
except RuntimeError as e:
    raised = str(e)
ok('layout: a menu without the Settings entry is told, with the texts it looked for', raised is not None and 'Settings' in raised and 'DPAD_TEXT' in raised, str(raised)[:90])
app = SettingsApp('new', taps_ignored=True)
try:
    run_choose(app, 'classic'); raised = None
except RuntimeError as e:
    raised = str(e)
ok('layout: a choice that does not take is told (the row still shows the old layout)', raised is not None and 'does not show' in raised, str(raised)[:90])
app = SettingsApp('new', no_appearance=True)
try:
    run_choose(app, 'classic'); raised = None
except RuntimeError as e:
    raised = str(e)
ok('layout: a list of features without the Appearance page is told, with the text it looked for', raised is not None and 'Appearance' in raised and 'DPAD_TEXT_APPEARANCE' in raised, str(raised)[:120])
ok('layout: the error lists what was on the screen instead (the rows of the list)', raised is not None and 'on the screen:' in raised and 'media browsing behavior' in raised and 'Sendspin' in raised, str(raised)[:300])
os.environ['DPAD_TEXT_APPEARANCE'] = 'Darstellung'
ok('layout: the text of the page is set for another language', ui.layout_texts()['page'] == 'Darstellung')
del os.environ['DPAD_TEXT_APPEARANCE']
os.environ['DPAD_TEXT_LAYOUT'] = 'Layout'
tree = SettingsApp('classic').__class__('classic'); tree.screen = 'settings'
ok('layout: the summary of the Layout row, not of another row', ui.pref_summary(tree.dump(), 'Layout') == 'Classic (tabs)' and ui.pref_summary(tree.dump(), 'Theme') == 'Dark' and ui.pref_summary(tree.dump(), 'Nothing') is None)
ok('layout: the summary names the layout', ui.layout_of_summary('Classic (tabs)') == 'classic' and ui.layout_of_summary('New (single screen)') == 'new' and ui.layout_of_summary('Dark') is None and ui.layout_of_summary(None) is None)
os.environ['DPAD_TEXT_CLASSIC'] = 'Klassisch (Tabs)'
ok('layout: the texts of another language can be set', ui.layout_of_summary('Klassisch (Tabs)') == 'classic' and ui.layout_of_summary('Classic (tabs)') is None)
del os.environ['DPAD_TEXT_CLASSIC']

# ---------------------------------------------------------------- goto_server: the keys from where the focus starts to the server row
class ServerListApp:
    """the server list of the new layout as a list of views, a window that shows VIEWS of them (the rest is not in the UI dump: a recycler list keeps no view outside the window); DOWN and UP move
    the focus by one view and the window follows it. The first view is the refresh button, then the server row (the name in a view of its own, as in the app), then the views of the receivers.
    The first key press that leaves the touch mode puts the focus on the view `start` (on a phone that has a Sendspin player card this is a receiver, far below the server row)."""
    def __init__(self, start, receivers=6, views=4, names=('YAACC',), top=None):
        self.items = [('sectionHeaderRefresh', None)] + [('server', n) for n in names] + [('receiver', 'receiver %d' % i) for i in range(receivers)]
        self.focus = start; self.top = max(0, min(start, len(self.items) - views)) if top is None else top; self.views = views; self.keys = []
    def key(self, code, n=1, wait=2.0):
        for _ in range(n):
            self.keys.append(code)
            if code.endswith('DPAD_DOWN') and self.focus < len(self.items) - 1: self.focus += 1
            elif code.endswith('DPAD_UP') and self.focus > 0: self.focus -= 1
            self.top = min(self.top, self.focus); self.top = max(self.top, self.focus - self.views + 1)
    def dump(self, retries=10):
        root = ET.Element('hierarchy')
        for i in range(self.top, min(len(self.items), self.top + self.views)):
            kind, name = self.items[i]; y = (i - self.top) * 100
            row = ET.SubElement(root, 'node', {'class': 'android.widget.LinearLayout', 'resource-id': 'de.yaacc:id/' + ('sectionHeaderRefresh' if kind == 'sectionHeaderRefresh' else 'row'),
                                               'text': '', 'focused': 'true' if i == self.focus else 'false', 'bounds': '[0,%d][1000,%d]' % (y, y + 90)})
            if kind != 'sectionHeaderRefresh':
                ET.SubElement(row, 'node', {'class': 'android.widget.TextView', 'text': name, 'focused': 'false', 'bounds': '[10,%d][900,%d]' % (y, y + 80),
                                            'resource-id': 'de.yaacc:id/' + ('browseDeviceItemName' if kind == 'server' else 'browseReceiverDeviceItemName')})
        return root
def run_goto(app, name='YAACC', max_steps=24):
    real = (ui.dump, ui.key)
    ui.dump, ui.key = app.dump, app.key
    try:
        return ui.goto_server(name, max_steps)
    finally:
        ui.dump, ui.key = real
app = ServerListApp(start=1, receivers=6)
ok('goto_server: the focus is on the server row already: no key', run_goto(app) == [] and app.keys == [], (app.keys,))
app = ServerListApp(start=0, receivers=6)
ok('goto_server: the focus is on the refresh button above the row: DOWN', run_goto(app) == ['DOWN'], app.keys)
app = ServerListApp(start=3, receivers=6, views=5, top=0)
ok('goto_server: the row is in the window, above the focus: UP until it has the focus', run_goto(app) == ['UP', 'UP'], app.keys)
app = ServerListApp(start=4, receivers=6, views=3)
got = run_goto(app)
ok('goto_server: the focus starts on a receiver, the window has scrolled past the server row (it is not in the UI dump): UP, not DOWN', got == ['UP', 'UP', 'UP'], (got, app.keys))
app = ServerListApp(start=7, receivers=6, views=3)
got = run_goto(app)
ok('goto_server: from the last view of the list the row is found by UP (the keys it took are reported)', got == ['UP'] * 6, (got, app.keys))
app = ServerListApp(start=0, receivers=6, views=1)
got = run_goto(app)
ok('goto_server: a window that shows one view: the row is found by DOWN from the top (UP does not move there, then DOWN)', got is not None and got[-1] == 'DOWN', (got, app.keys))
app = ServerListApp(start=7, receivers=30, views=3)
ok('goto_server: a row that is too far is None (the limit), not an endless walk', run_goto(app, max_steps=5) is None and len(app.keys) == 5, (app.keys,))
app = ServerListApp(start=4, receivers=6, views=3, names=('Other server',))
ok('goto_server: no server of this name in the list: None after the limit', run_goto(app, 'YAACC', 10) is None, app.keys)

# ---------------------------------------------------------------- which device
ONE = 'List of devices attached\n192.168.240.112:5555\tdevice\n\n'
ok('serial: ANDROID_SERIAL wins', ui.pick_serial('abc', ONE) == 'abc')
ok('serial: the only device is taken', ui.pick_serial(None, ONE) == '192.168.240.112:5555' and ui.pick_serial('', ONE) == '192.168.240.112:5555')
ok('serial: two devices: the default (the user has to say which)', ui.pick_serial(None, ONE + 'emulator-5554\tdevice\n') == 'emulator-5554')
ok('serial: an unauthorized or offline device is not taken', ui.pick_serial(None, 'List of devices attached\n10.0.0.2:5555\tunauthorized\n') == 'emulator-5554'
   and ui.pick_serial(None, 'List of devices attached\n10.0.0.2:5555\toffline\n') == 'emulator-5554')
ok('serial: no device', ui.pick_serial(None, 'List of devices attached\n\n') == 'emulator-5554' and ui.pick_serial(None, '') == 'emulator-5554')

# ---------------------------------------------------------------- the timing report
ui.STATS.clear(); ui._spent('UI dumps (uiautomator)', 2.0); ui._spent('UI dumps (uiautomator)', 1.0); ui._spent('key presses (input)', 0.5)
ok('timing: the kinds of the calls', ui._kind(('exec-out', 'uiautomator', 'dump', '/dev/tty')).startswith('UI dumps') and ui._kind(('shell', 'input', 'keyevent', '20')).startswith('key presses')
   and ui._kind(('shell', 'input keyevent 20; sleep 0.2; input keyevent 19')).startswith('key presses') and ui._kind(('shell', 'dumpsys', 'window')).startswith('other'))
rep = ui.timing_report(125)
ok('timing: the report names the kinds with count and time', '2 min 05 s' in rep and 'UI dumps' in rep and '2 x' in rep and '1.50 s each' in rep, rep.replace('\n', ' | '))

# ---------------------------------------------------------------- move_to_row gives up when no key brings the focus back
class NothingFocused:
    def __init__(self): self.keys = 0
    def dump(self, retries=10): return ET.fromstring('<hierarchy><node class="x" bounds="[0,0][1,1]"/></hierarchy>')
    def key(self, code, n=1, wait=2.0): self.keys += 1
real = (ui.key, ui.dump, ui.pause)
nf = NothingFocused(); ui.key, ui.dump, ui.pause = nf.key, nf.dump, (lambda s: None); ui.look = nf.dump
res_move = dpad_test.move_to_row('Photos', limit=60)
ui.key, ui.dump, ui.pause = real; ui.look = real_look
ok('move_to_row: with no focus it presses three keys and gives up, not sixty', res_move is False and nf.keys == 3, 'keys: %d' % nf.keys)

class FocusFlickers:
    """no focus, no focus, a focused view that is no row, no focus, no focus, and so on: never more than two without focus in a row"""
    def __init__(self): self.keys = 0; self.seq = [False, False, True, False, False, True, True, True, True, True]
    def dump(self, retries=10):
        has = self.seq[min(self.keys, len(self.seq) - 1)]
        return ET.fromstring('<hierarchy><node class="x" bounds="[0,0][1,1]" focused="%s"/></hierarchy>' % ('true' if has else 'false'))
    def key(self, code, n=1, wait=2.0): self.keys += 1
ff = FocusFlickers(); ui.key, ui.dump, ui.pause = ff.key, ff.dump, (lambda s: None); ui.look = ff.dump
res_move = dpad_test.move_to_row('Photos', limit=8)
ui.key, ui.dump, ui.pause = real; ui.look = real_look
ok('move_to_row: a focus that comes back resets the count (it does not give up after four lost in all)', res_move is False and ff.keys == 8, 'keys: %d' % ff.keys)

# ---------------------------------------------------------------- a walk that never arrives is given up, not repeated until the limit
class Decoy(Screen):
    """a screen whose walks (several keys in one call) always end on the corner view: the single keys of the exploration work, a way over known keys does not"""
    def keys(self, codes, gap=None, wait=1.2):
        self.calls += 1; self.presses += len(codes); self.focus = 'v00'
g = grid(3, 3); s = Decoy(g, start='v00'); use(s)
edges, steps, finished = dpad_test.explore(limit=400)
ok('walks: a walk that does not arrive twice is given up (the steps stay far below the limit)', steps < 150, 'steps %d' % steps)
ok('walks: and then the run is not called finished (views behind the given-up goals are unknown)', finished is False, 'finished %s' % finished)
# the order of the goals does not change what is reachable: a skipped goal is still walked through
e = {'A': {'R': 'B', 'D': 'A', 'U': 'A', 'L': 'A'}, 'B': {'R': 'C'}, 'C': {'L': 'B'}}
way, goal = dpad_test.way_to_untried(e, 'A', skip={'B'})
ok('way_to_untried: a goal in the skip set is passed over to the next one, through it', goal == 'C' and way == ['R', 'R'], '%s %s' % (way, goal))
way, goal = dpad_test.way_to_untried(e, 'A', skip={'B', 'C'})
ok('way_to_untried: with every goal skipped there is none', goal is None and way == [])
way, goal = dpad_test.way_to_untried(e, 'A')
ok('way_to_untried: without a skip set the nearest goal is taken', goal == 'B' and way == ['R'])

# ---------------------------------------------------------------- which views count as a stop of the keys
tree = ET.fromstring('<hierarchy>' + ''.join('<node class="%s" focusable="true" enabled="true" resource-id="a:id/%s" bounds="[0,0][1,1]"/>' % (c, i) for c, i in (
    ('android.widget.HorizontalScrollView', 'strip'), ('android.widget.ScrollView', 'scroll'), ('androidx.recyclerview.widget.RecyclerView', 'list'),
    ('android.widget.GridView', 'grid'), ('android.widget.Button', 'button'), ('android.widget.LinearLayout', 'row'))) +
    '<node class="android.widget.Button" focusable="true" enabled="false" resource-id="a:id/off" bounds="[0,0][1,1]"/>'
    '<node class="android.widget.Button" focusable="false" enabled="true" resource-id="a:id/plain" bounds="[0,0][1,1]"/></hierarchy>')
ids = sorted((n.get('resource-id') or '').split('/')[-1] for n in dpad_test.leaf_focusables(tree))
ok('leaf_focusables: the scroll containers, switched-off and plain views are no stops, buttons and rows are', ids == ['button', 'row'], str(ids))

# ---------------------------------------------------------------- the fast look: the view hierarchy of the app (dumpsys activity top)
HIER = """TASK 12 id=5
  ACTIVITY de.yaacc/.browser.TabBrowserActivity 1234 pid=99
    Local Activity 1 State:
      View Hierarchy:
        android.widget.FrameLayout{99 V.E...... ........ 0,0-10,10}
    Added Fragments:
      View Hierarchy:
        com.android.internal.policy.DecorView{a1 V.E...... R....... 0,0-1920,1080}
          android.widget.LinearLayout{b2 V.E...... ........ 0,0-1920,1080}
            android.widget.FrameLayout{c3 V.E...... ........ 0,100-1920,1080 #1020002 android:id/content}
              android.widget.Button{d4 VFED..C.. .F...... 10,10-210,60 #7f080001 app:id/ok}
              android.widget.Button{e5 VFED..C.. ........ 10,70-210,120 #7f080002 app:id/cancel}
              android.widget.Button{f6 GFED..C.. ........ 10,130-210,180 #7f080003 app:id/gone}
              android.widget.LinearLayout{07 G.E...... ........ 300,0-600,100}
                android.widget.Button{08 VFED..C.. ........ 0,0-50,50 #7f080004 app:id/hiddenchild}
              android.widget.Button{09 VFED..C.. ........ 2000,10-2100,60 #7f080005 app:id/offscreen}
              android.widget.TextView{0a V.ED...... ........ 300,10-500,60}
    Some other section
"""
views = ui.parse_view_hierarchy(HIER)
ok('view hierarchy: the views of the DecorView block (the first block, of another view, is skipped)', len(views) == 10 and views[0]['cls'].endswith('DecorView'), '%d views' % len(views))
ok('view hierarchy: depth, ids and flags', views[3]['depth'] == 3 and views[3]['id'] == 'app:id/ok' and views[3]['focusable'] and views[3]['enabled'] and views[3]['focused'] and views[3]['clickable']
   and views[2]['id'] == 'android:id/content' and not views[4]['focused'] and not views[5]['visible'] and not views[10 - 1]['focusable'], str(views[3]))
ok('view hierarchy: the selected flag', [v['selected'] for v in ui.parse_view_hierarchy('View Hierarchy:\n  com.android.internal.policy.DecorView{a1 V.E...... .FS..... 0,0-9,9}\n')] == [True])
second = HIER + '      View Hierarchy:\n        com.android.internal.policy.DecorView{ab V.E...... R....... 0,0-1,1}\n          android.widget.Button{cd VFED..C.. ........ 0,0-1,1 #7f080009 app:id/later}\n'
ok('view hierarchy: only the first hierarchy is taken, not the ones after it', len(ui.parse_view_hierarchy(second)) == 10)
two = ET.fromstring('<hierarchy><node resource-id="app:id/other" class="x" bounds="[0,0][100,100]" focusable="true"/><node resource-id="app:id/ok" class="x" bounds="[0,0][100,100]" focusable="true"/></hierarchy>')
want = ET.fromstring('<node resource-id="de.yaacc:id/ok" class="x" bounds="[0,0][100,100]" focusable="true"/>')
ok('match_fast: the view of the same name, not another one in the same place', ui.match_fast(two, want).get('resource-id') == 'app:id/ok')
ok('view hierarchy: no hierarchy in the output', ui.parse_view_hierarchy('nothing here') == [] and ui.parse_view_hierarchy('') == [])
ok('view hierarchy: a hierarchy of something else only is no hierarchy', ui.parse_view_hierarchy('View Hierarchy:\n  android.widget.FrameLayout{99 V.E...... ........ 0,0-10,10}\n') == [])
tree = ui.fast_tree(views)
byid = {(n.get('resource-id') or '').split('/')[-1]: n for n in ui.nodes(tree)}
ok('fast tree: absolute bounds (the offsets of the parents added)', byid['ok'].get('bounds') == '[10,110][210,160]' and byid['content'].get('bounds') == '[0,100][1920,1080]', byid['ok'].get('bounds'))
ok('fast tree: the focus and the flags', byid['ok'].get('focused') == 'true' and byid['cancel'].get('focused') == 'false' and byid['ok'].get('focusable') == 'true' and byid['ok'].get('enabled') == 'true')
ok('fast tree: gone views, views in a gone parent and views off the screen are not on it', not ({'gone', 'hiddenchild', 'offscreen'} & set(byid)), str(sorted(byid)))
ok('fast tree: an offset of the window is added', ui.bounds([n for n in ui.nodes(ui.fast_tree(views, 5, 24)) if 'ok' in (n.get('resource-id') or '')][0]) == (15, 134, 215, 184))
rich = ui.fast_tree(views, 0, 0, {('ok', (10, 110, 210, 160)): ('android.widget.Button', 'OK')})
ok('fast tree: class and text of the UI dump are laid over a view of the same name and place', [n.get('text') for n in ui.nodes(rich) if 'ok' in (n.get('resource-id') or '')] == ['OK'])
ok('fast tree: not over a view of another name or place', [n.get('text') for n in ui.nodes(ui.fast_tree(views, 0, 0, {('cancel', (10, 110, 210, 160)): ('x', 'NO'), ('ok', (500, 500, 600, 600)): ('x', 'NO')})) if 'ok' in (n.get('resource-id') or '')] == [''])
ok('covers: the same rectangle, one cut at the screen edge, not a much smaller one', ui.covers((0, 0, 100, 100), (0, 0, 100, 100)) and ui.covers((0, 0, 100, 100), (0, 0, 100, 60)) and not ui.covers((0, 0, 100, 100), (0, 0, 100, 20))
   and not ui.covers((0, 0, 100, 100), (50, 50, 150, 150)))
ok('timing: the view hierarchy is its own kind, dumpsys window is not', ui._kind(('shell', 'dumpsys', 'activity', 'top')).startswith('view dumps') and ui._kind(('shell', 'dumpsys window | grep x')).startswith('other'))

def slow_tree(dy=0, focus='ok', drop=None, extra=''):
    nodes = [('android:id/content', 'android.widget.FrameLayout', '[0,%d][1920,%d]' % (100 + dy, 1080 + dy), 'false', ''),
             ('de.yaacc:id/ok', 'android.widget.Button', '[10,%d][210,%d]' % (110 + dy, 160 + dy), 'true', 'OK'),
             ('de.yaacc:id/cancel', 'android.widget.Button', '[10,%d][210,%d]' % (170 + dy, 220 + dy), 'true', 'Cancel')]
    return ET.fromstring('<hierarchy>' + ''.join('<node resource-id="%s" class="%s" bounds="%s" focusable="%s" enabled="true" focused="%s" text="%s"/>' % (i, c, b, f, 'true' if i.endswith('/' + str(focus)) else 'false', tx)
                                                  for i, c, b, f, tx in nodes if drop is None or not i.endswith('/' + drop)) + extra + '</hierarchy>')
WINDOWS = ("  mInTouchMode=true\n        mHasWindowFocus=false\n        mInTouchMode=true\n          mResampleTouch = true\n"
           "        mHasWindowFocus=true\n        mInTouchMode=false\n          mResampleTouch = true\n")
real_sh0 = ui.sh
def window_touch(text):
    ui.sh = lambda *a, timeout=120: text
    try: return ui.window_touch_mode()
    finally: ui.sh = real_sh0
ok('window_touch_mode: the window that has the focus tells (false), not the other windows or the display', window_touch(WINDOWS) is False)
ok('window_touch_mode: true when the window with the focus is in the touch mode', window_touch(WINDOWS.replace('mHasWindowFocus=true\n        mInTouchMode=false', 'mHasWindowFocus=true\n        mInTouchMode=true')) is True)
FAR = ("        mHasWindowFocus=false\n        mInTouchMode=true\n        mHasWindowFocus=true mHasHadWindowFocus=true\n          mSomething=1\n          mOther=2 x\n"
       "        mInTouchMode=true\n          mResampleTouch = true\n")
ok('window_touch_mode: other lines between the focus and the touch mode (real dumps have some) are read through', window_touch(FAR) is True, window_touch(FAR))
REAL = ("      mUnbufferedInputSource=0\n      mAttachInfo=       AttachInfo:\n        mHasWindowFocus=true\n        mWindowVisibility=0\n        mInTouchMode=true\n"
        "        mUnbufferedDispatchRequested=false\n      android.view.ViewRootImpl$NativePreImeInputStage: mQueueLength=0\n")
ok('window_touch_mode: the real dump of the rig (a line mWindowVisibility between the two) is read: touch mode', window_touch(REAL) is True and window_touch(REAL.replace('mInTouchMode=true', 'mInTouchMode=false')) is False)
ok('window_touch_mode: the touch mode of the NEXT window is not taken for the one with the focus', window_touch("mHasWindowFocus=true\n mFoo=1\nmHasWindowFocus=false\nmInTouchMode=true\n") is None)
ok('window_touch_mode: one line "mHasWindowFocus=true mInTouchMode=false" is read', window_touch('mHasWindowFocus=true mInTouchMode=false') is False)
ok('window_touch_mode: no window with the focus, or no word: None', window_touch(WINDOWS.replace('mHasWindowFocus=true', 'mHasWindowFocus=false')) is None and window_touch('nothing') is None)
real_sh = ui.sh
def with_output(text):
    ui.sh = lambda *a, timeout=120: text
def reader_for(slow, text=HIER):
    with_output(text)
    try:
        return ui.make_fast_reader(slow)
    finally:
        ui.sh = real_sh
reader, why = reader_for(slow_tree())
ok('fast reader: the view hierarchy and the UI dump agree', reader is not None and why == '', why)
with_output(HIER)
tree = reader(); ui.sh = real_sh
ok('fast reader: it gives the tree with the texts of the UI dump on it', ui.label([n for n in ui.focused(tree)][0]) == 'Button[ok] "OK"', str([ui.label(n) for n in ui.focused(tree)]))
with_output('nothing'); ok('fast reader: a later output without hierarchy gives None (the walk takes a UI dump)', reader() is None); ui.sh = real_sh
reader2, why = reader_for(slow_tree(dy=24))
ok('fast reader: the window may sit lower on the screen (the content view tells), still equal', reader2 is not None, why)
r3, why = reader_for(slow_tree(focus='cancel'))
ok('fast reader: another view with the focus is told', r3 is None and 'the focus differs' in why, why)
r4, why = reader_for(slow_tree(focus='nothing'))
ok('fast reader: no view with the focus in the UI dump but one in the hierarchy is told', r4 is None and 'no view has the focus' in why, why)
r5, why = reader_for(slow_tree(extra='<node resource-id="de.yaacc:id/missing" class="android.widget.Button" bounds="[10,300][210,350]" focusable="true" enabled="true" focused="false" text="M"/>'))
ok('fast reader: a focusable view of the UI dump that the hierarchy lacks is told', r5 is None and 'missing' in why, why)
r6, why = reader_for(slow_tree(), text='no hierarchy at all')
ok('fast reader: no hierarchy is told', r6 is None and 'no view hierarchy' in why, why)
r7, why = reader_for(slow_tree(extra='<node resource-id="de.yaacc:id/off" class="android.widget.Button" bounds="[10,300][210,350]" focusable="true" enabled="false" focused="false" text="M"/>'))
ok('fast reader: a switched-off focusable view is not asked for', r7 is not None, why)

# look(): the reader if it answers, else a UI dump
dpad_test.ui = type('U', (), {'dump': staticmethod(lambda retries=10: 'SLOW')})
dpad_test.FAST_LOOK[0] = lambda: 'FAST'
ok('look: the fast reader answers', dpad_test.look() == 'FAST')
dpad_test.FAST_LOOK[0] = lambda: None
ok('look: a reader that has nothing falls back to the UI dump', dpad_test.look() == 'SLOW')
dpad_test.FAST_LOOK[0] = None
ok('look: without a reader the UI dump', dpad_test.look() == 'SLOW')
dpad_test.ui = ui


os.environ['DPAD_FAST_CHECK_EVERY'] = '0'     # only a look without focus is confirmed by a UI dump
# explore takes its looks from look(): with a reader on, the UI dump is used for the start only, and every view is named as the fast looks name it
g = grid(3, 3); s = Screen(g, start='v00'); use(s)
slow_calls = []
dpad_test.ui.dump = staticmethod(lambda retries=10: (slow_calls.append(1), s.dump())[1])
dpad_test.ui.look = dpad_test.ui.dump
fast_calls = []
def fast_look():
    fast_calls.append(1); r = s.dump()
    for n in r.iter('node'): n.set('bounds', '[1,1][11,11]')      # the fast looks name a view by another place than the UI dump does
    return r
dpad_test.FAST_LOOK[0] = fast_look
edges, steps, finished = dpad_test.explore()
dpad_test.FAST_LOOK[0] = None
ok('explore: with a fast reader the looks come from it, the UI dump only once for the start (walks too)', finished and len(slow_calls) == 1 and len(fast_calls) >= 9, 'slow %d, fast %d' % (len(slow_calls), len(fast_calls)))
ok('explore: the start view is named as the fast looks name it (it is one view, not two)', len(edges) == 9 and all('[1,1][11,11]' in v for v in edges), '%d views' % len(edges))

# run_crawl: the views of the UI dump are named the way the fast looks name them (the same view may be cut at the screen edge in the UI dump)
dpad_test.ui = ui
slow = ET.fromstring('<hierarchy><node resource-id="de.yaacc:id/ok" class="android.widget.Button" bounds="[10,110][210,160]" focusable="true" enabled="true" focused="true" text="OK"/></hierarchy>')
fast_root = ET.fromstring('<hierarchy><node resource-id="app:id/ok" class="android.widget.Button" bounds="[10,110][210,170]" focusable="true" enabled="true" focused="true" text="OK"/></hierarchy>')
fast_name = dpad_test.ident(fast_root[0])
saved = (ui.dump, ui.make_fast_reader, dpad_test.explore)
ui.dump = lambda retries=10: slow
ui.look = lambda: slow
ui.make_fast_reader = lambda r: ((lambda: fast_root), '')
dpad_test.explore = lambda limit=None: ({fast_name: {'DOWN': fast_name}}, 3, True)
dpad_test.results.clear(); dpad_test.run_crawl('t')
res = {r[0]: r[2] for r in dpad_test.results}
ok('run_crawl: a view cut in the UI dump is reached when the fast looks reached it', res.get('R6r-t') is True, str(res))
ui.make_fast_reader = lambda r: (None, 'for a test')
dpad_test.explore = lambda limit=None: ({dpad_test.ident(slow[0]): {'DOWN': dpad_test.ident(slow[0])}}, 3, True)
dpad_test.results.clear(); dpad_test.run_crawl('t')
res = {r[0]: r[2] for r in dpad_test.results}
ok('run_crawl: without a fast reader the views are named as the UI dump names them', res.get('R6r-t') is True and dpad_test.FAST_LOOK[0] is None, str(res))
seen = []
my_reader = lambda: fast_root
ui.dump = lambda retries=10: slow
ui.make_fast_reader = lambda r: (my_reader, '')
def explore_sees(limit=None):
    seen.append(dpad_test.FAST_LOOK[0]); return {fast_name: {'DOWN': fast_name}}, 3, True
dpad_test.explore = explore_sees
dpad_test.run_crawl('t')
ok('run_crawl: the reader is on while explore runs and off after', seen == [my_reader] and dpad_test.FAST_LOOK[0] is None, str(seen))
def explore_fails(limit=None):
    raise RuntimeError('boom')
dpad_test.explore = explore_fails
try:
    dpad_test.run_crawl('t')
except RuntimeError:
    pass
ok('run_crawl: the reader is off after an explore that failed too', dpad_test.FAST_LOOK[0] is None)
ui.dump, ui.make_fast_reader, dpad_test.explore = saved; ui.look = real_look
os.environ['DPAD_FAST_LOOK'] = '0'
called_reader = []
ui.make_fast_reader = lambda r: (called_reader.append(1), (None, ''))[1]
ui.dump = lambda retries=10: slow
dpad_test.explore = lambda limit=None: ({dpad_test.ident(slow[0]): {}}, 1, True)
dpad_test.run_crawl('t')
del os.environ['DPAD_FAST_LOOK']
ok('run_crawl: DPAD_FAST_LOOK=0 does not try the fast reader', called_reader == [])
ui.dump, ui.make_fast_reader, dpad_test.explore = saved; ui.look = real_look
dpad_test.results.clear()

# ---------------------------------------------------------------- settled looks: with the fast looks on, no fixed pause after a key, the looks wait for the focus
os.environ['DPAD_LOOK_MAX'] = '0.3'; os.environ['DPAD_LOOK_GAP'] = '0.005'
def fast_explore(screen, **kw):
    use(screen); dpad_test.ui.dump = staticmethod(screen.dump)
    dpad_test.FAST_LOOK[0] = screen.dump
    try:
        return dpad_test.explore(**kw)
    finally:
        dpad_test.FAST_LOOK[0] = None
g = grid(3, 3); s = Screen(g, start='v00', lag=3)
edges, steps, finished = fast_explore(s)
nm = lambda v: dpad_test.ident(ET.fromstring('<node text="%s" class="android.widget.Button" resource-id="de.yaacc:id/%s" bounds="[0,0][10,10]"/>' % (v, v)))
FULL = {'D': 'DOWN', 'U': 'UP', 'R': 'RIGHT', 'L': 'LEFT'}
exact = all(edges[nm(v)].get(FULL[d]) == nm(g[v].get(d, v)) for v in g for d in 'DURL')
ok('settled looks: keys that take effect after some looks give the right graph', finished and len(edges) == 9 and exact, '%d views' % len(edges))
ok('settled looks: no fixed pause after a key with the fast looks on', set(s.waits) == {0}, str(set(s.waits)))
s2 = Screen(grid(3, 3), start='v00'); use(s2); dpad_test.ui.dump = staticmethod(s2.dump)
dpad_test.explore()
ok('settled looks: the UI dump looks keep their pauses', 0 not in s2.waits and 1.2 in s2.waits and 1.2 in set(s2.waits), str(set(s2.waits)))
t0 = time.time(); s3 = Screen(grid(1, 1), start='v00'); edges, steps, finished = fast_explore(s3)
ok('settled looks: a key that moves nothing costs about DPAD_LOOK_MAX, not more', finished and time.time() - t0 < 4 * 0.3 + 1.0 and len(edges) == 1, '%.2f s' % (time.time() - t0))

def tree_with_focus(name):
    sc = Screen(grid(3, 3), start=name); return sc.dump()
def sequence(names):
    it = iter(names); last = [names[-1]]
    def reader():
        try: last[0] = next(it)
        except StopIteration: pass
        return tree_with_focus(last[0])
    return reader
use(Screen(grid(3, 3), start='v00'))
dpad_test.FAST_LOOK[0] = sequence(['v00', 'v01', 'v02', 'v02'])
f = dpad_test.settled_look(lambda c: 'v00' not in c)
ok('settled looks: the focus must be the same on two looks in a row (a focus on its way is not taken)', 'v02' in dpad_test.ident(f[0]), dpad_test.ident(f[0]))
dpad_test.FAST_LOOK[0] = sequence(['v01', 'v02', 'v02'])
f = dpad_test.settled_look(lambda c: 'v02' in c)
ok('settled looks: a walk waits for its goal', 'v02' in dpad_test.ident(f[0]))
dpad_test.FAST_LOOK[0] = sequence(['v00', 'v01', 'v01'])
t0 = time.time(); f = dpad_test.settled_look(lambda c: 'v00' not in c)
ok('settled looks: a focus that is settled returns at once, it does not wait for DPAD_LOOK_MAX', 'v01' in dpad_test.ident(f[0]) and time.time() - t0 < 0.15, '%.2f s' % (time.time() - t0))
dpad_test.FAST_LOOK[0] = sequence(['v00'])
saved_max = os.environ.pop('DPAD_LOOK_MAX'); t0 = time.time(); dpad_test.settled_look(lambda c: 'v00' not in c); spent = time.time() - t0; os.environ['DPAD_LOOK_MAX'] = saved_max
ok('settled looks: DPAD_LOOK_MAX is 0.4 s by default', 0.35 <= spent < 1.0, '%.2f s' % spent)
dpad_test.FAST_LOOK[0] = sequence(['v00'])
t0 = time.time(); f = dpad_test.settled_look(lambda c: 'v00' not in c)
ok('settled looks: a focus that never changes is returned after DPAD_LOOK_MAX', 0.25 <= time.time() - t0 < 1.5 and 'v00' in dpad_test.ident(f[0]), '%.2f s' % (time.time() - t0))
dpad_test.FAST_LOOK[0] = lambda: ET.fromstring('<hierarchy/>')
t0 = time.time(); f = dpad_test.settled_look(lambda c: True)
ok('settled looks: no focus at all is waited for up to DPAD_LOOK_MAX, then returned as no focus', not f and 0.25 <= time.time() - t0 < 1.5)
import subprocess
env = {k: v for k, v in os.environ.items() if k != 'DPAD_PAUSE_SCALE'}
scale = float(subprocess.run([sys.executable, '-c', 'import ui; print(ui.PAUSE_SCALE)'], capture_output=True, text=True, env=env, cwd=os.path.dirname(os.path.abspath(__file__))).stdout.strip() or -1)
ok('pauses: the default scale is 0.25 (the full pauses were chosen for a slow emulator)', scale == 0.25, str(scale))
dpad_test.FAST_LOOK[0] = None
dpad_test.ui = ui

# ---------------------------------------------------------------- the real output of dumpsys activity top (Waydroid, Android 13): the DecorView line has no flags and no bounds
REAL_STOPPED = """TASK null id=119 userId=0
  ACTIVITY com.android.launcher3/.uioverrides.QuickstepLauncher 249300c pid=834
    Local Activity af4233d State:
      mResumed=false mStopped=true mFinished=false
    ViewRoot:
      mAdded=true
    View Hierarchy:
      DecorView@4e123c0[QuickstepLauncher]
        android.widget.LinearLayout{340e8f9 V.E...... .......D 0,0-1920,1036}
          android.view.ViewStub{335403e G.E...... ......I. 0,0-0,0 #10201c5 android:id/action_mode_bar_stub}
          android.widget.FrameLayout{5336e9f V.E...... .......D 0,0-1920,1036 #1020002 android:id/content}
            com.android.launcher3.LauncherRootView{94bbec V.E...... .......D 0,0-1920,1036 #7f0901a1 app:id/launcher}
              com.android.launcher3.dragndrop.DragLayer{51e1bb5 V.E...... .......D 0,0-1920,1036 #7f090110 app:id/drag_layer}
                com.android.launcher3.Workspace{c6a55bb V.ED..... .......D 0,0-1920,1036 #7f090358 app:id/workspace}
                  com.android.launcher3.CellLayout{907aad8 V.ED..... .......D 144,32-1776,929}
                    com.android.launcher3.ShortcutAndWidgetContainer{961be31 V.E...... .......D 36,0-1596,864}
                      com.android.launcher3.widget.LauncherAppWidgetHostView{1771916 VFE....L. R.....ID 276,177-1285,507 #7}
                        android.widget.FrameLayout{65e9297 V.E...... .......D 14,5-995,307 #7f0a0241 app:id/themed_root}
                          android.widget.LinearLayout{eb89c84 VFE...C.. ......ID 0,0-981,302 #1020000 android:id/background}
                            android.widget.TextClock{6630c6d V.ED..... ........ 333,51-647,215 #7f0a0094 app:id/clock}
                com.android.launcher3.Hotseat{65b3d8f V.ED..... .......D 0,923-1920,1036 #7f09017d app:id/hotseat}
                  com.android.launcher3.ShortcutAndWidgetContainer{d34f81c V.E...... .......D 514,0-1406,77}
                    com.android.launcher3.views.DoubleShadowBubbleTextView{4ce5c25 VFED..CL. .F....ID 0,0-68,77 #1}
"""
REAL_RESUMED = """  ACTIVITY de.yaacc/.browser.BrowserActivity 1234 pid=99
    Local Activity 1 State:
      mResumed=true mStopped=false mFinished=false
    View Hierarchy:
      DecorView@11aa22[BrowserActivity]
        android.widget.LinearLayout{1a V.E...... .......D 0,0-1920,1036}
          android.widget.FrameLayout{2b V.E...... .......D 0,100-1920,1036 #1020002 android:id/content}
            android.widget.Button{3c VFED..C.. .F....ID 10,10-210,60 #7f080001 app:id/ok}
"""
real = ui.parse_view_hierarchy(REAL_STOPPED)
ok('real output: the DecorView@ line starts the hierarchy and takes the rectangle of its first child', len(real) == 16 and real[0]['cls'].endswith('DecorView') and real[0]['rect'] == (0, 0, 1920, 1036) and real[0]['depth'] == 0, str(real[:1]))
ok('real output: depth, flags, a view without a name behind its id', real[1]['depth'] == 1 and real[12]['id'] == 'app:id/clock' and real[9]['id'] == '' and real[9]['focusable'] and real[9]['clickable'] is False and real[15]['focused'] and real[15]['clickable'], str([real[9], real[15]]))
ok('real output: a view of the hierarchy with the focus flag but no name', real[15]['id'] == '' and real[15]['focusable'])
rt = ui.fast_tree(real)
clock = [n for n in ui.nodes(rt) if 'clock' in (n.get('resource-id') or '')][0]
ok('real output: absolute bounds over eight parents', clock.get('bounds') == '[803,265][1117,429]', clock.get('bounds'))
ok('real output: the DecorView is not a focusable view of the fast tree', [n.get('focusable') for n in ui.nodes(rt) if n.get('class', '').endswith('DecorView')] == ['false'])
# RecyclerView.toString() adds text behind the closing brace (adapter, layout manager, context): the line is a view, and its children are views of the hierarchy
RV = REAL_RESUMED.replace("            android.widget.Button{3c VFED..C.. .F....ID 10,10-210,60 #7f080001 app:id/ok}\n",
    "            androidx.recyclerview.widget.RecyclerView{4d VFED.V... ........ 0,0-1920,900 #7f080002 app:id/list} de.yaacc.browser.Adapter@7a, layout:androidx.recyclerview.widget.LinearLayoutManager@8b, context:de.yaacc.browser.BrowserActivity@9c\n"
    "              android.widget.LinearLayout{5e VFED..C.. .F....ID 0,147-192,467 #7f080003 app:id/browseContentItem}\n"
    "              android.widget.LinearLayout{6f VFED..C.. ........ 0,467-192,787 #7f080003 app:id/browseContentItem}\n"
    "        something that is not a view but indented like one\n"
    "              android.widget.LinearLayout{70 VFED..C.. ........ 0,787-192,1107 #7f080003 app:id/browseContentItem}\n")
rv = ui.parse_view_hierarchy(RV + "    Next section\n      android.widget.Button{80 VFED..C.. ........ 0,0-10,10}\n")
ok('real output: a view line with text behind the brace (RecyclerView) is a view, and its children are parsed', [v['id'] for v in rv] == ['', '', 'android:id/content', 'app:id/list', 'app:id/browseContentItem', 'app:id/browseContentItem', 'app:id/browseContentItem'], str([v['id'] for v in rv]))
ok('real output: the focus of a child of a RecyclerView is found', [v['focused'] for v in rv].count(True) == 1 and rv[4]['focused'] and rv[4]['depth'] == 4, str(rv[4]))
ok('real output: a line that is no view does not end the hierarchy, a line with less indent does (the next section is not part of it)', len(rv) == 7)
# the real line of the focused Refresh button (Waydroid, Android 13): after the id comes ` aid=<number>` (the accessibility id) before the brace, the focus flag is the F of the state
AID = REAL_RESUMED.replace("            android.widget.Button{3c VFED..C.. .F....ID 10,10-210,60 #7f080001 app:id/ok}\n",
    "            androidx.appcompat.widget.AppCompatImageButton{cc21a12 VFED..C.. .F...... 1864,0-1918,54 #7f0a02de app:id/sectionHeaderRefresh aid=1073741827}\n"
    "            androidx.appcompat.widget.AppCompatImageButton{3ce6942 GFED..C.. ......I. 0,0-0,0 #7f0a02de app:id/sectionHeaderRefresh}\n")
av = ui.parse_view_hierarchy(AID)
ok('real output: a view line with aid=<number> behind the id is a view, with the focus', len(av) == 5 and av[3]['focused'] and av[3]['id'] == 'app:id/sectionHeaderRefresh' and av[3]['rect'] == (1864, 0, 1918, 54), str(av[3:]))
ok('real output: no line of that hierarchy is left unread', av[0].get('unparsed_count') == 0, str(av[0].get('unparsed')))
two = ui.parse_view_hierarchy(REAL_STOPPED + REAL_RESUMED)
ok('real output: with two activities the resumed one is taken', len(two) == 4 and any(v['id'] == 'app:id/ok' for v in two), str(len(two)))
ok('real output: with no resumed activity the first with a hierarchy', len(ui.parse_view_hierarchy(REAL_STOPPED.replace('mResumed=false', 'mResumed=maybe'))) == 16)
ok('real output: an activity without hierarchy before the resumed one is skipped', len(ui.parse_view_hierarchy('  ACTIVITY a/.A 1 pid=1\n    mResumed=false\n' + REAL_RESUMED)) == 4)


# ---------------------------------------------------------------- the fast looks are checked while the crawl runs: no focus (or a focus that differs) is confirmed by a UI dump
kept = ui.fast_tree(views, keep_hidden=True)
kn = {(n.get('resource-id') or '').split('/')[-1]: n for n in ui.nodes(kept)}
ok('fast tree: keep_hidden gives the hidden views too, marked', kn['gone'].get('hidden') == 'true' and kn['hiddenchild'].get('hidden') == 'true' and kn['offscreen'].get('hidden') == 'true' and kn['ok'].get('hidden') != 'true', str({k: v.get('hidden') for k, v in kn.items()}))
ok('fast tree: the default has no hidden views', not ({'gone', 'hiddenchild', 'offscreen'} & {(n.get('resource-id') or '').split('/')[-1] for n in ui.nodes(ui.fast_tree(views))}))
with_output(HIER)
slow_ok = ET.fromstring('<hierarchy><node resource-id="de.yaacc:id/gone" class="b" bounds="[10,230][210,280]" focusable="true" enabled="true" focused="true" text="G"/></hierarchy>')
try:
    expl = ui.explain_fast(ui.focused(slow_ok))
finally:
    ui.sh = real_sh
ok('explain: the view of the hierarchy that has the name of the focused view is described, with why it is not on the screen', 'gone' in expl and 'left out of the fast tree' in expl and 'GFED' in expl and '10 views in the hierarchy, 1 with the focus flag' in expl, expl)

def screens_for_confirm(fast_focus, slow_focus):
    sf = Screen(grid(2, 2), start=slow_focus); ff = Screen(grid(2, 2), start=fast_focus)
    use(sf); dpad_test.ui.dump = staticmethod(sf.dump)
    dpad_test.FAST_LOOK[0] = ff.dump
    return sf, ff
os.environ['DPAD_FAST_CHECK_EVERY'] = '0'
sf, ff = screens_for_confirm(None, 'v01')
dpad_test.FAST_COUNT[0] = 0
got = dpad_test.confirm(ui.focused(ff.dump()))
ok('confirm: the fast looks see no focus, the UI dump sees one: the UI dump is right, the fast looks are off', 'v01' in dpad_test.ident(got[0]) and dpad_test.FAST_LOOK[0] is None and dpad_test.fast_looks_on() is False)
sf, ff = screens_for_confirm(None, None)
got = dpad_test.confirm(ui.focused(ff.dump()))
ok('confirm: no focus on both: the focus is really lost, the fast looks stay on', not got and dpad_test.FAST_LOOK[0] is not None)
sf, ff = screens_for_confirm('v00', 'v00'); sf.dumps = 0
got = dpad_test.confirm(ui.focused(ff.dump()))
ok('confirm: a focus is not checked by a UI dump when the check every N is off', sf.dumps == 0 and 'v00' in dpad_test.ident(got[0]))
os.environ['DPAD_FAST_CHECK_EVERY'] = '3'; dpad_test.FAST_COUNT[0] = 0
sf, ff = screens_for_confirm('v00', 'v11'); sf.dumps = 0
a1 = dpad_test.confirm(ui.focused(ff.dump())); a2 = dpad_test.confirm(ui.focused(ff.dump()))
ok('confirm: the first looks of a series are not checked', sf.dumps == 0 and dpad_test.fast_looks_on() and 'v00' in dpad_test.ident(a2[0]))
a3 = dpad_test.confirm(ui.focused(ff.dump()))
ok('confirm: every third look is checked, a view that differs from the UI dump turns the fast looks off and the UI dump wins', sf.dumps == 1 and not dpad_test.fast_looks_on() and 'v11' in dpad_test.ident(a3[0]))
dpad_test.FAST_COUNT[0] = 0
sf, ff = screens_for_confirm('v00', 'v00'); sf.dumps = 0
for _ in range(3): last = dpad_test.confirm(ui.focused(ff.dump()))
ok('confirm: a check that agrees keeps the fast looks on', sf.dumps == 1 and dpad_test.fast_looks_on() and 'v00' in dpad_test.ident(last[0]))
dpad_test.FAST_LOOK[0] = None
ok('confirm: with the fast looks off nothing is checked', dpad_test.confirm([]) == [])
os.environ['DPAD_FAST_CHECK_EVERY'] = '0'

# a broken fast reader (always no focus) must not change the result of a crawl
g = grid(3, 3); s = Screen(g, start='v00'); use(s); dpad_test.ui.dump = staticmethod(s.dump)
dpad_test.FAST_LOOK[0] = lambda: ET.fromstring('<hierarchy/>')
edges, steps, finished = dpad_test.explore()
ok('explore: a fast reader that sees no focus is turned off at the first key, the walk goes on with UI dumps and finds the whole graph', finished and len(edges) == 9 and dpad_test.FAST_LOOK[0] is None, '%d views' % len(edges))
os.environ.pop('DPAD_FAST_CHECK_EVERY'); dpad_test.ui = ui

# the reading is only compared when the UI dump has a focus (no focus on both sides proves nothing: the touch mode at the start)
nofocus, why = reader_for(slow_tree(focus='nothing').__class__ and ET.fromstring('<hierarchy><node resource-id="android:id/content" class="android.widget.FrameLayout" bounds="[0,100][1920,1080]" focusable="false" enabled="true" focused="false" text=""/></hierarchy>'), text=HIER.replace('.F......', '........'))
ok('fast reader: no focus in the UI dump and none in the hierarchy is not a proof, the fast looks stay off', nofocus is None and 'no view has the focus' in why, why)
# run_crawl looks for a focus first (the first key in the touch mode puts it on a view), then compares
seen_slow = []
sc = Screen(grid(2, 2), start=None); use(sc); dpad_test.ui.dump = staticmethod(sc.dump)
dpad_test.ui = type('U2', (), {'key': staticmethod(sc.key), 'keys': staticmethod(sc.keys), 'dump': staticmethod(sc.dump), 'look': staticmethod(sc.dump), 'focused': staticmethod(ui.focused), 'nodes': staticmethod(ui.nodes), 'label': staticmethod(ui.label),
                              'make_fast_reader': staticmethod(lambda r: (seen_slow.append(ui.focused(r)), (None, 'for a test'))[1]), 'match_fast': staticmethod(ui.match_fast),
                              'covers': staticmethod(ui.covers), 'bounds': staticmethod(ui.bounds)})
dpad_test.explore = lambda limit=None: ({}, 0, True)
dpad_test.run_crawl('t')
ok('run_crawl: the UI dump that the fast reading is compared with has a focus (a key was pressed first)', len(seen_slow) == 1 and len(seen_slow[0]) == 1, str(seen_slow))
dpad_test.explore = saved[2]; dpad_test.ui = ui; dpad_test.results.clear()

def nd(name, b, focus='true'):
    return ET.fromstring('<node resource-id="de.yaacc:id/%s" class="x" bounds="%s" focused="%s"/>' % (name, b, focus))
ok('agrees: the same view in the same place', dpad_test.agrees([nd('a', '[0,0][10,10]')], [nd('a', '[0,0][10,10]')]))
ok('agrees: the same number of views is needed (two with the focus in the hierarchy, one in the UI dump)', not dpad_test.agrees([nd('a', '[0,0][10,10]'), nd('a', '[0,0][10,10]')], [nd('a', '[0,0][10,10]')]))
ok('agrees: the same name in another place is another view', not dpad_test.agrees([nd('a', '[100,100][110,110]')], [nd('a', '[0,0][10,10]')]))
ok('agrees: no focus on both sides', dpad_test.agrees([], []))

# a walk (several keys, then one look) is confirmed too: a fast reader that is only wrong after a walk is caught
g = grid(3, 3); s = Screen(g, start='v00'); use(s); dpad_test.ui.dump = staticmethod(s.dump)
walked = [False]; orig_keys = s.keys
def keys_and_mark(codes, gap=None, wait=1.2):
    walked[0] = True; return orig_keys(codes, gap, wait)
dpad_test.ui.keys = staticmethod(keys_and_mark)
dpad_test.FAST_LOOK[0] = lambda: ET.fromstring('<hierarchy/>') if walked[0] else s.dump()
edges, steps, finished = dpad_test.explore()
ok('explore: a fast reader that goes wrong after a walk is turned off and the UI dump goes on', finished and len(edges) == 9 and dpad_test.FAST_LOOK[0] is None, '%d views' % len(edges))
dpad_test.FAST_LOOK[0] = None

# the count of looks starts at 0 with every crawl
dpad_test.ui = ui
saved = (ui.dump, ui.make_fast_reader, dpad_test.explore)
ui.dump = lambda retries=10: slow; ui.look = lambda: slow
ui.make_fast_reader = lambda r: (my_reader, '')
counts = []
dpad_test.explore = lambda limit=None: (counts.append(dpad_test.FAST_COUNT[0]), ({fast_name: {'DOWN': fast_name}}, 3, True))[1]
dpad_test.FAST_COUNT[0] = 7; dpad_test.run_crawl('t')
ok('run_crawl: the count of looks for the check every N starts at 0', counts == [0], str(counts))
ui.dump, ui.make_fast_reader, dpad_test.explore = saved; ui.look = real_look; dpad_test.results.clear(); dpad_test.ui = ui

# ---------------------------------------------------------------- lines of the hierarchy that are not read must neither crash the run nor go unmentioned
skipped = ui.parse_view_hierarchy(RV.replace("        something that is not a view but indented like one\n", "        someWeird.View(no braces) here\n        another weird line\n"))
ok('unparsed lines: the views are read, the lines that are no view are counted and kept as examples', len(skipped) == 7 and skipped[0].get('unparsed_count') == 2 and 'someWeird.View' in skipped[0].get('unparsed', [''])[0], str(skipped[0].get('unparsed_count')))
jump = [{'depth': 0, 'cls': 'DecorView', 'hash': 'a', 'visible': True, 'focusable': False, 'enabled': True, 'clickable': False, 'focused': False, 'selected': False, 'rect': (0, 0, 100, 100), 'id': ''},
        {'depth': 3, 'cls': 'android.widget.Button', 'hash': 'b', 'visible': True, 'focusable': True, 'enabled': True, 'clickable': False, 'focused': True, 'selected': False, 'rect': (5, 5, 20, 20), 'id': 'app:id/x'}]
try:
    jt = ui.fast_tree(jump); crashed = False
except IndexError:
    crashed = True
ok('fast tree: a view whose parents were not read (the depth jumps) does not crash it', not crashed)
with_output(HIER)
saved_ft = ui.fast_tree
ui.fast_tree = lambda *a, **k: (_ for _ in ()).throw(ValueError('boom'))
try:
    mf, why = ui.make_fast_reader(slow_tree())
finally:
    ui.fast_tree = saved_ft; ui.sh = real_sh
ok('fast reader: an error while reading is a reason for the fast looks to be off, not a crash', mf is None and 'boom' in why, why)
with_output(HIER.replace('    Some other section\n', '              weird line with no braces\n    Some other section\n'))
try:
    expl2 = ui.explain_fast(ui.focused(slow_ok))
finally:
    ui.sh = real_sh
ok('explain: lines of the hierarchy that were not read are named', '1 lines of the hierarchy were not read' in expl2 and 'weird line' in expl2, expl2)

rd, why = reader_for(slow_tree())
saved_parse = ui.parse_view_hierarchy
ui.parse_view_hierarchy = lambda text: (_ for _ in ()).throw(ValueError('boom'))
try:
    got = rd()
finally:
    ui.parse_view_hierarchy = saved_parse
ok('fast reader: a look that raises gives None (the walk takes a UI dump)', rd is not None and got is None)

# ---------------------------------------------------------------- the modes and what each runs
ok('modes: every mode and the parts it runs', {m: dpad_test.parts_of(m) for m in dpad_test.MODES} == {
    'req': ('req', 'bar'), 'bar': ('bar',), 'players': ('players',), 'crawl': ('crawl',), 'fastlooks': ('fastlooks',), 'all': ('req', 'bar', 'players', 'crawl'), 'portrait': ('req', 'bar', 'players', 'crawl'), 'touch': ('touch',), 'touch-portrait': ('touch',), 'classic': ('classic',), 'local': ('local',)}, str({m: dpad_test.parts_of(m) for m in dpad_test.MODES}))
ok('modes: crawl is a mode (only the two crawls of the new layout, no checks before them)', 'crawl' in dpad_test.MODES and dpad_test.parts_of('crawl') == ('crawl',))
ok('modes: an unknown mode runs nothing', dpad_test.parts_of('crwal') is None and dpad_test.parts_of('') is None)

# ---------------------------------------------------------------- the diagnosis of the fast looks (mode fastlooks): one dump, one reading, the verdict and what is needed to fix a difference
import io, contextlib
class DiagUi:
    def __init__(self, reader_result):
        self.reader_result = reader_result; self.calls = []
        self.focused = staticmethod(ui.focused); self.nodes = staticmethod(ui.nodes); self.label = staticmethod(ui.label)
    def dump(self, retries=10):
        self.calls.append('dump'); return slow_tree()
    def fresh_start(self):
        self.calls.append('start')
    def make_fast_reader(self, r):
        self.calls.append('reader'); return self.reader_result
    def explain_fast(self, slow):
        self.calls.append('explain'); return 'EXPLANATION'
dpad_test.ui = DiagUi((lambda: slow_tree(), ''))
REAL_SETTLE = dpad_test.settle
dpad_test.settle = lambda *a, **k: None; dpad_test.ensure_focus = lambda: None
buf = io.StringIO()
with contextlib.redirect_stdout(buf):
    dpad_test.run_fast_diagnosis()
out = buf.getvalue()
ok('diagnosis: fast looks that work are reported as on, with the time of one fast look and one UI dump', 'fast looks: ON' in out and 'one fast look' in out and 'one UI dump' in out, out)
dpad_test.ui = DiagUi((None, 'because of a test'))
buf = io.StringIO()
with contextlib.redirect_stdout(buf):
    dpad_test.run_fast_diagnosis()
out = buf.getvalue()
ok('diagnosis: fast looks that are off give the reason and the explanation of the lines of the output', 'fast looks: OFF' in out and 'because of a test' in out and 'EXPLANATION' in out, out)
ok('diagnosis: it is a mode that runs only itself', dpad_test.parts_of('fastlooks') == ('fastlooks',))
dpad_test.ui = ui

with_output(HIER.replace('    Some other section\n', '              weird line mentioning gone in its text\n    Some other section\n'))
try:
    expl3 = ui.explain_fast(ui.focused(slow_ok))
finally:
    ui.sh = real_sh
seg = [l for l in expl3.splitlines() if l.strip().startswith('lines of the raw output that mention')]
ok('explain: every line of the raw output that mentions the name of the focused view is shown, whether it was read as a view or not', len(seg) == 1 and 'weird line mentioning gone' in seg[0] and 'app:id/gone' in seg[0] and '(2)' in seg[0], str(seg))

# ---------------------------------------------------------------- the hybrid look (ui.look): the view hierarchy for the focus, the texts from the UI dumps of earlier looks
class Device:
    """a screen as the device shows it: views with a depth, place, text, focus; answers dumpsys activity top (relative bounds, real line format), dumpsys window and uiautomator dump"""
    def __init__(self, offset=0, window='de.yaacc/de.yaacc.browser.BrowserActivity'):
        self.offset = offset; self.window = window; self.dumps = 0; self.dumpsys = 0; self.foreign = None; self.hierarchy = True; self.extra_focusable = False; self.extra_text = False
        self.views = [
            ('', 'android.widget.FrameLayout', 'android:id/content', (0, 0, 1000, 600), '', '', False, 1),
            ('list', 'androidx.recyclerview.widget.RecyclerView', 'app:id/list', (0, 0, 1000, 600), '', '', False, 2),
            ('row1', 'android.widget.LinearLayout', 'app:id/browseContentItem', (0, 0, 1000, 100), '', '', True, 3),
            ('name1', 'android.widget.TextView', 'app:id/browseContentItemName', (10, 10, 500, 50), 'Audio', '', False, 4),
            ('play1', 'android.widget.ImageButton', 'app:id/browseContentItemPlay', (900, 10, 960, 70), '', 'Play item', True, 4),
            ('row2', 'android.widget.LinearLayout', 'app:id/browseContentItem', (0, 100, 1000, 200), '', '', True, 3),
            ('name2', 'android.widget.TextView', 'app:id/browseContentItemName', (10, 110, 500, 150), 'Video', '', False, 4),
            ('play2', 'android.widget.ImageButton', 'app:id/browseContentItemPlay', (900, 110, 960, 170), '', 'Play item', True, 4),
            ('wide', 'android.widget.TextView', 'app:id/browseContentItemInfo', (900, 120, 1100, 160), 'Long info', '', False, 4)]
        self.focus = 'row1'; self.texts = {}
    def sh(self, *args, timeout=120):
        a = ' '.join(args)
        if a.startswith('shell dumpsys activity top'):
            self.dumpsys += 1
            return self.dumpsys_text() if self.hierarchy else 'nothing'
        if a.startswith('shell dumpsys window'):
            return 'mCurrentFocus=Window{a1 u0 %s}\n' % (self.foreign or self.window)
        if a.startswith('exec-out uiautomator'):
            self.dumps += 1
            return self.xml()
        return ''
    def dumpsys_text(self):
        lines = ['TASK 1', '  ACTIVITY de.yaacc/.X 1 pid=1', '    mResumed=true', '    View Hierarchy:', '      DecorView@a1[X]',
                 '        android.widget.LinearLayout{b1 V.E...... .......D 0,0-1000,600}']
        origins = {}                                           # depth -> absolute origin of the last view at that depth (bounds in the output are relative to the parent)
        for i, (key, cls, rid, (l, tp, r, b), text, desc, focusable, depth) in enumerate(self.views):
            ox, oy = origins.get(depth - 1, (0, 0)); origins[depth] = (l, tp)
            flags = 'V' + ('F' if focusable else '.') + 'ED' + '..' + ('C' if focusable else '.') + '..'
            state = '.F......' if key == self.focus else '........'
            idpart = (' #7f%06x %s' % (i + 1, rid)) if rid else ''
            aid = (' aid=%d' % (1000 + i)) if key == self.focus else ''
            tail = ' some.Adapter@1, layout:x.Manager@2, context:de.yaacc.X@3' if cls.endswith('RecyclerView') else ''
            lines.append('%s%s{a%02x %s %s %d,%d-%d,%d%s%s}%s' % (' ' * (8 + 2 * depth), cls, i, flags, state, l - ox, tp - oy, r - ox, b - oy, idpart, aid, tail))
        lines.append('    Some other section')
        return '\n'.join(lines)
    def xml(self):
        out = ['<?xml version="1.0"?><hierarchy rotation="0">']
        out.append('<node class="android.widget.FrameLayout" resource-id="de.yaacc:id/content_outer" text="" content-desc="" bounds="[0,0][1000,%d]" focusable="false" focused="false" package="de.yaacc">' % (600 + self.offset))
        depth_stack = []
        for i, (key, cls, rid, (l, tp, r, b), text, desc, focusable, depth) in enumerate(self.views):
            while depth_stack and depth_stack[-1] >= depth:
                depth_stack.pop(); out.append('</node>')
            depth_stack.append(depth)
            res = ('de.yaacc:' + rid.split(':', 1)[1]) if rid.startswith('app:') else rid
            txt = self.texts.get(key, text)
            out.append('<node class="%s" resource-id="%s" text="%s" content-desc="%s" bounds="[%d,%d][%d,%d]" focusable="%s" enabled="true" focused="%s" clickable="%s" package="de.yaacc">' % (
                cls, res, txt, desc, l, tp + self.offset, min(r, 1000), b + self.offset, 'true' if focusable else 'false', 'true' if key == self.focus else 'false', 'true' if focusable else 'false'))
        if self.extra_focusable:
            out.append('<node class="android.widget.Button" resource-id="de.yaacc:id/hidden" text="" content-desc="" bounds="[0,0][50,50]" focusable="true" enabled="true" focused="false" package="de.yaacc"/>')
        if self.extra_text:
            out.append('<node class="android.widget.TextView" resource-id="de.yaacc:id/lonely" text="Only in the dump" content-desc="" bounds="[0,0][50,50]" focusable="false" enabled="true" focused="false" package="de.yaacc"/>')
        if self.foreign:
            out.append('<node class="android.widget.PopupItem" resource-id="" text="Popup" content-desc="" bounds="[0,0][50,50]" focusable="true" enabled="true" focused="true" package="de.yaacc"/>')
        out.append('</node>' * (len(depth_stack) + 1) + '</hierarchy>')
        return ''.join(out)

real_sh2 = ui.sh
def on(dev):
    ui.sh = dev.sh; ui.hybrid_reset(); os.environ['DPAD_LOOK_CHECK_EVERY'] = '1000'
def focus_names(tree):
    return [(n.get('resource-id') or '').split('/')[-1] + ('|' + n.get('content-desc') if n.get('content-desc') else '') for n in ui.focused(tree)]
try:
    dev = Device(); on(dev)
    t1 = ui.look()
    ok('look: the first look is a UI dump (it teaches the texts)', dev.dumps == 1 and focus_names(t1) == ['browseContentItem'], 'dumps %d' % dev.dumps)
    dev.focus = 'play1'; t2 = ui.look()
    ok('look: after a key the focus comes from the view hierarchy, no new UI dump', dev.dumps == 1 and focus_names(t2) == ['browseContentItemPlay|Play item'], 'dumps %d, %s' % (dev.dumps, focus_names(t2)))
    ok('look: the texts of the views are those of the UI dump', [n.get('text') for n in ui.nodes(t2) if 'browseContentItemName' in (n.get('resource-id') or '')] == ['Audio', 'Video'])
    ok('look: the tree is nested (the name of the row of a focused button is found through its parents)', dpad_test.focused_row(t2) == 'Audio (button)', str(dpad_test.focused_row(t2)))
    dev.focus = 'play2'; t3 = ui.look()
    ok('look: another row, same screen: still no UI dump', dev.dumps == 1 and dpad_test.focused_row(t3) == 'Video (button)')
    dev.texts['name1'] = 'Changed'
    ok('look: a text that changes in place is not seen by a look (a check that needs it takes a UI dump) ...', [n.get('text') for n in ui.nodes(ui.look()) if 'browseContentItemName' in (n.get('resource-id') or '')][0] == 'Audio')
    ok('look: ... and is seen by a UI dump', [n.get('text') for n in ui.nodes(ui.dump()) if 'browseContentItemName' in (n.get('resource-id') or '')][0] == 'Changed')
    dev.texts.clear()
    n_dumps = dev.dumps
    dev.views[5] = ('row2', 'android.widget.LinearLayout', 'app:id/browseContentItem', (0, 120, 1000, 220), '', '', True, 3)    # the list scrolled: a view in another place is unknown
    t4 = ui.look()
    ok('look: a view that was never seen in that place needs a UI dump', dev.dumps == n_dumps + 1)
    dev.focus = 'row2'; before = dev.dumps; ui.look()
    ok('look: and after it that screen is known', dev.dumps == before)
    dev.focus = None; before = dev.dumps
    ok('look: no view with the focus: a UI dump (the focus may be in another window)', ui.look() is not None and dev.dumps == before + 1)
    dev.focus = 'row1'; ui.look(); dev.window = 'de.yaacc/de.yaacc.OtherActivity'; before = dev.dumps; ui.look()
    ok('look: another window in front (an activity, a popup): a UI dump', dev.dumps == before + 1)
    dev.window = 'de.yaacc/de.yaacc.browser.BrowserActivity'; dev.foreign = 'PopupWindow:1a'; before = dev.dumps; ui.look()
    ok('look: a popup window in front: a UI dump', dev.dumps == before + 1)
    dev.foreign = None; before = dev.dumps; ui.look(); ui.look()
    ok('look: when it is gone the screen is known again', dev.dumps <= before + 1, '%d' % (dev.dumps - before))
    dev2 = Device(offset=24); on(dev2); ui.look(); dev2.focus = 'play1'; t5 = ui.look()
    slow5 = ui.dump()
    ok('look: a window that sits lower on the screen (offset): the same bounds as the UI dump', dev2.dumps == 2 and [n.get('bounds') for n in ui.focused(t5)] == [n.get('bounds') for n in ui.focused(slow5)], str([n.get('bounds') for n in ui.focused(t5)]))
    dev3 = Device(); dev3.hierarchy = False; on(dev3); ui.look(); before = dev3.dumps; ui.look()
    ok('look: no view hierarchy in the output: a UI dump each time, not switched off by it at once', dev3.dumps == before + 1 and ui.HYBRID['off'] is None)
    dev4 = Device(); on(dev4); os.environ['DPAD_LOOK_CHECK_EVERY'] = '3'; ui.hybrid_reset(); ui.look(); dev4.focus = 'play1'
    dumps_before = dev4.dumps
    for _ in range(5): ui.look()
    ok('look: every N-th look is compared with a UI dump', dev4.dumps - dumps_before == 2, str(dev4.dumps - dumps_before))
    class Lying(Device):
        def dumpsys_text(self):
            real = self.focus; self.focus = 'play2' if real == 'row1' else real     # the hierarchy shows another focus than the UI dump
            try:
                return Device.dumpsys_text(self)
            finally:
                self.focus = real
    dev5 = Lying(); on(dev5); os.environ['DPAD_LOOK_CHECK_EVERY'] = '1'; ui.hybrid_reset()
    buf = io.StringIO()
    with contextlib.redirect_stdout(buf):
        r1 = ui.look(); r2 = ui.look(); r3 = ui.look()
    ok('look: a hierarchy that disagrees with the UI dump: the UI dump is returned, the look switches itself off with a message', focus_names(r1) == ['browseContentItem'] and ui.HYBRID['off'] is not None and 'hybrid' in buf.getvalue(), str(ui.HYBRID['off']))
    before = dev5.dumpsys
    ui.look()
    ok('look: switched off, it only dumps (no dumpsys call)', dev5.dumpsys == before)
    dev6 = Device(); on(dev6); os.environ['DPAD_FAST_LOOK'] = '0'
    try:
        ui.look(); dev6.focus = 'play1'; ui.look()
        ok('look: DPAD_FAST_LOOK=0 is a UI dump every time', dev6.dumps == 2 and dev6.dumpsys == 0)
    finally:
        os.environ.pop('DPAD_FAST_LOOK')
    dev7 = Device(); on(dev7); ui.look()
    saved_pv = ui.parse_view_hierarchy
    ui.parse_view_hierarchy = lambda text: (_ for _ in ()).throw(ValueError('boom'))
    buf = io.StringIO()
    try:
        with contextlib.redirect_stdout(buf):
            tr = ui.look()
    finally:
        ui.parse_view_hierarchy = saved_pv
    ok('look: an error in the fast reading is a UI dump and the look is off', tr is not None and ui.HYBRID['off'] is not None and 'boom' in ui.HYBRID['off'])
    dev8 = Device(); dev8.foreign = 'PopupWindow:1a'; on(dev8); ui.look(); dev8.foreign = None; before = dev8.dumps; ui.look()
    ok('look: a screen that was learnt with a focusable view of another window is not served from the hierarchy', dev8.dumps == before + 1)
    dev9 = Device(); on(dev9); ui.look(); dev9.focus = 'play1'
    ok('focus_label: the fast way gives the label of the focused view without a UI dump, the default is a UI dump', (lambda d0: ui.focus_label(fast=True) is not None and dev9.dumps == d0 and (ui.focus_label() is not None) and dev9.dumps == d0 + 1)(dev9.dumps))
finally:
    ui.sh = real_sh2; os.environ.pop('DPAD_LOOK_CHECK_EVERY', None); ui.hybrid_reset()

# the steps that only follow the focus use the hybrid look (move_to_row, the action bar loops, the focus labels of the players), not a UI dump each
g = grid(1, 6); s = Screen({('v0%d' % c): ({'R': 'v0%d' % (c + 1)} if c < 5 else {}) | ({'L': 'v0%d' % (c - 1)} if c > 0 else {}) for c in range(6)}, start='v00'); use(s)
saved_rows = (dpad_test.row_names, dpad_test.focused_row)
dpad_test.row_names = lambda r: ['v00', 'v01', 'v02', 'v03', 'v04', 'v05']
dpad_test.focused_row = lambda r: next((n.get('text') for n in ui.focused(r)), None)
reached = dpad_test.move_to_row('v04')
ok('move_to_row: the focus is followed with looks, not with UI dumps', reached and s.looks >= 4 and s.dumps == 0, 'looks %d, dumps %d' % (s.looks, s.dumps))
dpad_test.row_names, dpad_test.focused_row = saved_rows; dpad_test.ui = ui

try:
    dev = Device(); on(dev); ui.look(); dev.focus = 'play1'; before = dev.dumps; ui.look()
    ok('look: a view that the UI dump cuts at the edge of the screen has its text from the dump', dev.dumps == before and 'Long info' in [n.get('text') for n in ui.nodes(ui.look())], str(dev.dumps - before))
    dev = Device(); dev.extra_focusable = True; on(dev); ui.look(); before = dev.dumps; ui.look()
    ok('look: a focusable view in the UI dump that the hierarchy does not show: always a UI dump', dev.dumps == before + 1)
    dev = Device(); dev.extra_text = True; on(dev); ui.look(); before = dev.dumps; ui.look()
    ok('look: a text in the UI dump that the hierarchy does not show: always a UI dump (the look cannot give that text)', dev.dumps == before + 1)
    class Once(Device):
        lie = True
        def dumpsys_text(self):
            real = self.focus
            if Once.lie and real == 'row1':
                self.focus = 'play2'
            try:
                return Device.dumpsys_text(self)
            finally:
                self.focus = real
    dev = Once(); on(dev)
    ui.look()
    ok('look: one disagreement does not switch the look off', ui.HYBRID['off'] is None and ui.HYBRID['strikes'] == 1)
    before = dev.dumps; ui.look()
    ok('look: a screen where the readings disagreed is not served from the hierarchy', dev.dumps == before + 1 or ui.HYBRID['off'] is not None)
    ok('look: a second disagreement in a row switches it off', ui.HYBRID['off'] is not None)
    dev = Once(); on(dev); Once.lie = True; ui.look(); Once.lie = False; ui.look()
    ok('look: an agreement in between resets the count of disagreements', ui.HYBRID['strikes'] == 0 and ui.HYBRID['off'] is None)
finally:
    ui.sh = real_sh2; os.environ.pop('DPAD_LOOK_CHECK_EVERY', None); ui.hybrid_reset()

try:
    for code, goes in (('KEYCODE_DPAD_CENTER', True), ('KEYCODE_BACK', True), ('KEYCODE_ENTER', True), ('KEYCODE_DPAD_DOWN', False), ('KEYCODE_DPAD_RIGHT', False)):
        dev = Device(); on(dev); real_pause = ui.pause; ui.pause = lambda *a, **k: None; ui.look(); dev.focus = 'play1'; ui.look(); before = dev.dumps
        ui.key(code); ui.look()
        ui.pause = real_pause
        ok('look: after %s the screen is learnt again with a UI dump: %s' % (code, goes), (dev.dumps == before + 1) == goes, 'dumps %d' % (dev.dumps - before))
    dev = Device(); on(dev); ui.look(); dev.focus = 'play1'; ui.look(); before = dev.dumps
    ui.keys(['KEYCODE_DPAD_DOWN', 'KEYCODE_DPAD_CENTER']); ui.look()
    ok('look: a way of keys with a navigation key in it forgets the screen too', dev.dumps == before + 1)
    dev = Device(); on(dev); ui.look(); dev.views[3] = ('name1', 'android.widget.TextView', 'app:id/browseContentItemName', (10, 10, 500, 50), 'Other folder', '', False, 4)
    ui.key('KEYCODE_DPAD_CENTER'); r = ui.look()
    ok('look: a folder whose rows sit where the rows of the folder before sat shows its own texts', [n.get('text') for n in ui.nodes(r) if 'browseContentItemName' in (n.get('resource-id') or '')][0] == 'Other folder')
finally:
    ui.sh = real_sh2; os.environ.pop('DPAD_LOOK_CHECK_EVERY', None); ui.hybrid_reset()

# ---------------------------------------------------------------- portrait: the screen size is turned with wm size (the same on every device), and put back
class WmDevice:
    def __init__(self, out): self.out = out; self.calls = []
    def sh(self, *args, timeout=120):
        a = ' '.join(args); self.calls.append(a)
        return self.out if a.startswith('shell wm size') and a.strip() == 'shell wm size' else ''
def with_wm(out):
    d = WmDevice(out); saved = (ui.sh, ui.pause); ui.sh = d.sh; ui.pause = lambda *a, **k: None
    return d, saved
ok('wm size: physical only', ui.parse_wm_size('Physical size: 1920x1080\n') == ((1920, 1080), None))
ok('wm size: with an override', ui.parse_wm_size('Physical size: 1920x1080\nOverride size: 960x540\n') == ((1920, 1080), (960, 540)))
ok('wm size: nothing readable', ui.parse_wm_size('error: nothing') == (None, None))
ok('portrait_size: the long side is the height', ui.portrait_size((960, 540)) == (540, 960) and ui.portrait_size((1080, 1920)) == (1080, 1920))
d, saved = with_wm('Physical size: 1920x1080\n')
try:
    token = ui.enter_portrait()
    ok('enter_portrait: a landscape screen without an override is set to the portrait size, the token says to reset', 'shell wm size 1080x1920' in d.calls and token == 'reset', str(d.calls))
    d.calls.clear(); ui.leave_portrait(token)
    ok('leave_portrait: reset puts the size back as it was (no override)', d.calls == ['shell wm size reset'], str(d.calls))
finally:
    ui.sh, ui.pause = saved
d, saved = with_wm('Physical size: 1920x1080\nOverride size: 960x540\n')
try:
    token = ui.enter_portrait()
    ok('enter_portrait: an override is kept in the token and the portrait size is its swap', 'shell wm size 540x960' in d.calls and token == '960x540', '%s %s' % (d.calls, token))
    d.calls.clear(); ui.leave_portrait(token)
    ok('leave_portrait: the old override is set again', d.calls == ['shell wm size 960x540'], str(d.calls))
finally:
    ui.sh, ui.pause = saved
d, saved = with_wm('Physical size: 1080x1920\n')
try:
    token = ui.enter_portrait()
    ok('enter_portrait: a screen that is portrait already is not touched, and leave does nothing', token is None and not any('wm size 1' in c or 'wm size reset' in c for c in d.calls), str(d.calls))
    d.calls.clear(); ui.leave_portrait(token)
    ok('leave_portrait: no token, no call', d.calls == [])
finally:
    ui.sh, ui.pause = saved
d, saved = with_wm('Physical size: 1000x1000\n')
try:
    ok('enter_portrait: a square screen is left alone (it is not landscape)', ui.enter_portrait() is None and not any('wm size 1' in c for c in d.calls), str(d.calls))
finally:
    ui.sh, ui.pause = saved
d, saved = with_wm('error')
try:
    try:
        ui.enter_portrait(); err = None
    except RuntimeError as e:
        err = str(e)
    ok('enter_portrait: a size that cannot be read is an error that says so', err is not None and 'wm size' in err, str(err))
finally:
    ui.sh, ui.pause = saved
root_p = ET.fromstring('<hierarchy><node bounds="[0,0][540,960]"><node bounds="[0,0][540,100]"/></node></hierarchy>')
root_l = ET.fromstring('<hierarchy><node bounds="[0,0][960,540]"/></hierarchy>')
ok('screen_dims: the size of the biggest node, portrait', ui.screen_dims(root_p) == (540, 960) and ui.screen_dims(root_l) == (960, 540))
ok('modes: portrait runs the parts of all', dpad_test.parts_of('portrait') == dpad_test.parts_of('all') and 'portrait' in dpad_test.MODES)

# portrait_start: the size is turned, the app started, O1 decides
class PStart:
    def __init__(self, dims): self.dims = dims; self.calls = []
saved_ps = (ui.enter_portrait, ui.fresh_start, ui.screen_dims, dpad_test.ui)
dpad_test.ui = ui
try:
    for dims, want_ok in (((540, 960), True), ((960, 540), False), ((0, 0), False)):
        calls = []
        ui.enter_portrait = lambda: (calls.append('enter'), 'reset')[1]
        ui.fresh_start = lambda *a, **k: (calls.append('start'), ET.fromstring('<hierarchy/>'))[1]
        ui.screen_dims = lambda r, d=dims: d
        dpad_test.results.clear()
        tok, shown = dpad_test.portrait_start()
        o1 = [r for r in dpad_test.results if r[0] == 'O1']
        ok('portrait_start: %dx%d is %sportrait: O1 %s' % (dims + ('' if want_ok else 'not ', 'passes' if want_ok else 'fails')), tok == 'reset' and shown == want_ok and len(o1) == 1 and o1[0][2] == want_ok and calls == ['enter', 'start'], '%s %s %s' % (tok, shown, calls))
    ui.fresh_start = lambda *a, **k: None
    dpad_test.results.clear(); tok, shown = dpad_test.portrait_start()
    ok('portrait_start: no screen after the start is not portrait', shown is False and dpad_test.results[-1][2] is False)
    dpad_test.results.clear()
finally:
    ui.enter_portrait, ui.fresh_start, ui.screen_dims, dpad_test.ui = saved_ps

# ---------------------------------------------------------------- reach: the keys to a view that is named by a finder (local server mode)
def with_bounds(screen):
    """the dumps of the fake screen with a place for every view (row/column of its name vNN), so a direction can be taken from the places"""
    orig = screen.dump
    def dump(retries=10):
        r = orig(retries)
        for n in r.iter('node'):
            name = n.get('text')
            if name and len(name) == 3 and name[1:].isdigit():
                row, col = int(name[1]), int(name[2]); n.set('bounds', '[%d,%d][%d,%d]' % (col * 100, row * 100, col * 100 + 90, row * 100 + 90))
        return r
    screen.dump = dump; screen.look = lambda: dump()
def find_name(name):
    return lambda r: next((n for n in ui.nodes(r) if n.get('text') == name), None)
s = Screen(grid(3, 4), start='v00'); with_bounds(s); use(s)
path = dpad_test.reach(find_name('v23'))
ok('reach: to a view down right, by the places', path is not None and s.focus == 'v23' and len(path) == 5, 'path %s, focus %s' % (path, s.focus))
s = Screen(grid(3, 4), start='v23'); with_bounds(s); use(s)
path = dpad_test.reach(find_name('v00'))
ok('reach: and back up left', path is not None and s.focus == 'v00' and len(path) == 5, 'path %s' % path)
s = Screen(grid(3, 4), start='v11'); with_bounds(s); use(s)
ok('reach: on it already, no key', dpad_test.reach(find_name('v11')) == [] and s.presses == 0)
s = Screen(grid(3, 4), start='v11'); with_bounds(s); use(s)
ok('reach: a view that is not on the screen is not reached, after a few keys', dpad_test.reach(find_name('nothing'), limit=6) is None and s.presses <= 6, 'presses %d' % s.presses)
# a view that no key leads to (the focus never gets there): gives up without pressing forever
g = grid(2, 2); g['v11'] = {'U': 'v01'}; g['v01'] = {'D': 'v01', 'L': 'v00'}; g['v10'] = {'U': 'v00'}; g['v00'] = {'R': 'v01', 'D': 'v10'}
s = Screen(g, start='v00'); with_bounds(s); use(s)
path = dpad_test.reach(find_name('v11'), limit=20)
ok('reach: a view that no key leads to gives None, with the number of keys limited', path is None and s.presses <= 20, 'presses %d' % s.presses)
s = Screen(grid(1, 5), start='v00'); with_bounds(s); use(s)
path = dpad_test.reach(find_name('v04'))
ok('reach: a row of views is walked with RIGHT only', path == ['RIGHT'] * 4, path)
s = Screen(grid(3, 4), start='v00'); s.focus = None; with_bounds(s); use(s)
path = dpad_test.reach(find_name('v22'))
ok('reach: with no focus the first key brings one up and the walk goes on', path is not None and s.focus == 'v22', 'path %s focus %s' % (path, s.focus))
# the state of a check box or switch
cbx = ET.fromstring('<node checked="true"/>'); ncb = ET.fromstring('<node checked="false"/>')
ok('is_checked: reads the checked attribute', dpad_test.is_checked(cbx) is True and dpad_test.is_checked(ncb) is False and dpad_test.is_checked(None) is None)

# a key that moves nothing is not pressed again at that place; the opposite directions are the last resort
g = {'v00': {'R': 'v01'}, 'v01': {'R': 'v02', 'L': 'v00'}, 'v02': {'D': 'v12', 'L': 'v01'}, 'v12': {'U': 'v02'}, 'v10': {}}
s = Screen(g, start='v00'); with_bounds(s); use(s)
path = dpad_test.reach(find_name('v12'), limit=12)
ok('reach: a blocked key is not repeated, the other axis goes on', path == ['RIGHT', 'DOWN', 'RIGHT', 'DOWN'] and s.presses == 4, path)
g = {'v01': {'L': 'v00'}, 'v00': {'D': 'v10'}, 'v10': {'R': 'v11'}, 'v11': {'R': 'v12'}, 'v12': {}}
s = Screen(g, start='v01'); with_bounds(s); use(s)
path = dpad_test.reach(find_name('v12'), limit=12)
ok('reach: when only the opposite direction moves, it is used', path is not None and s.focus == 'v12' and 'LEFT' in path, path)
s = Screen({'v00': {}, 'v11': {}}, start='v00'); with_bounds(s); use(s)
path = dpad_test.reach(find_name('v11'), limit=20)
ok('reach: nothing moves in any direction: given up after the four keys', path is None and s.presses == 4, 'presses %d' % s.presses)
s = Screen(grid(3, 3), start='v11'); with_bounds(s); use(s); codes = []
orig_key = s.key; dpad_test.ui.key = staticmethod(lambda code, n=1, wait=2.0: (codes.append(code), orig_key(code, n, wait))[1])
dpad_test.reach(find_name('nothing'), limit=3)
ok('reach: a view that is not on the screen is looked for downwards first', codes[:1] == ['KEYCODE_DPAD_DOWN'], codes)

# ---------------------------------------------------------------- local server mode: the server control screen
class AppFake:
    """a tiny app: the server list (three views) and the server control screen (six); DOWN/UP walk the views, OK on the settings button opens the screen,
    OK on a switch flips it (after `lag` dumps), BACK returns"""
    VIEWS = {'list': ['serverListLocalServerEnabled', 'serverListLocalServerSettings', 'serverListReceiverEnabled'],
             'control': ['serverOnOff', 'providerEnabled', 'receiverEnabled', 'proxyEnabled', 'filterEnabled', 'mediaStoreRescan']}
    SWITCHES = ('serverOnOff', 'providerEnabled', 'receiverEnabled', 'proxyEnabled', 'filterEnabled', 'serverListReceiverEnabled', 'serverListLocalServerEnabled')
    FOLDERS = ('Music', 'Pictures', 'Movies')
    def __init__(self, server_on=True, lag=0, opens=True, drop_focus_on_back=False, keep_server_on=False, skip_first=False, back_stays=False, without=(), no_settings=False, folders=True, lead=0, scroll=False, wrap=False, opens_without_focus=False, touch=None):
        self.opens_without_focus = opens_without_focus; self.touch = touch; self.wrap = wrap; self.taps = []; self.scroll = scroll; self.lead = lead; self.folders = folders; self.skip_first = skip_first; self.back_stays = back_stays; self.without = without; self.no_settings = no_settings
        self.screen = 'list'; self.focus = None; self.lag = lag; self.opens = opens; self.drop = drop_focus_on_back; self.keep_on = keep_server_on
        self.state = {k: True for k in self.SWITCHES}; self.state['serverOnOff'] = server_on; self.state.update({f: False for f in self.FOLDERS}); self.pending = []; self.keys = []
    def views(self):
        v = [v for v in self.VIEWS[self.screen] if v not in self.without and not (self.no_settings and v == 'serverListLocalServerSettings')]
        if self.screen == 'list': v = ['serverRow%d' % i for i in range(self.lead)] + v      # the cards of servers and receivers above the footer
        return v + (list(self.FOLDERS) if self.screen == 'control' and self.folders else [])
    def key(self, code, n=1, wait=2.0):
        self.keys.append(code); v = self.views(); i = v.index(self.focus) if self.focus in v else None
        if code == 'KEYCODE_DPAD_DOWN' and self.wrap and self.screen == 'list' and self.focus == 'serverRow%d' % (self.lead - 1): self.focus = 'serverRow0'      # the focus goes round in the rows
        elif code == 'KEYCODE_DPAD_DOWN': self.focus = v[0] if i is None else v[min(i + 1, len(v) - 1)]
        elif code == 'KEYCODE_DPAD_UP': self.focus = v[0] if i is None else v[max(i - 1, 0)]
        elif code == 'KEYCODE_DPAD_CENTER' and self.focus:
            if self.screen == 'list' and self.focus == 'serverListLocalServerSettings' and self.opens:
                self.screen = 'control'; self.focus = None if self.opens_without_focus else 'serverOnOff'
            elif self.focus in self.FOLDERS:
                self.state[self.focus] = not self.state[self.focus]
            elif self.focus in self.SWITCHES and not (self.focus == 'serverOnOff' and self.keep_on):
                if self.skip_first and self.focus == 'serverOnOff':
                    self.skip_first = False          # the first press is lost
                else:
                    self.pending.append([self.lag, self.focus])
        elif code == 'KEYCODE_BACK' and self.screen == 'control' and not self.back_stays:
            self.screen = 'list'; self.focus = None if self.drop else 'serverListLocalServerSettings'
    def keys_(self, codes, gap=None, wait=1.2):
        for c in codes: self.key(c)
    def sh(self, *a):
        if a[:3] == ('shell', 'input', 'tap'):
            x, y = int(a[3]), int(a[4]); self.taps.append((x, y)); v = self.views(); i = y // 100
            if self.screen == 'list' and 0 <= i < len(v) and v[i] == 'serverListLocalServerSettings' and self.opens: self.screen = 'control'; self.focus = None
        return ''
    def dump(self, retries=10):
        for p in list(self.pending):
            p[0] -= 1
            if p[0] <= 0: self.pending.remove(p); self.state[p[1]] = not self.state[p[1]]
        root = ET.Element('hierarchy')
        for y, v in enumerate(self.views()):
            if self.scroll and v.startswith('serverRow'):
                if v == self.focus:                      # a list that scrolls under the focus: the row that has it is always at the same place
                    n = ET.SubElement(root, 'node'); n.set('text', 'Power: ' + v); n.set('class', 'android.widget.ImageButton'); n.set('resource-id', 'de.yaacc:id/power_btn')
                    n.set('bounds', '[0,0][100,90]'); n.set('focusable', 'true'); n.set('focused', 'true')
                continue
            if v in self.FOLDERS:
                row = ET.SubElement(root, 'node'); row.set('text', ''); row.set('bounds', '[0,%d][100,%d]' % (y * 100, y * 100 + 90)); row.set('resource-id', 'de.yaacc:id/file_row'); row.set('focusable', 'true'); row.set('focused', 'true' if v == self.focus else 'false')
                nm = ET.SubElement(row, 'node'); nm.set('resource-id', 'de.yaacc:id/file_name'); nm.set('text', v); nm.set('bounds', '[0,%d][50,%d]' % (y * 100, y * 100 + 90))
                cb = ET.SubElement(row, 'node'); cb.set('resource-id', 'de.yaacc:id/file_checkbox'); cb.set('text', ''); cb.set('class', 'android.widget.CheckBox'); cb.set('focusable', 'true')
                cb.set('bounds', '[50,%d][100,%d]' % (y * 100, y * 100 + 90)); cb.set('focused', 'true' if v == self.focus else 'false'); cb.set('checked', 'true' if self.state[v] else 'false')
                continue
            n = ET.SubElement(root, 'node'); n.set('text', ''); n.set('class', 'android.widget.Switch' if v in self.SWITCHES else 'android.widget.Button')
            n.set('resource-id', 'de.yaacc:id/' + v); n.set('bounds', '[0,%d][100,%d]' % (y * 100, y * 100 + 90)); n.set('focusable', 'true')
            n.set('focused', 'true' if v == self.focus else 'false')
            if v in self.SWITCHES: n.set('checked', 'true' if self.state[v] else 'false')
        return root
    def top(self): return 'de.yaacc/de.yaacc.upnp.server.YaaccUpnpServerControlActivity' if self.screen == 'control' else 'de.yaacc/de.yaacc.browser.TabBrowserActivity'
def use_app(app):
    dpad_test.ui = type('FakeUi', (), {
        'key': staticmethod(app.key), 'keys': staticmethod(app.keys_), 'dump': staticmethod(app.dump), 'look': staticmethod(app.dump),
        'focused': staticmethod(ui.focused), 'nodes': staticmethod(ui.nodes), 'label': staticmethod(ui.label), 'has_id': staticmethod(ui.has_id),
        'sh': staticmethod(getattr(app, 'sh', lambda *a: '')), 'covers': staticmethod(ui.covers), 'bounds': staticmethod(ui.bounds), 'pause': staticmethod(lambda s: None), 'top_activity': staticmethod(app.top),
        'fresh_start': staticmethod(lambda ready_id='x': (setattr(app, 'screen', 'list'), setattr(app, 'focus', 'serverRow0' if getattr(app, 'lead', 0) else 'serverListLocalServerEnabled'), app.dump())[2]),
        'window_touch_mode': staticmethod(lambda: app.touch), 'focus_label': staticmethod(lambda fast=False: ' | '.join(ui.label(n) for n in ui.focused(app.dump())) or None)})
    dpad_test.results.clear(); dpad_test.crawled = []; dpad_test.settle = REAL_SETTLE; dpad_test.SWITCH_WAIT = 0.3
    dpad_test.run_crawl = lambda name: dpad_test.crawled.append(('crawl', name))
    dpad_test.run_action_bar = lambda name: dpad_test.crawled.append(('bar', name))
def outcome(rid):
    return next((ok for r, d, ok, _ in dpad_test.results if r == rid), None)

app = AppFake(); use_app(app)
ok('wait_state: the state it waits for is there at once', dpad_test.wait_state(find_name('x'), True, seconds=0) is False)
app = AppFake(lag=3); use_app(app); app.focus = 'serverOnOff'; app.screen = 'control'; app.key('KEYCODE_DPAD_CENTER')
f_on = lambda r: dpad_test.by_id(r, 'serverOnOff')
ok('wait_state: waits for the change that comes after some dumps', dpad_test.wait_state(f_on, False, seconds=30) is True)
app = AppFake(lag=10 ** 6); use_app(app); app.focus = 'serverOnOff'; app.screen = 'control'; app.key('KEYCODE_DPAD_CENTER')
ok('wait_state: a change that never comes: False (and not forever)', dpad_test.wait_state(f_on, False, seconds=0) is False)

app = AppFake(); use_app(app); app.screen = 'control'
before, after = dpad_test.toggle(f_on)
ok('toggle: reaches the switch, OK flips it, reports the state before and the change', before is True and after is True and app.state['serverOnOff'] is False, (before, after, app.state))
app = AppFake(); use_app(app); app.screen = 'control'
ok('toggle: a view that is not there: (None, None) and no key pressed more than the search needs', dpad_test.toggle(find_name('nothing'))[0] is None)
app = AppFake(keep_server_on=True); use_app(app); app.screen = 'control'
before, after = dpad_test.toggle(f_on, seconds=0)
ok('toggle: a switch that did not change reports it', before is True and after is False)

app = AppFake(); use_app(app); dpad_test.run_server_control()
for rid in ('L1', 'L2', 'L3', 'L4-serverOnOff', 'L4-providerEnabled', 'L4-receiverEnabled', 'L4-proxyEnabled', 'L4-filterEnabled', 'L4-mediaStoreRescan', 'L5-off', 'L5-on', 'L6'):
    ok('server control %s passes on a working screen' % rid, outcome(rid) is True, [r for r in dpad_test.results if r[0] == rid])
ok('server control: the crawl and the action bar run on the screen', ('crawl', 'server-control') in dpad_test.crawled and ('bar', 'server-control') in dpad_test.crawled, dpad_test.crawled)
ok('server control: the server is on at the end', app.state['serverOnOff'] is True and app.screen == 'list')
app = AppFake(server_on=False); use_app(app); dpad_test.run_server_control()
ok('server control: a server that is off is switched on first (L5-start) and stays on', outcome('L5-start') is True and app.state['serverOnOff'] is True, dpad_test.results)
app = AppFake(server_on=True); use_app(app); dpad_test.run_server_control()
ok('server control: a server that is on needs no L5-start', outcome('L5-start') is None)
app = AppFake(opens=False); use_app(app); dpad_test.run_server_control()
ok('server control: the screen that does not open fails L2 and the rest is skipped', outcome('L2') is False and outcome('L3') is None and outcome('L6') is None)
app = AppFake(keep_server_on=True); use_app(app); dpad_test.run_server_control()
ok('server control: a switch that does not work fails L5-off', outcome('L5-off') is False)
app = AppFake(drop_focus_on_back=True); use_app(app); dpad_test.run_server_control()
ok('server control: back without a focus fails L6', outcome('L6') is False)

app = AppFake(skip_first=True); use_app(app); dpad_test.run_server_control()
ok('server control: a first press that is lost fails L5-off, and L5-on does not pass on the press that came late', outcome('L5-off') is False and outcome('L5-on') is False, [r for r in dpad_test.results if r[0].startswith('L5')])
app = AppFake(back_stays=True); use_app(app); dpad_test.run_server_control()
ok('server control: back that does not leave the screen fails L6 although something has the focus', outcome('L6') is False)
app = AppFake(without=('proxyEnabled',)); use_app(app); dpad_test.run_server_control()
ok('server control: a control that the screen does not have is not asked for (no L4 for it, nothing fails)', outcome('L4-proxyEnabled') is None and all(ok_ for _, _, ok_, _ in dpad_test.results))
app = AppFake(no_settings=True); use_app(app); dpad_test.run_server_control()
ok('server control: a settings button the keys do not reach fails L1 and the rest does not run', outcome('L1') is False and outcome('L2') is None and app.screen == 'list')

# ---------------------------------------------------------------- local server mode: the receiver picker and playing to the own receiver (the remote player)
class RemoteFake:
    """the listing with a play button; a play opens the receiver picker ("Play on...", a sheet with a check box per receiver, CANCEL and OK) when `picker`; OK plays to the ticked
    receivers: the mini player (a row), then the remote player. DOWN/UP walk the views of the screen in order, RIGHT/LEFT go between CANCEL and OK; OK (CENTER) acts on the focused one."""
    RECEIVERS = ('this device', 'YAACC', 'YAACC (Sendspin player, this phone)')
    def __init__(self, picker=True, plays=True, opens_remote=True, ticked=('this device',), without=(), rows_after=0, stuck_ok=False, cancel_default=False):
        self.screen = 'content'; self.focus = None; self.ticked = set(ticked); self.picker = picker; self.without = without; self.rows_after = rows_after; self.stuck_ok = stuck_ok
        self.plays = plays; self.opens = opens_remote; self.mini = False; self.keys = []; self.stopped = False; self.at_play = None; self.dumps = 0; self.cancelled = 0; self.confirmed = 0
    def rows(self): return [r for r in self.RECEIVERS if r not in self.without and (self.dumps >= self.rows_after or r == 'this device')]
    def views(self):
        if self.screen == 'remote': return ['avtransportPlayerActivityControlPlay']
        if self.screen == 'sheet': return ['row:' + r for r in self.rows()] + ['deviceSheetPickCancel', 'deviceSheetPickConfirm']
        return ['browseContentItemPlay'] + (['miniPlayerRow', 'miniPlayerStop'] if self.mini else [])
    def key(self, code, n=1, wait=2.0):
        self.keys.append(code); v = self.views(); i = v.index(self.focus) if self.focus in v else None
        if code == 'KEYCODE_DPAD_DOWN': self.focus = v[0] if i is None else v[min(i + 1, len(v) - 1)]
        elif code == 'KEYCODE_DPAD_UP': self.focus = v[0] if i is None else v[max(i - 1, 0)]
        elif code == 'KEYCODE_DPAD_RIGHT' and self.focus == 'deviceSheetPickCancel': self.focus = 'deviceSheetPickConfirm'
        elif code == 'KEYCODE_DPAD_LEFT' and self.focus == 'deviceSheetPickConfirm': self.focus = 'deviceSheetPickCancel'
        elif code == 'KEYCODE_BACK' and self.screen == 'remote': self.screen = 'content'; self.focus = 'miniPlayerRow'
        elif code == 'KEYCODE_DPAD_CENTER':
            f = self.focus
            if f and f.startswith('row:'): self.ticked ^= {f[4:]}
            elif f == 'deviceSheetPickConfirm':
                if self.ticked and not self.stuck_ok:
                    self.confirmed += 1; self.screen = 'content'; self.focus = 'browseContentItemPlay'
                    if self.plays: self.mini = True; self.at_play = frozenset(self.ticked)
            elif f == 'deviceSheetPickCancel': self.cancelled += 1; self.screen = 'content'; self.focus = 'browseContentItemPlay'
            elif f == 'browseContentItemPlay':
                if self.picker: self.screen = 'sheet'; self.focus = 'row:this device'
                elif self.plays: self.mini = True; self.at_play = frozenset({'this device'})
            elif f == 'miniPlayerRow' and self.opens: self.screen = 'remote'; self.focus = 'avtransportPlayerActivityControlPlay'
            elif f == 'miniPlayerStop': self.mini = False; self.stopped = True; self.focus = None
    def keys_(self, codes, gap=None, wait=1.2):
        for c in codes: self.key(c)
    def node(self, root, rid, y, cls='android.widget.Button', checked=None, text='', x=0):
        n = ET.SubElement(root, 'node'); n.set('text', text); n.set('class', cls); n.set('resource-id', ('de.yaacc:id/' + rid) if rid else '')
        n.set('bounds', '[%d,%d][%d,%d]' % (x, y * 100, x + 100, y * 100 + 90)); n.set('focusable', 'true'); n.set('focused', 'true' if (rid or 'row:' + text) == self.focus else 'false')
        if checked is not None: n.set('checked', 'true' if checked else 'false')
        return n
    def dump(self, retries=10):
        self.dumps += 1
        root = ET.Element('hierarchy')
        if self.screen == 'sheet':
            for y, r in enumerate(self.rows()): self.node(root, '', y, 'android.widget.CheckBox', checked=r in self.ticked, text=r)
            y = len(self.rows())
            self.node(root, 'deviceSheetPickCancel', y, text='CANCEL'); self.node(root, 'deviceSheetPickConfirm', y, text='OK', x=200)
            return root
        n = ET.SubElement(root, 'node'); n.set('resource-id', 'de.yaacc:id/browseContentItemName'); n.set('text', 'Track'); n.set('bounds', '[0,0][10,10]')
        for y, v in enumerate(self.views()):
            self.node(root, v, y + 1)
        return root
    def top(self): return 'de.yaacc/de.yaacc.player.AVTransportPlayerActivity' if self.screen == 'remote' else 'de.yaacc/de.yaacc.browser.TabBrowserActivity'
def use_remote(app):
    use_app(app)
    dpad_test.ui.key = staticmethod(app.key); dpad_test.ui.keys = staticmethod(app.keys_); dpad_test.ui.dump = staticmethod(app.dump); dpad_test.ui.look = staticmethod(app.dump); dpad_test.ui.top_activity = staticmethod(app.top)
    dpad_test.ui.wait_for = staticmethod(lambda pred, seconds=90, step=3: (lambda r: r if pred(r) else None)(app.dump()))
    dpad_test.ui.focus_label = staticmethod(lambda fast=False: ' | '.join(ui.label(n) for n in ui.focused(app.dump())) or None)
    dpad_test.open_path = lambda path: app.dump()
    dpad_test.player_screens = []
    dpad_test.player_screen = lambda name, expect, ids: dpad_test.player_screens.append((name, expect, list(ids)))
    dpad_test.ui.pause = staticmethod(lambda s: time.sleep(0.02)); dpad_test.RECEIVER_WAIT = 0.5
def run_remote(app):
    use_remote(app); dpad_test.run_local_remote()

# answer_picker: the receivers ticked as wanted by the keys, OK
app = RemoteFake(); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER')
ok('answer_picker: the picker is answered: only this device ticked (it was), OK, the sheet is gone', dpad_test.answer_picker(('this device',)) is True and app.at_play == {'this device'} and app.screen == 'content', (app.at_play, app.screen))
app = RemoteFake(ticked=('this device',)); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER')
ok('answer_picker: another receiver is ticked and this device unticked', dpad_test.answer_picker(('YAACC',)) is True and app.at_play == {'YAACC'}, app.at_play)
app = RemoteFake(ticked=()); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER')
ok('answer_picker: nothing ticked: the wanted one is', dpad_test.answer_picker(('this device',)) is True and app.at_play == {'this device'}, app.at_play)
app = RemoteFake(ticked=('YAACC', 'this device')); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER')
ok('answer_picker: the whole name counts, not the start of it (the Sendspin card of this phone is not YAACC)', dpad_test.answer_picker(('YAACC',)) is True and app.at_play == {'YAACC'}, app.at_play)
app = RemoteFake(); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER'); n = len(app.keys)
dpad_test.answer_picker(('this device',)); app2_keys = app.keys[n:]
ok('answer_picker: what has the state is not pressed (this device, ticked, is not toggled: only the way to OK)', app.at_play == {'this device'} and 'KEYCODE_DPAD_CENTER' in app2_keys and app2_keys.count('KEYCODE_DPAD_CENTER') == 1, app2_keys)
app = RemoteFake(picker=False); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER')
ok('answer_picker: no picker (one receiver): None, nothing pressed', dpad_test.answer_picker(('this device',), seconds=0.3) is None and app.confirmed == 0 and len(app.keys) == 1, app.keys)
app = RemoteFake(without=('YAACC',)); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER')
buf = io.StringIO()
with contextlib.redirect_stdout(buf): got = dpad_test.answer_picker(('YAACC',))
ok('answer_picker: a receiver the picker does not list: False, it says which and what is listed, nothing is confirmed', got is False and "YAACC" in buf.getvalue() and 'this device' in buf.getvalue() and app.confirmed == 0, buf.getvalue())
app = RemoteFake(stuck_ok=True); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER')
ok('answer_picker: an OK that does not close the sheet: False', dpad_test.answer_picker(('this device',), seconds=0.3) is False and app.screen == 'sheet')
app = RemoteFake(rows_after=6); use_remote(app); app.focus = 'browseContentItemPlay'; app.key('KEYCODE_DPAD_CENTER')
ok('answer_picker: a receiver that is listed a little later is waited for', dpad_test.answer_picker(('YAACC',), seconds=30) is True and app.at_play == {'YAACC'}, app.at_play)

# start_playing answers the picker and says so
def playing(app, **kw):
    use_remote(app); app.focus = 'browseContentItemPlay'; dpad_test.results.clear(); dpad_test.mini_calls = []
    dpad_test.mini_player = lambda name, first: dpad_test.mini_calls.append((name, first))
    with contextlib.redirect_stdout(io.StringIO()): dpad_test.start_playing('x', 'Music/All', None, None, kind='mini', **kw)
app = RemoteFake(); playing(app)
ok('start_playing: the picker is answered with this device and the mini player checks go on', outcome('PK-x') is True and app.at_play == {'this device'} and dpad_test.mini_calls == [('x', 'Track')], (dpad_test.results, app.at_play, dpad_test.mini_calls))
app = RemoteFake(); playing(app, receivers=('YAACC',))
ok('start_playing: receivers= names the receivers of the picker', app.at_play == {'YAACC'}, app.at_play)
app = RemoteFake(picker=False); playing(app)
ok('start_playing: without a picker there is no PK check and the playback goes on', outcome('PK-x') is None and dpad_test.mini_calls == [('x', 'Track')], dpad_test.results)
app = RemoteFake(without=('YAACC',)); playing(app, receivers=('YAACC',))
ok('start_playing: a picker that does not list the receiver fails PK and cancels the pick, the checks of the player do not run', outcome('PK-x') is False and dpad_test.mini_calls == [] and app.cancelled == 1, (dpad_test.results, app.cancelled))

# run_local_remote: the picker plays to the own receiver, the mini player opens the remote player
app = RemoteFake(); run_remote(app)
for rid in ('L8', 'L10', 'L11'):
    ok('remote player %s passes on a working app' % rid, outcome(rid) is True, [r for r in dpad_test.results if r[0] == rid])
ok('remote player: the pick is the own receiver only (not this device)', app.at_play == {'YAACC'}, app.at_play)
ok('remote player: the checks of the player screen run on it with its controls', dpad_test.player_screens == [('remote-player', 'AVTransportPlayerActivity', dpad_test.REMOTE_IDS)], dpad_test.player_screens)
ok('remote player: the playback is stopped at the end', app.stopped and app.screen == 'content', (app.stopped, app.screen))
app = RemoteFake(without=('YAACC',)); run_remote(app)
ok('remote player: an own receiver that the picker does not list fails L8, nothing is played', outcome('L8') is False and outcome('L10') is None and app.mini is False and app.cancelled == 1, (app.mini, app.cancelled))
app = RemoteFake(picker=False); run_remote(app)
ok('remote player: no picker at all fails L8 (the play went to the only receiver, this device)', outcome('L8') is False and outcome('L11') is None, [r[:3] for r in dpad_test.results])
app = RemoteFake(plays=False); run_remote(app)
ok('remote player: a play that shows no mini player fails L10 and the screen is not asked for', outcome('L10') is False and outcome('L11') is None)
app = RemoteFake(opens_remote=False); run_remote(app)
ok('remote player: a mini player that does not open the remote player fails L11, no player checks, the playback is stopped', outcome('L11') is False and dpad_test.player_screens == [] and app.stopped is True)
app = RemoteFake(); use_remote(app); dpad_test.open_path = lambda path: None; dpad_test.run_local_remote()
ok('remote player: tracks that are not reachable: skipped, nothing fails', dpad_test.results == [])

# server_options: the three settings read and set on the server control screen
def use_options(app):
    use_app(app); dpad_test.settle = lambda *a, **k: app.dump()
    dpad_test.SWITCH_WAIT = 0.3
app = AppFake(); use_options(app); app.state['providerEnabled'] = False
got = dpad_test.server_options({'serverOnOff': True, 'providerEnabled': True, 'receiverEnabled': True})
ok('server_options: returns what it found and sets what was asked', got == {'serverOnOff': True, 'providerEnabled': False, 'receiverEnabled': True} and app.state['providerEnabled'] is True and app.screen == 'list', (got, app.state))
app = AppFake(); use_options(app); app.state['receiverEnabled'] = False
got = dpad_test.server_options({'serverOnOff': True, 'providerEnabled': True})
ok('server_options: what is not asked for is only read', got['receiverEnabled'] is False and app.state['receiverEnabled'] is False)
app = AppFake(); use_options(app); app.state['serverOnOff'] = False
got = dpad_test.server_options(); ok('server_options: without a wish it changes nothing', got['serverOnOff'] is False and app.state['serverOnOff'] is False)
app = AppFake(); use_options(app); app.state['serverOnOff'] = False; app.state['receiverEnabled'] = False
dpad_test.server_options({'serverOnOff': True, 'receiverEnabled': True}); ok('server_options: the order is the server first', app.state['serverOnOff'] and app.state['receiverEnabled'])
app = AppFake(opens=False); use_options(app); ok('server_options: a screen that does not open gives None', dpad_test.server_options({'serverOnOff': True}) is None)
app = AppFake(no_settings=True); use_options(app); ok('server_options: a settings button the keys do not reach gives None', dpad_test.server_options({'serverOnOff': True}) is None)
app = AppFake(without=('proxyEnabled',)); use_options(app); got = dpad_test.server_options(); ok('server_options: reads only the three settings of the local mode', set(got) == set(dpad_test.LOCAL_OPTIONS))
app = AppFake(without=('providerEnabled',)); use_options(app); got = dpad_test.server_options({'providerEnabled': True}); ok('server_options: a setting the screen does not have is None', got['providerEnabled'] is None)

# reach(exact=True): a focus on the view around the target is not the target
rowtree = ET.fromstring('<hierarchy><node resource-id="r" bounds="[0,0][100,100]" focusable="true" focused="true" class="x"><node resource-id="cb" bounds="[50,0][100,100]" focusable="true" focused="false" class="c"/></node></hierarchy>')
sel_cb = lambda r: next((n for n in ui.nodes(r) if n.get('resource-id') == 'cb'), None)
class StaticUi:
    keys_sent = []
    @staticmethod
    def look(): return rowtree
    @staticmethod
    def key(code, n=1, wait=2.0): StaticUi.keys_sent.append(code)
    focused = staticmethod(ui.focused); bounds = staticmethod(ui.bounds); nodes = staticmethod(ui.nodes); label = staticmethod(ui.label)
saved_ui = dpad_test.ui; dpad_test.ui = StaticUi
ok('reach: a focus on the row around the target counts as reached', dpad_test.reach(sel_cb) == [])
StaticUi.keys_sent.clear()
ok('reach: exact: it does not, the keys go on', dpad_test.reach(sel_cb, limit=3, exact=True) is None and len(StaticUi.keys_sent) > 0)
StaticUi.keys_sent.clear(); dpad_test.REACH_LAST.clear()
r_ = dpad_test.reach(sel_cb, limit=3, exact=True)
ok('reach: a view that is not reached leaves the keys it pressed and the focus where it ended', r_ is None and len(dpad_test.REACH_LAST.get('keys', [])) == 3 and dpad_test.REACH_LAST.get('focus') is not None, dpad_test.REACH_LAST)
# a key that changes nothing, in every direction: reach() stops (before the limit) and lists the views of the screen
StaticUi.keys_sent.clear(); dpad_test.REACH_LAST.clear()
ok('reach: all four keys tried without a change is a failure at once, with the views of the screen', dpad_test.reach(lambda r: None, limit=30) is None and len(StaticUi.keys_sent) == 4
   and dpad_test.REACH_LAST.get('focusable') == ['*r[0,0][100,100]', 'cb[50,0][100,100]'], (StaticUi.keys_sent, dpad_test.REACH_LAST))
# a focus that goes back and forth between two views is a circle: a failure with the views of the screen
two = {'on': 'a'}
def two_tree():
    return ET.fromstring('<hierarchy><node resource-id="a" bounds="[0,0][100,100]" focusable="true" focused="%s" class="x"/><node resource-id="b" bounds="[0,100][100,200]" focusable="true" focused="%s" class="x"/></hierarchy>'
                         % (str(two['on'] == 'a').lower(), str(two['on'] == 'b').lower()))
class ToggleUi(StaticUi):
    @staticmethod
    def look(): return two_tree()
    @staticmethod
    def key(code, n=1, wait=2.0): two['on'] = 'b' if two['on'] == 'a' else 'a'
dpad_test.ui = ToggleUi; dpad_test.REACH_LAST.clear()
ok('reach: a focus that goes back and forth is a circle, a failure with the views of the screen', dpad_test.reach(lambda r: None, limit=30) is None and dpad_test.REACH_LAST.get('cycle') is True
   and sorted(x.lstrip('*') for x in dpad_test.REACH_LAST.get('focusable', [])) == ['a[0,0][100,100]', 'b[0,100][100,200]'], dpad_test.REACH_LAST)
ok('reach: the steps of a failure name the view a key went to with its place', any(s.startswith('D>x[b]') and s.endswith('[0,100][100,200]') for s in dpad_test.REACH_LAST.get('steps', [])) and any(s.startswith('D>x[a]') and s.endswith('[0,0][100,100]') for s in dpad_test.REACH_LAST.get('steps', [])), dpad_test.REACH_LAST.get('steps'))
dpad_test.REACH_LAST.clear(); dpad_test.REACH_LAST.update(keys=[], focus='f', trail=[], steps=['s%d' % i for i in range(20)])
rf = dpad_test.reach_failure(); ok('reach_failure: the last 16 steps are told (s4 to s19), not more', ' s4 ' in rf + ' ' and 's3' not in rf.replace('s30', '') and rf.endswith('s19') and 's4 s5' in rf, rf)
dpad_test.ui = StaticUi; dpad_test.REACH_LAST.clear(); dpad_test.reach(sel_cb, limit=3, exact=True)
# the direction: the larger distance first; for a check box in a list of rows (exact) down the column first
side = ET.fromstring('<hierarchy><node resource-id="ctl" bounds="[0,0][10,10]" focusable="true" focused="true" class="x"/><node resource-id="box" bounds="[500,100][510,110]" focusable="true" focused="false" class="c"/></hierarchy>')
sel_box = lambda r: next((n for n in ui.nodes(r) if n.get('resource-id') == 'box'), None)
class SideUi(StaticUi):
    @staticmethod
    def look(): return side
StaticUi.keys_sent.clear(); dpad_test.ui = SideUi; dpad_test.reach(sel_box, limit=1)
first_plain = list(StaticUi.keys_sent); StaticUi.keys_sent.clear(); dpad_test.reach(sel_box, limit=1, exact=True); first_exact = list(StaticUi.keys_sent)
dpad_test.ui = StaticUi
ok('reach: the key goes where the larger distance is (right), for an exact target (a check box in a list of rows) down the column first', first_plain[:1] == ['KEYCODE_DPAD_RIGHT'] and first_exact[:1] == ['KEYCODE_DPAD_DOWN'], (first_plain, first_exact))
# a target that lies straight below (a row as wide as the screen under a small switch at its left: the portrait server control screen) is reached by DOWN, not by the larger distance (RIGHT goes to the Exit button)
wide = ET.fromstring('<hierarchy><node resource-id="sw" bounds="[145,95][199,149]" focusable="true" focused="true" class="android.widget.Switch"/><node resource-id="row" bounds="[0,202][1036,256]" focusable="true" focused="false" class="android.widget.Switch"/><node resource-id="up" bounds="[0,0][1036,90]" focusable="true" focused="false" class="x"/></hierarchy>')
sel_row = lambda r: next((n for n in ui.nodes(r) if n.get('resource-id') == 'row'), None)
class WideUi(StaticUi):
    @staticmethod
    def look(): return wide
StaticUi.keys_sent.clear(); dpad_test.ui = WideUi; dpad_test.reach(sel_row, limit=1); straight_below = list(StaticUi.keys_sent)
wide_up = ET.fromstring(ET.tostring(wide).decode().replace('bounds="[145,95][199,149]"', 'bounds="[145,395][199,449]"'))
class WideUpUi(StaticUi):
    @staticmethod
    def look(): return wide_up
StaticUi.keys_sent.clear(); dpad_test.ui = WideUpUi; dpad_test.reach(sel_row, limit=1); straight_above = list(StaticUi.keys_sent)
wide_side = ET.fromstring(ET.tostring(wide).decode().replace('bounds="[0,202][1036,256]"', 'bounds="[600,202][1036,256]"'))
class WideSideUi(StaticUi):
    @staticmethod
    def look(): return wide_side
StaticUi.keys_sent.clear(); dpad_test.ui = WideSideUi; dpad_test.reach(sel_row, limit=1); not_below = list(StaticUi.keys_sent)
dpad_test.ui = StaticUi
ok('reach: a target straight below the focus (its width covers the focus) is reached by DOWN although it is farther to the side', straight_below[:1] == ['KEYCODE_DPAD_DOWN'], straight_below)
ok('reach: and one straight above by UP', straight_above[:1] == ['KEYCODE_DPAD_UP'], straight_above)
ok('reach: a target below that does not lie under the focus keeps the larger distance first (right)', not_below[:1] == ['KEYCODE_DPAD_RIGHT'], not_below)
# a slider (SeekBar) takes LEFT and RIGHT for itself: up and down first, even when the target is far to the side
slider = ET.fromstring('<hierarchy><node resource-id="vol" bounds="[0,0][1000,20]" focusable="true" focused="true" class="android.widget.SeekBar"/><node resource-id="gear" bounds="[1700,60][1760,120]" focusable="true" focused="false" class="android.widget.ImageButton"/></hierarchy>')
sel_gear = lambda r: next((n for n in ui.nodes(r) if n.get('resource-id') == 'gear'), None)
class SliderUi(StaticUi):
    @staticmethod
    def look(): return slider
StaticUi.keys_sent.clear(); dpad_test.ui = SliderUi; dpad_test.reach(sel_gear, limit=4); on_slider = list(StaticUi.keys_sent)
slider_btn = ET.fromstring(ET.tostring(slider).decode().replace('android.widget.SeekBar', 'android.widget.ImageButton'))
class ButtonUi(StaticUi):
    @staticmethod
    def look(): return slider_btn
StaticUi.keys_sent.clear(); dpad_test.ui = ButtonUi; dpad_test.reach(sel_gear, limit=4); on_button = list(StaticUi.keys_sent)
dpad_test.ui = StaticUi
slider_pb = ET.fromstring(ET.tostring(slider).decode().replace('android.widget.SeekBar', 'android.widget.ProgressBar'))
class ProgressUi(StaticUi):
    @staticmethod
    def look(): return slider_pb
StaticUi.keys_sent.clear(); dpad_test.ui = ProgressUi; dpad_test.reach(sel_gear, limit=4); on_progress = list(StaticUi.keys_sent)
dpad_test.ui = StaticUi
ok('reach: a ProgressBar is no slider (it takes no key): the larger distance first', on_progress[:1] == ['KEYCODE_DPAD_RIGHT'], on_progress)
ok('reach: on a slider the vertical keys come first (down, up, then right, left), on another view the larger distance first (right)',
   on_slider == ['KEYCODE_DPAD_DOWN', 'KEYCODE_DPAD_UP', 'KEYCODE_DPAD_RIGHT', 'KEYCODE_DPAD_LEFT'] and on_button[:1] == ['KEYCODE_DPAD_RIGHT'], (on_slider, on_button))
dpad_test.REACH_LAST.clear(); StaticUi.keys_sent.clear(); dpad_test.reach(sel_cb, limit=3, exact=True)
ok('reach: a failure says where each key went (the view and its place, "(same)" for a key that moved nothing)', dpad_test.REACH_LAST.get('steps') and all(s.endswith('(same)') for s in dpad_test.REACH_LAST['steps']) and 'where each key went' in dpad_test.reach_failure() and '(same)' in dpad_test.reach_failure(), dpad_test.REACH_LAST.get('steps'))
ok('reach: a failure also lists the views that take the focus (id and place, the focused one marked), not the ones that do not',
   'the views that take the focus on the screen: *r[0,0][100,100], cb[50,0][100,100]' in dpad_test.reach_failure() and 'gone' not in dpad_test.reach_failure(), dpad_test.reach_failure())
rowtree = ET.fromstring('<hierarchy><node resource-id="r" bounds="[0,0][100,100]" focusable="true" focused="true" class="x"><node resource-id="gone" bounds="[50,0][100,100]" focusable="true" enabled="false" class="c"/><node resource-id="plain" bounds="[50,0][100,100]" focusable="false" class="c"/><node resource-id="" class="android.widget.SeekBar" bounds="[0,50][100,60]" focusable="true" focused="false"/></node></hierarchy>')
ok('focusables: enabled and focusable views only; the class when there is no id; the first 80', dpad_test.focusables(rowtree) == ['*r[0,0][100,100]', 'android.widget.SeekBar[0,50][100,60]'] and len(dpad_test.focusables(ET.fromstring('<hierarchy>' + '<node resource-id="v" focusable="true" bounds="[0,0][1,1]"/>' * 100 + '</hierarchy>'))) == 80)
dpad_test.REACH_LAST.clear(); ok('reach_failure: without a list of views it says nothing about them', 'take the focus' not in dpad_test.reach_failure())
dpad_test.ui = saved_ui

# server_options and the shared folders: the folders of the example media are selected by the keys (the server serves nothing from a folder that is not selected)
app = AppFake(); use_options(app)
got = dpad_test.server_options({'folder:Music': True, 'folder:Pictures': True, 'folder:Movies': True})
ok('server_options: the folders are selected by the keys and told as found', got['folder:Music'] is False and app.state['Music'] and app.state['Pictures'] and app.state['Movies'], (got, app.state))
app = AppFake(); use_options(app); app.state['Pictures'] = True
got = dpad_test.server_options({'folder:Music': True, 'folder:Pictures': True})
ok('server_options: a folder that is selected already is not touched', got['folder:Pictures'] is True and app.state['Pictures'] is True and app.state['Music'] is True)
app = AppFake(); use_options(app); app.state['Music'] = True
dpad_test.server_options({'folder:Music': False})
ok('server_options: and a folder can be put back', app.state['Music'] is False)
real_reach = dpad_test.reach; seen_exact = []; seen_slow = []
def spy_reach(find, limit=30, exact=False, slow=False): seen_exact.append(exact); seen_slow.append(slow); return real_reach(find, limit, exact, slow)
app = AppFake(); use_options(app); dpad_test.reach = spy_reach
dpad_test.server_options({'folder:Music': True})
dpad_test.reach = real_reach
ok('server_options: the keys to a folder go by UI dumps, those to a switch by the fast look', seen_slow[-2:] == [True, True] and not any(seen_slow[:-2]), seen_slow)
ok('server_options: a folder row is reached exactly (the row around its check box is focusable too: a focus on it is not the check box)', seen_exact[-2:] == [True, True] and not any(seen_exact[:-2]), seen_exact)
app = AppFake(); use_options(app); seen_exact.clear(); dpad_test.reach = spy_reach
dpad_test.server_options({'serverOnOff': True})
dpad_test.reach = real_reach
ok('server_options: and a switch is not (the keys may stop on it or in it)', seen_exact and not any(seen_exact), seen_exact)
# the fast look of the app does not carry the names of the rows of the tree: the folders are reached by looking at UI dumps
def blind(app):
    def look():
        r = app.dump()
        for n in r.iter('node'):
            if (n.get('resource-id') or '').endswith('file_name'): n.set('text', '')
        return r
    return look
app = AppFake(); use_options(app); dpad_test.ui.look = staticmethod(blind(app))
got = dpad_test.server_options({'folder:Music': True, 'folder:Pictures': True})
ok('server_options: folders are found though the fast look has no names (the keys go by UI dumps)', got['folder:Music'] is False and app.state['Music'] and app.state['Pictures'], (got, app.state))
app = AppFake(folders=False); use_options(app); dpad_test.ui.look = staticmethod(blind(app)); dpad_test.FOLDER_NAMES[:] = ['old']
dpad_test.server_options({'folder:Music': True})
ok('server_options: a folder that is not found leaves the names on the screen to tell (a list, empty when there are none)', dpad_test.FOLDER_NAMES == [], dpad_test.FOLDER_NAMES)
app = AppFake(); use_options(app); dpad_test.FOLDER_NAMES[:] = ['old']; dpad_test.server_options({'folder:Music': True})
ok('server_options: the names of an earlier run are forgotten when the folders are found', dpad_test.FOLDER_NAMES == [], dpad_test.FOLDER_NAMES)
app = AppFake(); use_options(app); dpad_test.FOLDER_NAMES[:] = []; app.state['Music'] = True
app.FOLDERS = ('Pictures',)
dpad_test.server_options({'folder:Music': True})
ok('server_options: and with other rows on the screen it names them', dpad_test.FOLDER_NAMES == ['Pictures'], dpad_test.FOLDER_NAMES)
# a row whose name and check box are not in one parent: the check box on the same line
flat = ET.fromstring('<hierarchy><node resource-id="x:id/file_name" text="Music" bounds="[100,500][400,560]"/><node resource-id="x:id/file_checkbox" bounds="[10,490][90,570]"/>'
                     '<node resource-id="x:id/file_name" text="Pictures" bounds="[100,600][400,660]"/><node resource-id="x:id/file_checkbox" bounds="[10,590][90,670]"/></hierarchy>')
cb = dpad_test.row_child(flat, 'file_name', 'Pictures', 'file_checkbox')
ok('row_child: a check box that is on the same line as the name, not in the same parent', cb is not None and cb.get('bounds') == '[10,590][90,670]', cb.attrib if cb is not None else None)
ok('row_child: none on that line gives None', dpad_test.row_child(ET.fromstring('<hierarchy><node resource-id="x:id/file_name" text="A" bounds="[100,500][400,560]"/><node resource-id="x:id/file_checkbox" bounds="[10,900][90,970]"/></hierarchy>'), 'file_name', 'A', 'file_checkbox') is None)
app = AppFake(lead=45); use_options(app)
ok('server_options: a long server list (45 cards above the footer) is walked down to the settings button', dpad_test.server_options({'serverOnOff': True}) is not None and dpad_test.OPTIONS_FAIL == '', dpad_test.OPTIONS_FAIL)
app = AppFake(lead=45, scroll=True); use_options(app)
ok('server_options: a list that scrolls under the focus (the focused row stays at the same place, its text changes) is walked down to the settings button', dpad_test.server_options({'serverOnOff': True}) is not None and dpad_test.OPTIONS_FAIL == '' and app.keys.count('KEYCODE_DPAD_RIGHT') == 0, (dpad_test.OPTIONS_FAIL, app.keys[:12]))
app = AppFake(lead=45); use_app(app); dpad_test.run_server_control()
ok('server control: L1 passes on a long server list', outcome('L1') is True, [r[:3] for r in dpad_test.results][:3])
app = AppFake(lead=4, wrap=True); use_options(app); buf = io.StringIO()
with contextlib.redirect_stdout(buf): got = dpad_test.server_options({'serverOnOff': True})
ok('server_options: keys that go round in the rows end early (a circle is seen at the third visit), the button is tapped for the setup, and the screen is used', len(app.keys) < 40 and app.taps and got is not None and dpad_test.OPTIONS_FAIL == '' and 'circle' in buf.getvalue(), (len(app.keys), app.taps, got, buf.getvalue()[:300]))
app = AppFake(lead=4, wrap=True, scroll=True); use_app(app); dpad_test.run_server_control()
d1 = next((x for r, d, o, x in dpad_test.results if r == 'L1'), '')
ok('server control: L1 fails when the keys go round, names the views the focus went through, and the checks of the screen go on (L2)', outcome('L1') is False and outcome('L2') is True and 'circle' in d1 and '"Power: serverRow0" > ImageButton[power_btn] "Power: serverRow1"' in d1, (outcome('L1'), outcome('L2'), d1[:300]))
ok('server control: the screen was opened by a tap (touch mode, no focus): L3 and L6 are not decided, L6b only asks that the server list is back',
   outcome('L3') is None and outcome('L6') is None and outcome('L6b') is True, [(r[0], r[2]) for r in dpad_test.results if r[0] in ('L3', 'L6', 'L6b')])
app = AppFake(lead=4, wrap=True, scroll=True, back_stays=True); use_app(app); dpad_test.run_server_control()
ok('server control: after a tap, a back that does not leave the screen fails L6b', outcome('L6b') is False and outcome('L6') is None, [(r[0], r[2]) for r in dpad_test.results if r[0].startswith('L6')])
app = AppFake(); use_app(app); dpad_test.run_server_control()
ok('server control: opened by the keys, L3 and L6 are asked, there is no L6b', outcome('L3') is True and outcome('L6') is True and outcome('L6b') is None)
app = AppFake(opens_without_focus=True, touch=True); use_app(app); dpad_test.run_server_control()
ok('server control: the screen opened in the touch mode has no focus: L3 is not decided (Android gives none then), the first key puts the focus on the first view (L4)',
   outcome('L3') is None and outcome('L4-serverOnOff') is True, [(r[0], r[2]) for r in dpad_test.results if r[0] in ('L3', 'L4-serverOnOff')])
app = AppFake(opens_without_focus=True, touch=False); use_app(app); dpad_test.run_server_control()
ok('server control: no focus in the key mode: L3 fails', outcome('L3') is False, [(r[0], r[2]) for r in dpad_test.results if r[0] == 'L3'])
app = AppFake(opens_without_focus=True, touch=None); use_app(app); dpad_test.run_server_control()
ok('server control: no focus and the system does not say the touch mode: L3 fails', outcome('L3') is False)
app = AppFake(touch=True); use_app(app); dpad_test.run_server_control()
ok('server control: a focus in the touch mode (the app put it there): L3 passes', outcome('L3') is True)
app = AppFake(folders=False); use_options(app); dpad_test.server_options({'folder:Music': True})
ok('server_options: a folder the keys do not reach keeps why (the keys, the focus, the views that take the focus)', 'folder:Music' in dpad_test.FOLDER_FAIL and 'after' in dpad_test.FOLDER_FAIL['folder:Music'] and 'take the focus' in dpad_test.FOLDER_FAIL['folder:Music'], dpad_test.FOLDER_FAIL)
app = AppFake(); use_options(app); app.VIEWS = {'list': AppFake.VIEWS['list'], 'control': [v for v in AppFake.VIEWS['control'] if v != 'providerEnabled']}
got = dpad_test.server_options()
ok('server_options: an option the keys do not reach keeps why, like a folder (the text of L0 and T0 says it)', got['providerEnabled'] is None and 'providerEnabled' in dpad_test.FOLDER_FAIL and 'take the focus' in dpad_test.FOLDER_FAIL['providerEnabled'] and 'serverOnOff' not in dpad_test.FOLDER_FAIL, dpad_test.FOLDER_FAIL)
app = AppFake(); use_options(app); dpad_test.server_options({'folder:Music': True})
ok('server_options: and a folder that is reached leaves nothing', dpad_test.FOLDER_FAIL == {}, dpad_test.FOLDER_FAIL)
app = AppFake(no_settings=True); use_options(app); dpad_test.OPTIONS_FAIL = 'old'
ok('server_options: a settings button the keys do not reach says where the keys ended', dpad_test.server_options({'serverOnOff': True}) is None and 'settings button' in dpad_test.OPTIONS_FAIL and 'focus' in dpad_test.OPTIONS_FAIL, dpad_test.OPTIONS_FAIL)
app = AppFake(opens=False); use_options(app)
ok('server_options: a server control screen that does not open says what is on top', dpad_test.server_options({'serverOnOff': True}) is None and 'did not open' in dpad_test.OPTIONS_FAIL, dpad_test.OPTIONS_FAIL)
app = AppFake(); use_options(app); dpad_test.server_options({'serverOnOff': True})
ok('server_options: a run that works leaves no message', dpad_test.OPTIONS_FAIL == '', dpad_test.OPTIONS_FAIL)
app = AppFake(no_settings=True); use_app(app); dpad_test.run_server_control()
d1 = next((x for r, d, o, x in dpad_test.results if r == 'L1'), '')
ok('server control: L1 that fails tells the focus where the keys ended', 'focus' in d1 and 'keys: None' in d1, d1)
app = AppFake(folders=False); use_options(app); got = dpad_test.server_options({'folder:Music': True})
ok('server_options: a folder the list does not have is None', got['folder:Music'] is None)
app = AppFake(); use_options(app); got = dpad_test.server_options()
ok('server_options: without a wish the folders are not read (the three settings only)', set(got) == set(dpad_test.LOCAL_OPTIONS))
ok('run_local: the folders of the example media (the two the example media lies in) are part of what is switched on', dpad_test.LOCAL_FOLDERS == ('Music', 'Pictures') and set(dpad_test.LOCAL_WANT) == set(dpad_test.LOCAL_OPTIONS) | {'folder:' + f for f in dpad_test.LOCAL_FOLDERS} and all(dpad_test.LOCAL_WANT.values()))

# run_local: what it runs, in which order, which server, and that the settings and the server name are put back
calls = []
seen_wait = []; orig_wait = dpad_test.LIST_TIMEOUT
dpad_test.run_server_control = lambda: (calls.append(('control', dpad_test.SERVER)), seen_wait.append(dpad_test.LIST_TIMEOUT)); dpad_test.run_local_play = lambda: calls.append(('play', dpad_test.SERVER)); dpad_test.run_local_remote = lambda: calls.append(('remote', dpad_test.SERVER))
pushed = []; dpad_test.push_example_media = lambda: pushed.append(1)
options = []
def fake_options(want=None):
    options.append(want); return {'serverOnOff': False, 'providerEnabled': True, 'receiverEnabled': None}
dpad_test.server_options = fake_options
use_app(AppFake())
saved_server = dpad_test.SERVER; os.environ.pop('DPAD_NO_PUSH', None)
dpad_test.run_local()
ok('run_local: pushes the media, then control, play, remote, all on the local server', pushed == [1] and calls == [('control', dpad_test.LOCAL_SERVER), ('play', dpad_test.LOCAL_SERVER), ('remote', dpad_test.LOCAL_SERVER)], calls)
ok('run_local: the settings and folders are switched on first, and put back as they were found (what the keys did not reach is left)', options == [dpad_test.LOCAL_WANT, {'serverOnOff': False, 'providerEnabled': True}], options)
ok('run_local: L0 fails when a setting is not reached', outcome('L0') is False)
dpad_test.server_options = lambda want=None: {'serverOnOff': True, 'providerEnabled': True, 'receiverEnabled': True, 'folder:Music': None, 'folder:Pictures': True}
dpad_test.FOLDER_FAIL.clear(); dpad_test.FOLDER_FAIL['folder:Music'] = 'WHY-MUSIC'; dpad_test.FOLDER_NAMES[:] = ['Alarms']
dpad_test.run_local()
d0 = [x for r, d, o, x in dpad_test.results if r == 'L0'][-1]
ok('run_local: L0 says why the keys did not reach a folder (the keys, the trail, the views) and what rows are on the screen', 'folder:Music: WHY-MUSIC' in d0 and "['Alarms']" in d0 and 'folder:Pictures:' not in d0, d0)
dpad_test.FOLDER_FAIL.clear(); dpad_test.FOLDER_NAMES[:] = []
dpad_test.server_options = fake_options
ok('run_local: the server name of the run is put back', dpad_test.SERVER == saved_server)
ok('run_local: the local server is found by its whole name', dpad_test.LOCAL_SERVER.startswith('='))
ok('run_local: the wait for a listing is short on the phone itself, and put back', seen_wait[0] == 60 and dpad_test.LIST_TIMEOUT == orig_wait and orig_wait > 60, (seen_wait, orig_wait))
calls.clear(); pushed.clear(); options.clear(); os.environ['DPAD_NO_PUSH'] = '1'; dpad_test.server_options = lambda want=None: options.append(want) or {i: True for i in dpad_test.LOCAL_OPTIONS}
dpad_test.results.clear(); dpad_test.run_local(); os.environ.pop('DPAD_NO_PUSH')
ok('run_local: DPAD_NO_PUSH=1 pushes nothing', pushed == [] and len(calls) == 3)
ok('run_local: all settings reached: L0 passes', outcome('L0') is True)
dpad_test.server_options = lambda want=None: None
calls.clear(); dpad_test.results.clear(); dpad_test.run_local()
ok('run_local: a server control screen that is not reached fails L0 and the rest still runs', outcome('L0') is False and len(calls) == 3)
dpad_test.server_options = lambda want=None: options.append(want) or {i: True for i in dpad_test.LOCAL_OPTIONS}
options.clear(); dpad_test.run_server_control = lambda: 1 / 0
try: dpad_test.run_local()
except ZeroDivisionError: pass
ok('run_local: an error inside puts the server name and the settings back too', dpad_test.SERVER == saved_server and len(options) == 2, options)
# ---------------------------------------------------------------- the name of a server: a part of it, or exactly ('=' in front)
ok('server_matches: no name matches every server', ui.server_matches(None, 'YAACC D-pad test server') and ui.server_matches('', 'x'))
ok('server_matches: a part of the name, any case', ui.server_matches('d-pad', 'YAACC D-pad test server') and not ui.server_matches('plex', 'YAACC D-pad test server'))
ok('server_matches: = in front means the whole name, any case, without blanks around', ui.server_matches('=YAACC', 'yaacc') and ui.server_matches('=YAACC', ' YAACC ') and ui.server_matches('=yaacc', 'YAACC'))
ok('server_matches: exact is not a part: the app server is not the rig server whose name contains it', not ui.server_matches('=YAACC', 'YAACC D-pad test server') and not ui.server_matches('=YAACC', 'My YAACC'))
ok('server_matches: no text (a row without a name) matches nothing but the empty name', not ui.server_matches('=YAACC', None) and not ui.server_matches('a', None) and ui.server_matches(None, None))

# ---------------------------------------------------------------- open_path: what it says when a folder does not open, and how long it waits
import contextlib, io
def listing_root(names, focus=None):
    root = ET.Element('hierarchy')
    ttl = ET.SubElement(root, 'node'); ttl.set('resource-id', 'de.yaacc:id/contentListCurrentFolderName'); ttl.set('text', 'Root'); ttl.set('bounds', '[0,0][10,10]')
    for i, n in enumerate(names):
        v = ET.SubElement(root, 'node'); v.set('resource-id', 'de.yaacc:id/browseContentItemName'); v.set('text', n); v.set('bounds', '[0,%d][100,%d]' % (i * 100, i * 100 + 90))
        v.set('focusable', 'true'); v.set('focused', 'true' if n == focus else 'false'); v.set('class', 'android.widget.TextView')
    return root
app = AppFake(); use_app(app)
root = listing_root(['Images', 'Linked', 'Music'], focus='Music')
waits = []
dpad_test.ui.fresh_start = staticmethod(lambda ready_id='x': root); dpad_test.ui.look = staticmethod(lambda: root); dpad_test.ui.dump = staticmethod(lambda: root)
dpad_test.ui.key = staticmethod(lambda code, n=1, wait=2.0: None)
dpad_test.open_path = REAL_OPEN_PATH; dpad_test.settle = lambda *a, **k: root; dpad_test.enter_server = lambda: root; dpad_test.move_to_row = lambda name, limit=60: True
dpad_test.wait_listing = lambda prev_title=None, prev_names=None, seconds=None: waits.append(seconds) or None
buf = io.StringIO()
with contextlib.redirect_stdout(buf):
    got = dpad_test.open_path('Music/All')
out = buf.getvalue()
ok('open_path: a folder that does not open is told with the rows of the listing and the focus when OK was pressed', got is None and "['Images', 'Linked', 'Music']" in out and 'Music did not open' in out and 'focus' in out and 'Music' in out, out)
ok('open_path: the wait for the listing is the one of LIST_TIMEOUT', waits == [dpad_test.LIST_TIMEOUT], waits)
# an empty folder is not a folder that did not open
def titled(rows, name):
    root = listing_root(rows, focus=None)
    for h in root.iter('node'):
        if (h.get('resource-id') or '').endswith('contentListCurrentFolderName'): h.set('text', name)
    return root
root_after = titled([], 'YAACC > Music'); root_before = titled(['Images', 'Music'], 'YAACC')
seq = [root_before]
dpad_test.ui.look = staticmethod(lambda: seq[0]); dpad_test.enter_server = lambda: root_before
buf = io.StringIO()
with contextlib.redirect_stdout(buf): got = dpad_test.open_path('Music')
ok('open_path: before the key the folder shows rows and the title of the server: with the same screen after it, it did not open', got is None and 'did not open' in buf.getvalue() and 'no rows' not in buf.getvalue(), buf.getvalue())
seq[0] = root_after
buf = io.StringIO()
with contextlib.redirect_stdout(buf): got = dpad_test.open_path('Music')
ok('open_path: a folder that opened and has no rows says so and names the shared folders (the screen after the key has a new title and no rows)', got is None and 'opened' in buf.getvalue() and 'no rows' in buf.getvalue() and 'server control screen' in buf.getvalue() and 'did not open' not in buf.getvalue(), buf.getvalue())
for after, why in ((titled(['Images'], 'YAACC > Music'), 'a new title but rows'), (titled([], 'YAACC'), 'no rows but the same title')):
    seq[0] = after; buf = io.StringIO()
    with contextlib.redirect_stdout(buf): got = dpad_test.open_path('Music')
    ok('open_path: %s is not an empty folder that opened' % why, got is None and 'did not open' in buf.getvalue() and 'no rows' not in buf.getvalue(), buf.getvalue())
dpad_test.LIST_TIMEOUT = 7; waits.clear()
with contextlib.redirect_stdout(io.StringIO()): dpad_test.open_path('Music')
ok('open_path: and a changed LIST_TIMEOUT is used', waits == [7], waits)

# L0 tells what was on the screen when a folder was not found
saved_fns = {n: getattr(dpad_test, n) for n in ('server_options', 'run_server_control', 'run_local_play', 'run_local_remote', 'push_example_media')}
dpad_test.server_options = lambda want=None: (dpad_test.FOLDER_NAMES.__setitem__(slice(None), ['Alarms', 'DCIM']) or {'serverOnOff': True, 'providerEnabled': True, 'receiverEnabled': True, 'folder:Music': None, 'folder:Pictures': True})
dpad_test.run_server_control = lambda: None; dpad_test.run_local_play = lambda: None; dpad_test.run_local_remote = lambda: None; dpad_test.push_example_media = lambda: None
dpad_test.results.clear()
with contextlib.redirect_stdout(io.StringIO()): dpad_test.run_local()
d0 = next((x for r, d, o, x in dpad_test.results if r == 'L0'), '')
for n, f in saved_fns.items(): setattr(dpad_test, n, f)
ok('run_local: L0 with a folder that was not found lists the rows of the tree that were on the screen', 'Alarms' in d0 and 'DCIM' in d0 and 'rows of the tree' in d0, d0)
dpad_test.server_options = lambda want=None: {'serverOnOff': True, 'providerEnabled': True, 'receiverEnabled': True, 'folder:Music': True, 'folder:Pictures': True}
dpad_test.FOLDER_NAMES[:] = ['Zzz']; dpad_test.run_server_control = lambda: None; dpad_test.run_local_play = lambda: None; dpad_test.run_local_remote = lambda: None; dpad_test.push_example_media = lambda: None
dpad_test.results.clear()
with contextlib.redirect_stdout(io.StringIO()): dpad_test.run_local()
d0 = next((x for r, d, o, x in dpad_test.results if r == 'L0'), '')
for n, f in saved_fns.items(): setattr(dpad_test, n, f)
ok('run_local: and when all were found it does not', 'Zzz' not in d0 and 'rows of the tree' not in d0, d0)

dpad_test.server_options = lambda want=None: (setattr(dpad_test, 'OPTIONS_FAIL', 'the keys did not reach the settings button (focus: Switch[x])'), None)[1]
dpad_test.run_server_control = lambda: None; dpad_test.run_local_play = lambda: None; dpad_test.run_local_remote = lambda: None; dpad_test.push_example_media = lambda: None
dpad_test.results.clear()
with contextlib.redirect_stdout(io.StringIO()): dpad_test.run_local()
d0 = next((x for r, d, o, x in dpad_test.results if r == 'L0'), '')
for n, f in saved_fns.items(): setattr(dpad_test, n, f)
ok('run_local: L0 that did not get to the screen says why', 'settings button' in d0 and 'Switch[x]' in d0, d0)

# ---------------------------------------------------------------- the touch mode: a phone for a user with a finger (taps and swipes, no keys)
class TouchApp:
    """a phone: screens of views with bounds on a 1000x1000 display; `input tap x y` presses the view under the finger, `input swipe` scrolls the screen that scrolls.
    The options break one thing each, to see that the check for it fails."""
    W = H = 1000
    def __init__(self, scroll_server=False, no_server=False, focus_after_tap=False, touch=True, pause_stuck=False, box_stuck=False, scrollable_control=True,
                 swipe_broken=False, key_gives_no_focus=False, checked_this_device=False, no_picker=False, opens_nothing=False, sticky_key_mode=False, pause_back_stuck=False, box_back_stuck=False, back_stuck=False, back_focus=False,
                 picker_stuck=False, no_play_button=False, music_opens_nothing=False, first_all_tap_lost=False):
        self.o = dict(scroll_server=scroll_server, no_server=no_server, focus_after_tap=focus_after_tap, pause_stuck=pause_stuck, box_stuck=box_stuck,
                      scrollable_control=scrollable_control, sticky_key_mode=sticky_key_mode, pause_back_stuck=pause_back_stuck, box_back_stuck=box_back_stuck, back_stuck=back_stuck, back_focus=back_focus,
                      picker_stuck=picker_stuck, no_play_button=no_play_button, music_opens_nothing=music_opens_nothing, first_all_tap_lost=first_all_tap_lost, swipe_broken=swipe_broken, key_gives_no_focus=key_gives_no_focus, no_picker=no_picker, opens_nothing=opens_nothing)
        self.screen = 'list'; self.offset = 0; self.taps = []; self.swipes = []; self.keys = []; self.touch = touch
        self.state = {'serverOnOff': True, 'proxyEnabled': False}; self.mini = False; self.paused = False; self.picker = False
        self.device_checked = checked_this_device; self.focus = None; self.pauses = 0; self.boxes = 0; self.all_taps = 0; self.stopped = 0; self.device_taps = 0
    # the views of the screen now: (id, text, class, bounds, extra attributes), in the order of the tree
    def views(self):
        v = []; off = self.offset
        def at(y): return y - off
        if self.screen == 'list':
            if not self.o['no_server']:
                v.append(('browseDeviceItemName', 'YAACC', 'android.widget.TextView', (100, at(1500 if self.o['scroll_server'] else 200), 900, at(1600 if self.o['scroll_server'] else 300)), {}))
            v.append(('serverListLocalServerSettings', '', 'android.widget.ImageButton', (800, at(1700 if self.o['scroll_server'] else 900), 860, at(1760 if self.o['scroll_server'] else 960)), {}))
        elif self.screen in ('root', 'music', 'tracks'):
            names = {'root': ['Images', 'Music', 'Videos'], 'music': ['Albums', 'All', 'Artists', 'Genres'], 'tracks': ['Apple Gate-(01 Apple Gate.mp3) - (Field Notes)', 'Static Bloom-(03 Static Bloom.mp3) - (Northbound)']}[self.screen]
            v.append(('contentListCurrentFolderName', {'root': 'YAACC', 'music': 'Music', 'tracks': 'All'}[self.screen], 'android.widget.TextView', (100, 100, 900, 150), {}))
            for i, nm in enumerate(names):
                v.append(('browseContentItemName', nm, 'android.widget.TextView', (100, 200 + 100 * i, 800, 260 + 100 * i), {}))
                if self.screen == 'tracks' and not self.o['no_play_button']:
                    v.append(('browseContentItemPlay', '', 'android.widget.ImageButton', (850, 200 + 100 * i, 910, 260 + 100 * i), {}))
            if self.mini:
                v.append(('miniPlayerRow', '', 'android.widget.LinearLayout', (0, 900, 1000, 1000), {}))
                v.append(('miniPlayerTitle', 'Apple Gate-(01 Apple Gate.mp3) - (Field Notes)', 'android.widget.TextView', (20, 920, 700, 980), {}))
                v.append(('miniPlayerPlayPause', '', 'android.widget.ImageButton', (800, 920, 860, 980), {'content-desc': 'Play' if self.paused else 'Pause'}))
                v.append(('miniPlayerStop', '', 'android.widget.ImageButton', (900, 920, 960, 980), {}))
            if self.picker:
                v.append(('deviceSheetPickConfirm', 'OK', 'android.widget.Button', (700, 800, 900, 860), {}))
                v.append(('device_name', 'this device', 'android.widget.CheckBox', (100, 300, 400, 360), {'checked': 'true' if self.device_checked else 'false'}))
                v.append(('device_name', 'YAACC', 'android.widget.CheckBox', (100, 400, 400, 460), {'checked': 'false'}))
        elif self.screen == 'control':
            v.append(('serverOnOff', '', 'android.widget.Switch', (100, at(100), 300, at(160)), {'checked': 'true' if self.state['serverOnOff'] else 'false'}))
            v.append(('proxyEnabled', 'media proxy', 'android.widget.CheckBox', (100, at(300), 600, at(360)), {'checked': 'true' if self.state['proxyEnabled'] else 'false'}))
            v.append(('lastRow', 'Alarms', 'android.widget.TextView', (100, at(1300), 600, at(1360)), {}))
        return [x for x in v if 0 <= x[3][1] and x[3][3] <= self.H]
    def scrollable(self):
        return (self.screen == 'list' and self.o['scroll_server']) or (self.screen == 'control' and self.o['scrollable_control'])
    def dump(self, retries=10):
        root = ET.Element('hierarchy'); frame = ET.SubElement(root, 'node'); frame.set('bounds', '[0,0][%d,%d]' % (self.W, self.H)); frame.set('class', 'android.widget.FrameLayout')
        if self.scrollable():
            s = ET.SubElement(frame, 'node'); s.set('bounds', '[0,0][%d,%d]' % (self.W, self.H)); s.set('scrollable', 'true'); s.set('class', 'androidx.recyclerview.widget.RecyclerView')
        for i, t, c, b, extra in self.views():
            n = ET.SubElement(frame, 'node'); n.set('resource-id', 'de.yaacc:id/' + i); n.set('text', t); n.set('class', c); n.set('bounds', '[%d,%d][%d,%d]' % b)
            n.set('focused', 'true' if (self.focus == i or (self.o['focus_after_tap'] and self.taps and i == 'browseContentItemPlay')) else 'false'); n.set('clickable', 'true')
            for k, val in extra.items(): n.set(k, val)
        return root
    def press(self, i, t):
        if self.screen == 'list' and i == 'browseDeviceItemName': self.screen = 'root' if not self.o['opens_nothing'] else 'list'
        elif self.screen == 'list' and i == 'serverListLocalServerSettings': self.screen = 'control'; self.offset = 0
        elif self.screen == 'root' and t == 'Music' and not self.o['music_opens_nothing']: self.screen = 'music'
        elif self.screen == 'music' and t == 'All':
            self.all_taps += 1
            if not (self.o['first_all_tap_lost'] and self.all_taps == 1): self.screen = 'tracks'
        elif self.screen == 'tracks' and not self.picker and i == 'browseContentItemPlay':
            if self.o['no_picker']: self.mini = True; self.paused = False
            else: self.picker = True
        elif self.picker and i == 'device_name' and t == 'this device' and not self.o['picker_stuck']: self.device_checked = not self.device_checked; self.device_taps += 1
        elif self.picker and i == 'deviceSheetPickConfirm': self.picker = False; self.mini = self.device_checked; self.paused = False
        elif i == 'miniPlayerPlayPause' and not self.o['pause_stuck'] and not (self.o['pause_back_stuck'] and self.pauses >= 1): self.paused = not self.paused; self.pauses += 1
        elif i == 'miniPlayerStop': self.mini = False; self.stopped += 1
        elif i == 'serverOnOff': self.state['serverOnOff'] = not self.state['serverOnOff']
        elif i == 'proxyEnabled' and not self.o['box_stuck'] and not (self.o['box_back_stuck'] and self.boxes >= 1): self.state['proxyEnabled'] = not self.state['proxyEnabled']; self.boxes += 1
    def sh(self, *a):
        if a[:2] == ('shell', 'input') and a[2] == 'tap':
            x, y = int(a[3]), int(a[4]); self.taps.append((x, y)); self.touch = self.touch if self.o['sticky_key_mode'] else True
            hit = [v for v in self.views() if v[3][0] <= x <= v[3][2] and v[3][1] <= y <= v[3][3]]
            if hit: v = min(hit, key=lambda v: (v[3][2] - v[3][0]) * (v[3][3] - v[3][1])); self.press(v[0], v[1])
        elif a[:2] == ('shell', 'input') and a[2] == 'swipe':
            x1, y1, x2, y2 = [int(z) for z in a[3:7]]; self.swipes.append((x1, y1, x2, y2))
            if self.scrollable() and not self.o['swipe_broken'] and y1 > y2: self.offset = min(self.offset + (y1 - y2), 1000)
        return ''
    def key(self, code, n=1, wait=2.0):
        self.keys.append(code)
        if code == 'KEYCODE_BACK' and self.o['back_stuck']: pass
        elif code == 'KEYCODE_BACK':
            self.picker = False; self.offset = 0
            if self.o['back_focus']: self.focus = 'browseDeviceItemName'
            self.screen = {'control': 'list', 'tracks': 'music', 'music': 'root', 'root': 'list'}.get(self.screen, 'list')
        elif code == 'KEYCODE_DPAD_DOWN' and not self.o['key_gives_no_focus']:
            self.touch = False; self.focus = (self.views() or [('x',)])[0][0]
    def top(self): return 'de.yaacc/de.yaacc.upnp.server.configuration.YaaccUpnpServerControlActivity' if self.screen == 'control' else 'de.yaacc/de.yaacc.browser.BrowserActivity'
def use_touch(app):
    dpad_test.ui = type('FakeUi', (), {
        'key': staticmethod(app.key), 'dump': staticmethod(app.dump), 'look': staticmethod(app.dump), 'focused': staticmethod(ui.focused), 'nodes': staticmethod(ui.nodes),
        'label': staticmethod(ui.label), 'has_id': staticmethod(ui.has_id), 'sh': staticmethod(app.sh), 'bounds': staticmethod(ui.bounds), 'pause': staticmethod(lambda s: None),
        'top_activity': staticmethod(app.top), 'screen_dims': staticmethod(ui.screen_dims), 'server_matches': staticmethod(ui.server_matches),
        'fresh_start': staticmethod(lambda ready_id='x': (setattr(app, 'screen', 'list'), setattr(app, 'offset', 0), setattr(app, 'picker', False), app.dump())[3]),
        'wait_for': staticmethod(lambda pred, seconds=90, step=3: next((d for d in (app.dump() for _ in range(3)) if pred(d)), None)),
        'window_touch_mode': staticmethod(lambda: app.touch),
        'focus_label': staticmethod(lambda fast=False: ' | '.join(ui.label(n) for n in ui.focused(app.dump())) or None)})
    dpad_test.results.clear(); dpad_test.SWITCH_WAIT = 0.3; dpad_test.RECEIVER_WAIT = 0.3; dpad_test.wait_listing = REAL_WAIT_LISTING
def touch_run(app):
    use_touch(app)
    with contextlib.redirect_stdout(io.StringIO()) as buf:
        dpad_test.touch_checks()
    return buf.getvalue()
def res(rid): return next((o for r, d, o, _ in dpad_test.results if r == rid), None)
def det(rid): return next((x for r, d, o, x in dpad_test.results if r == rid), '')

app = TouchApp(); out = touch_run(app)
for rid in ('T1', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7-serverOnOff', 'T7-proxyEnabled', 'T8', 'T9', 'T10'):
    ok('touch %s passes on a phone that works' % rid, res(rid) is True, (rid, det(rid), out[-600:]))
ok('touch: the keys are only the back key and the one arrow key at the end (T10), no D-pad key while the finger works', [k for k in app.keys if k != 'KEYCODE_BACK'] == ['KEYCODE_DPAD_DOWN'], app.keys)
ok('touch: a tap goes to the centre of the view (the play button of the first track)', (880, 230) in app.taps, app.taps)
ok('touch: the first tap is on the server card, in its middle', app.taps[0] == ((100 + 900) // 2, (200 + 300) // 2), app.taps[:2])
ok('touch: this device is ticked by a tap (it was not), no more than once', app.device_taps == 1, app.device_taps)
ok('touch: the playback is stopped at the end (the stop button of the mini player is tapped)', app.stopped == 1 and not app.mini, (app.stopped, app.mini))
ok('touch: the settings of the server are as they were (the switch on, the box off)', app.state == {'serverOnOff': True, 'proxyEnabled': False}, app.state)
sw = app.swipes[0] if app.swipes else None
ok('touch: a swipe goes up in the middle of the scrolling view (from the lower part to the upper part)', sw is not None and sw[0] == sw[2] == 500 and sw[1] > sw[3] and sw[1] >= 700 and sw[3] <= 300, app.swipes)

app = TouchApp(checked_this_device=True); touch_run(app)
ok('touch: this device is already ticked: it is not tapped (that would untick it)', app.device_taps == 0 and res('T4') is True, (app.device_taps, det('T4')))
app = TouchApp(no_picker=True); touch_run(app)
ok('touch: no picker (one receiver only): the app plays at once and T4 passes', res('T4') is True, det('T4'))
app = TouchApp(scroll_server=True); touch_run(app)
ok('touch: a server card below the screen is found by swipes and tapped', res('T1') is True and len(app.swipes) >= 1, (det('T1'), app.swipes))
ok('touch: the settings button below the screen is found by swipes too', res('T6') is True, det('T6'))
app = TouchApp(no_server=True); touch_run(app)
ok('touch: a screen that does not scroll is not swiped', app.swipes == [], app.swipes)
ok('touch: a server card that is not there fails T1 and nothing else runs', res('T1') is False and res('T2') is None and res('T10') is None, [r[0] for r in dpad_test.results])
app = TouchApp(opens_nothing=True); touch_run(app)
ok('touch: a tap on the card that opens nothing fails T1 (the rows are not there)', res('T1') is False and res('T2') is None, [r[0] for r in dpad_test.results])
app = TouchApp(focus_after_tap=True); touch_run(app)
ok('touch: a view that shows a focus after a tap fails T3', res('T3') is False and 'focus' in det('T3'), det('T3'))
app = TouchApp(sticky_key_mode=True, touch=False); touch_run(app)
ok('touch: a window that stays in the key mode after the taps fails T3', res('T3') is False and 'touch mode' in det('T3'), det('T3'))
app = TouchApp(touch=None, sticky_key_mode=True); touch_run(app)
ok('touch: a system that does not say the touch mode does not fail T3 (it says nothing)', res('T3') is True, det('T3'))
app = TouchApp(pause_stuck=True); touch_run(app)
ok('touch: a play/pause button that does not switch fails T5', res('T5') is False and res('T4') is True, det('T5'))
app = TouchApp(pause_back_stuck=True); touch_run(app)
ok('touch: a play/pause button that switches once and not back fails T5', res('T5') is False, det('T5'))
app = TouchApp(box_back_stuck=True); touch_run(app)
ok('touch: a check box that changes and does not change back fails T7-proxyEnabled', res('T7-proxyEnabled') is False and res('T7-serverOnOff') is True, det('T7-proxyEnabled'))
app = TouchApp(back_stuck=True); touch_run(app)
ok('touch: a back that does not leave the server control screen fails T9', res('T9') is False, det('T9'))
app = TouchApp(back_focus=True); touch_run(app)
ok('touch: a server list that shows a focus after back fails T9', res('T9') is False and 'focus' in det('T9'), det('T9'))
app = TouchApp(picker_stuck=True); touch_run(app)
ok('touch: a picker whose box does not change fails T4 and says so', res('T4') is False and 'picker: False' in det('T4'), det('T4'))
app = TouchApp(music_opens_nothing=True); touch_run(app)
ok('touch: a folder that does not open fails T2 and names it', res('T2') is False and '"Music" did not open' in det('T2') and res('T3') is None, det('T2'))
ok('touch: a folder that does not open is tapped twice, and the failure says where, what the screen shows and the rows', len([x for x in app.taps if x == (450, 330)]) == 2 and "tapped at [((450, 330), 'Music')" in det('T2') and 'rows of YAACC' in det('T2') and 'on the screen now: YAACC, rows [\'Images\', \'Music\', \'Videos\']' in det('T2') and 'focus None' in det('T2') and 'top activity' in det('T2'), (app.taps, det('T2')))
app = TouchApp(first_all_tap_lost=True); out = touch_run(app)
ok('touch: a first tap that is lost is made again, T2 passes and says so', res('T2') is True and app.all_taps == 2 and 'was lost' in out, (app.all_taps, det('T2'), out[-400:]))
app = TouchApp(no_play_button=True); out = touch_run(app)
ok('touch: tracks without a play button fail T2 and nothing after it runs', res('T2') is False and res('T3') is None and res('T4') is None, [r[0] for r in dpad_test.results])
app = TouchApp(box_stuck=True); touch_run(app)
ok('touch: a check box that does not change fails T7-proxyEnabled, the switch passes', res('T7-proxyEnabled') is False and res('T7-serverOnOff') is True, det('T7-proxyEnabled'))
app = TouchApp(scrollable_control=False); touch_run(app)
ok('touch: a screen that does not scroll (all fits): T8 is not decided, nothing fails', res('T8') is None and not [r for r in dpad_test.results if not r[2]], [(r[0], r[2]) for r in dpad_test.results])
app = TouchApp(swipe_broken=True); touch_run(app)
ok('touch: a screen that should scroll and does not move fails T8', res('T8') is False, det('T8'))
app = TouchApp(key_gives_no_focus=True); touch_run(app)
ok('touch: an arrow key after touching that shows no focus fails T10', res('T10') is False, det('T10'))
ok('touch: the order of the checks is the order of the screens', [r[0] for r in dpad_test.results][:6] == ['T1', 'T2', 'T3', 'T4', 'T5', 'T6'], [r[0] for r in dpad_test.results])

# ---- run_touch: the setup by the keys, the checks with the finger, the settings as they were found
saved_touch = {n: getattr(dpad_test, n) for n in ('server_options', 'touch_checks', 'push_example_media')}
calls = []
def fake_options(want=None):
    calls.append(('options', dict(want) if want else None)); return fake_options.answer
fake_options.answer = {'serverOnOff': False, 'providerEnabled': True, 'receiverEnabled': None, 'folder:Music': True, 'folder:Pictures': None}
dpad_test.FOLDER_NAMES[:] = ['Zzz']; dpad_test.FOLDER_FAIL.clear(); dpad_test.FOLDER_FAIL['folder:Music'] = 'WHY-MUSIC'
dpad_test.server_options = fake_options
dpad_test.touch_checks = lambda: calls.append(('touch', dpad_test.LIST_TIMEOUT))
dpad_test.push_example_media = lambda: calls.append(('push',))
saved_timeout = dpad_test.LIST_TIMEOUT; dpad_test.LIST_TIMEOUT = 240.0
os.environ.pop('DPAD_NO_PUSH', None); dpad_test.results.clear()
with contextlib.redirect_stdout(io.StringIO()): dpad_test.run_touch()
ok('run_touch: push, set up by the keys, check with the finger, put the settings back (only those that were read)',
   [c[0] for c in calls] == ['push', 'options', 'touch', 'options'] and calls[1][1] == dpad_test.LOCAL_WANT and calls[3][1] == {'serverOnOff': False, 'providerEnabled': True, 'folder:Music': True}, calls)
ok('run_touch: the listing may take 60 s at most while it runs and the limit is put back', calls[2][1] == 60.0 and dpad_test.LIST_TIMEOUT == 240.0, (calls[2], dpad_test.LIST_TIMEOUT))
ok('run_touch: T0 fails when an option was not reached by the keys, the checks still run', res('T0') is False and 'touch' in [c[0] for c in calls])
ok('run_touch: T0 says what was read, the rows of the tree and why a folder was not reached', 'receiverEnabled\': None' in det('T0') and 'the rows of the tree on the screen: [\'Zzz\']' in det('T0') and 'folder:Music: WHY-MUSIC' in det('T0'), det('T0'))
calls.clear(); os.environ['DPAD_NO_PUSH'] = '1'; fake_options.answer = {i: True for i in dpad_test.LOCAL_WANT}; dpad_test.results.clear()
with contextlib.redirect_stdout(io.StringIO()): dpad_test.run_touch()
ok('run_touch: DPAD_NO_PUSH=1 pushes nothing, T0 passes when everything was reached', 'push' not in [c[0] for c in calls] and res('T0') is True, (calls, det('T0')))
calls.clear(); fake_options.answer = None; dpad_test.OPTIONS_FAIL = 'the app does not show the server list'; dpad_test.results.clear()
with contextlib.redirect_stdout(io.StringIO()): dpad_test.run_touch()
ok('run_touch: no server control screen: T0 fails with the reason, no touch check, nothing to put back', res('T0') is False and 'does not show the server list' in det('T0') and [c[0] for c in calls] == ['options'], (calls, det('T0')))
calls.clear(); fake_options.answer = {i: True for i in dpad_test.LOCAL_WANT}
def boom(): raise RuntimeError('boom')
dpad_test.touch_checks = boom
try:
    with contextlib.redirect_stdout(io.StringIO()): dpad_test.run_touch()
except RuntimeError:
    pass
ok('run_touch: a check that raises still puts back the settings and the limit', [c[0] for c in calls] == ['options', 'options'] and dpad_test.LIST_TIMEOUT == 240.0, (calls, dpad_test.LIST_TIMEOUT))
os.environ.pop('DPAD_NO_PUSH', None); dpad_test.LIST_TIMEOUT = saved_timeout
dpad_test.FOLDER_NAMES[:] = []; dpad_test.FOLDER_FAIL.clear()
for n, f in saved_touch.items(): setattr(dpad_test, n, f)

# ---- player_screen: P2 (a focus to start with) is not decided when the window opened in the touch mode
saved_ps = {n: getattr(dpad_test, n) for n in ('settle', 'run_crawl', 'run_action_bar', 'ui')}
def ps_run(focus, wtm):
    asked = []
    class PsUi:
        @staticmethod
        def focus_label(fast=False): return focus
        @staticmethod
        def window_touch_mode(): asked.append(1); return wtm
        @staticmethod
        def has_id(r, i): return True
        @staticmethod
        def key(code, wait=1): pass
    dpad_test.ui = PsUi; dpad_test.settle = lambda s=8: None; dpad_test.run_crawl = lambda n: None; dpad_test.run_action_bar = lambda n: None
    dpad_test.results.clear()
    with contextlib.redirect_stdout(io.StringIO()) as buf: REAL_PLAYER_SCREEN('remote-player', 'X', ['a', 'b'])
    return buf.getvalue(), asked
out, asked = ps_run(None, True)
ok('player_screen: no focus in the touch mode: P2 is not decided (said, no check), the other checks run', res('P2-remote-player') is None and 'P2-remote-player is not decided' in out and res('P1b-remote-player') is True, (out, [r[0] for r in dpad_test.results]))
out, asked = ps_run(None, False)
ok('player_screen: no focus in the key mode: P2 fails and names the mode', res('P2-remote-player') is False and 'touch mode of the window: False' in det('P2-remote-player'), det('P2-remote-player'))
out, asked = ps_run(None, None)
ok('player_screen: no focus and the system does not say the mode: P2 fails', res('P2-remote-player') is False and 'touch mode of the window: None' in det('P2-remote-player'), det('P2-remote-player'))
out, asked = ps_run('Button[x]', True)
ok('player_screen: a focus passes P2 (the mode is not asked)', res('P2-remote-player') is True and asked == [], (det('P2-remote-player'), asked))
for n, f in saved_ps.items(): setattr(dpad_test, n, f)

print('\n==== %d failed' % len(failed))
sys.exit(len(failed))

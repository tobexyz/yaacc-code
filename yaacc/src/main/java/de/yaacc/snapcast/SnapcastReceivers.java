/*
 *
 * Copyright (C) 2026 Tobias Schoene www.yaacc.de
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */
package de.yaacc.snapcast;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import de.yaacc.multiroom.engine.MonotonicClock;
import de.yaacc.snapcast.client.SnapcastOwnIds;
import de.yaacc.snapcast.control.RetryScheduler;
import de.yaacc.snapcast.control.SnapcastClient;
import de.yaacc.snapcast.control.SnapcastGroup;
import de.yaacc.snapcast.control.SnapcastServerStatus;
import de.yaacc.snapcast.discovery.SnapcastDirectory;
import de.yaacc.multiroom.discovery.ServerEndpoint;
import de.yaacc.snapcast.discovery.ServerKey;

/**
 * The Snapcast groups as receivers: joins the {@link SnapcastDirectory} (which servers exist) with one
 * {@link SnapcastServerLink} per server (what each server says) and hands out {@link SnapcastGroupDevice}s. Pure Java;
 * the link factory, the scheduler and the labels (asked for each time they are needed, so a change of the language shows)
 * are injected.
 *
 * <ul>
 *   <li><b>Lazy connections.</b> A link is opened only for a server that is listed in the directory and only while a
 *   page is visible ({@link #pageStarted}), the server is {@link #retain retained} (a player uses it), or a selected
 *   receiver of it is {@link #wake woken}. Nothing connects to a server that is not listed, and the directory holds
 *   only addresses that passed the range filter or that the user typed in.</li>
 *   <li><b>Grace.</b> When the last page is hidden the links close after {@code closeGraceMillis} (so that switching
 *   between the tab and the sheet does not reconnect), except retained ones. A server that <b>leaves the directory</b>
 *   (removed in the settings, discovery switched off, its grace over) has its link closed even when it is retained: the
 *   close tells the link's listeners, so a feed that runs to it ends ({@code SnapcastSession#close}).</li>
 *   <li><b>Last known state.</b> The last status of a server is kept when its link is closed or down, and its groups
 *   stay listed marked as offline, so a stored selection survives a hidden page. A server that leaves the directory
 *   (its grace is over; a manual server never leaves) takes its groups with it; a group that is no longer in a fresh
 *   status disappears. At most {@value #MAX_GROUPS} groups are listed.</li>
 * </ul>
 * Thread safe; no lock is held while a link or a listener is called. The list of servers is read under the lock (a quiet
 * {@link SnapcastDirectory#snapshot snapshot}; the sweep of the expired ones happens before, outside the lock), so a
 * server that left is never reconciled from an out-of-date list.
 *
 * <p><b>Identity.</b> {@link #groups()} and {@link #findGroup} return the same {@link SnapcastGroupDevice} instance for
 * a group for as long as its name, offline flag, stream and number of members stay the same (the lists compare
 * devices by identity); a changed group gets a new instance, a vanished one is forgotten.
 * A stored selection of a group whose server is listed but has not answered yet is {@link #isPending pending}.
 */
public final class SnapcastReceivers implements SnapcastGroupSource {

    /** The most groups listed (the receiver rows watch at most 64 receivers). */
    public static final int MAX_GROUPS = 64;
    private static final long EXPIRY_TICK_MILLIS = 5_000L;
    /**
     * How long a group stays listed after its last client went offline: a client that reconnects (a stream that was dropped, a
     * restart of the app) is gone for a moment, and the row must not blink in and out of the list meanwhile.
     */
    public static final long OFFLINE_CLIENT_GRACE_MILLIS = 60_000L;

    /** Opens the link to a server (not started yet); {@code SnapcastSession} in the app. */
    public interface LinkFactory {
        SnapcastServerLink open(ServerEndpoint endpoint);
    }

    /**
     * The phone's own client ids (task 12.19): the current id and the legacy per-server ids of this install, for the servers that are
     * known now. Called with the receivers' lock held for the merge of the lists: it must be quick and must not call back.
     */
    public interface OwnIdsSource {
        SnapcastOwnIds of(List<ServerEndpoint> servers);
    }

    /** Told when the groups (or the offline state of one) may have changed; any thread, no lock held. */
    public interface ChangeListener {
        void onGroupsChanged();
    }

    private static final class View {
        SnapcastServerLink link;
        SnapcastServerLink.Listener linkListener;
        SnapcastServerStatus status;
        boolean online;
    }

    private final SnapcastDirectory directory;
    private final LinkFactory factory;
    private final RetryScheduler scheduler;
    private final Supplier<SnapcastGroupDevice.Labels> labels;
    private final long closeGraceMillis;
    private final MonotonicClock clock;
    private final Object lock = new Object();
    private final Map<ServerKey, View> views = new HashMap<>();
    private final Map<ServerKey, Integer> retained = new HashMap<>();
    private final Set<ServerKey> woken = new HashSet<>();
    private final CopyOnWriteArrayList<ChangeListener> listeners = new CopyOnWriteArrayList<>();
    // the last device made for each group id (guarded by lock); see deviceLocked
    private final Map<String, SnapcastGroupDevice> cache = new HashMap<>();
    // the groups (by server and group id) that had a client online: ONLINE while one is, else since when none is (guarded by lock)
    private static final long ONLINE = Long.MIN_VALUE;
    private final Map<String, Long> offlineSince = new HashMap<>();
    private volatile OwnIdsSource ownIdsSource = servers -> SnapcastOwnIds.none();
    private int visible;
    private long closeGeneration;
    private boolean tickRunning;

    public SnapcastReceivers(SnapcastDirectory directory, LinkFactory factory, RetryScheduler scheduler,
                             Supplier<SnapcastGroupDevice.Labels> labels, long closeGraceMillis) {
        this(directory, factory, scheduler, labels, closeGraceMillis, MonotonicClock.SYSTEM);
    }

    public SnapcastReceivers(SnapcastDirectory directory, LinkFactory factory, RetryScheduler scheduler,
                             Supplier<SnapcastGroupDevice.Labels> labels, long closeGraceMillis, MonotonicClock clock) {
        this.clock = clock;
        this.directory = directory;
        this.factory = factory;
        this.scheduler = scheduler;
        this.labels = labels;
        this.closeGraceMillis = closeGraceMillis;
        directory.addListener(this::onServersChanged);
    }

    /** Where the phone's own client ids come from; without one nothing of the phone is merged (null clears it). */
    public void setOwnIdsSource(OwnIdsSource source) {
        ownIdsSource = source == null ? servers -> SnapcastOwnIds.none() : source;
    }

    /**
     * The phone's own client ids for the servers that are listed now: the current id and this install's legacy ids. For the code that
     * labels the phone's row and decides the cleanup of old entries; none when the install has no secret.
     */
    public SnapcastOwnIds ownIds() {
        return ownIdsOf(directory.snapshot());
    }

    private SnapcastOwnIds ownIdsOf(List<SnapcastDirectory.Entry> entries) {
        List<ServerEndpoint> endpoints = new ArrayList<>(entries.size());
        for (SnapcastDirectory.Entry entry : entries) {
            endpoints.add(entry.getKey().getEndpoint());
        }
        try {
            SnapcastOwnIds ids = ownIdsSource.of(endpoints);
            return ids == null ? SnapcastOwnIds.none() : ids;
        } catch (RuntimeException failed) {
            return SnapcastOwnIds.none(); // a damaged store must not take the lists down
        }
    }

    public void addChangeListener(ChangeListener listener) {
        listeners.add(listener);
    }

    public void removeChangeListener(ChangeListener listener) {
        listeners.remove(listener);
    }

    // ---- lifetime

    /** A page that shows receivers became visible: connect to the listed servers (and retry the ones that are down). */
    public void pageStarted() {
        directory.expire(); // sweeps and tells the listeners here, outside the lock; the list is read under the lock below
        Work work = new Work();
        synchronized (lock) {
            List<SnapcastDirectory.Entry> entries = directory.snapshot();
            visible++;
            closeGeneration++; // a close that is waiting is out of date
            reconcileLocked(entries, true, work);
            if (!tickRunning) {
                tickRunning = true;
                scheduler.schedule(this::tick, EXPIRY_TICK_MILLIS);
            }
        }
        work.run();
    }

    /** A page was hidden; with the last one gone the links close after the grace. */
    public void pageStopped() {
        synchronized (lock) {
            if (visible == 0) {
                return;
            }
            visible--;
            if (visible > 0) {
                return;
            }
        }
        scheduleClose();
    }

    /** Keeps the link to a listed server open without a page (a player that feeds it); see {@link #release}. */
    public void retain(ServerKey key) {
        directory.expire();
        Work work = new Work();
        synchronized (lock) {
            List<SnapcastDirectory.Entry> entries = directory.snapshot();
            Integer count = retained.get(key);
            retained.put(key, count == null ? 1 : count + 1);
            reconcileLocked(entries, false, work);
        }
        work.run();
    }

    public void release(ServerKey key) {
        synchronized (lock) {
            Integer count = retained.get(key);
            if (count == null) {
                return;
            }
            if (count <= 1) {
                retained.remove(key);
            } else {
                retained.put(key, count - 1);
            }
        }
        scheduleClose();
    }

    @Override
    public void wake(Collection<String> receiverIds) {
        if (receiverIds == null) {
            return;
        }
        Set<ServerKey> wanted = new HashSet<>();
        for (String id : receiverIds) {
            SnapcastGroupDevice.Id parsed = SnapcastGroupDevice.parseId(id);
            if (parsed != null) {
                wanted.add(parsed.getServerKey());
            }
        }
        wakeKeys(wanted);
    }

    private void wakeKeys(Set<ServerKey> wanted) {
        if (wanted.isEmpty()) {
            return;
        }
        directory.expire();
        Work work = new Work();
        boolean any = false;
        synchronized (lock) {
            List<SnapcastDirectory.Entry> entries = directory.snapshot();
            for (SnapcastDirectory.Entry entry : entries) {
                if (wanted.contains(entry.getKey())) {
                    woken.add(entry.getKey());
                    any = true;
                }
            }
            if (any) {
                reconcileLocked(entries, true, work);
            }
        }
        work.run();
        if (any) {
            scheduleClose();
        }
    }

    /**
     * Connects to one listed server without a page and without a player (the renderer's group chooser reads its groups with
     * it, see {@link #groupsOf}); the link closes by itself after the grace period. Nothing for a server that is not listed.
     */
    public void wakeServer(ServerKey key) {
        if (key != null) {
            wakeKeys(Collections.singleton(key));
        }
    }

    /**
     * The groups of one server as of its last status, sorted by name.
     *
     * @return null while the server is not listed or has not delivered a status (the caller waits and asks again); an
     * empty list for a server that answered without groups
     */
    public List<SnapcastGroupDevice> groupsOf(ServerKey key) {
        if (key == null || directory.find(key) == null) {
            return null;
        }
        synchronized (lock) {
            View view = views.get(key);
            if (view == null || view.status == null) {
                return null;
            }
        }
        List<SnapcastGroupDevice> own = new ArrayList<>();
        for (SnapcastGroupDevice group : groups()) {
            if (key.equals(group.getServerKey())) {
                own.add(group);
            }
        }
        return own;
    }

    /** Closes every link and forgets everything. */
    public void shutdown() {
        Work work = new Work();
        synchronized (lock) {
            visible = 0;
            closeGeneration++;
            for (View view : views.values()) {
                work.detach(view);
            }
            views.clear();
            retained.clear();
            woken.clear();
            cache.clear();
            offlineSince.clear();
        }
        work.run();
        fire();
    }

    /** The link of a server while it is open; null otherwise. For the code that controls the server (the player). */
    public SnapcastServerLink getLink(ServerKey key) {
        synchronized (lock) {
            View view = views.get(key);
            return view == null ? null : view.link;
        }
    }

    private void scheduleClose() {
        final long generation;
        synchronized (lock) {
            generation = ++closeGeneration;
        }
        scheduler.schedule(() -> closeIdle(generation), closeGraceMillis);
    }

    private void closeIdle(long generation) {
        Work work = new Work();
        boolean changed = false;
        synchronized (lock) {
            if (generation != closeGeneration || visible > 0) {
                return;
            }
            woken.clear();
            for (Map.Entry<ServerKey, View> entry : views.entrySet()) {
                View view = entry.getValue();
                if (view.link != null && !retained.containsKey(entry.getKey())) {
                    work.detach(view);
                    view.online = false;
                    changed = true;
                }
            }
        }
        work.run();
        if (changed) {
            fire();
        }
    }

    private void tick() {
        synchronized (lock) {
            if (visible == 0) {
                tickRunning = false;
                return;
            }
        }
        directory.expire();
        boolean changed;
        synchronized (lock) {
            changed = sweepOfflineClientsLocked(clock.nowMillis());
        }
        if (changed) {
            fire(); // a group whose clients stayed offline leaves the lists now, not with the next change of a server
        }
        scheduler.schedule(this::tick, EXPIRY_TICK_MILLIS);
    }

    /**
     * Notes which groups have a client online and since when the others have none; forgets the groups that are gone or whose
     * clients stayed offline past the grace.
     *
     * @return true if a group has just left the lists
     */
    private boolean sweepOfflineClientsLocked(long now) {
        boolean changed = false;
        Set<String> present = new HashSet<>();
        for (Map.Entry<ServerKey, View> entry : views.entrySet()) {
            SnapcastServerStatus status = entry.getValue().status;
            if (status == null) {
                continue;
            }
            for (SnapcastGroup group : status.getGroups()) {
                String id = onlineKey(entry.getKey(), group);
                present.add(id);
                if (hasClientOnline(group)) {
                    offlineSince.put(id, ONLINE);
                } else {
                    Long since = offlineSince.get(id);
                    if (since != null && since == ONLINE) {
                        offlineSince.put(id, now); // the grace starts when the last client is seen gone
                    } else if (since != null && now - since >= OFFLINE_CLIENT_GRACE_MILLIS) {
                        offlineSince.remove(id);
                        changed = true;
                    }
                }
            }
        }
        offlineSince.keySet().retainAll(present);
        return changed;
    }

    private static String onlineKey(ServerKey key, SnapcastGroup group) {
        return key.asString() + "/" + group.getId();
    }

    // ---- reconciling the links with the directory

    /** Links to open and links to close, done after the lock is released. */
    private static final class Work {
        final List<SnapcastServerLink> toStart = new ArrayList<>();
        final List<SnapcastServerLink> toRetry = new ArrayList<>();
        final List<SnapcastServerLink> toClose = new ArrayList<>();
        final List<Runnable> afterClose = new ArrayList<>();

        void detach(View view) {
            if (view.link != null) {
                final SnapcastServerLink link = view.link;
                final SnapcastServerLink.Listener listener = view.linkListener;
                toClose.add(link);
                afterClose.add(() -> link.removeListener(listener));
                view.link = null;
                view.linkListener = null;
            }
        }

        void run() {
            for (Runnable remove : afterClose) {
                remove.run();
            }
            for (SnapcastServerLink link : toClose) {
                try {
                    link.close();
                } catch (RuntimeException ignored) {
                    // a link that fails to close is dropped all the same
                }
            }
            for (SnapcastServerLink link : toRetry) {
                link.retry();
            }
            for (SnapcastServerLink link : toStart) {
                link.start();
            }
        }
    }

    private boolean shouldBeOpenLocked(ServerKey key) {
        return visible > 0 || retained.containsKey(key) || woken.contains(key);
    }

    private void reconcileLocked(List<SnapcastDirectory.Entry> entries, boolean retryDown, Work work) {
        Set<ServerKey> listed = new HashSet<>();
        for (SnapcastDirectory.Entry entry : entries) {
            listed.add(entry.getKey());
        }
        // a server that is not listed any more: its link and its last status go
        List<ServerKey> gone = new ArrayList<>();
        for (ServerKey key : views.keySet()) {
            if (!listed.contains(key)) {
                gone.add(key);
            }
        }
        for (ServerKey key : gone) {
            work.detach(views.remove(key));
            // a removed server is removed for good: no player keeps it open and no woken group wakes it again if it
            // comes back before the grace has run (the link is closed, which tells the feed that depends on it)
            retained.remove(key);
            woken.remove(key);
        }
        for (SnapcastDirectory.Entry entry : entries) {
            ServerKey key = entry.getKey();
            if (!shouldBeOpenLocked(key)) {
                continue;
            }
            View view = views.get(key);
            if (view != null && view.link != null) {
                if (retryDown && !view.online) {
                    work.toRetry.add(view.link);
                }
                continue;
            }
            SnapcastServerLink link;
            try {
                link = factory.open(entry.getEndpoint());
            } catch (RuntimeException cannotOpen) {
                continue; // stays listed without a link; the next page start tries again
            }
            if (link == null) {
                continue;
            }
            if (view == null) {
                view = new View();
                views.put(key, view);
            }
            final SnapcastServerLink opened = link;
            view.link = opened;
            view.linkListener = this::onLinkChanged;
            opened.addListener(view.linkListener);
            work.toStart.add(opened);
        }
    }

    private void onServersChanged() {
        Work work = new Work();
        synchronized (lock) {
            // read under the lock: two threads that are told of two changes apply them in the order of the lock
            List<SnapcastDirectory.Entry> entries = directory.snapshot();
            reconcileLocked(entries, false, work);
        }
        work.run();
        fire();
    }

    private void onLinkChanged(SnapcastServerLink link) {
        synchronized (lock) {
            View view = views.get(link.getKey());
            if (view == null || view.link != link) {
                return; // a link that was replaced or dropped
            }
            SnapcastServerStatus status = link.getStatus();
            if (status != null) {
                view.status = status;
                // the time of the groups with a client online is taken when the status arrives, not only when a list is read
                sweepOfflineClientsLocked(clock.nowMillis());
            }
            view.online = link.isOnline();
        }
        fire();
    }

    private void fire() {
        for (ChangeListener listener : listeners) {
            try {
                listener.onGroupsChanged();
            } catch (RuntimeException ignored) {
                // one listener's failure must not stop the others
            }
        }
    }

    // ---- the groups

    @Override
    public List<SnapcastGroupDevice> groups() {
        List<SnapcastDirectory.Entry> entries = directory.servers();
        List<SnapcastGroupDevice> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        synchronized (lock) {
            long now = clock.nowMillis();
            SnapcastGroupDevice.Labels texts = labels.get();
            // a client known to several servers is listed once (task 12.12): the card is made from the members that are visible
            SnapcastMergedClients merged = mergedLocked(entries);
            servers:
            for (SnapcastDirectory.Entry entry : entries) {
                View view = views.get(entry.getKey());
                if (view == null || view.status == null) {
                    continue;
                }
                boolean anyListed = false;
                for (SnapcastGroup group : view.status.getGroups()) {
                    if (result.size() >= MAX_GROUPS) {
                        break servers; // the rest would be cut anyway: do not build it
                    }
                    SnapcastGroup shown = merged.visible(entry.getKey(), group);
                    if (shown == null) {
                        continue; // every member is shown on another server: no card here
                    }
                    boolean listed = listedLocked(entry.getKey(), group, shown, now);
                    if (!listed && !view.status.getInfo().isYaacc()) {
                        continue; // every client of the group has been offline for a while: nothing to play to
                    }
                    SnapcastGroupDevice device = deviceLocked(entry.getKey(), shown, offlineLocked(view, shown), texts, serverNameOf(entry));
                    if (device != null) {
                        result.add(device);
                        seen.add(device.getIdentity().getUdn().getIdentifierString());
                        anyListed = true;
                    }
                }
                // a YAACC server with no group in the list (no client yet, or only offline or elsewhere shown ones from earlier) has
                // a placeholder card, so that the running server can be found
                SnapcastGroup idle = anyListed || result.size() >= MAX_GROUPS ? null : SnapcastIdleGroup.of(view.status);
                if (idle != null) {
                    SnapcastGroupDevice device = deviceLocked(entry.getKey(), idle, offlineLocked(view, idle), texts, serverNameOf(entry));
                    if (device != null) {
                        result.add(device);
                        seen.add(device.getIdentity().getUdn().getIdentifierString());
                    }
                }
            }
            cache.keySet().retainAll(seen); // a group that vanished takes its snapshot with it
        }
        Collections.sort(result, new Comparator<SnapcastGroupDevice>() {
            @Override
            public int compare(SnapcastGroupDevice a, SnapcastGroupDevice b) {
                int byName = a.getDetails().getFriendlyName().toLowerCase(Locale.ROOT)
                        .compareTo(b.getDetails().getFriendlyName().toLowerCase(Locale.ROOT));
                return byName != 0 ? byName : a.getIdentity().getUdn().getIdentifierString()
                        .compareTo(b.getIdentity().getUdn().getIdentifierString());
            }
        });
        return result;
    }

    /**
     * Whether a group is marked offline: its server does not answer, or it is a group of a YAACC server with no client online. A YAACC
     * server is listed without a client (so that it can be chosen and the clients managed from the list), the groups of other servers
     * only while a client is there.
     */
    private static boolean offlineLocked(View view, SnapcastGroup shown) {
        return !view.online || (view.status != null && view.status.getInfo().isYaacc() && !hasClientOnline(shown));
    }

    /**
     * A group is listed while one of its clients is online and for {@link #OFFLINE_CLIENT_GRACE_MILLIS} after the last one was
     * seen gone (a client that reconnects must not make the row blink); a group that was never seen with a client online is not
     * listed. The state is kept for the whole group of the status, not for the part that the lists show.
     */
    private boolean listedLocked(ServerKey key, SnapcastGroup whole, SnapcastGroup shown, long now) {
        String id = onlineKey(key, whole);
        if (hasClientOnline(shown)) {
            offlineSince.put(id, ONLINE);
            return true;
        }
        Long since = offlineSince.get(id);
        if (since == null) {
            return false;
        }
        if (since == ONLINE) {
            offlineSince.put(id, now);
            return true;
        }
        return now - since < OFFLINE_CLIENT_GRACE_MILLIS;
    }

    /** The group of this id in the status, the placeholder group of an empty YAACC server included. */
    private static SnapcastGroup findGroupOf(SnapcastServerStatus status, String groupId) {
        SnapcastGroup found = status.findGroup(groupId);
        if (found != null) {
            return found;
        }
        SnapcastGroup idle = SnapcastIdleGroup.of(status); // only for a YAACC server
        return idle != null && idle.getId().equals(groupId) ? idle : null;
    }

    /** A group with no client at all is kept (the server decides what it holds); a group of clients is listed while one of them is online. */
    private static boolean hasClientOnline(SnapcastGroup group) {
        if (group.getClients().isEmpty()) {
            return true;
        }
        for (SnapcastClient client : group.getClients()) {
            if (client.isConnected()) {
                return true;
            }
        }
        return false;
    }

    /**
     * What this server said and why each of its groups is listed or not, for the discovery report: one line for the link and the
     * last status, one line for each group with its clients. Nothing is read from the network.
     */
    public List<String> describe(ServerKey key) {
        List<SnapcastDirectory.Entry> entries = directory.snapshot();
        List<String> lines = new ArrayList<>();
        synchronized (lock) {
            View view = views.get(key);
            if (view == null || view.status == null) {
                lines.add(view == null || view.link == null ? "no link open (a link is opened while a receiver list is shown), no status yet"
                        : "link open, no status yet");
                return lines;
            }
            lines.add((view.link == null ? "link closed" : view.online ? "link open, connection up" : "link open, connection down")
                    + ", last status: " + view.status.getGroups().size() + " group(s)");
            SnapcastMergedClients merged = mergedLocked(entries);
            long now = clock.nowMillis();
            for (SnapcastGroup group : view.status.getGroups()) {
                StringBuilder line = new StringBuilder("group ").append(group.getId()).append(" (stream ")
                        .append(group.getStreamId()).append("): ");
                if (group.getClients().isEmpty()) {
                    line.append("no clients");
                }
                for (int i = 0; i < group.getClients().size(); i++) {
                    SnapcastClient client = group.getClients().get(i);
                    line.append(i == 0 ? "" : ", ").append(client.getDisplayName()).append(client.isConnected() ? " online" : " offline");
                }
                SnapcastGroup shown = merged.visible(key, group);
                String why;
                if (shown == null) {
                    why = "not listed, every client is shown on another server";
                } else if (hasClientOnline(shown)) {
                    why = "listed";
                } else if (view.status.getInfo().isYaacc()) {
                    why = "listed, offline (a YAACC server is listed without a client)";
                } else {
                    Long since = offlineSince.get(onlineKey(key, group));
                    why = since == null ? "not listed, no client was seen online"
                            : since == ONLINE || now - since < OFFLINE_CLIENT_GRACE_MILLIS ? "listed, the last client went offline a moment ago"
                            : "not listed, every client is offline";
                }
                lines.add(line.append(" -> ").append(why).toString());
            }
        }
        return lines;
    }

    /** What the lists call a server: the name it announced or the user gave, else its address. */
    private static String serverNameOf(SnapcastDirectory.Entry entry) {
        String name = entry.getDisplayName();
        return name == null || name.trim().isEmpty() ? entry.getKey().asString() : name;
    }

    /**
     * The device of a group: the one made before while nothing visible changed (name, offline flag, stream and number
     * of members), so that the lists, which compare devices by identity, see the same row; else a new one.
     */
    private SnapcastGroupDevice deviceLocked(ServerKey key, SnapcastGroup group, boolean offline,
                                             SnapcastGroupDevice.Labels texts, String serverName) {
        if (!SnapcastGroupDevice.isSafeGroupId(group.getId())) {
            return null;
        }
        String id = SnapcastGroupDevice.idOf(key, group.getId());
        SnapcastGroupDevice known = cache.get(id);
        if (known != null && known.showsSame(SnapcastGroupDevice.nameOf(group, offline, texts, serverName), offline, group.getStreamId(),
                group.getClients().size())) {
            return known;
        }
        SnapcastGroupDevice device = SnapcastGroupDevice.of(key, group, offline, texts, serverName);
        if (device != null) {
            cache.put(id, device);
        }
        return device;
    }

    /**
     * What the servers say about each client, as one view for the lists (task 12.12): the status of every listed server in the
     * order of the directory, and whether its control connection is up. Display only; the control code reads the servers.
     */
    private SnapcastMergedClients mergedLocked(List<SnapcastDirectory.Entry> entries) {
        List<SnapcastMergedClients.Server> servers = new ArrayList<>(entries.size());
        for (SnapcastDirectory.Entry entry : entries) {
            View view = views.get(entry.getKey());
            servers.add(SnapcastMergedClients.Server.of(entry.getKey(), view == null ? null : view.status,
                    view != null && view.online));
        }
        return SnapcastMergedClients.of(servers, ownIdsOf(entries));
    }

    @Override
    public SnapcastGroupDevice findGroup(String receiverId) {
        SnapcastGroupDevice.Id id = SnapcastGroupDevice.parseId(receiverId);
        SnapcastDirectory.Entry serverEntry = id == null ? null : directory.find(id.getServerKey());
        if (serverEntry == null) {
            return null;
        }
        List<SnapcastDirectory.Entry> entries = directory.snapshot();
        synchronized (lock) {
            View view = views.get(id.getServerKey());
            if (view == null || view.status == null) {
                return null;
            }
            SnapcastGroup group = findGroupOf(view.status, id.getGroupId());
            if (group == null) {
                return null;
            }
            // the same view as the list, so that the list and a stored selection get the same device; a group whose members are all
            // shown elsewhere is not listed but still exists on its server (a stored selection or output keeps working)
            SnapcastGroup shown = mergedLocked(entries).visible(id.getServerKey(), group);
            SnapcastGroup used = shown == null ? group : shown;
            return deviceLocked(id.getServerKey(), used, offlineLocked(view, used), labels.get(), serverNameOf(serverEntry));
        }
    }

    /**
     * What one group looks like right now, for the rows and the group sheet: the group and the status of its server as
     * of the last status that was read, whether the control connection is up, and the endpoint of the server. All
     * values are immutable snapshots; nothing is looked up on the network.
     */
    public static final class GroupState {
        private final ServerKey serverKey;
        private final String groupId;
        private final SnapcastGroup group;
        private final SnapcastServerStatus status;
        private final boolean online;
        private final SnapcastGroup visibleGroup;
        private final SnapcastServerStatus visibleStatus;

        GroupState(ServerKey serverKey, String groupId, SnapcastGroup group, SnapcastServerStatus status,
                   boolean online, SnapcastGroup visibleGroup, SnapcastServerStatus visibleStatus) {
            this.serverKey = serverKey;
            this.groupId = groupId;
            this.group = group;
            this.status = status;
            this.online = online;
            this.visibleGroup = visibleGroup;
            this.visibleStatus = visibleStatus;
        }

        public ServerKey getServerKey() {
            return serverKey;
        }

        public String getGroupId() {
            return groupId;
        }

        /** The group as of the last status, or null when the server has not answered yet or no longer has the group. */
        public SnapcastGroup getGroup() {
            return group;
        }

        /** The last status of the server (its streams, its other groups); null before the first answer. */
        public SnapcastServerStatus getStatus() {
            return status;
        }

        /**
         * The group as the lists show it (task 12.12): without the members whose client is shown on another server. For the
         * texts, counts and member rows only; <b>never for a change of the server</b>, which works on the full group of a fresh
         * status. Null when the group is not in the status or every member is shown elsewhere.
         */
        public SnapcastGroup getVisibleGroup() {
            return visibleGroup;
        }

        /** The status of the server as the lists show it: the groups of {@link #getVisibleGroup}. Null before the first answer. */
        public SnapcastServerStatus getVisibleStatus() {
            return visibleStatus;
        }

        /** True while the control connection is up. False: the values are the last known ones. */
        public boolean isOnline() {
            return online;
        }

        /** The endpoint of the server ({@code host:port}) as text. */
        public String getEndpointText() {
            return serverKey.asString();
        }
    }

    /**
     * The state of a group by its receiver id.
     *
     * @return the state; null when the id is no well-formed group id, or its server is not listed (any more)
     */
    public GroupState stateOf(String receiverId) {
        SnapcastGroupDevice.Id id = SnapcastGroupDevice.parseId(receiverId);
        SnapcastDirectory.Entry serverEntry = id == null ? null : directory.find(id.getServerKey());
        if (serverEntry == null) {
            return null;
        }
        List<SnapcastDirectory.Entry> entries = directory.snapshot();
        synchronized (lock) {
            View view = views.get(id.getServerKey());
            SnapcastServerStatus status = view == null ? null : view.status;
            SnapcastGroup group = status == null ? null : findGroupOf(status, id.getGroupId());
            SnapcastMergedClients merged = mergedLocked(entries);
            return new GroupState(id.getServerKey(), id.getGroupId(), group, status, view != null && view.online,
                    group == null ? null : merged.visible(id.getServerKey(), group),
                    status == null ? null : merged.visible(id.getServerKey(), status));
        }
    }

    /**
     * What a state says about the group, for the renderer's output ({@link SnapcastRendererOutput}): null (no such server in
     * the list, or a malformed id) is {@code NOT_LISTED}.
     */
    public static SnapcastRendererOutput.GroupFacts factsOf(GroupState state) {
        if (state == null) {
            return SnapcastRendererOutput.GroupFacts.NOT_LISTED;
        }
        return SnapcastRendererOutput.GroupFacts.of(true, state.getStatus() != null, state.getGroup() != null, state.isOnline());
    }

    @Override
    public boolean isPending(String receiverId) {
        SnapcastGroupDevice.Id id = SnapcastGroupDevice.parseId(receiverId);
        if (id == null || directory.find(id.getServerKey()) == null) {
            return false;
        }
        synchronized (lock) {
            View view = views.get(id.getServerKey());
            return view == null || view.status == null; // answered: the group is there (found) or gone (not pending)
        }
    }

    /** The selection is kept by {@link SnapcastSelectedServers} (the hub); the receivers have nothing to remember. */
    @Override
    public void selectionChanged(Collection<String> receiverIds) {
        // nothing: see SnapcastHub
    }
}

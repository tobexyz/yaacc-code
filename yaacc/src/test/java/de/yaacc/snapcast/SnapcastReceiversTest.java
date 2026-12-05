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

import de.yaacc.snapcast.discovery.SnapcastEndpoints;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import de.yaacc.multiroom.engine.MonotonicClock;
import de.yaacc.snapcast.control.RetryScheduler;
import de.yaacc.snapcast.control.SnapcastClient;
import de.yaacc.snapcast.control.SnapcastGroup;
import de.yaacc.snapcast.control.SnapcastServerInfo;
import de.yaacc.snapcast.control.SnapcastServerStatus;
import de.yaacc.snapcast.control.SnapcastVolume;
import de.yaacc.snapcast.discovery.SnapcastDirectory;
import de.yaacc.multiroom.discovery.ServerEndpoint;
import de.yaacc.snapcast.discovery.ServerKey;

/**
 * The receiver side of the Snapcast servers: connections are opened lazily (only while a page is visible, or for
 * a retained or chosen server), closed after a grace period, the last known groups stay listed while a server is
 * offline, and a server or group that is gone disappears. Plain JVM with fake links, a manual clock and scheduler.
 */
public class SnapcastReceiversTest {

    private static final long GRACE = 30_000L;
    private static final SnapcastGroupDevice.Labels LABELS = new SnapcastGroupDevice.Labels("Snapcast group", "offline");

    private static final class FakeLink implements SnapcastServerLink {
        final ServerKey key;
        SnapcastServerStatus status;
        boolean online;
        boolean started;
        boolean closed;
        int retries;
        final List<Listener> listeners = new ArrayList<>();

        FakeLink(ServerKey key) {
            this.key = key;
        }

        @Override
        public ServerKey getKey() {
            return key;
        }

        @Override
        public SnapcastServerStatus getStatus() {
            return status;
        }

        @Override
        public boolean isOnline() {
            return online;
        }

        @Override
        public void addListener(Listener listener) {
            listeners.add(listener);
        }

        @Override
        public void removeListener(Listener listener) {
            listeners.remove(listener);
        }

        @Override
        public void start() {
            started = true;
        }

        @Override
        public void retry() {
            retries++;
        }

        /** Like {@code SnapcastSession.close()}: tells the listeners once that the link is offline, then drops them. */
        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            online = false;
            for (Listener listener : new ArrayList<>(listeners)) {
                listener.onLinkChanged(this);
            }
            listeners.clear();
        }

        void update(SnapcastServerStatus newStatus, boolean nowOnline) {
            status = newStatus;
            online = nowOnline;
            for (Listener listener : new ArrayList<>(listeners)) {
                listener.onLinkChanged(this);
            }
        }
    }

    private static final class ManualScheduler implements RetryScheduler {
        final List<Runnable> tasks = new ArrayList<>();
        final List<Long> delays = new ArrayList<>();

        @Override
        public void schedule(Runnable task, long delayMillis) {
            tasks.add(task);
            delays.add(delayMillis);
        }

        void runAll() {
            List<Runnable> snapshot = new ArrayList<>(tasks);
            tasks.clear();
            delays.clear();
            for (Runnable task : snapshot) {
                task.run();
            }
        }
    }

    private final AtomicLong now = new AtomicLong(1_000);
    private final MonotonicClock clock = now::get;
    private final ManualScheduler scheduler = new ManualScheduler();
    private final List<FakeLink> links = new ArrayList<>();
    private final AtomicInteger changes = new AtomicInteger();
    private SnapcastDirectory directory;
    private SnapcastReceivers receivers;

    @Before
    public void setUp() {
        directory = new SnapcastDirectory(clock, GRACE);
        receivers = new SnapcastReceivers(directory, endpoint -> {
            FakeLink link = new FakeLink(endpoint.toKey());
            links.add(link);
            return link;
        }, scheduler, () -> LABELS, GRACE, clock);
        receivers.addChangeListener(changes::incrementAndGet);
    }

    private static InetAddress ip(int a, int b, int c, int d) throws Exception {
        return InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
    }

    private void server(int last) throws Exception {
        directory.serviceFound("S" + last, ip(10, 0, 0, last), 1705);
    }

    private static ServerKey key(int last) {
        return SnapcastEndpoints.parse("10.0.0." + last).toKey();
    }

    private static SnapcastClient client(String id, String name) {
        return new SnapcastClient(id, name, "", true, new SnapcastVolume(50, false), 0);
    }

    private static SnapcastGroup group(String id, String name, String... clientNames) {
        List<SnapcastClient> clients = new ArrayList<>();
        for (String clientName : clientNames) {
            clients.add(client(id + "-" + clientName, clientName));
        }
        return new SnapcastGroup(id, name, false, "Default", clients);
    }

    private static SnapcastServerStatus status(SnapcastGroup... groups) {
        return new SnapcastServerStatus(new SnapcastServerInfo("", "", "", 0, 0), Arrays.asList(groups), Collections.emptyList());
    }

    private FakeLink linkOf(int last) {
        for (FakeLink link : links) {
            if (link.key.equals(key(last)) && !link.closed) {
                return link;
            }
        }
        return null;
    }

    // ---- clients that are offline do not appear (owner, 2026-12-01)

    private static SnapcastGroup groupWith(String id, SnapcastClient... clients) {
        return new SnapcastGroup(id, "", false, "Default", Arrays.asList(clients));
    }

    private static SnapcastClient offlineClient(String id, String name) {
        return new SnapcastClient(id, name, "", false, new SnapcastVolume(50, false), 0);
    }

    @Test
    public void aGroupWhoseClientsAreAllOfflineIsNotListed() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(groupWith("g1", offlineClient("c1", "Gone")), groupWith("g2", client("c2", "Here"))), true);

        List<SnapcastGroupDevice> groups = receivers.groups();

        assertEquals(1, groups.size());
        assertTrue(groups.get(0).getDetails().getFriendlyName().startsWith("Here (Snapcast)"));
    }

    @Test
    public void aGroupWithOneClientOnlineIsListedAndNamedByItsFirstMember() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(groupWith("g1", offlineClient("c1", "Gone"), client("c2", "Here"))), true);

        assertEquals(1, receivers.groups().size());
    }

    @Test
    public void aClientThatGoesOfflineKeepsItsGroupListedForAShortWhileThenTakesItOut() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(groupWith("g1", client("c1", "Kitchen"))), true);
        assertEquals(1, receivers.groups().size());

        // a client that drops and comes back (a reconnect) must not make the row blink
        linkOf(2).update(status(groupWith("g1", offlineClient("c1", "Kitchen"))), true);
        assertEquals("still listed right after it went offline", 1, receivers.groups().size());
        now.addAndGet(SnapcastReceivers.OFFLINE_CLIENT_GRACE_MILLIS - 1);
        assertEquals("and for the whole grace", 1, receivers.groups().size());
        now.addAndGet(2);
        assertTrue("then it goes", receivers.groups().isEmpty());

        linkOf(2).update(status(groupWith("g1", client("c1", "Kitchen"))), true);
        assertEquals("and comes back with the client", 1, receivers.groups().size());
    }

    @Test
    public void aClientThatCameBackInTimeStartsTheGraceAgainTheNextTimeItGoes() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(groupWith("g1", client("c1", "Kitchen"))), true);
        linkOf(2).update(status(groupWith("g1", offlineClient("c1", "Kitchen"))), true);
        now.addAndGet(SnapcastReceivers.OFFLINE_CLIENT_GRACE_MILLIS - 1_000);
        linkOf(2).update(status(groupWith("g1", client("c1", "Kitchen"))), true);
        now.addAndGet(5_000);
        linkOf(2).update(status(groupWith("g1", offlineClient("c1", "Kitchen"))), true);
        now.addAndGet(SnapcastReceivers.OFFLINE_CLIENT_GRACE_MILLIS - 1);

        assertEquals(1, receivers.groups().size());
    }

    @Test
    public void theListIsToldWhenTheGraceOfAnOfflineClientIsOver() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(groupWith("g1", client("c1", "Kitchen"))), true);
        receivers.groups(); // the list was built once while the client was there
        linkOf(2).update(status(groupWith("g1", offlineClient("c1", "Kitchen"))), true);
        receivers.groups();
        int before = changes.get();

        now.addAndGet(SnapcastReceivers.OFFLINE_CLIENT_GRACE_MILLIS + 1);
        scheduler.runAll(); // the expiry tick

        assertTrue("the lists are told to read again", changes.get() > before);
        assertTrue(receivers.groups().isEmpty());
    }

    @Test
    public void aGroupThatWasNeverSeenOnlineIsNotListedAtAll() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(groupWith("g1", offlineClient("c1", "Gone"))), true);

        assertTrue(receivers.groups().isEmpty());
    }

    private static SnapcastServerStatus yaaccStatus(SnapcastGroup... groups) {
        return new SnapcastServerStatus(new SnapcastServerInfo("phone", SnapcastServerInfo.YAACC_SERVER_NAME, "", 1, 1),
                Arrays.asList(groups), Collections.emptyList());
    }

    @Test
    public void theGroupOfAYaaccServerIsListedAsOfflineWithoutAnyClientOnline() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(yaaccStatus(groupWith("g1", offlineClient("c1", "Yaacc"), offlineClient("c2", "yaaccTst"))), true);

        List<SnapcastGroupDevice> groups = receivers.groups();

        assertEquals(1, groups.size());
        assertTrue(groups.get(0).isOffline());
        assertEquals("Yaacc (Snapcast, offline)@S2", groups.get(0).getDetails().getFriendlyName());
    }

    @Test
    public void aYaaccServerGroupIsOnlineAgainWhenAClientComes() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(yaaccStatus(groupWith("g1", offlineClient("c1", "Yaacc"))), true);
        assertTrue(receivers.groups().get(0).isOffline());

        linkOf(2).update(yaaccStatus(groupWith("g1", client("c1", "Yaacc"))), true);

        assertEquals(1, receivers.groups().size());
        assertFalse(receivers.groups().get(0).isOffline());
    }

    @Test
    public void theFoundGroupIsTheListedOneForAYaaccServerWithoutClients() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(yaaccStatus(groupWith("g1", offlineClient("c1", "Yaacc"))), true);

        SnapcastGroupDevice listed = receivers.groups().get(0);

        assertSame(listed, receivers.findGroup(listed.getIdentity().getUdn().getIdentifierString()));
    }

    @Test
    public void aYaaccServerWithoutAnyGroupIsListedAsOnePlaceholderCard() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(yaaccStatus(), true);

        List<SnapcastGroupDevice> groups = receivers.groups();

        assertEquals(1, groups.size());
        assertTrue(groups.get(0).isIdle());
        assertFalse("the server answers: not offline", groups.get(0).isOffline());
        assertEquals("Snapcast server@S2", groups.get(0).getDetails().getFriendlyName());
        assertEquals(0, groups.get(0).getClientCount());
    }

    @Test
    public void thePlaceholderCardIsFoundAndHasAState() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(yaaccStatus(), true);

        SnapcastGroupDevice listed = receivers.groups().get(0);
        String id = listed.getIdentity().getUdn().getIdentifierString();

        assertSame(listed, receivers.findGroup(id));
        assertNotNull(receivers.stateOf(id).getGroup());
        assertTrue(receivers.stateOf(id).isOnline());
    }

    @Test
    public void thePlaceholderCardGivesWayToTheGroupOfTheFirstClient() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(yaaccStatus(), true);
        assertTrue(receivers.groups().get(0).isIdle());

        linkOf(2).update(yaaccStatus(groupWith("g1", client("c1", "Kitchen"))), true);

        assertEquals(1, receivers.groups().size());
        assertFalse(receivers.groups().get(0).isIdle());
        assertEquals("Kitchen (Snapcast)@S2", receivers.groups().get(0).getDetails().getFriendlyName());
    }

    @Test
    public void aYaaccServerWhoseOnlyClientIsShownOnAnotherServerIsListedAsPlaceholderCard() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        linkOf(2).update(yaaccStatus(groupWith("g1", offlineClient("c1", "Yaacc"))), true);
        linkOf(3).update(status(groupWith("g2", client("c1", "Yaacc"))), true);

        List<SnapcastGroupDevice> groups = receivers.groups();

        assertEquals(2, groups.size());
        int idle = 0;
        for (SnapcastGroupDevice group : groups) {
            if (group.isIdle()) {
                idle++;
                assertTrue(group.getServerKey().equals(key(2)));
            }
        }
        assertEquals("one placeholder, for the YAACC server", 1, idle);
    }

    @Test
    public void aServerOfAnotherKindWithoutAnyGroupHasNoCard() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(), true);

        assertTrue(receivers.groups().isEmpty());
    }

    @Test
    public void aGroupOfAnotherServerStaysHiddenWithoutAClientOnlineNextToAYaaccServer() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        linkOf(2).update(yaaccStatus(groupWith("g1", offlineClient("c1", "Yaacc"))), true);
        linkOf(3).update(status(groupWith("g2", offlineClient("c2", "Gone"))), true);

        assertEquals(1, receivers.groups().size());
        assertTrue(receivers.groups().get(0).getDetails().getFriendlyName().endsWith("@S2"));
    }

    @Test
    public void theDescriptionSaysWhyAGroupIsListedOrNot() throws Exception {
        server(2);
        assertTrue(receivers.describe(key(2)).get(0).contains("no status yet"));
        receivers.pageStarted();
        linkOf(2).update(status(groupWith("g1", client("c1", "Kitchen")), groupWith("g2", offlineClient("c2", "Gone"))), true);

        List<String> lines = receivers.describe(key(2));

        assertTrue(lines.toString(), lines.get(0).contains("2 group(s)"));
        assertTrue(lines.toString(), lines.get(1).contains("Kitchen online") && lines.get(1).endsWith("listed"));
        assertTrue(lines.toString(), lines.get(2).contains("Gone offline") && lines.get(2).contains("not listed, no client was seen online"));
    }

    @Test
    public void theNameTellsTheServerSoTheSameClientOnTwoServersCanBeTold() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        linkOf(2).update(status(group("g1", "", "Kitchen")), true);
        linkOf(3).update(status(group("g1", "", "Kitchen")), true);

        List<String> names = new ArrayList<>();
        for (SnapcastGroupDevice device : receivers.groups()) {
            names.add(device.getDetails().getFriendlyName());
        }

        assertEquals(Arrays.asList("Kitchen (Snapcast)@S2", "Kitchen (Snapcast)@S3"), names);
    }

    // ---- lazy connections

    @Test
    public void nothingIsOpenedBeforeAPageIsVisible() throws Exception {
        server(2);
        server(3);

        assertTrue(links.isEmpty());
        assertTrue(receivers.groups().isEmpty());
    }

    @Test
    public void aVisiblePageOpensALinkToEveryListedServer() throws Exception {
        server(2);
        server(3);

        receivers.pageStarted();

        assertEquals(2, links.size());
        assertTrue(links.get(0).started);
        assertTrue(links.get(1).started);
    }

    @Test
    public void aServerThatAppearsWhileThePageIsVisibleGetsALink() throws Exception {
        receivers.pageStarted();
        server(2);

        assertEquals(1, links.size());
        assertTrue(links.get(0).started);
    }

    @Test
    public void aServerThatAppearsWhileNoPageIsVisibleGetsNoLink() throws Exception {
        server(2);
        assertTrue(links.isEmpty());
    }

    @Test
    public void aLinkIsOpenedOncePerServer() throws Exception {
        server(2);
        receivers.pageStarted();
        receivers.pageStarted();
        server(2);

        assertEquals(1, links.size());
    }

    @Test
    public void aSecondVisibleAnnouncementOfAnOfflineServerRetriesIt() throws Exception {
        server(2);
        receivers.pageStarted();
        receivers.pageStopped();
        receivers.pageStarted();

        assertEquals("the same link, asked to connect now", 1, links.size());
        assertEquals(1, links.get(0).retries);
    }

    @Test
    public void thePageComingBackInTheGraceKeepsTheLinks() throws Exception {
        server(2);
        receivers.pageStarted();
        receivers.pageStopped();
        receivers.pageStarted();
        scheduler.runAll();

        assertFalse(links.get(0).closed);
    }

    @Test
    public void afterTheGraceTheLinksAreClosed() throws Exception {
        server(2);
        receivers.pageStarted();
        scheduler.runAll(); // the expiry tick of the visible page
        receivers.pageStopped();
        long closeDelay = scheduler.delays.get(scheduler.delays.size() - 1);
        assertEquals(GRACE, closeDelay);

        scheduler.runAll();

        assertTrue(links.get(0).closed);
    }

    @Test
    public void twoPagesNeedTwoStops() throws Exception {
        server(2);
        receivers.pageStarted();
        receivers.pageStarted();
        receivers.pageStopped();
        scheduler.runAll();

        assertFalse(links.get(0).closed);

        receivers.pageStopped();
        scheduler.runAll();

        assertTrue(links.get(0).closed);
    }

    @Test
    public void aStopWithoutAStartDoesNothing() throws Exception {
        server(2);
        receivers.pageStopped();
        receivers.pageStarted();
        scheduler.runAll();

        assertFalse(links.get(0).closed);
    }

    @Test
    public void aRetainedServerStaysOpenWithoutAPage() throws Exception {
        server(2);
        server(3);
        receivers.retain(key(2));
        assertEquals(1, links.size());

        receivers.pageStarted();
        receivers.pageStopped();
        scheduler.runAll();

        assertFalse("retained", linkOf(2) == null);
        assertNull("not retained: closed", linkOf(3));

        receivers.release(key(2));
        scheduler.runAll();
        assertNull(linkOf(2));
    }

    @Test
    public void retainingAServerThatIsNotListedOpensNothing() throws Exception {
        receivers.retain(key(9));
        assertTrue(links.isEmpty());
    }

    // ---- wake

    @Test
    public void wakeOpensOnlyTheListedServersOfTheChosenGroups() throws Exception {
        server(2);
        server(3);
        String chosen = SnapcastGroupDevice.idOf(key(2), "g1");
        String chosenButNotListed = SnapcastGroupDevice.idOf(key(9), "g1");

        receivers.wake(Arrays.asList(chosen, chosenButNotListed, "LOCAL_UID", "snapcast:garbage", "uuid:abc", null));

        assertEquals(1, links.size());
        assertEquals(key(2), links.get(0).key);
        assertTrue(links.get(0).started);
    }

    @Test
    public void aWokenServerIsClosedAgainAfterTheGrace() throws Exception {
        server(2);
        receivers.wake(Collections.singletonList(SnapcastGroupDevice.idOf(key(2), "g1")));

        scheduler.runAll();

        assertTrue(links.get(0).closed);
    }

    @Test
    public void wakingWithNoSnapcastIdsDoesNothing() throws Exception {
        server(2);
        receivers.wake(Collections.singletonList("LOCAL_UID"));
        receivers.wake(Collections.<String>emptyList());
        receivers.wake(null);

        assertTrue(links.isEmpty());
        assertTrue(scheduler.tasks.isEmpty());
    }

    @Test
    public void wakeServerOpensOnlyThatListedServerAndNothingForAnotherOne() throws Exception {
        server(2);
        server(3);

        receivers.wakeServer(key(2));
        receivers.wakeServer(key(9));
        receivers.wakeServer(null);

        assertEquals(1, links.size());
        assertEquals(key(2), links.get(0).key);
        assertTrue(links.get(0).started);
    }

    @Test
    public void aServerWokenForTheSettingsIsClosedAgainAfterTheGrace() throws Exception {
        server(2);
        receivers.wakeServer(key(2));

        scheduler.runAll();

        assertTrue(links.get(0).closed);
    }

    @Test
    public void theGroupsOfOneServerAreNullUntilItsStatusIsThereThenOnlyItsOwn() throws Exception {
        server(2);
        server(3);
        receivers.wakeServer(key(2));
        receivers.wakeServer(key(3));
        assertNull("no status yet", receivers.groupsOf(key(2)));

        linkOf(2).update(status(group("g-b", "bedroom", "x"), group("g-a", "Attic", "y")), true);
        linkOf(3).update(status(group("g-c", "Cellar", "z")), true);
        List<SnapcastGroupDevice> groups = receivers.groupsOf(key(2));

        assertEquals(2, groups.size());
        assertEquals("Attic (Snapcast)@S2", groups.get(0).getDetails().getFriendlyName());
        assertEquals("g-a", groups.get(0).getGroupId());
        assertEquals("bedroom (Snapcast)@S2", groups.get(1).getDetails().getFriendlyName());
        assertEquals(1, receivers.groupsOf(key(3)).size());
    }

    @Test
    public void aServerWithoutGroupsAnswersWithAnEmptyListNotNull() throws Exception {
        server(2);
        receivers.wakeServer(key(2));
        linkOf(2).update(status(), true);

        assertEquals(0, receivers.groupsOf(key(2)).size());
    }

    @Test
    public void theGroupsOfAServerThatIsNotListedAreNull() throws Exception {
        server(2);

        assertNull(receivers.groupsOf(key(9)));
        assertNull(receivers.groupsOf(null));
    }

    // ---- the groups

    @Test
    public void groupsComeFromTheStatusOfTheLinksSortedByName() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-b", "bedroom", "x"), group("g-a", "Attic", "y")), true);
        linkOf(3).update(status(group("g-c", "Cellar", "z")), true);

        List<SnapcastGroupDevice> groups = receivers.groups();

        assertEquals(3, groups.size());
        assertEquals("Attic (Snapcast)@S2", groups.get(0).getDetails().getFriendlyName());
        assertEquals("bedroom (Snapcast)@S2", groups.get(1).getDetails().getFriendlyName());
        assertEquals("Cellar (Snapcast)@S3", groups.get(2).getDetails().getFriendlyName());
    }

    @Test
    public void aGroupIsFoundByItsIdAndOnlyByIt() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);

        SnapcastGroupDevice found = receivers.findGroup(SnapcastGroupDevice.idOf(key(2), "g-a"));

        assertNotNull(found);
        assertEquals("Attic (Snapcast)@S2", found.getDetails().getFriendlyName());
        assertNull(receivers.findGroup(SnapcastGroupDevice.idOf(key(2), "g-zzz")));
        assertNull(receivers.findGroup(SnapcastGroupDevice.idOf(key(9), "g-a")));
        assertNull(receivers.findGroup("snapcast:garbage"));
        assertNull(receivers.findGroup("LOCAL_UID"));
        assertNull(receivers.findGroup(null));
    }

    @Test
    public void aGroupThatVanishesFromTheStatusDisappears() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y"), group("g-b", "Bath", "z")), true);
        assertEquals(2, receivers.groups().size());

        linkOf(2).update(status(group("g-b", "Bath", "z")), true);

        assertEquals(1, receivers.groups().size());
        assertNull(receivers.findGroup(SnapcastGroupDevice.idOf(key(2), "g-a")));
    }

    @Test
    public void anOfflineServersLastGroupsStayListedAndAreMarked() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        assertFalse(receivers.groups().get(0).isOffline());

        linkOf(2).update(linkOf(2).status, false);

        assertEquals(1, receivers.groups().size());
        assertTrue(receivers.groups().get(0).isOffline());
        assertEquals("Attic (Snapcast, offline)@S2", receivers.groups().get(0).getDetails().getFriendlyName());
    }

    @Test
    public void afterTheLinkIsClosedTheLastGroupsStayListedAsOffline() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        receivers.pageStopped();
        scheduler.runAll();
        assertTrue(links.get(0).closed);

        assertEquals(1, receivers.groups().size());
        assertTrue(receivers.groups().get(0).isOffline());
        assertNotNull("a stored selection still finds it", receivers.findGroup(SnapcastGroupDevice.idOf(key(2), "g-a")));
    }

    @Test
    public void aServerThatLeavesTheDirectoryTakesItsGroupsAndItsLinkWithIt() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        directory.serviceLost("S2");
        assertEquals("still listed during the grace", 1, receivers.groups().size());

        now.addAndGet(GRACE);

        assertTrue(receivers.groups().isEmpty());
        assertNull(receivers.findGroup(SnapcastGroupDevice.idOf(key(2), "g-a")));
        assertTrue(links.get(0).closed);
    }

    @Test
    public void aManualServerKeepsItsGroupsAndLink() throws Exception {
        directory.setManualServers(Collections.singletonList(SnapcastEndpoints.parse("10.0.0.2")));
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);

        now.addAndGet(GRACE * 10);

        assertEquals(1, receivers.groups().size());
        assertFalse(links.get(0).closed);
    }

    @Test
    public void groupsWithAnUnsafeIdAreLeftOut() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g:evil", "Evil", "y"), group("g-ok", "Good", "z")), true);

        assertEquals(1, receivers.groups().size());
        assertEquals("Good (Snapcast)@S2", receivers.groups().get(0).getDetails().getFriendlyName());
    }

    @Test
    public void atMost64GroupsAreListed() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        List<SnapcastGroup> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(group("a" + i, "A" + i, "x"));
        }
        List<SnapcastGroup> more = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            more.add(group("b" + i, "B" + i, "x"));
        }
        linkOf(2).update(status(many.toArray(new SnapcastGroup[0])), true);
        linkOf(3).update(status(more.toArray(new SnapcastGroup[0])), true);

        assertEquals(SnapcastReceivers.MAX_GROUPS, receivers.groups().size());
    }

    @Test
    public void aLinkWithoutAStatusYetListsNothing() throws Exception {
        server(2);
        receivers.pageStarted();

        assertTrue(receivers.groups().isEmpty());
    }

    // ---- change notifications

    @Test
    public void listenersAreToldWhenALinkOrTheServerListChanges() throws Exception {
        server(2);
        receivers.pageStarted();
        int before = changes.get();

        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        assertTrue(changes.get() > before);

        int afterLink = changes.get();
        server(3);
        assertTrue(changes.get() > afterLink);
    }

    @Test
    public void aRemovedListenerIsNotToldAgain() throws Exception {
        AtomicInteger count = new AtomicInteger();
        SnapcastReceivers.ChangeListener listener = count::incrementAndGet;
        receivers.addChangeListener(listener);
        server(2);
        int seen = count.get();
        assertTrue(seen > 0);

        receivers.removeChangeListener(listener);
        server(3);

        assertEquals(seen, count.get());
    }

    @Test
    public void aLinkThatCouldNotBeOpenedLeavesTheServerListedWithoutGroups() throws Exception {
        SnapcastReceivers failing = new SnapcastReceivers(directory, endpoint -> {
            throw new IllegalStateException("no network");
        }, scheduler, () -> LABELS, GRACE);
        server(2);

        failing.pageStarted();

        assertTrue(failing.groups().isEmpty());
    }

    @Test
    public void closeEverythingReleasesAllLinks() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();

        receivers.shutdown();

        for (FakeLink link : links) {
            assertTrue(link.closed);
        }
        assertTrue(receivers.groups().isEmpty());
    }

    // ---- a stored selection before the first status (a cold start)

    @Test
    public void aGroupOfAListedServerWithoutAStatusIsPending() throws Exception {
        directory.setManualServers(Collections.singletonList(SnapcastEndpoints.parse("10.0.0.2")));

        assertTrue(receivers.isPending(SnapcastGroupDevice.idOf(key(2), "g-a")));
        assertNull("it is not a device yet", receivers.findGroup(SnapcastGroupDevice.idOf(key(2), "g-a")));
        assertTrue(receivers.groups().isEmpty());
    }

    @Test
    public void aGroupIsNotPendingOnceTheStatusIsThere() throws Exception {
        server(2);
        receivers.pageStarted();
        String present = SnapcastGroupDevice.idOf(key(2), "g-a");
        String absent = SnapcastGroupDevice.idOf(key(2), "g-zzz");
        assertTrue(receivers.isPending(present));

        linkOf(2).update(status(group("g-a", "Attic", "y")), true);

        assertFalse("found: it is a device now", receivers.isPending(present));
        assertNotNull(receivers.findGroup(present));
        assertEquals(1, receivers.groups().size());
        assertFalse("the server answered and does not have it: gone", receivers.isPending(absent));
    }

    @Test
    public void aGroupOfAServerThatIsNotListedIsNotPending() throws Exception {
        server(2);

        assertFalse(receivers.isPending(SnapcastGroupDevice.idOf(key(9), "g-a")));
    }

    @Test
    public void aGroupIsNotPendingAnyMoreWhenItsServerLeaves() throws Exception {
        server(2);
        String id = SnapcastGroupDevice.idOf(key(2), "g-a");
        assertTrue(receivers.isPending(id));

        directory.serviceLost("S2");
        assertTrue("still listed during the grace", receivers.isPending(id));
        now.addAndGet(GRACE);

        assertFalse(receivers.isPending(id));
    }

    @Test
    public void somethingThatIsNotAGroupIdIsNeverPending() throws Exception {
        server(2);

        assertFalse(receivers.isPending(null));
        assertFalse(receivers.isPending("LOCAL_UID"));
        assertFalse(receivers.isPending("uuid:abc"));
        assertFalse(receivers.isPending("snapcast:garbage"));
        assertFalse(receivers.isPending("snapcast:10.0.0.2:1705:bad id"));
    }

    @Test
    public void noSourceHasAPendingGroup() {
        assertFalse(SnapcastGroupSource.NONE.isPending("snapcast:10.0.0.2:1705:g-a"));
    }

    @Test
    public void aRememberedServerIsConnectedWhenAPageStarts() throws Exception {
        directory.setRememberedServers(Collections.singletonList(SnapcastEndpoints.parse("10.0.0.2")));
        String id = SnapcastGroupDevice.idOf(key(2), "g-a");
        assertTrue(receivers.isPending(id));
        assertTrue("nothing is connected before a page or a wake", links.isEmpty());

        receivers.pageStarted();

        assertEquals(1, links.size());
        assertTrue(links.get(0).started);
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        assertNotNull(receivers.findGroup(id));
    }

    @Test
    public void wakingTheChosenGroupConnectsARememberedServerWithoutAPage() throws Exception {
        directory.setRememberedServers(Collections.singletonList(SnapcastEndpoints.parse("10.0.0.2")));

        receivers.wake(Collections.singletonList(SnapcastGroupDevice.idOf(key(2), "g-a")));

        assertEquals(1, links.size());
        assertTrue(links.get(0).started);
    }

    // ---- one device per group while nothing changed

    @Test
    public void repeatedSnapshotsGiveTheSameInstances() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y"), group("g-b", "Bath", "z")), true);

        List<SnapcastGroupDevice> first = receivers.groups();
        List<SnapcastGroupDevice> second = receivers.groups();

        assertEquals(2, first.size());
        assertSame(first.get(0), second.get(0));
        assertSame(first.get(1), second.get(1));
        assertSame("the UDN object is the same, DeviceDiffCallback compares it with ==",
                first.get(0).getIdentity().getUdn(), second.get(0).getIdentity().getUdn());
    }

    @Test
    public void aGroupFoundByIdIsTheInstanceOfTheList() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);

        assertSame(receivers.groups().get(0), receivers.findGroup(SnapcastGroupDevice.idOf(key(2), "g-a")));
    }

    @Test
    public void aStatusThatChangesNothingVisibleKeepsTheInstances() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        SnapcastGroupDevice before = receivers.groups().get(0);

        linkOf(2).update(status(group("g-a", "Attic", "y")), true); // a new status object, the same group

        assertSame(before, receivers.groups().get(0));
    }

    @Test
    public void aChangeGivesANewInstanceForThatGroupOnly() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y"), group("g-b", "Bath", "z")), true);
        SnapcastGroupDevice attic = receivers.groups().get(0);
        SnapcastGroupDevice bath = receivers.groups().get(1);

        linkOf(2).update(status(group("g-a", "Attic", "y", "y2"), group("g-b", "Bath", "z")), true);

        List<SnapcastGroupDevice> after = receivers.groups();
        assertNotSame("a member was added", attic, after.get(0));
        assertEquals(2, after.get(0).getClientCount());
        assertSame("the other group is untouched", bath, after.get(1));
    }

    @Test
    public void aNewNameAGoingOfflineAndANewStreamEachGiveANewInstance() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        SnapcastGroupDevice first = receivers.groups().get(0);

        linkOf(2).update(status(group("g-a", "Loft", "y")), true);
        SnapcastGroupDevice renamed = receivers.groups().get(0);
        assertNotSame(first, renamed);
        assertEquals("Loft (Snapcast)@S2", renamed.getDetails().getFriendlyName());

        linkOf(2).update(linkOf(2).status, false);
        SnapcastGroupDevice offline = receivers.groups().get(0);
        assertNotSame(renamed, offline);
        assertTrue(offline.isOffline());

        linkOf(2).update(status(new SnapcastGroup("g-a", "Loft", false, "Other stream", Collections.singletonList(client("c", "y")))), true);
        SnapcastGroupDevice otherStream = receivers.groups().get(0);
        assertNotSame(offline, otherStream);
        assertEquals("Other stream", otherStream.getStreamId());
    }

    @Test
    public void anOfflineGroupKeepsItsInstance() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        linkOf(2).update(linkOf(2).status, false);
        SnapcastGroupDevice offline = receivers.groups().get(0);

        assertSame(offline, receivers.groups().get(0));
    }

    @Test
    public void aVanishedGroupIsForgottenAndComesBackAsANewInstance() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y"), group("g-b", "Bath", "z")), true);
        SnapcastGroupDevice attic = receivers.groups().get(0);
        linkOf(2).update(status(group("g-b", "Bath", "z")), true);
        assertEquals(1, receivers.groups().size());

        linkOf(2).update(status(group("g-a", "Attic", "y"), group("g-b", "Bath", "z")), true);

        assertNotSame("the old snapshot was evicted", attic, receivers.groups().get(0));
    }

    @Test
    public void aLanguageChangeGivesNewInstances() throws Exception {
        final String[] offline = {"offline"};
        SnapcastReceivers localized = new SnapcastReceivers(directory, endpoint -> {
            FakeLink link = new FakeLink(endpoint.toKey());
            links.add(link);
            return link;
        }, scheduler, () -> new SnapcastGroupDevice.Labels("Snapcast group", offline[0]), GRACE);
        server(2);
        localized.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        linkOf(2).update(linkOf(2).status, false);
        SnapcastGroupDevice english = localized.groups().get(0);

        offline[0] = "abgeschaltet";

        SnapcastGroupDevice german = localized.groups().get(0);
        assertNotSame(english, german);
        assertEquals("Attic (Snapcast, abgeschaltet)@S2", german.getDetails().getFriendlyName());
    }

    @Test
    public void shutdownForgetsTheInstances() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        assertEquals(1, receivers.groups().size());

        receivers.shutdown();

        assertTrue(receivers.groups().isEmpty());
    }

    @Test
    public void theFirst64GroupsInServerOrderAreListed() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        List<SnapcastGroup> many = new ArrayList<>();
        List<SnapcastGroup> more = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(group("a" + i, "A" + i, "x"));
            more.add(group("b" + i, "B" + i, "x"));
        }
        linkOf(2).update(status(many.toArray(new SnapcastGroup[0])), true);
        linkOf(3).update(status(more.toArray(new SnapcastGroup[0])), true);

        List<SnapcastGroupDevice> listed = receivers.groups();

        assertEquals(SnapcastReceivers.MAX_GROUPS, listed.size());
        int fromFirstServer = 0;
        for (SnapcastGroupDevice device : listed) {
            if (device.getServerKey().equals(key(2))) {
                fromFirstServer++;
            }
        }
        assertEquals("all 40 of the first server, then 24 of the second", 40, fromFirstServer);
    }

    // ---- the list of servers is read under the lock (no stale snapshot)

    @Test
    public void aServerThatLeavesWhileThePageStartsGetsNoLink() throws Exception {
        // X is typed in; Y was lost and its grace is over, so reading the list sweeps Y and tells the listeners
        directory.setManualServers(Collections.singletonList(SnapcastEndpoints.parse("10.0.0.2")));
        server(3);
        directory.serviceLost("S3");
        now.addAndGet(GRACE);
        final boolean[] removed = {false};
        // runs first (before the receivers' own listener) on the thread that sweeps: X is taken off the manual list
        // right after the sweep has built its answer - the answer is out of date when pageStarted gets it
        directory.addListener(() -> {
            if (!removed[0]) {
                removed[0] = true;
                directory.setManualServers(Collections.<ServerEndpoint>emptyList());
            }
        });

        receivers.pageStarted();

        assertTrue("the server is not listed any more: no link to it", links.isEmpty());
    }

    @Test
    public void aServerThatLeavesWhileItIsRetainedGetsNoLink() throws Exception {
        directory.setManualServers(Collections.singletonList(SnapcastEndpoints.parse("10.0.0.2")));
        server(3);
        directory.serviceLost("S3");
        now.addAndGet(GRACE);
        final boolean[] removed = {false};
        directory.addListener(() -> {
            if (!removed[0]) {
                removed[0] = true;
                directory.setManualServers(Collections.<ServerEndpoint>emptyList());
            }
        });

        receivers.retain(key(2));

        assertTrue(links.isEmpty());
    }

    @Test
    public void aServerThatLeavesWhileItsGroupIsWokenGetsNoLink() throws Exception {
        directory.setManualServers(Collections.singletonList(SnapcastEndpoints.parse("10.0.0.2")));
        server(3);
        directory.serviceLost("S3");
        now.addAndGet(GRACE);
        final boolean[] removed = {false};
        directory.addListener(() -> {
            if (!removed[0]) {
                removed[0] = true;
                directory.setManualServers(Collections.<ServerEndpoint>emptyList());
            }
        });

        receivers.wake(Collections.singletonList(SnapcastGroupDevice.idOf(key(2), "g-a")));

        assertTrue(links.isEmpty());
    }

    // ---- the state of one group for the rows and the sheet

    @Test
    public void theStateOfAGroupHasTheGroupTheStatusAndTheEndpoint() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);

        SnapcastReceivers.GroupState state = receivers.stateOf(SnapcastGroupDevice.idOf(key(2), "g-a"));

        assertNotNull(state);
        assertEquals("g-a", state.getGroup().getId());
        assertEquals(1, state.getStatus().getGroups().size());
        assertTrue(state.isOnline());
        assertEquals("10.0.0.2:1705", state.getEndpointText());
        assertEquals(key(2), state.getServerKey());
        assertEquals("g-a", state.getGroupId());
    }

    @Test
    public void anUnreachableServersGroupIsNotRemovedAtOnceItIsMarkedOffline() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);

        linkOf(2).update(linkOf(2).status, false);
        now.addAndGet(5 * GRACE); // the server is still listed (a manual or remembered server, or just seen)
        SnapcastReceivers.GroupState state = receivers.stateOf(SnapcastGroupDevice.idOf(key(2), "g-a"));

        assertFalse(state.isOnline());
        assertNotNull("the last known group is still there", state.getGroup());
        assertEquals(1, receivers.groups().size());
    }

    @Test
    public void theStateOfAGroupThatTheServerNoLongerReportsHasNoGroup() throws Exception {
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        linkOf(2).update(status(group("g-b", "Cellar", "z")), true);

        SnapcastReceivers.GroupState state = receivers.stateOf(SnapcastGroupDevice.idOf(key(2), "g-a"));

        assertNotNull(state);
        assertNull(state.getGroup());
        assertNotNull(state.getStatus());
    }

    @Test
    public void theStateOfAGroupOfAServerThatHasNotAnsweredYetHasNoStatus() throws Exception {
        server(2);
        receivers.pageStarted();

        SnapcastReceivers.GroupState state = receivers.stateOf(SnapcastGroupDevice.idOf(key(2), "g-a"));

        assertNotNull(state);
        assertNull(state.getGroup());
        assertNull(state.getStatus());
    }

    @Test
    public void thereIsNoStateForAnIdThatIsMalformedOrOfAServerThatIsNotListed() throws Exception {
        server(2);
        receivers.pageStarted();

        assertNull(receivers.stateOf(null));
        assertNull(receivers.stateOf("not-a-snapcast-id"));
        assertNull(receivers.stateOf("snapcast:10.0.0.2:1705:bad id"));
        assertNull(receivers.stateOf(SnapcastGroupDevice.idOf(key(9), "g-a")));
    }

    @Test
    public void theFactsOfAGroupFollowTheStateOfItsServer() throws Exception {
        server(2);
        String id = SnapcastGroupDevice.idOf(key(2), "g-a");
        assertEquals("not a listed server", SnapcastRendererOutput.GroupFacts.NOT_LISTED,
                SnapcastReceivers.factsOf(receivers.stateOf(SnapcastGroupDevice.idOf(key(9), "g-a"))));
        assertEquals(SnapcastRendererOutput.GroupFacts.NOT_LISTED, SnapcastReceivers.factsOf(receivers.stateOf("garbage")));
        assertEquals("listed, no answer yet", SnapcastRendererOutput.GroupFacts.PENDING, SnapcastReceivers.factsOf(receivers.stateOf(id)));

        receivers.pageStarted();
        linkOf(2).update(status(group("g-a", "Attic", "y")), true);
        assertEquals(SnapcastRendererOutput.GroupFacts.READY, SnapcastReceivers.factsOf(receivers.stateOf(id)));

        linkOf(2).update(linkOf(2).status, false);
        assertEquals("the last status only", SnapcastRendererOutput.GroupFacts.OFFLINE, SnapcastReceivers.factsOf(receivers.stateOf(id)));

        linkOf(2).update(status(group("g-b", "Cellar", "z")), true);
        assertEquals("answered without the group", SnapcastRendererOutput.GroupFacts.GONE, SnapcastReceivers.factsOf(receivers.stateOf(id)));
    }

    // ---- a server that leaves while a link is retained or woken (security review W1, S46)

    @Test
    public void aServerThatLeavesTheDirectoryHasItsRetainedLinkClosedAndForgotten() throws Exception {
        server(2);
        receivers.retain(key(2));
        FakeLink link = linkOf(2);

        directory.discoveryStopped(); // the server was only discovered: it leaves at once

        assertTrue("the link is closed although it was retained: the owner is told through it", link.closed);
        assertNull(receivers.getLink(key(2)));
    }

    @Test
    public void theClosedLinkOfARemovedServerTellsItsListenersItIsOffline() throws Exception {
        server(2);
        receivers.retain(key(2));
        FakeLink link = linkOf(2);
        final List<Boolean> seen = new ArrayList<>();
        link.addListener(l -> seen.add(l.isOnline()));
        link.online = true;

        directory.discoveryStopped();

        assertEquals(1, seen.size());
        assertFalse(seen.get(0));
    }

    @Test
    public void aServerThatIsAddedAgainAfterItsRemovalDoesNotKeepTheOldRetainOrWake() throws Exception {
        server(2);
        receivers.retain(key(2));
        receivers.wake(Collections.singletonList(SnapcastGroupDevice.idOf(key(2), "g-a")));
        assertEquals(1, links.size());
        directory.discoveryStopped();
        assertTrue(links.get(0).closed);

        server(2); // found again before any grace has run, no page is visible

        assertEquals("no link without a page, a player or a woken group", 1, links.size());
    }

    @Test
    public void releasingAKeyThatWasForgottenDoesNothing() throws Exception {
        server(2);
        receivers.retain(key(2));
        directory.discoveryStopped();
        int scheduled = scheduler.tasks.size();

        receivers.release(key(2));

        assertEquals(scheduled, scheduler.tasks.size());
    }

    @Test
    public void aLinkThatIsClosedByTheIdleCloseTellsItsOtherListenersExactlyOnce() throws Exception {
        server(2);
        receivers.pageStarted();
        FakeLink link = linkOf(2);
        final int[] told = {0};
        link.addListener(l -> told[0]++);
        receivers.pageStopped();

        scheduler.runAll();

        assertTrue(link.closed);
        assertEquals("the one listener of the test, once; the receivers took theirs off before the close", 1, told[0]);
    }

    // ---- task 12.12: a client known to several servers is listed once (a view; the servers keep everything)

    private static SnapcastClient seen(String id, String name, boolean connected, long lastSeenMicros) {
        return new SnapcastClient(id, name, "", connected, new SnapcastVolume(50, false), 0, lastSeenMicros);
    }

    private static SnapcastGroup groupOf(String id, String name, SnapcastClient... clients) {
        return new SnapcastGroup(id, name, false, "Default", Arrays.asList(clients));
    }

    /** x is connected on server 2 and an offline leftover on server 3 (which has another client y in the same group). */
    private void phoneOnTwoServers() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        linkOf(2).update(status(groupOf("g1", "Living", seen("x", "Phone", true, 100), seen("a", "Kitchen", true, 100))), true);
        linkOf(3).update(status(groupOf("g2", "Other", seen("x", "Phone", false, 900), seen("y", "Desk", true, 100))), true);
    }

    @Test
    public void theListShowsAClientOnTheServerWhereItIsConnectedAndCountsOnlyTheShownMembers() throws Exception {
        phoneOnTwoServers();

        List<SnapcastGroupDevice> groups = receivers.groups();

        assertEquals(2, groups.size());
        for (SnapcastGroupDevice device : groups) {
            if (device.getGroupId().equals("g1")) {
                assertEquals("x is shown here: x and a", 2, device.getClientCount());
            } else {
                assertEquals("x is shown on the other server: only y is left here", 1, device.getClientCount());
            }
        }
    }

    @Test
    public void aGroupWhoseMembersAreAllShownElsewhereHasNoCardButStillExistsOnItsServer() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        linkOf(2).update(status(groupOf("g1", "Living", seen("x", "Phone", true, 100))), true);
        linkOf(3).update(status(groupOf("g2", "Ghost group", seen("x", "Phone", false, 900))), true);
        String hidden = SnapcastGroupDevice.idOf(key(3), "g2");

        List<SnapcastGroupDevice> groups = receivers.groups();

        assertEquals(1, groups.size());
        assertEquals("g1", groups.get(0).getGroupId());
        assertNotNull("a stored selection or output of it still resolves", receivers.findGroup(hidden));
        SnapcastReceivers.GroupState state = receivers.stateOf(hidden);
        assertNotNull(state.getGroup());
        assertNull("the lists have nothing to show of it", state.getVisibleGroup());
        assertEquals("the server's own group is untouched", 1, state.getGroup().getClients().size());
        assertTrue(state.getVisibleStatus().getGroups().isEmpty());
        assertNotNull("the status itself is still there", state.getStatus());
    }

    @Test
    public void theStateGivesTheListsTheShownMembersAndTheControlsTheFullGroup() throws Exception {
        phoneOnTwoServers();

        SnapcastReceivers.GroupState state = receivers.stateOf(SnapcastGroupDevice.idOf(key(3), "g2"));

        assertEquals(2, state.getGroup().getClients().size());
        assertNotNull(state.getGroup().findClient("x"));
        assertEquals(1, state.getVisibleGroup().getClients().size());
        assertNull(state.getVisibleGroup().findClient("x"));
        assertEquals(1, state.getVisibleStatus().getGroups().get(0).getClients().size());
        assertEquals("the status the control code uses is the full one", 2,
                state.getStatus().getGroups().get(0).getClients().size());
    }

    @Test
    public void theSingleServerListIsUnchangedAndKeepsItsObjects() throws Exception {
        server(2);
        receivers.pageStarted();
        SnapcastGroup group = groupOf("g1", "Living", seen("x", "Phone", false, 1), seen("a", "Kitchen", true, 1));
        linkOf(2).update(status(group), true);

        SnapcastReceivers.GroupState state = receivers.stateOf(SnapcastGroupDevice.idOf(key(2), "g1"));

        assertSame(state.getGroup(), state.getVisibleGroup());
        assertSame(state.getStatus(), state.getVisibleStatus());
        assertEquals(1, receivers.groups().size());
        assertEquals(2, receivers.groups().get(0).getClientCount());
    }

    @Test
    public void theCardKeepsItsIdentityWhileTheFilterHidesAMember() throws Exception {
        phoneOnTwoServers();

        List<SnapcastGroupDevice> first = receivers.groups();
        List<SnapcastGroupDevice> second = receivers.groups();

        assertEquals(first.size(), second.size());
        for (int i = 0; i < first.size(); i++) {
            assertSame("the lists compare devices by identity", first.get(i), second.get(i));
        }
        assertSame("a stored selection resolves to the card of the list", first.get(0).getGroupId().equals("g2") ? first.get(0) : first.get(1),
                receivers.findGroup(SnapcastGroupDevice.idOf(key(3), "g2")));
    }

    @Test
    public void theTitleOfACardComesFromItsFirstShownMember() throws Exception {
        server(2);
        server(3);
        receivers.pageStarted();
        linkOf(2).update(status(groupOf("g1", "", seen("x", "Phone", true, 100))), true);
        linkOf(3).update(status(groupOf("g2", "", seen("x", "Phone", false, 900), seen("y", "Desk", true, 100))), true);

        String title = null;
        for (SnapcastGroupDevice device : receivers.groups()) {
            if (device.getGroupId().equals("g2")) {
                title = device.getDisplayString();
            }
        }

        assertEquals("Desk (Snapcast)@S3", title);
    }

    @Test
    public void whenAClientMovesTheListFollowsAtOnce() throws Exception {
        phoneOnTwoServers();
        for (SnapcastGroupDevice device : receivers.groups()) {
            assertEquals(device.getGroupId().equals("g1") ? 2 : 1, device.getClientCount());
        }

        // x goes offline on server 2 (last seen 500) and server 3 saw it later (900): server 3 shows it now
        linkOf(2).update(status(groupOf("g1", "Living", seen("x", "Phone", false, 500), seen("a", "Kitchen", true, 100))), true);

        for (SnapcastGroupDevice device : receivers.groups()) {
            assertEquals(device.getGroupId().equals("g1") ? 1 : 2, device.getClientCount());
        }
    }

    @Test
    public void aServerThatIsNotReachableDoesNotHoldAClientThatIsConnectedElsewhere() throws Exception {
        phoneOnTwoServers();
        // server 3 now says x is connected (as it last was) but its connection is down; server 2 still has it connected
        linkOf(3).update(status(groupOf("g2", "Other", seen("x", "Phone", true, 900), seen("y", "Desk", true, 100))), false);

        SnapcastReceivers.GroupState state = receivers.stateOf(SnapcastGroupDevice.idOf(key(3), "g2"));

        assertNull(state.getVisibleGroup().findClient("x"));
        assertNotNull(state.getGroup().findClient("x"));
    }

    @Test
    public void aTieOfTheLastSeenGoesToTheFirstServerOfTheDirectory() throws Exception {
        server(3);
        server(2);
        receivers.pageStarted();
        linkOf(2).update(status(groupOf("g1", "A", seen("x", "Phone", false, 500), seen("a", "Kitchen", true, 1))), true);
        linkOf(3).update(status(groupOf("g2", "B", seen("x", "Phone", false, 500), seen("y", "Desk", true, 1))), true);

        for (SnapcastGroupDevice device : receivers.groups()) {
            assertEquals("the directory sorts by key: 10.0.0.2 is first and shows x", device.getGroupId().equals("g1") ? 2 : 1,
                    device.getClientCount());
        }
    }
}

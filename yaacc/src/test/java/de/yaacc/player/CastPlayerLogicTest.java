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
package de.yaacc.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;

import de.yaacc.cast.protocol.CastApplication;
import de.yaacc.cast.protocol.CastDeviceState;
import de.yaacc.cast.protocol.CastMedia;
import de.yaacc.cast.protocol.CastMediaStatus;
import de.yaacc.cast.protocol.CastMessage;
import de.yaacc.cast.protocol.CastMessages;
import de.yaacc.cast.protocol.CastNamespaces;
import de.yaacc.cast.protocol.CastReply;
import de.yaacc.player.CastPlayerLogic.Action;

/**
 * Issue 372, group 4: the decisions of the Cast player that need no Android: when an item has ended, when the device was stopped from outside, when somebody else paused
 * or resumed, errors, the position, the volume, and which kind of media an item is.
 */
public class CastPlayerLogicTest {
    private CastPlayerLogic logic;

    @Before
    public void setUp() {
        logic = new CastPlayerLogic();
    }

    /** A state as the session would report it for a media session. */
    private static CastDeviceState state(String player, String idle, long id, double position, double duration) throws Exception {
        JSONObject item = new JSONObject().put("mediaSessionId", id).put("playerState", player).put("currentTime", position).put("playbackRate", 1)
                .put("media", new JSONObject().put("contentId", "http://x/a").put("duration", duration));
        if (idle != null) {
            item.put("idleReason", idle);
        }
        JSONObject json = new JSONObject().put("type", "MEDIA_STATUS").put("status", new org.json.JSONArray().put(item));
        CastReply reply = CastReply.parse(CastMessage.text("t", "sender-0", CastNamespaces.MEDIA, json.toString()));
        return new CastDeviceState.Builder().link(CastDeviceState.Link.CONNECTED).receiverReady(true).media(reply.media().get(0), 5_000).build();
    }

    private static CastDeviceState pending(CastDeviceState s, CastDeviceState.Pending p) {
        return s.toBuilder().pending(p).build();
    }

    private void started() throws Exception {
        logic.onPlayCommand(-1);
        assertEquals(Action.NONE, logic.onState(state("PLAYING", null, 1, 0, 100)));
    }

    // ---- the end of an item

    @Test
    public void aStateWithoutAnActiveItemDoesNothing() throws Exception {
        assertEquals(Action.NONE, logic.onState(state("IDLE", "FINISHED", 1, 100, 100)));
        assertFalse(logic.isActive());
    }

    @Test
    public void theEndIsReportedOnceByTheState() throws Exception {
        started();
        assertEquals(Action.ITEM_ENDED, logic.onState(state("IDLE", "FINISHED", 1, 100, 100)));
        assertEquals("once", Action.NONE, logic.onState(state("IDLE", "FINISHED", 1, 100, 100)));
    }

    @Test
    public void theEndIsReportedOnceByTheSessionToo() throws Exception {
        started();
        assertEquals(Action.ITEM_ENDED, logic.onItemEnded());
        assertEquals(Action.NONE, logic.onItemEnded());
        assertEquals("the state that says the same is not a second end", Action.NONE, logic.onState(state("IDLE", "FINISHED", 1, 100, 100)));
    }

    @Test
    public void anEndOfTheSessionWithoutAnItemIsIgnored() {
        assertEquals(Action.NONE, logic.onItemEnded());
    }

    @Test
    public void theFinishedStateOfTheItemBeforeIsStale() throws Exception {
        logic.onPlayCommand(7);               // the old item had media session 7
        assertEquals("the old item's end is not ours", Action.NONE, logic.onState(state("IDLE", "FINISHED", 7, 100, 100)));
        assertEquals(Action.NONE, logic.onState(state("PLAYING", null, 8, 0, 100)));
        assertEquals(Action.ITEM_ENDED, logic.onState(state("IDLE", "FINISHED", 8, 100, 100)));
    }

    @Test
    public void anItemOfAnotherSenderIsNotOurs() throws Exception {
        started();
        CastDeviceState other = state("IDLE", "FINISHED", 2, 100, 100).toBuilder().itemFromElsewhere(true).build();
        assertEquals(Action.NONE, logic.onState(other));
    }

    // ---- stopped from outside

    @Test
    public void anIdleDeviceAfterPlayingMeansItWasStopped() throws Exception {
        started();
        assertEquals(Action.STOPPED_BY_RECEIVER, logic.onState(state("IDLE", "CANCELLED", 1, 10, 100)));
        assertFalse(logic.isActive());
    }

    @Test
    public void anInterruptionAfterPlayingMeansSomebodyElseTookOver() throws Exception {
        started();
        assertEquals(Action.STOPPED_BY_RECEIVER, logic.onState(state("IDLE", "INTERRUPTED", 1, 10, 100)));
    }

    @Test
    public void ourOwnStopIsNotAStopFromOutside() throws Exception {
        started();
        assertEquals(Action.NONE, logic.onState(pending(state("IDLE", "CANCELLED", 1, 10, 100), CastDeviceState.Pending.STOP)));
        logic.onStopCommand();
        assertEquals(Action.NONE, logic.onState(state("IDLE", "CANCELLED", 1, 10, 100)));
    }

    @Test
    public void anIdleDeviceWhileOurLoadIsUnderWayIsTheOldItemGoingAway() throws Exception {
        logic.onPlayCommand(-1);
        assertEquals(Action.NONE, logic.onState(pending(state("IDLE", null, 1, 0, 0), CastDeviceState.Pending.LOAD)));
        assertTrue(logic.isActive());
    }

    @Test
    public void anIdleDeviceWhileOurNextLoadOrPlayIsUnderWayIsNotAStop() throws Exception {
        started();
        assertEquals("load under way", Action.NONE, logic.onState(pending(state("IDLE", "CANCELLED", 1, 10, 100), CastDeviceState.Pending.LOAD)));
        assertEquals("play under way", Action.NONE, logic.onState(pending(state("IDLE", "CANCELLED", 1, 10, 100), CastDeviceState.Pending.PLAY)));
        assertTrue(logic.isActive());
        assertEquals("the same report without our command is a stop", Action.STOPPED_BY_RECEIVER, logic.onState(state("IDLE", "CANCELLED", 1, 10, 100)));
    }

    @Test
    public void anIdleDeviceBeforeTheItemPlayedIsNothing() throws Exception {
        logic.onPlayCommand(-1);
        assertEquals(Action.NONE, logic.onState(state("IDLE", null, 1, 0, 0)));
        assertEquals(Action.NONE, logic.onState(state("BUFFERING", null, 1, 0, 100)));
        assertTrue(logic.isActive());
    }

    @Test
    public void theApplicationBeingStoppedAfterPlayingMeansStopped() throws Exception {
        started();
        CastDeviceState gone = new CastDeviceState.Builder().link(CastDeviceState.Link.CONNECTED).build();          // no media session, no receiver application
        assertEquals(Action.STOPPED_BY_RECEIVER, logic.onState(gone));
    }

    @Test
    public void aLostConnectionIsNotTheLogicsBusiness() throws Exception {
        started();
        CastDeviceState reconnecting = new CastDeviceState.Builder().link(CastDeviceState.Link.RECONNECTING).build();
        assertEquals(Action.NONE, logic.onState(reconnecting));
        assertEquals(Action.NONE, logic.onState(new CastDeviceState.Builder().link(CastDeviceState.Link.FAILED).build()));
        assertTrue(logic.isActive());
    }

    @Test
    public void anUnknownDeviceBeforeTheItemPlayedIsNothing() {
        logic.onPlayCommand(-1);
        assertEquals(Action.NONE, logic.onState(new CastDeviceState.Builder().link(CastDeviceState.Link.CONNECTED).build()));
    }

    // ---- errors

    @Test
    public void anErrorOfThePlayerFailsTheItem() throws Exception {
        logic.onPlayCommand(-1);
        assertEquals(Action.ITEM_FAILED, logic.onState(state("IDLE", "ERROR", 1, 0, 0)));
    }

    @Test
    public void anErrorAfterPlayingFailsTheItemToo() throws Exception {
        started();
        assertEquals(Action.ITEM_FAILED, logic.onState(state("IDLE", "ERROR", 1, 5, 100)));
    }

    @Test
    public void anErrorOfTheOldItemIsNotOurs() throws Exception {
        logic.onPlayCommand(3);
        assertEquals(Action.NONE, logic.onState(state("IDLE", "ERROR", 3, 0, 0)));
    }

    @Test
    public void aFailureSkipsWhenSomethingFollowsAndStopsAfterThreeInARow() {
        logic.onPlayCommand(-1);
        assertEquals(TrackFailurePolicy.Decision.SKIP, logic.onError(true));
        logic.onPlayCommand(-1);
        assertEquals(TrackFailurePolicy.Decision.SKIP, logic.onError(true));
        logic.onPlayCommand(-1);
        assertEquals(TrackFailurePolicy.Decision.STOP, logic.onError(true));
        logic.onPlayCommand(-1);
        assertEquals("the last item stops", TrackFailurePolicy.Decision.STOP, logic.onError(false));
    }

    @Test
    public void anItemThatPlaysResetsTheCountOfFailures() throws Exception {
        logic.onPlayCommand(-1);
        logic.onError(true);
        logic.onPlayCommand(-1);
        logic.onError(true);
        logic.onPlayCommand(-1);
        logic.onState(state("PLAYING", null, 4, 0, 100));
        assertEquals(TrackFailurePolicy.Decision.SKIP, logic.onError(true));
    }

    // ---- pause and resume by others

    @Test
    public void aPauseThatIsNotOursIsReportedOnce() throws Exception {
        started();
        assertEquals(Action.EXTERNAL_PAUSE, logic.onState(state("PAUSED", null, 1, 10, 100)));
        assertEquals(Action.NONE, logic.onState(state("PAUSED", null, 1, 10, 100)));
    }

    @Test
    public void ourPauseIsNotReported() throws Exception {
        started();
        logic.onPauseCommand();
        assertEquals(Action.NONE, logic.onState(pending(state("PAUSED", null, 1, 10, 100), CastDeviceState.Pending.PAUSE)));
        assertEquals(Action.NONE, logic.onState(state("PAUSED", null, 1, 10, 100)));
    }

    @Test
    public void aResumeByOthersAfterOurPauseIsReported() throws Exception {
        started();
        logic.onPauseCommand();
        assertEquals(Action.NONE, logic.onState(pending(state("PLAYING", null, 1, 10, 100), CastDeviceState.Pending.PAUSE)));
        assertEquals(Action.EXTERNAL_RESUME, logic.onState(state("PLAYING", null, 1, 10, 100)));
        assertEquals(Action.NONE, logic.onState(state("PLAYING", null, 1, 11, 100)));
    }

    @Test
    public void ourResumeIsNotReported() throws Exception {
        started();
        logic.onPauseCommand();
        logic.onResumeCommand();
        assertEquals(Action.NONE, logic.onState(state("PLAYING", null, 1, 10, 100)));
    }

    @Test
    public void aPausedStateWhileOurCommandsAreUnderWayIsTheDevicesAnswer() throws Exception {
        started();
        for (CastDeviceState.Pending p : new CastDeviceState.Pending[]{CastDeviceState.Pending.LOAD, CastDeviceState.Pending.PLAY, CastDeviceState.Pending.SEEK,
                CastDeviceState.Pending.STOP}) {
            assertEquals(p.name(), Action.NONE, logic.onState(pending(state("PAUSED", null, 1, 10, 100), p)));
        }
    }

    @Test
    public void aPauseBeforeTheItemPlayedIsNotAnExternalPause() throws Exception {
        logic.onPlayCommand(-1);
        assertEquals("autoplay off, or a device that starts paused", Action.NONE, logic.onState(state("PAUSED", null, 1, 0, 100)));
    }

    // ---- serial

    @Test
    public void thePlaySerialChangesWithEveryStartStopAndError() {
        int a = logic.serial();
        logic.onPlayCommand(-1);
        int b = logic.serial();
        logic.onStopCommand();
        int c = logic.serial();
        logic.onPlayCommand(-1);
        logic.onError(false);
        int d = logic.serial();
        assertTrue(a != b && b != c && c != d && b != d);
    }

    @Test
    public void resetForgetsTheItem() throws Exception {
        started();
        logic.reset();
        assertFalse(logic.isActive());
        assertEquals(Action.NONE, logic.onState(state("IDLE", "FINISHED", 1, 100, 100)));
    }

    // ---- volume, position, seek

    @Test
    public void theVolumeIsConvertedAndClamped() {
        assertEquals(0.3, CastPlayerLogic.toProtocolVolume(30), 1e-9);
        assertEquals(1.0, CastPlayerLogic.toProtocolVolume(180), 0.0);
        assertEquals(0.0, CastPlayerLogic.toProtocolVolume(-5), 0.0);
        assertEquals(30, CastPlayerLogic.toPercent(0.3));
        assertEquals(100, CastPlayerLogic.toPercent(7.0));
        assertEquals(0, CastPlayerLogic.toPercent(Double.NaN));
        assertEquals(0, CastPlayerLogic.toPercent(-1.0));
    }

    @Test
    public void thePositionMovesOnWhilePlayingAndIsBoundedByTheDuration() throws Exception {
        CastDeviceState playing = state("PLAYING", null, 1, 10, 100);           // reported at 5000 ms
        assertEquals(10_000, CastPlayerLogic.positionMillis(playing, 5_000, false));
        assertEquals(12_500, CastPlayerLogic.positionMillis(playing, 7_500, false));
        assertEquals("never past the duration", 100_000, CastPlayerLogic.positionMillis(playing, 500_000, false));
        assertEquals("our pause freezes it before the device confirmed", 10_000, CastPlayerLogic.positionMillis(playing, 9_000, true));
        CastDeviceState paused = state("PAUSED", null, 1, 10, 100);
        assertEquals(10_000, CastPlayerLogic.positionMillis(paused, 99_000, false));
        assertEquals(0, CastPlayerLogic.positionMillis(CastDeviceState.INITIAL, 99_000, false));
    }

    @Test
    public void theDurationIsZeroWhenUnknown() throws Exception {
        assertEquals(100_000, CastPlayerLogic.durationMillis(state("PLAYING", null, 1, 0, 100)));
        assertEquals(0, CastPlayerLogic.durationMillis(state("PLAYING", null, 1, 0, 0)));
        assertEquals(0, CastPlayerLogic.durationMillis(CastDeviceState.INITIAL));
    }

    @Test
    public void aSeekTargetIsNotNegativeAndNotPastTheDuration() {
        assertEquals(12.5, CastPlayerLogic.seekSeconds(12_500, 100.0), 0.0);
        assertEquals(0.0, CastPlayerLogic.seekSeconds(-4, 100.0), 0.0);
        assertEquals(100.0, CastPlayerLogic.seekSeconds(500_000, 100.0), 0.0);
        assertEquals("just past the end", 100.0, CastPlayerLogic.seekSeconds(100_500, 100.0), 0.0);
        assertEquals("an unknown duration does not bound it", 500.0, CastPlayerLogic.seekSeconds(500_000, Double.NaN), 0.0);
    }

    // ---- the kind of media

    @Test
    public void picturesAreRecognisedByTheirType() {
        assertTrue(CastPlayerLogic.isImage("image/jpeg"));
        assertTrue(CastPlayerLogic.isImage("IMAGE/PNG; charset=x"));
        assertFalse(CastPlayerLogic.isImage("audio/mpeg"));
        assertFalse(CastPlayerLogic.isImage(null));
    }

    private static JSONObject loadOf(CastMedia media) throws Exception {
        CastApplication app = new CastApplication("CC1AD845", "Default Media Receiver", "s", "t", "", Collections.<String>emptyList());
        return new JSONObject(CastMessages.load(app, media, true, 0, 1).payloadUtf8()).getJSONObject("media");
    }

    @Test
    public void musicGetsMusicMetadataWithTheCover() throws Exception {
        JSONObject media = loadOf(CastPlayerLogic.mediaOf("http://h/a.mp3", "audio/mpeg", "Song", "Artist", "Album", "http://h/cover.jpg"));
        assertEquals("audio/mpeg", media.getString("contentType"));
        assertEquals(3, media.getJSONObject("metadata").getInt("metadataType"));
        assertEquals("Song", media.getJSONObject("metadata").getString("title"));
        assertEquals("Artist", media.getJSONObject("metadata").getString("artist"));
        assertEquals("Album", media.getJSONObject("metadata").getString("albumName"));
        assertEquals("http://h/cover.jpg", media.getJSONObject("metadata").getJSONArray("images").getJSONObject(0).getString("url"));
    }

    @Test
    public void videoAndPicturesGetTheirOwnKinds() throws Exception {
        assertEquals(1, loadOf(CastPlayerLogic.mediaOf("http://h/a.mp4", "video/mp4", "Film", null, null, null)).getJSONObject("metadata").getInt("metadataType"));
        assertEquals(4, loadOf(CastPlayerLogic.mediaOf("http://h/a.jpg", "image/jpeg", "Photo", null, null, null)).getJSONObject("metadata").getInt("metadataType"));
        assertEquals(0, loadOf(CastPlayerLogic.mediaOf("http://h/a.bin", "application/octet-stream", "x", null, null, null)).getJSONObject("metadata").getInt("metadataType"));
    }

    @Test
    public void aMissingTypeIsGuessedFromNothingAndStaysGeneric() throws Exception {
        JSONObject media = loadOf(CastPlayerLogic.mediaOf("http://h/a", null, null, null, null, null));
        assertEquals("a stream of unknown type is still sent; the device decides", 0, media.getJSONObject("metadata").getInt("metadataType"));
        assertFalse(media.getString("contentType").isEmpty());
    }
}

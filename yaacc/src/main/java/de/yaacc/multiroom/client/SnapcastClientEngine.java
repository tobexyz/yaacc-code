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
package de.yaacc.multiroom.client;

import de.yaacc.multiroom.protocol.FlacFrameHeader;
import de.yaacc.multiroom.protocol.ChunkScheduler;
import de.yaacc.multiroom.protocol.Codec;
import de.yaacc.multiroom.protocol.CodecHeaderMessage;
import de.yaacc.multiroom.protocol.MicroClock;
import de.yaacc.multiroom.protocol.OffsetSource;
import de.yaacc.multiroom.protocol.ServerSettingsMessage;
import de.yaacc.multiroom.protocol.SnapcastProtocolLimits;
import de.yaacc.multiroom.protocol.WireChunkMessage;

import java.util.ArrayDeque;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * The core of the Snapcast client: turns what the connection reports (settings, codec headers, chunks, offset updates,
 * a lost connection) into writes to an {@link AudioSink} so that every sample is presented at the time the server
 * wants it. Everything it touches is an interface ({@link AudioSink}, {@link DecoderFactory}, {@link OffsetSource},
 * {@link MicroClock}), so it runs on the JVM with fakes. It is <b>not thread safe</b>: one thread (the engine thread of
 * {@link EngineHost}) makes every call.
 *
 * <p><b>Time.</b> The play time of the stream sample with index {@code s} (counted from the anchor, the timestamp of the
 * first chunk after a start or a resync) is, on the client clock,
 * {@code anchor + s / rate + bufferMs - (server latency + manual latency) - offset}. The output reports when it
 * presents which frame ({@link PlaybackTracker}); from that the engine knows when the next frame it writes will be
 * presented, and the difference to the play time is the drift (positive: late). Because the report is of the
 * output's own pipeline, the latency of the output is already in it; only what the platform can not see (a Bluetooth
 * speaker) needs the manual latency.
 *
 * <p><b>What it does with the drift.</b> The sink is kept fed all the time (silence when there is no audio due), so
 * the output never runs dry and always has a position. Before audio is first played (and after a gap, a step or a
 * resync) it is aligned exactly: silence is written until the next frame would be presented on time, or frames are
 * skipped when it would be late. While playing, a drift above the dead band is corrected by dropping or repeating single
 * frames, at most one per {@code correctionIntervalFrames} ({@link DriftController}); the pitch never changes. A
 * drift above the gradual limit is a step (the offset or the settings moved), also done exactly; playback late by more
 * than the hard bound means the output holds old audio, so it is flushed.
 *
 * <p><b>Rules for a hostile server</b> (decisions of Group 7 and 8): an identical codec header is ignored, a different one
 * restarts the decoder at most {@code maxDecoderRestartsPerMinute} times a minute (more ends the session); the
 * settings are global and not paired with a header (a coalesced value may overtake an earlier header); an epoch
 * change of the clock empties the queues but does not flush or re-create the output; chunk timestamps are never trusted
 * (saturating maths in the scheduler, a limit on how far a timeline may run from its anchor); buffers are sized from the
 * validated rate, channels and bit depth only; a chunk with a trailing partial frame loses it; at most two channels
 * are played; decoding failures drop the chunk and a run of them ends the session.
 *
 * <p><b>Flac.</b> The decoded frames of a flac stream are placed one after the other by counting them (the output of a
 * platform decoder does not line up with the chunks), starting at the timestamp of the first chunk. What the count can
 * not see, the timestamps can: Snapcast stamps the chunks of a flac stream with a running clock that is advanced by the
 * duration of the encoded frames and restarted after a stall of the source, so the stamp of a chunk minus the position of
 * its first frame (the <i>skew</i>) is constant until a stall adds the stall to it. The position comes from the FLAC
 * frame header at the start of the chunk ({@code FlacFrameHeader}: the frame number the server's encoder wrote, whatever
 * the decoder holds back). {@code FlacTimeGuard} judges the skew of such positions and inserts the silence of a stall,
 * or asks for the stream to be placed anew. When the headers can not be read (three chunks in a row) the guard does
 * nothing, for the rest of the stream: the frames are placed by counting as before and a jump of the timestamps of 300 ms or
 * more places the stream anew; nothing is ever filled from a count of decoded frames (a decoder that holds a block back
 * would look like a stall). Not yet heard on a device against a real server (the model is Snapcast 0.35.0's source, not a
 * capture).
 */
public final class SnapcastClientEngine {

    /** Holes remembered one by one (about 1.3 seconds of a stream that loses every second chunk, per 64). */
    private static final int MAX_HOLES = 64;
    /** The scheduler drops chunks stamped more than this after the corrected clock; no hole can be later. */
    private static final long HOLE_FUTURE_LIMIT_MICROS = 5_000_000L;
    /** The most microseconds {@code framesFor} multiplies by the rate (about 3 hours; more is clamped, not wrapped). */
    private static final long MAX_FRAMES_FOR_MICROS = 10_000_000_000L;
    private static final long RESTART_WINDOW_MICROS = 60_000_000L;

    /** Decoded audio that waits for its time. */
    private static final class Block {
        final byte[] pcm;
        final int frames;
        long start;
        int consumed;
        boolean exact;

        Block(byte[] pcm, int frames, long start, boolean exact) {
            this.pcm = pcm;
            this.frames = frames;
            this.start = start;
            this.exact = exact;
        }

        int remaining() {
            return frames - consumed;
        }
    }

    private final ClientEngineConfig cfg;
    private final AudioSink sink;
    private final DecoderFactory decoders;
    private final OffsetSource offsets;
    private final MicroClock clock;
    private final ChunkScheduler scheduler;
    private final long startedAtMicros;

    private EngineState state = EngineState.WAITING_FOR_STREAM;
    private EngineFailure failure;
    private boolean terminal;

    private CodecHeaderMessage header;
    private FrameDecoder decoder;
    private SinkFormat format;
    private boolean sinkOpen;
    private boolean sinkStarted;
    private long sinkStartedAtMicros;
    private int rate;
    private int outFrameBytes;
    private int blockFrames;
    private int maxChunkFrames;
    private long maxFifoFrames;
    private long prefillFrames;
    private long maxAheadMicros;

    private PlaybackTracker tracker = new PlaybackTracker(48000);
    private DriftController drift;
    private final ArrayDeque<Block> fifo = new ArrayDeque<>();
    private long fifoFrames;
    private boolean anchorValid;
    private boolean candidateValid;
    private long candidateServerMicros;
    /** Every hole not yet acted on, as the timestamp of the chunk before it (sorted; at most {@link #MAX_HOLES}). */
    private final TreeSet<Long> holes = new TreeSet<>();
    /** More holes than fit: from this timestamp on every chunk is placed by its own timestamp until {@code overflowUntil}. */
    private long overflowFrom = Long.MAX_VALUE;
    private long overflowUntil = Long.MIN_VALUE;
    private long holeOverflows;
    private boolean offeredAny;
    private long lastOfferedMicros;
    private long anchorServerMicros;
    private long nextExpectedFrame;
    private boolean aligned;
    private long writtenFrames;
    private byte[] pending;
    private int pendingOffset;
    private byte[] silence = new byte[0];
    private byte[] outData;
    private int outOffset;
    private int outLength;

    private int seenEpoch;
    private long lastFlushAtMicros = Long.MIN_VALUE / 2;
    private int baselineUnderruns;
    private long lastPositionPollMicros = Long.MIN_VALUE / 2;
    private long lastDriftRevision = -1;
    private long lastAudioWrittenMicros = Long.MIN_VALUE / 2;
    private int consecutiveDecodeFailures;
    private final ArrayDeque<Long> restartTimes = new ArrayDeque<>();
    private final ArrayDeque<Long> decoderFailureTimes = new ArrayDeque<>();
    private boolean connectionLost;

    private int bufferMs = 1000;
    private int serverLatencyMs;
    private int manualLatencyMs;
    private int volume = 100;
    private boolean muted;
    private long reportedOffset;
    private long reportedJitter;
    private long lastDrift;

    private long chunksReceived;
    private long chunksPlayed;
    private long droppedBeforeHeader;
    private long droppedOversized;
    private long droppedFifoFull;
    private long droppedOverlap;
    private long decodeFailures;
    private long gapsFilled;
    private long correctionDropped;
    private long correctionRepeated;
    private long stepSkipped;
    // measurements for the trace and the status (Fix Group 8h)
    private long writesTotal;
    private long shortWrites;
    private long shortWriteFramesMissing;
    private long worstShortWriteFrames;
    private long maxWriteMicros;
    private long maxWriteMicrosSecond;
    private long worstShortWriteSecond;
    private long shortWritesSecond;
    private long writesSecond;
    private long lastTickMicros = Long.MIN_VALUE;
    private long maxTickGapMicros;
    private long maxTickGapMicrosSecond;
    private long ticksSecond;
    private long correctionBlocks;
    private long correctionLargestBlock;
    private long correctionDroppedSecond;
    private long correctionRepeatedSecond;
    private long correctionLargestSecond;
    private long stepsWhilePlaying;
    private long stepsWhilePlayingFrames;
    private long stepsSecond;
    private long stepPadSecond;
    private long stepSkipSecond;
    private long lastTracedOffset = Long.MIN_VALUE;
    private long aheadEmaMs = -1;
    private de.yaacc.multiroom.protocol.SnapcastConnection.Stats connectionStats;
    private boolean firstChunkTraced;
    private long connectedEventAtMicros = -1;
    private long lastChunkReceivedMicros = -1;
    private long maxTickMicros;
    private long maxChunkMicros;
    private long maxPollMicros;
    private long maxTickMicrosSecond;
    private long maxChunkMicrosSecond;
    private long maxPollMicrosSecond;
    // the restart of a stream after a pause
    private long lastChunkMicros = Long.MIN_VALUE;
    private final FlacTimeGuard flacGuard = new FlacTimeGuard();
    /** Where the position of a flac chunk comes from: not known yet, the frame headers, or the count of decoded frames. */
    private static final int POSITIONS_UNKNOWN = 0;
    private static final int POSITIONS_HEADERS = 1;
    private static final int POSITIONS_COUNT = 2;
    /** Consecutive chunks whose frame header could not be read before the engine goes back to counting frames. */
    private static final int MAX_CONSECUTIVE_REFUSALS = 3;
    /** The largest frame number the engine multiplies by a million (about 290 years at 1 kHz; a server sending more is refused). */
    private static final long MAX_FLAC_POSITION = 9_000_000_000_000L;
    private int flacPositions = POSITIONS_UNKNOWN;
    private int flacConsecutiveRefusals;
    private long flacPositionRefusals;
    private long flacPositionChunks;
    private long flacReanchors;
    private long flacChunksSinceAnchor;
    private long flacLastFillMs;
    private long flacLastFillChunks;
    private long flacReanchoredMicros;
    /** The position (frames) of the chunk being processed, when its header was read. */
    private long flacChunkPosition;
    private boolean flacChunkPositionValid;
    /**
     * What the decoder holds back: the frames fed to it minus the frames it gave back are known exactly from the positions
     * in the headers (no chunk lost in between). 0: waiting for the first chunk of this decoder, 1: valid, 2: broken by a
     * lost or failed chunk (until the decoder is reset).
     */
    private int flacMap;
    private long flacMapBase;
    private long flacDecodedFrames;
    private int flacCallFrames;
    private long flacShiftFills;
    private long flacShiftFilledMicros;
    /** Frames thrown away by the skip path since the stream was last inside its tolerance (the livelock breaker). */
    private long skippedSinceInTolerance;
    private long chunkSpacingMicros = 20_000L;
    private long streamResumes;
    private long lastResumeGapMs;
    private long lastResumeToAudioMs = -1;
    private long resumePendingSince = -1;
    private long stepPadded;
    private long timelineResyncs;
    private long timelineRebases;
    private long streamHolesRecovered;
    private long flushes;
    private final long[] flushesByReason = new long[FlushReason.values().length];
    private long lastHardResyncDriftMicros;
    private final EventTrace trace;
    private long lastSummaryTraceMicros = Long.MIN_VALUE / 2;
    private long lastPositionTraceMicros = Long.MIN_VALUE / 2;
    private boolean alignStartTraced;
    private boolean primeTraced;
    /** A step (exact pad or skip) in a playing stream is on: every block is done exactly until the drift is gone. */
    private boolean stepping;
    // underrun counter judgement (Fix Group 8g)
    private long suspectSinceMicros = -1;
    private long underrunsCorroborated;
    private long underrunRisesThin;
    private int effectiveAheadMs;
    private long writeAheadRaises;
    private long lastWriteAheadRaiseMicros = Long.MIN_VALUE / 2;
    private long risesSinceRaise;
    private long underrunRisesSinceTrace;
    private long lastRefusedTraceMicros = Long.MIN_VALUE / 2;
    private boolean stepTraced;
    /** Consecutive fresh position reports that said the output is more than hardResyncMs late. */
    private int hardLateReports;
    private long hardLateRevision = -1;
    private long flushesSuppressed;
    private long underruns;
    private long headersIgnored;
    private long decoderStarts;
    private long epochChanges;
    private long connectionLosses;
    private long droppedPartialBytesFromOldDecoders;

    public SnapcastClientEngine(ClientEngineConfig config, AudioSink sink, DecoderFactory decoders, OffsetSource offsets,
                                MicroClock clock) {
        this.cfg = config;
        this.sink = sink;
        this.decoders = decoders;
        this.offsets = offsets;
        this.clock = clock;
        this.scheduler = new ChunkScheduler(offsets, clock,
                new ChunkScheduler.Config().lateToleranceMs(cfg.lateToleranceMs)
                        .tooFarAheadMs(cfg.chunkAheadLimitMs).maxQueuedChunks(cfg.maxQueuedChunks)
                        // the engine writes up to maxAheadMs before the play time: the audio must be released before that
                        .releaseLeadMs(Math.max(cfg.releaseLeadMs,
                                (cfg.adaptiveWriteAhead ? Math.max(cfg.maxAheadMs, cfg.writeAheadMaxMs) : cfg.maxAheadMs) + 130)));
        this.seenEpoch = offsets.epoch();
        this.startedAtMicros = clock.nowMicros();
        this.trace = new EventTrace(startedAtMicros);
        sink.attachTrace(trace);
        this.drift = new DriftController(cfg.deadBandMicros, cfg.correctionIntervalFrames);
        updateScheduler();
    }

    // ---- events

    /** The settings are global: they apply to whatever plays, whenever they arrive (no pairing with a header). */
    public void onServerSettings(ServerSettingsMessage settings) {
        if (terminal) {
            return;
        }
        trace.add(clock.nowMicros(), TraceKind.SETTINGS, settings.getBufferMs(), settings.getLatencyMs(),
                settings.getVolume() + (settings.isMuted() ? 1000 : 0));
        bufferMs = settings.getBufferMs();
        serverLatencyMs = settings.getLatencyMs();
        volume = Math.max(0, Math.min(100, settings.getVolume()));
        muted = settings.isMuted();
        updateScheduler();
        applyGain();
    }

    /** Set by the user: positive plays earlier (like the latency of the server). */
    public void setManualLatencyMs(int milliseconds) {
        manualLatencyMs = Math.max(-SnapcastProtocolLimits.MAX_LATENCY_MS, Math.min(SnapcastProtocolLimits.MAX_LATENCY_MS, milliseconds));
        updateScheduler();
    }

    /** The counters of the connection (the host hands them over before every status); used for the status and the trace. */
    public void setConnectionStats(de.yaacc.multiroom.protocol.SnapcastConnection.Stats stats) {
        connectionStats = stats;
    }

    /** A connection event (attempt, connected) for the trace; a new connection starts counting its chunks again. */
    public void noteConnection(TraceKind kind, long a, long b, long c) {
        long now = clock.nowMicros();
        trace.add(now, kind, a, b, c);
        if (kind == TraceKind.CONNECTED) {
            firstChunkTraced = false;
            connectedEventAtMicros = now;
        }
    }

    public void onOffsetUpdate(long offsetMicros, long jitterMicros) {
        if (lastTracedOffset == Long.MIN_VALUE || Math.abs(offsetMicros - lastTracedOffset) >= 500) {
            trace.add(clock.nowMicros(), TraceKind.CLOCK, offsetMicros,
                    lastTracedOffset == Long.MIN_VALUE ? 0 : offsetMicros - lastTracedOffset, jitterMicros);
            lastTracedOffset = offsetMicros;
        }
        reportedOffset = offsetMicros;
        reportedJitter = jitterMicros;
    }

    public void onCodecHeader(CodecHeaderMessage newHeader) {
        if (terminal) {
            return;
        }
        long now = clock.nowMicros();
        try {
            if (header != null && header.equals(newHeader)) {
                headersIgnored++;
                trace.add(now, TraceKind.HEADER_IGNORED);
                if (connectionLost) { // the same stream again after a reconnect
                    connectionLost = false;
                    if (decoder != null) {
                        decoder.reset();
                        decoderWasReset();
                        trace.add(now, TraceKind.DECODER_RESET, 2);
                    }
                    scheduler.codecHeaderAccepted();
                    state = EngineState.BUFFERING;
                }
                return;
            }
            if (header != null && !allowRestart(now)) {
                fail(EngineFailure.HEADER_FLOOD);
                return;
            }
            applyHeader(newHeader, now);
        } catch (RuntimeException unexpected) {
            fail(EngineFailure.INTERNAL);
        }
    }

    public void onChunk(WireChunkMessage chunk) {
        if (terminal) {
            return;
        }
        chunksReceived++;
        lastChunkReceivedMicros = clock.nowMicros();
        if (!firstChunkTraced) {
            firstChunkTraced = true;
            trace.add(lastChunkReceivedMicros, TraceKind.FIRST_CHUNK,
                    connectedEventAtMicros < 0 ? -1 : (lastChunkReceivedMicros - connectedEventAtMicros) / 1000L);
        }
        if (header == null) {
            droppedBeforeHeader++;
            return;
        }
        long chunkStarted = clock.nowMicros();
        try {
            long dropsBefore = schedulerDrops();
            ChunkScheduler.Decision decision = scheduler.offer(chunk);
            if (schedulerDrops() != dropsBefore && decision.getAction() != ChunkScheduler.Action.DROP_TOO_FAR_AHEAD) {
                // this chunk was dropped; one stamped more than 5 s ahead can not be a chunk of the stream, so it is no hole
                markHoleAfter(chunk.timestampMicros());
            }
            if (schedulerDrops() != dropsBefore) {
                trace.add(clock.nowMicros(), TraceKind.CHUNK_DROPPED, decision.getAction().ordinal(), schedulerDrops());
            }
            lastOfferedMicros = chunk.timestampMicros();
            offeredAny = true;
            if (decision.getAction() == ChunkScheduler.Action.PLAY_AT) {
                drainDue(); // anything older goes first
                process(chunk);
            }
            long took = Math.max(0, clock.nowMicros() - chunkStarted);
            maxChunkMicros = Math.max(maxChunkMicros, took);
            maxChunkMicrosSecond = Math.max(maxChunkMicrosSecond, took);
        } catch (RuntimeException unexpected) {
            fail(EngineFailure.INTERNAL);
        }
    }

    /** As {@link #onConnectionLost()}, and the reason (a {@code LossReason} ordinal and our own limit code) goes in the trace. */
    public void onConnectionLost(int reasonOrdinal, int ownLimitCode) {
        if (!terminal) {
            trace.add(clock.nowMicros(), TraceKind.CONNECTION_LOST, reasonOrdinal, ownLimitCode);
        }
        onConnectionLost();
    }

    /** The connection to the server was lost: silence the output; a reconnect brings the header again. */
    public void onConnectionLost() {
        if (terminal) {
            return;
        }
        connectionLosses++;
        firstChunkTraced = false;
        forgetHoles();
        lastChunkMicros = Long.MIN_VALUE;
        connectionLost = true;
        state = EngineState.CONNECTION_LOST;
        scheduler.reset();
        if (decoder != null) {
            decoder.reset();
            decoderWasReset();
            trace.add(clock.nowMicros(), TraceKind.DECODER_RESET, 1);
        }
        if (sinkOpen) {
            flushSink(clock.nowMicros(), FlushReason.CONNECTION_LOST);
        } else {
            dropTimeline();
        }
    }

    /** One cycle: releases due chunks, polls the output, writes what is due. Call about every {@code tickMs}. */
    public void tick() {
        if (terminal) {
            return;
        }
        try {
            long tickAt = clock.nowMicros();
            if (lastTickMicros != Long.MIN_VALUE) {
                long gap = Math.max(0, tickAt - lastTickMicros);
                maxTickGapMicros = Math.max(maxTickGapMicros, gap);
                maxTickGapMicrosSecond = Math.max(maxTickGapMicrosSecond, gap);
            }
            lastTickMicros = tickAt;
            ticksSecond++;
            int epoch = offsets.epoch();
            if (epoch != seenEpoch) {
                seenEpoch = epoch;
                epochChanges++;
                trace.add(clock.nowMicros(), TraceKind.EPOCH_CHANGE, epoch);
                forgetHoles();
                lastChunkMicros = Long.MIN_VALUE;
                dropTimeline(); // the scheduler empties its own queue; the output is neither flushed nor re-created
                if (decoder != null && header != null && header.getCodec() != Codec.PCM) {
                    // a block that the decoder holds belongs to the old timeline and would come out in front of the new
                    // one (review S29); the frames of flac are independent, nothing is lost but that block
                    decoder.reset();
                    decoderWasReset();
                    trace.add(clock.nowMicros(), TraceKind.DECODER_RESET, 3);
                }
            }
            if (header != null && !connectionLost) {
                drainDue();
                if (!terminal && sinkOpen) {
                    pump(clock.nowMicros());
                }
            }
            long done = clock.nowMicros();
            updateState(done);
            maxTickMicros = Math.max(maxTickMicros, done - tickAt);
            maxTickMicrosSecond = Math.max(maxTickMicrosSecond, done - tickAt);
        } catch (RuntimeException unexpected) {
            fail(EngineFailure.INTERNAL);
        }
    }

    /** Ends the session on request: the output and the decoder are freed. Safe to call twice. */
    public void stop() {
        if (terminal) {
            return;
        }
        terminal = true;
        state = EngineState.STOPPED;
        release();
    }

    /** Ends the session with a failure that the caller found (a watchdog, an exception on the engine thread). */
    public void abort(EngineFailure reason) {
        fail(reason);
    }

    /** A chunk was lost before it reached the engine (the host queue was full): a flac stream can not find the hole. */
    public void onChunkLost() {
        if (!terminal && header != null && header.getCodec() != Codec.PCM && offeredAny) {
            markHoleAfter(lastOfferedMicros); // the lost chunk would have followed the last one offered
        }
    }

    /** For tests: the output has counted {@code delta} frames more (to cross 2^31 and 2^32 without playing for hours). */
    void debugAdvanceFrameCounts(long delta) {
        writtenFrames += delta;
        tracker.debugShift(delta);
    }

    public boolean isTerminal() {
        return terminal;
    }

    // ---- headers, sink, decoder

    private boolean allowRestart(long now) {
        while (!restartTimes.isEmpty() && now - restartTimes.peekFirst() > RESTART_WINDOW_MICROS) {
            restartTimes.pollFirst();
        }
        if (restartTimes.size() >= cfg.maxDecoderRestartsPerMinute) {
            return false;
        }
        restartTimes.addLast(now);
        return true;
    }

    private void applyHeader(CodecHeaderMessage newHeader, long now) {
        if (newHeader.getChannels() > 2) {
            fail(EngineFailure.UNSUPPORTED_CHANNELS);
            return;
        }
        closeDecoder();
        forgetHoles();
        lastChunkMicros = Long.MIN_VALUE;
        // only FLAC has frame headers with a position; the other compressed codecs are placed by counting decoded frames
        flacPositions = newHeader.getCodec() == Codec.FLAC ? POSITIONS_UNKNOWN : POSITIONS_COUNT;
        flacConsecutiveRefusals = 0;
        decoderWasReset();
        int newRate = newHeader.getSampleRate(); // validated by the protocol layer: 8000 to 192000
        int maxFrames = (int) Math.min(Integer.MAX_VALUE, (long) newRate * cfg.maxChunkMs / 1000L);
        try {
            decoder = decoders.create(newHeader, maxFrames);
        } catch (DecoderException e) {
            fail(e.getReason() == DecoderException.Reason.UNAVAILABLE ? EngineFailure.DECODER_UNAVAILABLE
                    : EngineFailure.DECODER_BAD_HEADER);
            return;
        }
        decoderStarts++;
        SinkFormat wanted = new SinkFormat(newRate, newHeader.getChannels());
        if (sinkOpen && !wanted.equals(format)) {
            sink.release();
            sinkOpen = false;
        }
        if (!sinkOpen) {
            try {
                sink.open(wanted);
            } catch (AudioSinkException e) {
                fail(e.getReason() == AudioSinkException.Reason.FORMAT_REFUSED ? EngineFailure.UNSUPPORTED_SINK_FORMAT
                        : EngineFailure.SINK_FAILED);
                return;
            }
            sinkOpen = true;
            sinkStarted = false;
            format = wanted;
            baselineUnderruns = sink.underrunCount();
            suspectSinceMicros = -1;
            applyGain();
        }
        header = newHeader;
        rate = newRate;
        outFrameBytes = wanted.getFrameBytes();
        blockFrames = Math.max(1, (int) ((long) rate * cfg.blockMs / 1000L));
        maxChunkFrames = maxFrames;
        maxFifoFrames = (long) rate * cfg.maxFifoMs / 1000L;
        // an output that plays only after a threshold is queued needs at least that much before it can report a position
        prefillFrames = Math.max(Math.max(1, (long) rate * cfg.prefillMs / 1000L), sink.startThresholdFrames());
        effectiveAheadMs = Math.max(effectiveAheadMs, cfg.maxAheadMs); // raised during a session, never lowered
        maxAheadMicros = effectiveAheadMs * 1000L;
        silence = new byte[blockFrames * outFrameBytes];
        tracker = new PlaybackTracker(rate, cfg.positionOutlierMs * 1000L);
        scheduler.reset();
        scheduler.codecHeaderAccepted();
        updateScheduler();
        connectionLost = false;
        consecutiveDecodeFailures = 0;
        // a new stream: whatever the output holds belongs to the old one
        flushSink(now, FlushReason.HEADER);
        trace.add(now, TraceKind.HEADER_ACCEPTED, newRate, newHeader.getChannels(), newHeader.getBitsPerSample());
        state = EngineState.BUFFERING;
    }

    private void closeDecoder() {
        if (decoder != null) {
            droppedPartialBytesFromOldDecoders += decoder.droppedPartialBytes();
            decoder.close();
            decoder = null;
        }
    }

    private void release() {
        closeDecoder();
        if (sinkOpen) {
            sink.release();
            sinkOpen = false;
        }
        fifo.clear();
        fifoFrames = 0;
        pending = null;
    }

    private void fail(EngineFailure reason) {
        if (terminal) {
            return;
        }
        terminal = true;
        failure = reason;
        state = EngineState.FAILED;
        try {
            release();
        } catch (RuntimeException ignored) {
            // the output is gone either way; the failure above is the one to report
        }
    }

    private void updateScheduler() {
        scheduler.setBufferMs(bufferMs);
        scheduler.setLatencyMs(totalLatencyMs());
    }

    private int totalLatencyMs() {
        return Math.max(-SnapcastProtocolLimits.MAX_LATENCY_MS,
                Math.min(SnapcastProtocolLimits.MAX_LATENCY_MS, serverLatencyMs + manualLatencyMs));
    }

    private void applyGain() {
        if (sinkOpen) {
            sink.setGain(GainMapper.gain(volume, muted));
        }
    }

    // ---- chunks

    private long schedulerDrops() {
        return scheduler.droppedLate() + scheduler.droppedTooFarAhead() + scheduler.droppedQueueFull();
    }

    /**
     * Remembers a hole after the chunk with this timestamp: the first chunk above it must be placed by its timestamp.
     * Every hole is kept, up to {@value #MAX_HOLES}; beyond that the holes are not told apart any more (the earliest
     * start of the overflow and the latest hole of it are kept) and every chunk in that range is placed by its own
     * timestamp, which is right but costs the decoded audio waiting at each one. Counted in {@code holeOverflows}.
     */
    private void markHoleAfter(long micros) {
        if (micros != Long.MIN_VALUE) {
            // Timestamps are the server's. While the clock is not synchronised nothing can be told, and no real chunk is
            // later than the corrected server time plus 5 s (what the scheduler accepts): a later mark could only be
            // made by a server that wants the stream to be re-anchored at every chunk (review S15 of Group 8).
            if (!offsets.isSynchronized()) {
                return;
            }
            micros = Math.min(micros, clock.nowMicros() + offsets.offsetMicros() + HOLE_FUTURE_LIMIT_MICROS);
        }
        if (holes.size() >= MAX_HOLES && !holes.contains(micros)) {
            holeOverflows++;
            overflowFrom = Math.min(overflowFrom, micros);
            overflowUntil = Math.max(overflowUntil, micros);
            return;
        }
        holes.add(micros);
        trace.add(clock.nowMicros(), TraceKind.HOLE_MARKED, holes.size());
    }

    /** The whole stream starts over (a header, a lost connection, a new epoch): the holes of the old one mean nothing. */
    private void forgetHoles() {
        holes.clear();
        overflowFrom = Long.MAX_VALUE;
        overflowUntil = Long.MIN_VALUE;
    }

    private void drainDue() {
        long dropsBefore = schedulerDrops();
        List<ChunkScheduler.ScheduledChunk> dueChunks = scheduler.releaseDue();
        if (schedulerDrops() != dropsBefore) {
            markHoleAfter(Long.MIN_VALUE); // chunks that waited became late: they were older than every chunk now due
        }
        for (ChunkScheduler.ScheduledChunk due : dueChunks) {
            if (terminal) {
                return;
            }
            process(due.getChunk());
        }
    }

    private void process(WireChunkMessage chunk) {
        if (decoder == null) {
            return;
        }
        boolean pcmCodec = header.getCodec() == Codec.PCM;
        if (!pcmCodec) {
            readFlacPosition(chunk);
            noteFlacTimestamp(chunk.timestampMicros());
        }
        if (!holes.isEmpty() || overflowFrom != Long.MAX_VALUE) {
            // a flac chunk before this one never got here: the frame counting can not see the hole, the timestamps can.
            // Every hole below this chunk is dealt with by one re-anchoring here; holes above it stay for their own chunk.
            long timestamp = chunk.timestampMicros();
            boolean after = false;
            SortedSet<Long> below = holes.headSet(timestamp);
            if (!below.isEmpty()) {
                below.clear();
                after = true;
            }
            if (overflowFrom < timestamp) {
                after = true;
                if (timestamp > overflowUntil) {
                    overflowFrom = Long.MAX_VALUE;
                    overflowUntil = Long.MIN_VALUE;
                }
            }
            if (after && !pcmCodec && anchorValid) {
                recoverHole();
            }
        }
        byte[] pcm;
        try {
            pcm = decoder.decode(chunk.getPayload());
            consecutiveDecodeFailures = 0;
        } catch (DecoderException | RuntimeException e) {
            flacMap = FLAC_MAP_BROKEN; // a chunk went in and nothing came out: the frames held back are not known any more
            boolean oversized = e instanceof DecoderException
                    && ((DecoderException) e).getReason() == DecoderException.Reason.OVERSIZED;
            if (oversized) {
                droppedOversized++;
            } else {
                decodeFailures++;
            }
            if (!pcmCodec && anchorValid) {
                recoverHole();
            }
            // a platform decoder that threw is often unusable until it is made anew (a burst of chunks after a stall of the
            // source then failed 8 times in 70 ms and ended the session): start it afresh before the next chunk
            try {
                decoder.reset();
            } catch (RuntimeException ignored) {
                // the next chunk fails again and the limits below end the session
            }
            // an oversized chunk counts as a failure for the limit: it makes the platform decoder start anew, and a real
            // server never sends one (security review W5 of Group 8)
            if (noteDecoderFailure() || (!oversized && ++consecutiveDecodeFailures >= cfg.maxConsecutiveDecodeFailures)) {
                fail(EngineFailure.DECODER_FAILED);
            }
            return;
        }
        int frames = pcm.length / outFrameBytes;
        flacCallFrames = frames;
        if (!pcmCodec) {
            flacDecodedFrames += frames;
        }
        if (frames == 0) {
            if (!pcmCodec && !anchorValid && !candidateValid) {
                // a decoder that is a chunk behind: the stream starts at the first chunk, not at the first output
                candidateValid = true;
                candidateServerMicros = chunk.timestampMicros() - heldMicros();
            }
            return;
        }
        if (frames > maxChunkFrames) {
            droppedOversized++;
            if (!pcmCodec && anchorValid) {
                recoverHole();
            }
            if (noteDecoderFailure()) {
                fail(EngineFailure.DECODER_FAILED);
            }
            return;
        }
        if (fifoFrames + frames > maxFifoFrames) {
            droppedFifoFull++;
            if (!pcmCodec && anchorValid) {
                recoverHole();
            }
            return;
        }
        long start;
        boolean exact = false;
        if (!anchorValid) {
            newAnchor(chunk, pcmCodec);
            start = 0;
            exact = true;
        } else {
            if (nextExpectedFrame > cfg.rebaseFrames) {
                rebaseTimeline();
            }
            long difference = chunk.timestampMicros() - anchorServerMicros;
            // only a guard against overflow of difference * rate; continuity is judged by the gap between chunks below
            if (Math.abs(difference) > cfg.maxAnchorDifferenceMicros) {
                timelineResyncs++;
                dropTimeline();
                newAnchor(chunk, pcmCodec);
                start = 0;
                exact = true;
            } else if (pcmCodec) {
                long declared = Math.floorDiv(difference * rate, 1_000_000L);
                long gap = declared - nextExpectedFrame;
                long tolerance = (long) cfg.continuityToleranceMs * rate / 1000L;
                if (Math.abs(gap) <= tolerance) {
                    start = nextExpectedFrame;
                } else if (gap > tolerance) {
                    if (gap * 1000L / rate > cfg.maxGapFillMs) {
                        timelineResyncs++;
                        noteResume(gap * 1000L / rate, 1);
                        dropTimeline();
                        newAnchor(chunk, pcmCodec);
                        start = 0;
                    } else {
                        gapsFilled++;
                        if (gap * 1000L / rate >= 300) {
                            noteResume(gap * 1000L / rate, 2);
                        }
                        start = declared;
                    }
                    exact = true;
                } else {
                    long overlap = -gap;
                    droppedOverlap++;
                    if (overlap * 1000L / rate > cfg.maxGapFillMs) {
                        // far in the past: the timestamps went back (a restarted stream), not an overlap of chunks
                        timelineResyncs++;
                        noteResume(overlap * 1000L / rate, 1);
                        dropTimeline();
                        newAnchor(chunk, pcmCodec);
                        fifo.addLast(new Block(pcm, frames, 0, true));
                        fifoFrames += frames;
                        nextExpectedFrame = frames;
                        chunksPlayed++;
                        return;
                    }
                    if (overlap >= frames) {
                        return;
                    }
                    int cut = (int) overlap;
                    byte[] trimmed = new byte[(frames - cut) * outFrameBytes];
                    System.arraycopy(pcm, cut * outFrameBytes, trimmed, 0, trimmed.length);
                    pcm = trimmed;
                    frames -= cut;
                    start = nextExpectedFrame;
                }
            } else {
                // flac: placed by counting frames; the guard sees a shift against the timestamps (a stall of the source)
                // the guard is fed with exact positions only: positions counted from the decoded frames would turn the
                // hold of a decoder into a "stall" and the silence for it is never taken back (review W1, owner's trace of 8j)
                long fill = 0;
                if (flacGuardActive() && flacChunkPositionValid) {
                    long skew = chunk.timestampMicros() - flacChunkPosition * 1_000_000L / rate;
                    fill = flacGuard.onChunk(skew);
                }
                if (fill == FlacTimeGuard.REANCHOR) {
                    // the stream turned out later than its stamps (a wrong fill, a clock that went back): place it anew by
                    // the stamps; nothing is skipped to make up for it
                    flacReanchors++;
                    flacReanchoredMicros = flacGuard.lastUndoMicros();
                    timelineResyncs++;
                    trace.add(clock.nowMicros(), TraceKind.FLAC_REANCHOR, flacReanchoredMicros / 1000L, flacReanchors);
                    dropTimeline();
                    newAnchor(chunk, pcmCodec);
                    start = 0;
                    exact = true;
                } else if (fill > cfg.maxGapFillMs * 1000L) {
                    timelineResyncs++;
                    noteResume(fill / 1000L, 1);
                    dropTimeline();
                    newAnchor(chunk, pcmCodec);
                    start = 0;
                    exact = true;
                } else if (fill > 0) {
                    flacShiftFills++;
                    flacShiftFilledMicros += fill;
                    if (fill >= 300_000L) {
                        noteResume(fill / 1000L, 2);
                    }
                    flacLastFillMs = fill / 1000L;
                    flacLastFillChunks = flacChunksSinceAnchor;
                    trace.add(clock.nowMicros(), TraceKind.FLAC_SHIFT, fill / 1000L, flacShiftFills, flacGuard.lastReason());
                    trace.add(clock.nowMicros(), TraceKind.FLAC_FILL_DETAIL, flacGuard.lastExcessMicros(), flacGuard.band(),
                            flacChunksSinceAnchor);
                    start = nextExpectedFrame + fill * rate / 1_000_000L;
                    exact = true;
                } else {
                    start = nextExpectedFrame;
                }
            }
        }
        fifo.addLast(new Block(pcm, frames, start, exact));
        fifoFrames += frames;
        nextExpectedFrame = start + frames;
        chunksPlayed++;
    }

    /** The jump of the timestamps (ms) that places a flac stream anew when no guard looks at it (the rule of Group 8h). */
    private static final long FLAC_GAP_WITHOUT_GUARD_MS = 300;
    private static final int FLAC_MAP_WAITING = 0;
    private static final int FLAC_MAP_VALID = 1;
    private static final int FLAC_MAP_BROKEN = 2;

    /** The decoder starts anew (a header, a reset): what it held back is gone and the mapping of frames to positions starts over. */
    private void decoderWasReset() {
        flacMap = FLAC_MAP_WAITING;
        flacMapBase = 0;
        flacDecodedFrames = 0;
    }

    /**
     * The guard acts only on positions read from the frame headers, and only when it is switched on.
     */
    private boolean flacGuardActive() {
        return cfg.flacTimeGuard && flacPositions == POSITIONS_HEADERS;
    }

    /**
     * Reads the position of the encoder from the FLAC frame header at the start of the chunk (see {@link FlacFrameHeader}).
     * A chunk whose header does not read is not used for the guard (counted); three in a row, and the engine goes back to
     * counting decoded frames until the next codec header, and the guard is off meanwhile.
     */
    private void readFlacPosition(WireChunkMessage chunk) {
        flacChunkPositionValid = false;
        if (flacPositions == POSITIONS_COUNT) {
            return;
        }
        byte[] payload = chunk.getPayload();
        FlacFrameHeader frame = FlacFrameHeader.parse(payload, 0, payload.length);
        boolean usable = frame.isValid() && (frame.getSampleRate() == 0 || frame.getSampleRate() == rate)
                && frame.getFirstSample() <= MAX_FLAC_POSITION;
        if (!usable) {
            flacPositionRefusals++;
            if (++flacConsecutiveRefusals >= MAX_CONSECUTIVE_REFUSALS) {
                flacPositions = POSITIONS_COUNT;
                flacGuard.reset();
                trace.add(clock.nowMicros(), TraceKind.FLAC_POSITIONS, 0, flacPositionRefusals);
            }
            return;
        }
        flacConsecutiveRefusals = 0;
        flacChunksSinceAnchor++;
        if (flacPositions == POSITIONS_UNKNOWN) {
            flacPositions = POSITIONS_HEADERS;
            trace.add(clock.nowMicros(), TraceKind.FLAC_POSITIONS, 1, flacPositionRefusals);
        }
        flacPositionChunks++;
        flacChunkPosition = frame.getFirstSample();
        flacChunkPositionValid = true;
        if (flacMap == FLAC_MAP_WAITING) {
            flacMapBase = flacChunkPosition;
            flacDecodedFrames = 0;
            flacMap = FLAC_MAP_VALID;
        }
    }

    /**
     * How much audio the decoder holds back when the chunk being processed has been fed to it, in microseconds: the first
     * frame it gives back now is that much before the start of this chunk. 0 when it is not known (counting frames, or a chunk
     * was lost since the decoder started). With it a stream that is placed anew starts at the right stamp whatever the
     * latency of the decoder.
     */
    private long heldMicros() {
        if (flacPositions != POSITIONS_HEADERS || !flacChunkPositionValid || flacMap != FLAC_MAP_VALID) {
            return 0;
        }
        long held = flacChunkPosition - flacMapBase - (flacDecodedFrames - flacCallFrames);
        if (held < 0 || held > rate) { // more than a second held back is no decoder: the frames fed and given do not match
            flacMap = FLAC_MAP_BROKEN;
            return 0;
        }
        return held * 1_000_000L / rate;
    }

    /**
     * A flac chunk is placed after the one before by counting frames (the decoder's output does not line up with the
     * chunks), which can not see that the source paused: the next chunks would be due the pause earlier than the output
     * can play them (the owner's trace: late by 7.6 s and 9.86 s, everything skipped, no sound). The timestamps can: when
     * a chunk is not where the spacing of the stream says, the timeline is dropped and the chunk is placed by its own
     * timestamp.
     */
    private void noteFlacTimestamp(long timestamp) {
        long previous = lastChunkMicros;
        lastChunkMicros = timestamp;
        if (previous == Long.MIN_VALUE) {
            return;
        }
        long delta = timestamp - previous;
        long off = delta - chunkSpacingMicros;
        // stalls shorter than flacGapMs are the guard's; without it (no readable frame headers, or switched off) the engine
        // does what it did before the guard: a jump of 300 ms or more places the stream anew
        long limit = flacGuardActive() ? cfg.flacGapMs : Math.min(cfg.flacGapMs, FLAC_GAP_WITHOUT_GUARD_MS);
        if (Math.abs(off) <= limit * 1000L) {
            if (delta > 0 && delta <= 2_000_000L) {
                chunkSpacingMicros = delta;
            }
            return;
        }
        if (anchorValid) {
            timelineResyncs++;
            noteResume(Math.abs(off) / 1000L, 1);
            dropTimeline();
        }
    }

    private void noteResume(long gapMs, int action) {
        long now = clock.nowMicros();
        streamResumes++;
        lastResumeGapMs = gapMs;
        lastResumeToAudioMs = -1;
        resumePendingSince = now;
        trace.add(now, TraceKind.STREAM_RESUMED, gapMs, action);
    }

    /** Records a chunk the decoder could not take; true when there were more than the limit in the last 60 s. */
    private boolean noteDecoderFailure() {
        long now = clock.nowMicros();
        while (!decoderFailureTimes.isEmpty() && now - decoderFailureTimes.peekFirst() > RESTART_WINDOW_MICROS) {
            decoderFailureTimes.pollFirst();
        }
        decoderFailureTimes.addLast(now);
        return decoderFailureTimes.size() > cfg.maxDecoderFailuresPerMinute;
    }

    private void newAnchor(WireChunkMessage chunk, boolean pcmCodec) {
        anchorValid = true;
        anchorServerMicros = !pcmCodec && candidateValid ? candidateServerMicros : chunk.timestampMicros() - (pcmCodec ? 0 : heldMicros());
        candidateValid = false;
        nextExpectedFrame = 0;
        flacGuard.reset();
        flacChunksSinceAnchor = 0;
    }

    /**
     * A flac chunk is missing (dropped, failed, lost): the frames that follow would be placed one chunk too early for good.
     * The timeline is dropped so that the next chunk is placed exactly by its timestamp (the output is left alone).
     */
    private void recoverHole() {
        flacMap = FLAC_MAP_BROKEN;
        streamHolesRecovered++;
        trace.add(clock.nowMicros(), TraceKind.HOLE_RECOVERED, streamHolesRecovered);
        dropTimeline();
    }

    /**
     * Moves the anchor forward by whole seconds of frames, in place and exactly (a whole number of seconds is a whole
     * number of microseconds and of frames), so the frame counts stay small however long the session runs. The play
     * time of every frame and the continuity test are unchanged by it; nothing is dropped or realigned.
     */
    private void rebaseTimeline() {
        long seconds = nextExpectedFrame / rate;
        if (seconds < 1) {
            return;
        }
        long shiftFrames = seconds * rate;
        anchorServerMicros += seconds * 1_000_000L;
        nextExpectedFrame -= shiftFrames;
        for (Block block : fifo) {
            block.start -= shiftFrames;
        }
        timelineRebases++;
    }

    /** Forgets the timeline: queued audio, the anchor and the alignment. The output is left as it is. */
    private void dropTimeline() {
        fifo.clear();
        fifoFrames = 0;
        anchorValid = false;
        candidateValid = false;
        nextExpectedFrame = 0;
        flacGuard.reset();
        skippedSinceInTolerance = 0;
        aligned = false;
        alignStartTraced = false;
        stepTraced = false;
        stepping = false;
        pending = null;
        drift.reset();
        lastDriftRevision = -1;
        hardLateReports = 0;
        suspectSinceMicros = -1;
    }

    // ---- the output

    private void pump(long now) {
        pollPosition(now);
        checkUnderruns(now);
        checkStall(now);
        if (terminal) {
            return;
        }
        if (!tracker.isValid() && sinkStarted && now - sinkStartedAtMicros > cfg.positionTimeoutMs * 1000L) {
            fail(EngineFailure.NO_PLAYBACK_POSITION);
            return;
        }
        if (pending != null && !writePending(now)) {
            return;
        }
        for (int i = 0; i < cfg.maxBlocksPerTick && !terminal; i++) {
            if (tracker.isValid()) {
                long ahead = tracker.presentationMicros(writtenFrames) - now;
                if (ahead >= maxAheadMicros) {
                    break;
                }
                if (aligned && ahead < -cfg.underrunSlackMs * 1000L) {
                    underruns++; // we were too late with the data: the output ran dry without saying so
                    flushForRecovery(now, FlushReason.WRITER_BEHIND);
                    continue;
                }
            } else if (writtenFrames >= prefillFrames && !priming(now)) {
                break;
            }
            if (!nextOutput(now)) {
                continue; // the state changed (a skip, a flush); look again
            }
            if (!writeOutput(now)) {
                break;
            }
        }
    }

    /**
     * True while the output has not given any position although it has been playing for a while: then it is probably
     * still waiting for more data (a start threshold we do not know), so more silence is queued until it is full. The
     * silence is aligned over later like the prefill.
     */
    private boolean priming(long now) {
        boolean prime = sinkStarted && now - sinkStartedAtMicros >= cfg.primeAfterMs * 1000L;
        if (prime && !primeTraced) {
            primeTraced = true;
            trace.add(now, TraceKind.PRIME, writtenFrames, sink.startThresholdFrames());
        }
        return prime;
    }

    private void pollPosition(long now) {
        boolean calm = aligned && hardLateReports == 0 && suspectSinceMicros < 0 && !tracker.stepLooksStalled()
                && Math.abs(lastDrift) <= cfg.gradualLimitMs * 1000L;
        long interval = (calm ? cfg.positionPollSlowMs : cfg.positionPollFastMs) * 1000L;
        if (now - lastPositionPollMicros >= interval) {
            lastPositionPollMicros = now;
            long heldBefore = tracker.outlierCount();
            long pollStarted = clock.nowMicros();
            PlaybackPosition position = sink.position();
            long pollTook = Math.max(0, clock.nowMicros() - pollStarted);
            maxPollMicros = Math.max(maxPollMicros, pollTook);
            maxPollMicrosSecond = Math.max(maxPollMicrosSecond, pollTook);
            if (tracker.update(position, writtenFrames, now)) {
                if (now - lastPositionTraceMicros >= 250_000L) {
                    lastPositionTraceMicros = now;
                    trace.add(now, TraceKind.POSITION, position.getFrames(), tracker.ageMicros(now) / 1000L,
                            writtenFrames - position.getFrames());
                }
            } else if (tracker.outlierCount() != heldBefore && position != null) {
                trace.add(now, TraceKind.POSITION_HELD, position.getFrames(), (now - position.getPresentedAtMicros()) / 1000L);
            } else if (position != null && (position.getFrames() > writtenFrames || position.getFrames() < 0)
                    && now - lastRefusedTraceMicros >= 1_000_000L) {
                lastRefusedTraceMicros = now; // more frames played than written: the counter is not the one we think
                trace.add(now, TraceKind.POSITION_REFUSED, position.getFrames(), writtenFrames,
                        (now - position.getPresentedAtMicros()) / 1000L);
            }
            traceSummary(now);
        }
    }

    /** Once per second: the drift, the position reports and the queues. */
    private void traceSummary(long now) {
        if (now - lastSummaryTraceMicros < 1_000_000L) {
            return;
        }
        lastSummaryTraceMicros = now;
        long ahead = tracker.isValid() && rate > 0 ? (tracker.presentationMicros(writtenFrames) - now) / 1000L : -1;
        trace.add(now, TraceKind.DRIFT, lastDrift, aligned ? 1 : 0, ahead);
        if (ahead >= 0) {
            aheadEmaMs = aheadEmaMs < 0 ? ahead : (aheadEmaMs * 3 + ahead) / 4;
        }
        if (underrunRisesSinceTrace > 0) {
            trace.add(now, TraceKind.UNDERRUN, underrunRisesSinceTrace, sink.underrunCount(), aligned ? 1 : 0);
            underrunRisesSinceTrace = 0;
        }
        de.yaacc.multiroom.protocol.SnapcastConnection.Stats c = connectionStats;
        if (c != null) {
            trace.add(now, TraceKind.FRAMES, c.framesTime, c.framesSettings + c.framesHeader, c.framesChunk);
            trace.add(now, TraceKind.BYTES, c.bytesIn, c.lastChunkAgoMs, c.framesError + c.framesOther);
        }
        trace.add(now, TraceKind.POLLS, tracker.acceptedCount(), tracker.rejectedCount(), tracker.outlierCount());
        trace.add(now, TraceKind.LOOP, ticksSecond, maxTickGapMicrosSecond / 1000L, maxWriteMicrosSecond);
        trace.add(now, TraceKind.WRITES, writesSecond, shortWritesSecond, worstShortWriteSecond);
        trace.add(now, TraceKind.CALLS, maxTickMicrosSecond, maxChunkMicrosSecond, maxPollMicrosSecond);
        maxTickMicrosSecond = 0;
        maxChunkMicrosSecond = 0;
        maxPollMicrosSecond = 0;
        if (stepsSecond > 0) {
            trace.add(now, TraceKind.STEPS, stepsSecond, stepPadSecond, stepSkipSecond);
            stepsSecond = 0;
            stepPadSecond = 0;
            stepSkipSecond = 0;
        }
        if (correctionDroppedSecond + correctionRepeatedSecond > 0) {
            trace.add(now, TraceKind.CORRECTIONS, correctionDroppedSecond, correctionRepeatedSecond, correctionLargestSecond);
        }
        ticksSecond = 0;
        maxTickGapMicrosSecond = 0;
        maxWriteMicrosSecond = 0;
        writesSecond = 0;
        shortWritesSecond = 0;
        worstShortWriteSecond = 0;
        correctionDroppedSecond = 0;
        correctionRepeatedSecond = 0;
        correctionLargestSecond = 0;
        trace.add(now, TraceKind.QUEUE, rate > 0 ? fifoFrames * 1000L / rate : 0, ahead, scheduler.queuedChunks());
    }

    /**
     * The platform's underrun counter says that the output ran short of data. On a deep-buffer output (Nothing A142,
     * Android 16: AudioFlinger latency 128 ms, notification period 2048 frames) it rises when the app keeps less than the
     * mixer needs queued, with real little breaks and a position that does not stall for long. A rise therefore means
     * one of two things, told apart by the position within {@code underrunConfirmMs}: the output stood still or holds less
     * than {@code underrunAheadMs} (a real dry-out: flush and align again), or it is fine (the cushion is too thin: the
     * write-ahead is raised by {@code writeAheadStepMs}, at most once per {@code writeAheadCooldownMs}, up to
     * {@code writeAheadMaxMs}, and never lowered during the session). Nothing is flushed for a thin cushion.
     */
    private void checkUnderruns(long now) {
        int count = sink.underrunCount();
        if (count > baselineUnderruns) {
            int delta = count - baselineUnderruns;
            underruns += delta;
            underrunRisesSinceTrace += delta;
            risesSinceRaise += delta;
            baselineUnderruns = count;
            if (aligned && suspectSinceMicros < 0) {
                suspectSinceMicros = now;
            }
        }
        if (suspectSinceMicros < 0) {
            return;
        }
        if (!aligned) {
            suspectSinceMicros = -1;
        } else if (starvationEvidence(now)) {
            suspectSinceMicros = -1;
            underrunsCorroborated++;
            trace.add(now, TraceKind.UNDERRUN_JUDGED, 1, 0, aheadMs(now));
            raiseWriteAhead(now);
            flushForRecovery(now, FlushReason.UNDERRUN);
        } else if (now - suspectSinceMicros >= cfg.underrunConfirmMs * 1000L) {
            suspectSinceMicros = -1;
            underrunRisesThin++;
            trace.add(now, TraceKind.UNDERRUN_JUDGED, 2, risesSinceRaise, aheadMs(now));
            raiseWriteAhead(now);
        }
    }

    /** The output wants more queued than it has: ask for more, bounded and not more often than the cooldown allows. */
    private void raiseWriteAhead(long now) {
        if (!cfg.adaptiveWriteAhead || effectiveAheadMs >= cfg.writeAheadMaxMs
                || now - lastWriteAheadRaiseMicros < cfg.writeAheadCooldownMs * 1000L) {
            return;
        }
        int before = effectiveAheadMs;
        effectiveAheadMs = Math.min(cfg.writeAheadMaxMs, effectiveAheadMs + cfg.writeAheadStepMs);
        maxAheadMicros = effectiveAheadMs * 1000L;
        lastWriteAheadRaiseMicros = now;
        writeAheadRaises++;
        trace.add(now, TraceKind.WRITE_AHEAD_RAISED, effectiveAheadMs, risesSinceRaise, before);
        risesSinceRaise = 0;
    }

    private boolean starvationEvidence(long now) {
        if (!tracker.isValid()) {
            return false;
        }
        return tracker.stalled(now) || tracker.presentationMicros(writtenFrames) - now <= cfg.underrunAheadMs * 1000L;
    }

    private long aheadMs(long now) {
        return tracker.isValid() && rate > 0 ? (tracker.presentationMicros(writtenFrames) - now) / 1000L : -1;
    }

    /** The output stood still although it holds data (it froze): flush and realign, as for any other lost output. */
    private void checkStall(long now) {
        if (aligned && tracker.isValid() && tracker.stalled(now)) {
            flushForRecovery(now, FlushReason.POSITION_STALL);
        }
    }

    private void flushForRecovery(long now, FlushReason reason) {
        if (now - lastFlushAtMicros < cfg.minFlushIntervalMs * 1000L) {
            flushesSuppressed++;
            dropTimeline();
            return;
        }
        flushSink(now, reason);
    }

    private void flushSink(long now, FlushReason reason) {
        lastFlushAtMicros = now;
        trace.add(now, TraceKind.FLUSH, reason.ordinal(), writtenFrames, lastDrift);
        if (sinkStarted || writtenFrames > 0) {
            flushes++; // a fresh output that never ran is not a flush worth reporting
            flushesByReason[reason.ordinal()]++;
        }
        if (sinkOpen && (sinkStarted || writtenFrames > 0)) {
            sink.flush();
            baselineUnderruns = sink.underrunCount();
        }
        sinkStarted = false;
        primeTraced = false;
        writtenFrames = 0;
        tracker.reset(now);
        lastPositionPollMicros = Long.MIN_VALUE / 2;
        switch (reason) {
            case HARD_RESYNC:
            case UNDERRUN:
            case WRITER_BEHIND:
            case POSITION_STALL:
                keepTimeline(); // only the output was lost: the decoded audio is still on its timeline
                break;
            default:
                dropTimeline(); // another stream or a new connection: whatever is queued belongs to the old one
                break;
        }
    }

    /**
     * After a flush of the output alone: the decoded audio and the anchor stay, so the next write continues the stream
     * where the output left it. Only the alignment is redone (from the first position the new output gives): the audio that
     * was in the output is lost, the rest is padded or skipped exactly to its time, which costs the least gap a flush can.
     */
    private void keepTimeline() {
        aligned = false;
        alignStartTraced = false;
        stepTraced = false;
        stepping = false;
        pending = null;
        drift.reset();
        lastDriftRevision = -1;
        hardLateReports = 0;
        suspectSinceMicros = -1;
    }

    private long targetMicros(long streamFrame) {
        long serverPlay = anchorServerMicros + Math.floorDiv(streamFrame * 1_000_000L, (long) rate)
                + bufferMs * 1000L - totalLatencyMs() * 1000L;
        return serverPlay - offsets.offsetMicros();
    }

    private int framesFor(long micros) {
        long frames = (Math.min(micros, MAX_FRAMES_FOR_MICROS) * rate + 500_000L) / 1_000_000L;
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE, frames));
    }

    /** Decides the next output (silence, a skip, or audio); true when {@code out*} holds something to write. */
    private boolean nextOutput(long now) {
        if (!tracker.isValid()) {
            outSilence(blockFrames);
            return true;
        }
        Block head = fifo.peekFirst();
        if (head == null) {
            outSilence(blockFrames);
            return true;
        }
        if (!aligned && !offsets.isSettled()) {
            // the clock estimate still moves (a few samples only): aligning to it would be aligning to a guess that
            // changes tens of milliseconds a second later; the output is kept fed with silence meanwhile
            outSilence(blockFrames);
            return true;
        }
        long raw = tracker.presentationMicros(writtenFrames) - targetMicros(head.start + head.consumed);
        lastDrift = raw;
        boolean exact = head.exact || !aligned;
        if (exact) {
            if (!aligned && !alignStartTraced && (raw < -cfg.alignToleranceMicros || raw > cfg.alignToleranceMicros)) {
                alignStartTraced = true;
                trace.add(now, TraceKind.ALIGN_START, raw, writtenFrames, fifoFrames * 1000L / Math.max(1, rate));
            }
            if (raw < -cfg.alignToleranceMicros) {
                if (-raw > cfg.maxPadMs * 1000L) {
                    dropTimeline(); // too far ahead to wait for
                    return false;
                }
                int pad = Math.min(blockFrames, framesFor(-raw));
                if (aligned) {
                    stepsWhilePlaying++;
                    stepsWhilePlayingFrames += pad;
                    stepsSecond++;
                    stepPadSecond += pad;
                    trace.add(now, TraceKind.STEP_PLAYING, pad, 0, raw);
                }
                if (!stepTraced) {
                    stepTraced = true;
                    trace.add(now, TraceKind.ALIGN_STEP, pad, 0, raw);
                }
                stepPadded += pad;
                outSilence(pad);
                return true;
            }
            if (raw > cfg.maxSkipMs * 1000L) {
                // Throwing away more than this because the stream "is late" is never right (the anchor is wrong): the
                // timeline starts anew and the next chunk is placed by its own timestamp.
                timelineResyncs++;
                noteResume(raw / 1000L, 3);
                dropTimeline();
                return false;
            }
            if (raw > cfg.alignToleranceMicros) {
                boolean suspicious = aligned && raw > cfg.hardResyncMs * 1000L;
                if (suspicious) {
                    // One report that says "late" may be a stale or odd one: act only when several fresh ones agree.
                    if (tracker.revision() != hardLateRevision) {
                        hardLateRevision = tracker.revision();
                        hardLateReports++;
                        trace.add(now, TraceKind.HARD_LATE, raw, hardLateReports);
                    }
                    if (hardLateReports >= cfg.hardResyncReports) {
                        if (now - lastFlushAtMicros >= cfg.minFlushIntervalMs * 1000L) {
                            lastHardResyncDriftMicros = raw;
                            flushSink(now, FlushReason.HARD_RESYNC); // the output holds old audio that is late
                            return false;
                        }
                        // confirmed, but a flush just happened: skip over the lateness instead (below)
                    } else {
                        // not confirmed yet: play on as the position was before, do not skip audio on one report
                        return writeNext(head, now);
                    }
                } else {
                    hardLateReports = 0;
                }
                int skip = Math.min(framesFor(raw), head.remaining());
                skippedSinceInTolerance += skip;
                if (skippedSinceInTolerance > (long) cfg.maxSkipMs * rate / 1000L) {
                    // More than maxSkipMs thrown away since the stream was last on its time and it is still late: the
                    // anchor is wrong (the review's C1: one chunk skipped per chunk that arrives, for ever). Place the
                    // next chunk by its own timestamp.
                    timelineResyncs++;
                    noteResume(raw / 1000L, 3);
                    dropTimeline();
                    return false;
                }
                if (aligned) {
                    stepsWhilePlaying++;
                    stepsWhilePlayingFrames += skip;
                    stepsSecond++;
                    stepSkipSecond += skip;
                    trace.add(now, TraceKind.STEP_PLAYING, 0, skip, raw);
                }
                if (!stepTraced) {
                    stepTraced = true;
                    trace.add(now, TraceKind.ALIGN_STEP, 0, skip, raw);
                }
                head.consumed += skip;
                fifoFrames -= skip;
                stepSkipped += skip;
                if (head.remaining() == 0) {
                    fifo.pollFirst();
                }
                return false;
            }
            head.exact = false;
            stepping = false;
            skippedSinceInTolerance = 0;
            hardLateReports = 0;
            if (!aligned) {
                trace.add(now, TraceKind.ALIGNED, raw, stepPadded, stepSkipped);
                aligned = true;
                drift.reset();
                lastDriftRevision = tracker.revision();
            }
        } else {
            if (stepping) {
                head.exact = true; // the step goes on until it is done, not one block per judgement
                return false;
            }
            long limit = cfg.gradualLimitMs * 1000L;
            if (tracker.revision() != lastDriftRevision) {
                lastDriftRevision = tracker.revision();
                drift.addMeasurement(raw);
            }
            // A step (an exact pad or skip: audible) only for a drift that the median of the last measurements shows; one
            // noisy report (the age of a position jitters by tens of ms) must not cut the stream.
            // A single report decides nothing (its age jitters by tens of ms): without enough measurements (a step resets
            // them) the drift is not judged. Only a lateness of more than the hard bound acts at once, and then through
            // the exact path, which wants several fresh reports before it flushes.
            long judged = drift.isReady() ? drift.smoothedMicros() : 0;
            // Far too late (the output holds old audio): the exact path at once, it asks for several fresh reports itself
            boolean farLate = raw > cfg.hardResyncMs * 1000L;
            if (farLate || judged > limit || judged < -limit) {
                head.exact = true; // a step: done exactly, not frame by frame
                stepping = true;
                drift.reset(); // what was measured before the step says nothing about the output after it
                return false;
            }
            hardLateReports = 0;
        }
        return writeNext(head, now);
    }

    /** Outputs the next block of the head of the queue (with the gradual correction). */
    private boolean writeNext(Block head, long now) {
        int n = Math.min(blockFrames, head.remaining());
        int correction = drift.plan(n, rate);
        int fb = outFrameBytes;
        if (correction == 0) {
            outData = head.pcm;
            outOffset = head.consumed * fb;
            outLength = n * fb;
        } else {
            byte[] corrected = cfg.smoothCorrections
                    ? FrameCorrector.applySmooth(head.pcm, head.consumed * fb, n, fb / 2, correction)
                    : FrameCorrector.apply(head.pcm, head.consumed * fb, n, fb, correction);
            int used = n - corrected.length / fb; // positive: dropped
            if (used > 0) {
                correctionDropped += used;
            } else {
                correctionRepeated -= used;
            }
            drift.applied(used * 1_000_000L / rate);
            correctionBlocks++;
            long size = Math.abs(used);
            correctionLargestBlock = Math.max(correctionLargestBlock, size);
            correctionLargestSecond = Math.max(correctionLargestSecond, size);
            if (used > 0) {
                correctionDroppedSecond += used;
            } else {
                correctionRepeatedSecond -= used;
            }
            outData = corrected;
            outOffset = 0;
            outLength = corrected.length;
        }
        head.consumed += n;
        fifoFrames -= n;
        if (head.remaining() == 0) {
            fifo.pollFirst();
        }
        lastAudioWrittenMicros = now;
        if (resumePendingSince >= 0) {
            lastResumeToAudioMs = (now - resumePendingSince) / 1000L;
            trace.add(now, TraceKind.FIRST_AUDIO, lastResumeToAudioMs);
            resumePendingSince = -1;
        }
        return true;
    }

    private void outSilence(int frames) {
        outData = silence;
        outOffset = 0;
        outLength = Math.min(frames, blockFrames) * outFrameBytes;
    }

    /** @return false when the output is full (the rest waits in {@code pending}) */
    private boolean writeOutput(long now) {
        int took = write(outData, outOffset, outLength, now);
        if (terminal) {
            return false;
        }
        if (took < outLength) {
            int rest = outLength - took;
            pending = new byte[rest];
            System.arraycopy(outData, outOffset + took, pending, 0, rest);
            pendingOffset = 0;
            return false;
        }
        return true;
    }

    private boolean writePending(long now) {
        int left = pending.length - pendingOffset;
        int took = write(pending, pendingOffset, left, now);
        if (terminal) {
            return false;
        }
        if (took < left) {
            pendingOffset += took;
            return false;
        }
        pending = null;
        return true;
    }

    private int write(byte[] data, int offset, int length, long now) {
        try {
            long startedAt = clock.nowMicros();
            int took = sink.write(data, offset, length);
            long duration = Math.max(0, clock.nowMicros() - startedAt);
            maxWriteMicros = Math.max(maxWriteMicros, duration);
            maxWriteMicrosSecond = Math.max(maxWriteMicrosSecond, duration);
            writesTotal++;
            writesSecond++;
            took = Math.max(0, Math.min(length, took)) / outFrameBytes * outFrameBytes;
            if (took < length) {
                long missing = (length - took) / outFrameBytes;
                shortWrites++;
                shortWritesSecond++;
                shortWriteFramesMissing += missing;
                worstShortWriteFrames = Math.max(worstShortWriteFrames, missing);
                worstShortWriteSecond = Math.max(worstShortWriteSecond, missing);
            }
            if (took > 0) {
                writtenFrames += took / outFrameBytes;
                if (!sinkStarted) {
                    trace.add(now, TraceKind.FIRST_WRITE, took / outFrameBytes, sink.startThresholdFrames());
                    sink.start();
                    sinkStarted = true;
                    sinkStartedAtMicros = now;
                    trace.add(now, TraceKind.PLAY, writtenFrames, sink.startThresholdFrames());
                }
            }
            return took;
        } catch (AudioSinkException e) {
            trace.add(now, TraceKind.WRITE_FAILED, e.getReason().ordinal());
            fail(EngineFailure.SINK_FAILED);
            return 0;
        }
    }

    // ---- state and status

    private void updateState(long now) {
        if (terminal || connectionLost) {
            return;
        }
        if (header == null) {
            state = EngineState.WAITING_FOR_STREAM;
        } else if (aligned && now - lastAudioWrittenMicros < 2_000_000L) {
            state = EngineState.PLAYING;
        } else if (!fifo.isEmpty() || (!aligned && anchorValid)) {
            state = EngineState.ALIGNING;
        } else {
            state = EngineState.BUFFERING;
        }
    }

    /** The event trace (thread safe; it outlives the engine's session in the last status). */
    public EventTrace trace() {
        return trace;
    }

    /** A snapshot; call it from the engine thread. */
    public EngineStatus status() {
        long now = clock.nowMicros();
        EngineStatus s = new EngineStatus();
        s.state = state;
        s.failure = failure;
        if (header != null) {
            s.codec = header.getCodec().wireName();
            s.sampleRate = header.getSampleRate();
            s.channels = header.getChannels();
            s.sourceBits = header.getBitsPerSample();
        }
        s.clockSynchronized = offsets.isSynchronized();
        s.offsetMicros = reportedOffset;
        s.jitterMicros = reportedJitter;
        s.epoch = offsets.epoch();
        if (tracker.isValid() && rate > 0) {
            s.outputAheadMs = (tracker.presentationMicros(writtenFrames) - now) / 1000L;
            s.positionAgeMs = tracker.ageMicros(now) / 1000L;
        }
        s.decodedWaitingMs = rate > 0 ? fifoFrames * 1000L / rate : 0;
        s.chunksWaiting = scheduler.queuedChunks();
        s.driftMicros = drift.isReady() ? drift.smoothedMicros() : lastDrift;
        s.aligned = aligned;
        s.positionSource = sink.positionSource();
        s.manualLatencyMs = manualLatencyMs;
        s.serverLatencyMs = serverLatencyMs;
        s.bufferMs = bufferMs;
        s.volume = volume;
        s.muted = muted;
        s.chunksReceived = chunksReceived;
        s.chunksPlayed = chunksPlayed;
        s.droppedLate = scheduler.droppedLate();
        s.droppedTooFarAhead = scheduler.droppedTooFarAhead();
        s.droppedQueueFull = scheduler.droppedQueueFull();
        s.droppedOversized = droppedOversized;
        s.droppedFifoFull = droppedFifoFull;
        s.droppedOverlap = droppedOverlap;
        s.droppedPartialBytes = droppedPartialBytesFromOldDecoders + (decoder != null ? decoder.droppedPartialBytes() : 0);
        s.decodeFailures = decodeFailures;
        s.gapsFilled = gapsFilled;
        s.correctionDroppedFrames = correctionDropped;
        s.correctionRepeatedFrames = correctionRepeated;
        s.stepSkippedFrames = stepSkipped;
        s.stepPaddedFrames = stepPadded;
        s.timelineResyncs = timelineResyncs;
        s.timelineRebases = timelineRebases;
        s.streamHolesRecovered = streamHolesRecovered;
        s.holeOverflows = holeOverflows;
        s.flushes = flushes;
        s.flushesHardResync = flushesByReason[FlushReason.HARD_RESYNC.ordinal()];
        s.flushesUnderrun = flushesByReason[FlushReason.UNDERRUN.ordinal()];
        s.flushesWriterBehind = flushesByReason[FlushReason.WRITER_BEHIND.ordinal()];
        s.flushesHeader = flushesByReason[FlushReason.HEADER.ordinal()];
        s.flushesConnectionLost = flushesByReason[FlushReason.CONNECTION_LOST.ordinal()];
        s.flushesPositionStall = flushesByReason[FlushReason.POSITION_STALL.ordinal()];
        s.lastHardResyncDriftMicros = lastHardResyncDriftMicros;
        s.connection = connectionStats;
        s.lastChunkAgoMs = lastChunkReceivedMicros < 0 ? -1 : Math.max(0, now - lastChunkReceivedMicros) / 1000L;
        s.flacShiftFills = flacShiftFills;
        s.flacShiftFilledMs = flacShiftFilledMicros / 1000L;
        s.flacGuardState = !cfg.flacTimeGuard ? 0 : flacPositions == POSITIONS_HEADERS ? 1 : 2;
        s.flacLastFillReason = flacGuard.lastReason();
        s.flacLastFillSkewUs = flacGuard.lastExcessMicros();
        s.flacLastFillBandUs = flacGuard.band();
        s.flacLastFillMs = flacLastFillMs;
        s.flacLastFillChunks = flacLastFillChunks;
        s.flacPositionSource = flacPositions == POSITIONS_UNKNOWN ? 0 : flacPositions == POSITIONS_HEADERS ? 1 : 2;
        s.flacPositionRefusals = flacPositionRefusals;
        s.flacPositionChunks = flacPositionChunks;
        s.flacReanchors = flacReanchors;
        s.flacReanchoredMs = flacReanchoredMicros / 1000L;
        s.streamResumes = streamResumes;
        s.lastResumeGapMs = lastResumeGapMs;
        s.lastResumeToAudioMs = lastResumeToAudioMs;
        s.writeAheadMs = cfg.maxAheadMs;
        s.writes = writesTotal;
        s.shortWrites = shortWrites;
        s.shortWriteFramesMissing = shortWriteFramesMissing;
        s.worstShortWriteFrames = worstShortWriteFrames;
        s.maxWriteMicros = maxWriteMicros;
        s.maxTickGapMs = maxTickGapMicros / 1000L;
        s.maxTickMicros = maxTickMicros;
        s.maxChunkMicros = maxChunkMicros;
        s.maxPositionPollMicros = maxPollMicros;
        s.correctionBlocks = correctionBlocks;
        s.correctionLargestBlockFrames = correctionLargestBlock;
        s.stepsWhilePlaying = stepsWhilePlaying;
        s.stepsWhilePlayingFrames = stepsWhilePlayingFrames;
        s.smoothCorrections = cfg.smoothCorrections;
        s.driftSmoothedMicros = drift.smoothedMicros();
        s.underrunsCorroborated = underrunsCorroborated;
        s.underrunRisesThin = underrunRisesThin;
        s.writeAheadEffectiveMs = effectiveAheadMs;
        s.writeAheadRaises = writeAheadRaises;
        s.trace = trace;
        s.outputSummary = sink.describe() + ", output ahead measured " + (aheadEmaMs < 0 ? "-" : aheadEmaMs + " ms");
        s.positionReportsAccepted = tracker.acceptedCount();
        s.positionReportsRejected = tracker.rejectedCount() + tracker.outlierCount();
        s.flushesSuppressed = flushesSuppressed;
        s.underruns = underruns;
        s.headersIgnored = headersIgnored;
        s.decoderStarts = decoderStarts;
        s.epochChanges = epochChanges;
        s.connectionLosses = connectionLosses;
        s.elapsedMs = (now - startedAtMicros) / 1000L;
        return s;
    }
}

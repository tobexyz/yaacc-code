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
package de.yaacc.snapcast.client;

import de.yaacc.multiroom.engine.EngineHost;
import de.yaacc.snapcast.protocol.CodecHeaderMessage;
import de.yaacc.snapcast.protocol.ServerSettingsMessage;
import de.yaacc.snapcast.protocol.SnapcastConnection;
import de.yaacc.snapcast.protocol.WireChunkMessage;

/**
 * Gives what a {@link SnapcastConnection} receives to the {@link EngineHost} of the playback engine (the Snapcast side of the engine,
 * which every protocol feeds the same way). Thin: every call is passed on.
 */
public final class SnapcastEngineListener implements SnapcastConnection.Listener {

    private final EngineHost host;

    public SnapcastEngineListener(EngineHost host) {
        this.host = host;
    }

    @Override
    public void onAttempt(int number) {
        host.onAttempt(number);
    }

    @Override
    public void onConnected() {
        host.onConnected();
    }

    @Override
    public void onServerSettings(ServerSettingsMessage settings) {
        host.onServerSettings(settings);
    }

    @Override
    public void onCodecHeader(CodecHeaderMessage header) {
        host.onCodecHeader(header);
    }

    @Override
    public void onChunk(WireChunkMessage chunk) {
        host.onChunk(chunk);
    }

    @Override
    public void onOffsetUpdate(long offsetMicros, long jitterMicros) {
        host.onOffsetUpdate(offsetMicros, jitterMicros);
    }

    @Override
    public void onLost(SnapcastConnection.Loss loss) {
        lost(loss);
    }

    @Override
    public void onGaveUp(SnapcastConnection.Loss loss) {
        lost(loss);
    }

    private void lost(SnapcastConnection.Loss loss) {
        host.onConnectionLost(loss == null ? -1 : loss.getReason().ordinal(), loss == null ? 0 : loss.getOwnLimitCode());
    }
}

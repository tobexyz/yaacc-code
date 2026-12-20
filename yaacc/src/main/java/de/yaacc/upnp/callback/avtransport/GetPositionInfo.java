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
package de.yaacc.upnp.callback.avtransport;

import org.fourthline.cling.model.action.ActionArgumentValue;
import org.fourthline.cling.model.action.ActionInvocation;
import org.fourthline.cling.model.message.UpnpResponse;
import org.fourthline.cling.model.meta.Service;
import org.fourthline.cling.model.types.UnsignedIntegerFourBytes;
import org.fourthline.cling.support.model.PositionInfo;

import de.yaacc.upnp.callback.ActionCallback;
import de.yaacc.upnp.server.http.HttpRequestSender;

public abstract class GetPositionInfo extends ActionCallback {

    public GetPositionInfo(Service service, HttpRequestSender httpRequestSender) {
        this(new UnsignedIntegerFourBytes(0), service, httpRequestSender);
    }

    public GetPositionInfo(UnsignedIntegerFourBytes instanceId, Service service, HttpRequestSender httpRequestSender) {
        super(new ActionInvocation(service.getAction("GetPositionInfo")), httpRequestSender);
        getActionInvocation().setInput("InstanceID", instanceId);
    }

    @Override
    public void success(ActionInvocation invocation) {
        PositionInfo positionInfo = toPositionInfo(output(invocation, "Track"), output(invocation, "TrackDuration"), output(invocation, "TrackMetaData"),
                output(invocation, "TrackURI"), output(invocation, "RelTime"), output(invocation, "AbsTime"), output(invocation, "RelCount"),
                output(invocation, "AbsCount"));
        received(invocation, positionInfo);
    }

    private static Object output(ActionInvocation<?> invocation, String name) {
        ActionArgumentValue<?> value = invocation.getOutput(name);
        return value == null ? null : value.getValue();
    }

    /**
     * Builds the position info from the values of the answer without the casts of Cling's own constructor, which takes both counters as
     * Integer: the specification declares AbsoluteCounterPosition as ui4 and a renderer that follows it made the app crash with a
     * ClassCastException. A missing or unusable value gives a default (a renderer may answer "NOT_IMPLEMENTED").
     */
    static PositionInfo toPositionInfo(Object track, Object trackDuration, Object trackMetaData, Object trackUri, Object relTime, Object absTime, Object relCount,
                                       Object absCount) {
        return new PositionInfo(asLong(track), text(trackDuration, "00:00:00"), text(trackMetaData, ""), text(trackUri, ""), text(relTime, "00:00:00"),
                text(absTime, "00:00:00"), asInt(relCount), asInt(absCount));
    }

    private static String text(Object value, String fallback) {
        return value == null ? fallback : value.toString();
    }

    private static long asLong(Object value) {
        if (value instanceof UnsignedIntegerFourBytes) {
            return ((UnsignedIntegerFourBytes) value).getValue();
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        return 0L;
    }

    private static int asInt(Object value) {
        long v = asLong(value);
        return v > Integer.MAX_VALUE ? Integer.MAX_VALUE : v < Integer.MIN_VALUE ? Integer.MIN_VALUE : (int) v;
    }

    public abstract void received(ActionInvocation invocation, PositionInfo positionInfo);

    @Override
    public abstract void failure(ActionInvocation invocation, UpnpResponse operation, String defaultMsg);
}

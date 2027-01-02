#!/usr/bin/env python3
# Copyright (C) 2026 Tobias Schoene www.yaacc.de
# GPL-3.0-or-later, like the rest of YAACC.
"""
A command line Cast sender on pychromecast, to try a receiver from a notebook before YAACC itself can talk Cast (issue #372). It does what a
YAACC sender would do: find the device (or take host:port), connect, launch the Default Media Receiver, load one URL, then pause, resume, seek,
change the volume and stop at the times you give. It never fetches the URL itself: the receiver does.

  python3 cast_probe.py --browse 5                                      list the _googlecast._tcp devices of the network
  python3 cast_probe.py 192.168.1.50                                    connect, launch nothing, print the receiver status
  python3 cast_probe.py 192.168.1.50 --play http://192.168.1.20:8000/a.mp3 --content-type audio/mpeg \
        --do "pause@6,resume@9,seek:30@12,volume:0.3@15,stop@24" --seconds 30
  python3 cast_probe.py 192.168.1.50 --play URL --content-type video/mp4 --trace     also every message in both directions (pychromecast log)

Everything of this tool but `--browse` and the network part needs only the standard library; pychromecast (requirements.txt) is imported when
it is needed. It sends no device authentication of its own: pychromecast does not check the certificate chain of a receiver either, which is
what YAACC's sender would do as well (see .claude/specs/2027-01-01-issue372-openchromecast/notes.md).
"""
import argparse
import logging
import sys
import time
import uuid

CAST_PORT = 8009
# action name -> takes a value
ACTIONS = {"pause": False, "resume": False, "stop": False, "quit": False, "mute": False, "unmute": False, "seek": True, "volume": True}


def parse_target(text):
    """'host' or 'host:port' -> (host, port); ValueError for a port that is not 1..65535 or an empty host"""
    host, sep, port = (text or "").partition(":")
    if not host:
        raise ValueError("no host in %r" % text)
    if not sep:
        return host, CAST_PORT
    if not port.isdigit() or not 0 < int(port) < 65536:
        raise ValueError("bad port in %r" % text)
    return host, int(port)


def parse_actions(text):
    """'pause@6,seek:30@12' -> [(6.0, 'pause', None), (12.0, 'seek', 30.0)], sorted by time; ValueError for anything else"""
    out = []
    for part in (text or "").split(","):
        part = part.strip()
        if not part:
            continue
        what, sep, when = part.partition("@")
        if not sep:
            raise ValueError("%r: the time is missing (action@seconds)" % part)
        name, colon, value = what.partition(":")
        if name not in ACTIONS:
            raise ValueError("%r: unknown action (known: %s)" % (part, ", ".join(sorted(ACTIONS))))
        try:
            at = float(when)
        except ValueError:
            raise ValueError("%r: the time is not a number" % part) from None
        if at < 0:
            raise ValueError("%r: the time is negative" % part)
        if ACTIONS[name]:
            try:
                number = float(value)
            except ValueError:
                raise ValueError("%r: %s needs a number (%s:value@seconds)" % (part, name, name)) from None
            if name == "volume" and not 0.0 <= number <= 1.0:
                raise ValueError("%r: the volume is 0.0 to 1.0" % part)
            if name == "seek" and number < 0:
                raise ValueError("%r: the position is negative" % part)
        else:
            if colon:
                raise ValueError("%r: %s takes no value" % (part, name))
            number = None
        out.append((at, name, number))
    out.sort(key=lambda a: a[0])
    return out


def describe_media(status):
    """one line for a pychromecast MediaStatus (or None)"""
    if status is None:
        return "no media status yet"
    return "media: %s  at %s of %s s  volume %s%s  %s%s" % (
        status.player_state, status.current_time, status.duration, status.volume_level, " (muted)" if status.volume_muted else "",
        status.content_id, "  idle reason: %s" % status.idle_reason if status.idle_reason else "")


start = time.monotonic()


def say(text):
    print("%6.1fs  %s" % (time.monotonic() - start, text), flush=True)


class Listener:
    """prints every status the receiver reports (pychromecast calls these from its own thread)"""
    def new_cast_status(self, status):
        say("receiver: app=%s (%s) volume=%s muted=%s" % (status.display_name, status.app_id, status.volume_level, status.volume_muted))

    def new_media_status(self, status):
        say(describe_media(status))

    def load_media_failed(self, queue_item_id, error_code):
        say("LOAD FAILED: item %s, error %s" % (queue_item_id, error_code))


def browse(seconds):
    import zeroconf
    from pychromecast.discovery import CastBrowser, SimpleCastListener
    zconf = zeroconf.Zeroconf()
    found = {}
    browser = CastBrowser(SimpleCastListener(add_callback=lambda u, s: found.setdefault(u, None)), zconf)
    browser.start_discovery()
    time.sleep(seconds)
    browser.stop_discovery()
    for u, info in browser.devices.items():
        say("%s  %s:%s  %r  model=%r  type=%s" % (u, info.host, info.port, info.friendly_name, info.model_name, info.cast_type))
    if not browser.devices:
        say("no device announced _googlecast._tcp in %s s (same network? firewall: UDP 5353 and TCP 8009)" % seconds)
    zconf.close()
    return 0 if browser.devices else 1


def close(cast):
    try:
        cast.disconnect(timeout=5)
    except Exception:                           # a connection that never came up cannot be joined
        pass


def run(args):
    import pychromecast
    host, port = parse_target(args.target)
    actions = parse_actions(args.do)
    cast = pychromecast.get_chromecast_from_host((host, port, uuid.uuid4(), None, args.name))
    listener = Listener()
    cast.register_status_listener(listener)
    mc = cast.media_controller
    mc.register_status_listener(listener)
    say("connecting to %s:%s" % (host, port))
    try:
        cast.wait(timeout=args.connect_timeout)
    except Exception as e:                      # pychromecast raises RequestTimeout (and more) when nothing answers
        say("no answer from %s:%s within %s s (%s)" % (host, port, args.connect_timeout, type(e).__name__))
    if not cast.socket_client.is_connected:
        say("could not connect (is the receiver running, port %s open, same network?)" % port)
        close(cast)
        return 2
    say("connected: %r  model=%r  uuid=%s" % (cast.name, cast.model_name, cast.uuid))
    try:
        if args.play:
            say("load %s (%s)" % (args.play, args.content_type))
            mc.play_media(args.play, args.content_type, title=args.title, stream_type=args.stream_type)
            mc.block_until_active(timeout=args.connect_timeout)
        t0 = time.monotonic()
        pending = list(actions)
        while time.monotonic() - t0 < args.seconds:
            while pending and time.monotonic() - t0 >= pending[0][0]:
                at, name, value = pending.pop(0)
                say("do %s%s" % (name, "" if value is None else ":%s" % value))
                {"pause": mc.pause, "resume": mc.play, "stop": mc.stop, "quit": cast.quit_app, "mute": lambda: cast.set_volume_muted(True),
                 "unmute": lambda: cast.set_volume_muted(False), "seek": lambda: mc.seek(value), "volume": lambda: cast.set_volume(value)}[name]()
            time.sleep(0.2)
        say("last: " + describe_media(mc.status))
    finally:
        close(cast)
    return 0


def main(argv=None):
    ap = argparse.ArgumentParser(description="Cast sender probe for YAACC issue 372 (see the top of this file)")
    ap.add_argument("target", nargs="?", help="host or host:port of the receiver (default port 8009)")
    ap.add_argument("--browse", type=float, metavar="SECONDS", help="list the devices announced in the network and stop")
    ap.add_argument("--play", metavar="URL", help="load this URL into the Default Media Receiver")
    ap.add_argument("--content-type", default="audio/mpeg", help="MIME type for --play (default audio/mpeg)")
    ap.add_argument("--title", default=None)
    ap.add_argument("--stream-type", default="BUFFERED", choices=["BUFFERED", "LIVE", "NONE"])
    ap.add_argument("--do", metavar="ACTIONS", help="pause@6,resume@9,seek:30@12,volume:0.3@15,mute@18,unmute@20,stop@24,quit@26 (seconds after the load)")
    ap.add_argument("--seconds", type=float, default=20, help="how long to stay connected after the load (default 20)")
    ap.add_argument("--name", default="YAACC cast probe", help="the name the probe gives the device in its own log")
    ap.add_argument("--connect-timeout", type=float, default=15)
    ap.add_argument("--trace", action="store_true", help="print every message of the protocol (debug log of pychromecast)")
    args = ap.parse_args(argv)
    logging.basicConfig(level=logging.DEBUG if args.trace else logging.WARNING, format="%(relativeCreated)7.0fms %(name)s: %(message)s")
    try:
        if args.browse is not None:
            return browse(args.browse)
        if not args.target:
            ap.error("give the receiver (host or host:port), or --browse SECONDS")
        return run(args)
    except ValueError as e:
        ap.error(str(e))
    except KeyboardInterrupt:
        return 130


if __name__ == "__main__":
    sys.exit(main())

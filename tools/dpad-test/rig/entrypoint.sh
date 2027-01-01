#!/bin/sh
# Starts the test media server: makes the test media once, makes a Gerbera configuration once, then runs Gerbera.
# Environment: IFACE (network interface to serve on, e.g. waydroid0; empty = Gerbera chooses), PORT (49152), SERVER_NAME,
#              GERBERA_HOME (/var/lib/gerbera), MEDIA_DIR (/media)
set -eu
here=$(cd "$(dirname "$0")" && pwd)
home=${GERBERA_HOME:-/var/lib/gerbera}
media=${MEDIA_DIR:-/media}
name=${SERVER_NAME:-YAACC D-pad test server}
mkdir -p "$home" "$media"

if [ ! -f "$media/.generated" ]; then
  "$here/make-media.sh" "$media"
  touch "$media/.generated"
fi

cfg="$home/config.xml"
if [ ! -f "$cfg" ]; then
  # the configuration of the installed Gerbera version, with the name and the media folder (a scan at the start, then once an hour);
  # the import by the command line (--add-file) crashes Gerbera 2.0.0 of Ubuntu 24.04, the scan of the configuration does not
  gerbera --home "$home" --create-config > "$cfg"
  sed -i "s#<name>Gerbera</name>#<name>$name</name>#" "$cfg"
  sed -i "s#<import hidden-files=\"no\">#&\n    <autoscan>\n      <directory location=\"$media\" mode=\"timed\" interval=\"3600\" recursive=\"yes\" hidden-files=\"no\"/>\n    </autoscan>#" "$cfg"
  grep -q "<autoscan>" "$cfg" || { echo "entrypoint: could not add the media folder to $cfg" >&2; exit 1; }
fi

if [ -n "${IFACE:-}" ]; then
  exec gerbera --home "$home" --config "$cfg" --port "${PORT:-49152}" --interface "$IFACE"
fi
exec gerbera --home "$home" --config "$cfg" --port "${PORT:-49152}"

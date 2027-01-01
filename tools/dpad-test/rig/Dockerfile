# A DLNA/UPnP media server with example content for the D-pad test (see ../README.md): Gerbera, and ffmpeg to make the media.
FROM ubuntu:24.04
ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update \
    && apt-get install -y --no-install-recommends gerbera ffmpeg ca-certificates \
    && rm -rf /var/lib/apt/lists/*
COPY entrypoint.sh make-media.sh /opt/rig/
RUN chmod +x /opt/rig/*.sh
ENTRYPOINT ["/opt/rig/entrypoint.sh"]

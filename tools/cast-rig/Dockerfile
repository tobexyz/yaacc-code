# A Cast receiver to test a Cast sender against, for YAACC (issue #372): OpenChromecast (MIT, https://github.com/yukarikaname/openchromecast) built from
# a pinned commit, run headless without a player (it answers the protocol and plays nothing). See README.md.
FROM rust:1-bookworm AS build
ARG OPENCHROMECAST_COMMIT=f9c93f0a8cddae990c54a5f37980d9d12ed60d2e
# the desktop build links GTK for its tray icon, also when it runs with --no-tray
RUN apt-get update && apt-get install -y --no-install-recommends pkg-config libgtk-3-dev libayatana-appindicator3-dev librsvg2-dev \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src
RUN git clone https://github.com/yukarikaname/openchromecast . && git checkout "$OPENCHROMECAST_COMMIT" \
    && cargo build --release --locked --bin openchromecast

FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends libgtk-3-0 libayatana-appindicator3-1 librsvg2-2 \
    && rm -rf /var/lib/apt/lists/* && useradd --system --no-create-home --uid 10001 rig
COPY --from=build /src/target/release/openchromecast /usr/local/bin/openchromecast
USER 10001
ENV HOME=/tmp
EXPOSE 8009/tcp
# mDNS needs the host's network (see docker-compose.yml); the arguments come from the compose file or "docker run"
ENTRYPOINT ["openchromecast"]
CMD ["--player", "none", "--no-tray", "--friendly-name", "YAACC cast rig", "-v"]

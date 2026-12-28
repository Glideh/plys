FROM node:22-bookworm-slim AS build
RUN apt-get update \
    && apt-get install -y --no-install-recommends build-essential ca-certificates curl file git jq lz4 \
    && rm -rf /var/lib/apt/lists/*
# Any UID may run the container (compose passes the host's), so the home directory is writable by all.
ENV HOME=/home/vega \
    NONINTERACTIVE=true \
    PATH="/home/vega/vega/bin:${PATH}"
# Only the Vega CLI goes in the image. The SDK (7 GB, under Amazon's Program Materials License Agreement) is downloaded
# by install-sdk.sh into a volume mounted on ~/vega/sdk. Amazon's tools send telemetry unless optIn is false.
RUN mkdir -p "$HOME" \
    && curl --fail --location --silent --show-error \
        https://sdk-installer.vega.labcollab.net/get_vvm.sh -o /tmp/get_vvm.sh \
    && SKIP_SDK_INSTALL=true bash /tmp/get_vvm.sh \
    && rm /tmp/get_vvm.sh \
    && mkdir -p "$HOME/vega/telemetry" "$HOME/vega/sdk" /app/node_modules \
    && echo '{"optIn": false}' > "$HOME/vega/telemetry/config.json" \
    && chmod -R a+rwX "$HOME" /app
COPY --chmod=755 install-sdk.sh /usr/local/bin/install-vega-sdk
WORKDIR /app

# Vega Virtual Device: Amazon's simulator, a fork of the Android emulator shipped with the SDK.
FROM build AS emulator
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        libasound2 libdbus-1-3 libegl1 libfontconfig1 libgl1 libgl1-mesa-dri libnss3 libpulse0 libx11-6 libx11-xcb1 \
        libxcb-cursor0 libxcb-icccm4 libxcb-image0 libxcb-keysyms1 libxcb-randr0 libxcb-render-util0 libxcb-shape0 \
        libxcb-xinerama0 libxcb-xkb1 libxcomposite1 libxcursor1 libxdamage1 libxi6 libxkbcommon-x11-0 libxkbfile1 \
        libxtst6 xvfb \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p -m 1777 /tmp/.X11-unix
COPY --chmod=755 emulator.sh /usr/local/bin/vega-emulator
COPY --chmod=755 screenshot.sh /usr/local/bin/vega-screenshot
CMD ["vega-emulator"]

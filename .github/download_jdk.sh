#!/usr/bin/env bash
# Downloads the JDK the workflows install, Temurin 25.0.5.1+2 (linux x64), to $RUNNER_TEMP/jdk.tar.gz and
# checks its SHA-256. Pinned, because setup-java's own temurin asks Adoptium's API for the newest 25: that
# API went offline on 2026-12-24 after a compromise of Adoptium's CI, and every job failed. The checksum is
# the one Adoptium's container Dockerfiles have named since 2026-11-20, and the build's signature of
# 2026-11-17 is valid.
# Nothing proposes a newer build: when the Dockerfiles' Temurin base moves, change the version, the URL and
# the checksum here too.
set -euo pipefail

curl -fsSL --retry 3 --retry-all-errors --max-time 150 -o "$RUNNER_TEMP/jdk.tar.gz" \
  https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz
echo "760f91b22c3efc9bd1b64ff950598231be82928cc807e30691a0e7a2995a62c0  $RUNNER_TEMP/jdk.tar.gz" | sha256sum -c -

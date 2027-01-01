#!/usr/bin/env bash
# Downloads the JDK the workflows install, Temurin 25.0.5.1+2 (linux x64), to $RUNNER_TEMP/jdk.tar.gz and
# checks its SHA-256. Pinned, because setup-java's own temurin asks Adoptium's API for the newest 25: that
# API went offline on 2026-12-24 after a compromise of Adoptium's CI, and every job failed. The checksum is
# the one Adoptium's container Dockerfiles have named since 2026-11-20, and the build's signature of
# 2026-11-17 is valid.
# Nothing proposes a newer build: when the Dockerfiles' Temurin base moves, take that build's JDK here too.
# Save it as jdk.tar.gz and the file at its URL plus ".sig" as jdk.sig, and run
#   export GNUPGHOME="$(mktemp -d)"
#   gpg --keyserver hkps://keyserver.ubuntu.com --recv-keys 3B04D753C9050D9A5D343F39843C48A565F8F04B
#   gpg --verify jdk.sig jdk.tar.gz
#   sha256sum jdk.tar.gz
# gpg has to say "Good signature", made about when the build was released, name that primary key, and say
# nothing against the key but that it is not certified: a revoked key gives a "Good signature" too. The
# fingerprint is trusted because Adoptium's blog named it in 2022 (github.com/adoptium/blog.adoptium.net,
# commit aef21145323716e649d4b888e03dd12bd44fa784). No signature shows whether somebody else holds the key:
# before trusting it, read what Adoptium has said of it since the incident reported in December 2026
# (github.com/adoptium/infrastructure/issues/4634). Then change the version, the URL and the checksum, to the
# one sha256sum printed, and check again or delete what is said above of the checksum and the signature.
set -euo pipefail

curl -fsSL --retry 3 --retry-all-errors --max-time 150 -o "$RUNNER_TEMP/jdk.tar.gz" \
  https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz
echo "760f91b22c3efc9bd1b64ff950598231be82928cc807e30691a0e7a2995a62c0  $RUNNER_TEMP/jdk.tar.gz" | sha256sum -c -

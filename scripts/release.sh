#!/bin/bash

# Run through make, which exports PROJECT_ROOT and DEVKIT (devkit's make/common.mk).
cd "${PROJECT_ROOT:?run this through make}" || exit
. "${DEVKIT:?run this through make}/scripts/lib/get_maven.sh"
. scripts/lib/images.sh || exit
. scripts/lib/frontend.sh || exit

set -e

# make passes its flags down through MAKEFLAGS and reads GNUMAKEFLAGS: cleared, an outer
# `make -i release` cannot ignore a failing gate below, nor can MAKEFILES inject makefiles (as
# devkit's gate.sh does).
unset MAKEFLAGS MFLAGS GNUMAKEFLAGS MAKELEVEL MAKEFILES

abort_untagged() {
    echo "Aborting the release; nothing was tagged or pushed." >&2
    exit 1
}

echo "Starting release..."

if [[ -z "$REVISION" ]]; then
    read -r -p "Enter the version to release: " REVISION
fi
export REVISION
require_valid_revision "$REVISION" || abort_untagged
[[ $REVISION =~ ^v?(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(-?rc(0|[1-9][0-9]*))?$ ]] || { echo "Error: a release version is X.Y.Z, optionally prefixed v and followed by rcN or -rcN, not '$REVISION'." >&2; abort_untagged; }
TAG="${IMAGE_NAME}:${REVISION}"

# --pulled is private to this script: the run below, with the scripts just pulled
if [[ "$1" != --pulled ]]; then
    git switch main
    git pull
    # The pull may have bumped devkit: re-derive its path for the new run.
    DEVKIT=$(./devkitw path) || abort_untagged
    export DEVKIT
    exec scripts/release.sh --pulled
fi

# A host that cannot build and push every platform fails here, before the tests, the tag or any push.
register_qemu
require_multiplatform_builder || abort_untagged
# The pinned bases' JAVA_VERSION and trusted roots, as the Base images workflow checks them on a pull request.
make check-base-images || abort_untagged
docker login || abort_untagged
require_committed_frontend_manifest || abort_untagged

make clean
make install
make lint
make test
# Nothing above may have rewritten the lockfile that package_app's frozen-lockfile pnpm install uses.
require_committed_frontend_manifest || abort_untagged
package_app

# Build every platform into the buildx cache before the git tag, so only a push can fail after it.
prebuild_image "$DOCKERFILE_ALPINE"
prebuild_image "$DOCKERFILE_UBUNTU"

make tag

# buildx pushes every platform under all of an image's tags at once, reusing the cached build; nothing
# comes from the local image store. A failure stops the release, but an image pushed before it stays published.
push_image "$DOCKERFILE_ALPINE" "$TAG"-alpine "$IMAGE_NAME":alpine "$TAG" "$IMAGE_NAME":latest
push_image "$DOCKERFILE_UBUNTU" "$TAG"-ubuntu "$IMAGE_NAME":ubuntu

echo "Release completed."

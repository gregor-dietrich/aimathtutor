#!/bin/bash

# Regenerates the committed frontend manifest (package.json / package-lock.json)
# from scratch at the current Vaadin platform version.
#
# Why deletion first: Vaadin only *updates* an existing package.json, and updating
# preserves stale entries in the npm "overrides" block (component versions get
# frozen at the minor they were first written and never re-bumped). The only way
# to clear that drift is to remove the manifest and let Vaadin generate it fresh.
#
# Why the regen-frontend profile: a plain build either skips the frontend (when a
# compatible bundle already exists) or, in production, deletes the generated npm
# files afterwards. The regen-frontend profile sets forceProductionBuild=true (so
# npm actually resolves) and cleanFrontendFiles=false (so the files are kept).

# Run through make, which exports PROJECT_ROOT and DEVKIT (devkit's make/common.mk).
cd "${PROJECT_ROOT:?run this through make}" || exit
. "${DEVKIT:?run this through make}/scripts/lib/get_maven.sh"

set -e

REVISION=${REVISION:-1.0.0-SNAPSHOT}

echo "Regenerating frontend manifest (package.json / package-lock.json)..."

rm -f package.json package-lock.json
rm -rf node_modules

"${MVN_CMD}" -q clean compile -Pregen-frontend -Drevision="${REVISION}"

if [ ! -f package.json ] || [ ! -f package-lock.json ]; then
    echo "ERROR: frontend manifest was not generated." >&2
    exit 1
fi

# Ask the npm that Vaadin ran, so both read the same configuration. Vaadin's bin/npm can be an empty file that
# exits 0, hence npm-cli.js.
NODE_VERSION=$(sed -nE 's:.*<vaadin.node.version>(v[0-9.]+)</vaadin.node.version>.*:\1:p' "${DEVKIT}/java/vaadin/pom.xml")
NODE_HOME="${HOME}/.vaadin/node-${NODE_VERSION}"
REGISTRY=$("${NODE_HOME}/bin/node" "${NODE_HOME}/lib/node_modules/npm/bin/npm-cli.js" config get registry)
python3 -P -B scripts/normalise_lockfile.py "${REGISTRY}"

echo "Frontend manifest regenerated. Review the diff before committing."

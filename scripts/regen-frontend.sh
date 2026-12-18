#!/bin/bash

# Regenerates the committed frontend manifest (package.json / pnpm-lock.yaml / pnpm-workspace.yaml)
# from scratch at the current Vaadin platform version.
#
# Why deletion first: Vaadin only *updates* an existing manifest, and updating preserves stale entries
# in the pnpm "overrides" block (component versions get frozen at the minor they were first written and
# never re-bumped). The only way to clear that drift is to remove the manifest and let Vaadin generate it fresh.
#
# Why the three -D flags: a plain build either skips the frontend (when a compatible bundle already exists)
# or, in production, deletes the generated files afterwards. vaadin.force.production.build=true makes pnpm
# actually resolve, vaadin.clean.build.frontend.files=false keeps the generated files, and
# vaadin.ci.build=false runs pnpm install rather than a frozen-lockfile install, which never writes a lockfile.

# Run through make, which exports PROJECT_ROOT and DEVKIT (devkit's make/common.mk).
cd "${PROJECT_ROOT:?run this through make}" || exit
. "${DEVKIT:?run this through make}/scripts/lib/get_maven.sh"

set -e

# Vaadin's pnpm run writes an .npmrc, which is not committed: refuse to remove one Vaadin did not write, and
# remove Vaadin's on every exit, a failed build included.
if [ -e .npmrc ] || [ -L .npmrc ]; then
    echo "ERROR: .npmrc exists (yours, or left by an earlier build). Move it away: this script removes Vaadin's." >&2
    exit 1
fi
trap 'rm -f .npmrc' EXIT

REVISION=${REVISION:-1.0.0-SNAPSHOT}

echo "Regenerating frontend manifest (package.json / pnpm-lock.yaml / pnpm-workspace.yaml)..."

rm -f package.json pnpm-lock.yaml
rm -rf node_modules

# pnpm resolves no version published less than a day (1440 minutes) ago, except @vaadin/*, whose versions Vaadin's
# overrides and devkit's frontend pin check hold to the release's. Vaadin keeps both settings and adds its overrides.
cat > pnpm-workspace.yaml <<'YAML'
minimumReleaseAge: 1440
minimumReleaseAgeExclude:
  - "@vaadin/*"
YAML

"${MVN_CMD}" -q clean compile -Pproduction -Drevision="${REVISION}" -Dvaadin.ci.build=false \
    -Dvaadin.force.production.build=true -Dvaadin.clean.build.frontend.files=false

for manifest in package.json pnpm-lock.yaml pnpm-workspace.yaml; do
    if [ ! -f "$manifest" ]; then
        echo "ERROR: frontend manifest was not generated: $manifest is missing." >&2
        exit 1
    fi
done

echo "Frontend manifest regenerated. Review the diff before committing."

#!/usr/bin/env python3
"""Make package-lock.json independent of the npm registry it was generated through.

Usage: normalise_lockfile.py <registry> [<lockfile>], where <registry> is what `npm config get registry` prints.

With a custom registry configured, Vaadin drops every `resolved` URL of its bundled lockfile that is not from
that registry, and npm records the packages it resolves itself under that registry's address. This writes both
as the public registry's URL, which npm swaps for the configured registry when it installs. Other entries and
the formatting (as npm writes it) stay as they are.
"""

import json
from pathlib import Path
import sys

PUBLIC_REGISTRY = "https://registry.npmjs.org/"


def public_url(key, entry):
    name = entry.get("name") or key.rpartition("node_modules/")[2]  # an npm alias records the real name
    return f"{PUBLIC_REGISTRY}{name}/-/{name.rpartition('/')[2]}-{entry['version']}.tgz"


def normalise_entry(key, entry, registry):
    resolved = entry.get("resolved")
    if isinstance(resolved, str) and resolved.startswith(registry):
        return {**entry, "resolved": PUBLIC_REGISTRY + resolved.removeprefix(registry)}
    if "resolved" in entry or "integrity" not in entry:
        return entry
    normalised = {}
    for field, value in entry.items():
        normalised[field] = value
        if field == "version":
            normalised["resolved"] = public_url(key, entry)
    return normalised


def main(registry, lockfile="package-lock.json"):
    if not registry.startswith(("https://", "http://")):
        sys.exit(f"ERROR: npm reported no usable registry URL: '{registry}'")
    registry = registry.rstrip("/") + "/"
    path = Path(lockfile)
    lock = json.loads(path.read_text(encoding="utf-8"))
    lock["packages"] = {key: normalise_entry(key, entry, registry) for key, entry in lock["packages"].items()}
    path.write_text(json.dumps(lock, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(*sys.argv[1:])

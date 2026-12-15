#!/usr/bin/env python3
"""Write the public npm registry's `resolved` URL into every package-lock.json entry that lacks one.

Usage: normalise_lockfile.py [<lockfile>]

regen-frontend.sh makes npm record no registry's URL, so the lockfile does not depend on the registries the machine
configures. By default, npm swaps the public registry's host for the configured registry when it installs. Entries
that have a `resolved` (git, a tarball URL) or no `integrity`, and the formatting (as npm writes it), stay as they are.
"""

import json
from pathlib import Path
import sys

PUBLIC_REGISTRY = "https://registry.npmjs.org/"


def public_url(key, entry):
    name = entry.get("name") or key.rpartition("node_modules/")[2]  # an npm alias records the real name
    return f"{PUBLIC_REGISTRY}{name}/-/{name.rpartition('/')[2]}-{entry['version']}.tgz"


def normalise_entry(key, entry):
    if "resolved" in entry or "integrity" not in entry:
        return entry
    normalised = {}
    for field, value in entry.items():
        normalised[field] = value
        if field == "version":
            normalised["resolved"] = public_url(key, entry)
    return normalised


def main(lockfile="package-lock.json"):
    path = Path(lockfile)
    lock = json.loads(path.read_text(encoding="utf-8"))
    lock["packages"] = {key: normalise_entry(key, entry) for key, entry in lock["packages"].items()}
    path.write_text(json.dumps(lock, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(*sys.argv[1:])

# SPDX-License-Identifier: EUPL-1.2
"""Translate an exact stable release ref into a Gradle version."""
import re
import sys

DEFAULT = "0.1.0"


def version(ref):
    match = re.fullmatch(r"refs/tags/v((?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2})", ref)
    if not match:
        raise ValueError("Expected a stable vMAJOR.MINOR.PATCH tag")
    return match[1]


if __name__ == "__main__":
    ref = sys.argv[1]
    print(DEFAULT if ref == "refs/heads/main" else version(ref))

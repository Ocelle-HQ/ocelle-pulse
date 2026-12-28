# SPDX-License-Identifier: EUPL-1.2
"""Member spelling shared by the Linux preview and supervised JVM ZIPs."""


def validate_names(names):
    seen = set()
    for name in names:
        if name in seen or "\\" in name or any(part in ("", ".", "..") for part in name.split("/")):
            raise ValueError("Invalid archive paths")
        seen.add(name)

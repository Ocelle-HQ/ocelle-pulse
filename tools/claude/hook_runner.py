# SPDX-License-Identifier: EUPL-1.2
"""Read one bounded native hook and send one allowlisted record to the local host."""
from collections.abc import Callable
import hashlib
import json
import os
import re
import socket
import sys

MAX_BYTES = 65536


def handle(provider: str, *ids: str) -> str:
    fields = json.dumps([provider, *ids], separators=(",", ":")).encode()
    return hashlib.sha256(fields).hexdigest()[:32]


def _unique(pairs):
    values = dict(pairs)
    if len(values) != len(pairs):
        raise ValueError("ambiguous input")
    return values


def run(provider: str, select: Callable[[dict], tuple[str, ...] | None]) -> int:
    """select returns an approved event name and validated identity parts, or None."""
    path = os.environ.get("PULSE_HOOK_SOCKET", "")
    if not os.path.isabs(path):
        return 0
    try:
        raw = sys.stdin.buffer.read(MAX_BYTES + 1)
        if len(raw) > MAX_BYTES:
            return 0
        data = json.loads(raw.decode("utf-8"), object_pairs_hook=_unique)
        selected = select(data) if isinstance(data, dict) else None
        if not selected:
            return 0
        event, *ids = selected
        if not ids or not re.fullmatch(r"[a-zA-Z][a-zA-Z0-9_.-]{0,63}", event):
            return 0
        record = f"{event}\t{handle(provider, *ids)}\n".encode("ascii")
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as peer:
            peer.settimeout(0.2)
            peer.connect(path)
            peer.sendall(record)
    except (OSError, ValueError, TypeError, RecursionError, AttributeError):
        # The provider must continue without printing any parser or collector diagnostics.
        return 0
    return 0

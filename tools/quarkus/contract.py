# SPDX-License-Identifier: EUPL-1.2
"""Compare SmallRye's generated document to the public v2 contract."""
import json
from pathlib import Path
import sys

import yaml

SOURCE = Path(__file__).resolve().parents[2] / "contracts/openapi/v2/presence.yaml"


def canonical(value):
    # Ignore YAML presentation and mapping order. Distinguish false from zero.
    return json.dumps(value, sort_keys=True, allow_nan=False)


def verify(generated):
    original = yaml.safe_load(SOURCE.read_text(encoding="utf-8"))
    if not isinstance(generated, dict) or original.keys() != generated.keys():
        raise ValueError("OpenAPI top-level fields changed")
    for field, expected in original.items():
        if canonical(generated[field]) != canonical(expected):
            raise ValueError(f"OpenAPI mismatch in {field}")


if __name__ == "__main__":
    if len(sys.argv) != 2 or not Path(sys.argv[1]).is_file():
        raise SystemExit("Supply the generated SmallRye document")
    verify(yaml.safe_load(Path(sys.argv[1]).read_text(encoding="utf-8")))
    print("SmallRye OpenAPI matches the complete v2 contract")

# SPDX-License-Identifier: EUPL-1.2
"""Check examples and responses from the real listener against the public schema."""
import json
from pathlib import Path

import yaml
from jsonschema import Draft202012Validator

ROOT = Path(__file__).resolve().parents[2]
contract = yaml.safe_load((ROOT / "contracts/openapi/v2/presence.yaml").read_text())
response = contract["paths"]["/v2/presence"]["get"]["responses"]["200"]
media = response["content"]["application/json"]
Draft202012Validator.check_schema(media["schema"])
validator = Draft202012Validator(media["schema"])
for example in media["examples"].values():
    validator.validate(example["value"])

captured = ROOT / "pulse-local/build/snapshot-contract/responses.jsonl"
actual = [json.loads(row) for row in captured.read_text().splitlines()]
if len(actual) != 3:
    raise SystemExit("Expected three listener responses")
for snapshot in actual:
    validator.validate(snapshot)
    sessions = snapshot["sessions"]
    if len({s["sessionId"] for s in sessions}) != len(sessions):
        raise SystemExit("Expected distinct incarnation handles")
empty, active, expired = actual
if len({entry["cursor"] for entry in actual}) != 3:
    raise SystemExit("Expected a new cursor for each revision")
if sorted(s["assignment"] for s in active["sessions"]) != ["unassigned", "unknown"]:
    raise SystemExit("Missing explicit assignment uncertainty")
if len(expired["sessions"]) != 2 or any(s["liveness"] != "unknown" for s in expired["sessions"]):
    raise SystemExit("Expiry must remove fresh liveness evidence")
if validator.is_valid(active | {"revision": "5"}) or validator.is_valid(empty | {"unexpected": True}):
    raise SystemExit("The schema accepted an incompatible snapshot")
print("Validated OpenAPI examples, three HTTP responses and two incompatible controls")

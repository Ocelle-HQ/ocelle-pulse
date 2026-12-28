# SPDX-License-Identifier: EUPL-1.2
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import fingerprint


class FingerprintTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.runtime = Path(tmp.name) / "runtime"
        self.harness = Path(tmp.name) / "harness"
        self.archive = self.runtime / "fixture.zip"
        paths = ["tools/evidence/fingerprint.py", "tools/release/__init__.py", "tools/release/archive_names.py"]
        paths.extend(f"tools/quarkus/{name}" for name in fingerprint.SHARED)
        for target, names in fingerprint.HARNESSES.items():
            paths.extend(f"tools/{target}/{name}" for name in names)
        for root in (self.runtime, self.harness):
            for name in paths:
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(root.name.encode())
        self.archive.write_bytes(b"fixture")
        self.archive.with_name("provenance.json").write_text("{}")
        revisions = {self.runtime: "a" * 40, self.harness: "b" * 40}
        mock = patch.object(fingerprint, "revision", side_effect=revisions.__getitem__)
        mock.start()
        self.addCleanup(mock.stop)

    def inputs(self, target):
        return fingerprint.capture(target, self.runtime, self.harness, self.archive)

    def test_external_tools_and_shared_client_source(self):
        native = self.inputs("native")
        oci = self.inputs("oci")
        self.assertEqual(native["runtime"], "a" * 40)
        self.assertEqual(native["tooling"], "b" * 40)
        self.assertNotIn(str(self.runtime.parent), json.dumps(native))
        self.assertIn("tools/release/__init__.py", native["files_sha256"])
        fingerprint.compare(native, self.inputs("native"))
        (self.runtime / "tools/release/archive_names.py").write_text("changed")
        self.assertEqual(oci, self.inputs("oci"))
        with self.assertRaisesRegex(ValueError, "changed"):
            fingerprint.compare(native, self.inputs("native"))

    def test_incomplete_or_changed_receipts_cannot_match(self):
        record = self.inputs("oci")
        with self.assertRaisesRegex(ValueError, "inconclusive"):
            fingerprint.compare({**record, "tooling": ""}, record)
        for path in (self.archive, self.harness / "tools/oci/Dockerfile"):
            original = path.read_bytes()
            path.write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "changed"):
                fingerprint.compare(record, self.inputs("oci"))
            path.write_bytes(original)


if __name__ == "__main__":
    unittest.main()

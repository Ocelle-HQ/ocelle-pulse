# SPDX-License-Identifier: EUPL-1.2
"""Exercise the same member-name contract with each format's own metadata."""
from pathlib import Path
import sys
import tempfile
import unittest
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from quarkus import bundle as supervised
from release import bundle as preview


class ArchiveNamesTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.archive = Path(tmp.name) / "fixture.zip"
        self.target = Path(tmp.name) / "app"

    def verify(self, format_, name):
        commit = "a" * 40
        files = {name: b"guide", "SOURCE": f"{format_.REPO}/tree/{commit}\n".encode()}
        if format_ is preview:
            for module in ("pulse-domain", "pulse-local", "jackson-core"):
                files[f"lib/{module}-1.jar"] = b"fixture"
            for notice in ("LICENSE", "licenses/jackson/LICENSE", "licenses/jackson/NOTICE"):
                files[notice] = b"notice"
            files["sbom.cdx.json"] = preview.encode(preview.inventory(files))
        else:
            for member in supervised.FIXED | supervised.DOCUMENTS | {"sbom.cdx.json"}:
                files[member] = b"fixture"
            files["manifest.json"] = supervised.manifest(files)
        with ZipFile(self.archive, "w") as archive:
            for member, data in files.items():
                archive.writestr(member, data)
        digest = format_.sha(self.archive.read_bytes())
        proof = format_.statement(self.archive.name, digest, commit)
        self.archive.with_name("provenance.json").write_bytes(format_.encode(proof))
        if format_ is preview:
            preview.verify(self.archive, digest, commit)
        else:
            supervised.verify(self.archive, digest, commit, self.target)

    def test_canonical_file(self):
        for verifier in (preview, supervised):
            with self.subTest(verifier=verifier.__name__):
                self.verify(verifier, "docs/guide.md")
        self.assertEqual((self.target / "docs/guide.md").read_bytes(), b"guide")

    def test_reject_before_extraction(self):
        for verifier in (preview, supervised):
            for name in ("docs//guide.md", "docs/./guide.md", r"docs\guide.md", "docs/"):
                with self.subTest(verifier=verifier.__name__, name=name):
                    with self.assertRaisesRegex(ValueError, "Invalid archive paths"):
                        self.verify(verifier, name)
                    self.assertFalse(self.target.exists())

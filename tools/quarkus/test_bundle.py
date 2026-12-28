# SPDX-License-Identifier: EUPL-1.2
"""Synthetic fast-JAR inputs keep this suite independent of Gradle and the network."""
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from zipfile import ZipFile

import bundle


def recorder(*numbers):
    pool = bytearray()
    for index, value in enumerate(numbers):
        key = f"proxykey{value}".encode()
        pool.extend(bytes([1, 0, len(key)]) + key + bytes([8, 0, index * 2 + 1]))
    return bytes.fromhex("cafebabe0000003700") + bytes([2 * len(numbers) + 1]) + pool + bytes(14)


class BundleTest(unittest.TestCase):
    def test_proxy_keys_preserve_references_and_distinctness_across_classes(self):
        def normalize(a, b):
            mapping = {}
            return (bundle.rekey(recorder(a, b), mapping), bundle.rekey(recorder(b), mapping))
        self.assertEqual(normalize(102, 3), normalize(9, 111))
        self.assertNotEqual(normalize(102, 3), normalize(3, 3))
        with self.assertRaises(ValueError):
            bundle.rekey(recorder(12)[:-18], {})

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.app = root / "pulse-quarkus/build/quarkus-app"
        self.output = root / "out"
        self.commit = "d" * 40
        self.target = root / "host"
        for name in bundle.FIXED | {"app/pulse-quarkus-1.jar"}:
            path = self.app / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b"fixture")
        for name in bundle.DOCUMENTS:
            path = root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("Test")
        with ZipFile(self.app / bundle.GENERATED, "w") as jar:
            jar.writestr("io/quarkus/runner/recorded/A.class", recorder(93))
        self.library = self.app / "lib/main/example.demo-1.jar"
        self.library.parent.mkdir(parents=True)
        with ZipFile(self.library, "w") as jar:
            jar.writestr("META-INF/NOTICE", "example notice")
        digest = bundle.sha(self.library.read_bytes())
        metadata = root / "gradle/verification-metadata.xml"
        metadata.parent.mkdir()
        metadata.write_text(f"""<metadata><component group="example" name="demo" version="1">
            <artifact name="demo-1.jar"><sha256 value="{digest}"/></artifact></component></metadata>""")
        deps = b"example:demo::jar:1\n"
        (self.app / bundle.DEPENDENCIES).write_bytes(deps)
        overrides = patch.multiple(bundle, ROOT=root, REVIEWED=bundle.sha(deps))
        overrides.start()
        self.addCleanup(overrides.stop)

    def test_rebuild_verify_and_extract_once(self):
        archive, digest = bundle.build(self.output, self.commit)
        self.library.touch()
        self.assertEqual(bundle.build(self.output, self.commit), (archive, digest))
        bundle.verify(archive, digest, self.commit, self.target)
        self.assertTrue((self.target / "quarkus-run.jar").exists())
        self.assertIn(b"example notice", [p.read_bytes() for p in (self.target / "notices").rglob("*") if p.is_file()])
        with self.assertRaises(FileExistsError):
            bundle.verify(archive, digest, self.commit, self.target)

    def test_dependency_substitution(self):
        self.library.write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "Unverified"):
            bundle.build(self.output, self.commit)

    def test_untrusted_or_changed_archive(self):
        archive, digest = bundle.build(self.output, self.commit)
        with self.assertRaisesRegex(ValueError, "Provenance"):
            bundle.verify(archive, digest, "e" * 40, self.target)
        archive.write_bytes(archive.read_bytes() + b"x")
        with self.assertRaisesRegex(ValueError, "digest"):
            bundle.verify(archive, digest, self.commit, self.target)
        self.assertFalse(self.target.exists())

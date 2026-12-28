# SPDX-License-Identifier: EUPL-1.2
import unittest

import candidate


class ReleaseTest(unittest.TestCase):
    def test_only_one_designated_approval_for_this_environment_is_needed(self):
        def review(actor, name="release", state="approved"):
            return {"user": {"id": actor}, "state": state, "environments": [{"name": name}]}

        for actor in (82768698, 34285209):
            self.assertTrue(candidate.approved([review(actor)]))
            self.assertFalse(candidate.approved([review(actor, "preview"), review(1),
                                                 review(actor, state="rejected")]))
        self.assertFalse(candidate.approved([]))

    def test_match_exact_main_and_tag(self):
        sha = "a" * 40
        candidate.check_refs("refs/tags/v0.1.0", sha, sha, sha)
        for ref, main, tag in [("refs/heads/main", sha, sha), ("refs/tags/v0.1.1", sha, sha),
                               ("refs/tags/v0.1.0", "b" * 40, sha), ("refs/tags/v0.1.0", sha, "")]:
            with self.assertRaises(ValueError):
                candidate.check_refs(ref, sha, main, tag)

    def test_reject_snapshot_or_inconsistent_modules(self):
        modules = ["pulse-local", "pulse-domain", "pulse-sqlite"]
        rows = [f"dev.ocelle.pulse:{name}::jar:0.1.0" for name in modules]
        app = "app/pulse-quarkus-0.1.0.jar"
        candidate.check_versions([app], rows, "0.1.0")
        for names, deps in [([app], rows[:-1]), ([app], rows + [rows[0] + "-SNAPSHOT"]),
                            ([app.replace("0.1.0", "0.1.1")], rows), ([app, app + ".extra"], rows)]:
            with self.assertRaises(ValueError):
                candidate.check_versions(names, deps, "0.1.0")

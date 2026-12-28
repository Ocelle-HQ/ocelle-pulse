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
        for ref, main, tag in [("refs/heads/main", sha, sha), ("refs/tags/v0.1.1-rc.1", sha, sha),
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

    def test_selected_version_drives_approval_and_module_identity(self):
        from unittest.mock import patch
        import json
        import os

        sha = "a" * 40
        for version in ("0.1.0", "0.3.0", "10.12.103"):
            env = dict(GITHUB_REPOSITORY="Ocelle-HQ/ocelle-pulse", GITHUB_RUN_ID="11",
                       GITHUB_RUN_ATTEMPT="1", GITHUB_SHA=sha, GITHUB_REF="refs/tags/v" + version)
            approvals = [{"state": "approved", "user": {"id": 82768698}, "environments": [{"name": "release"}]}]
            responses = [json.dumps({"sha": sha})] * 2 + [json.dumps(approvals)]
            with patch.dict(os.environ, env), patch("subprocess.check_output", side_effect=responses) as api:
                self.assertEqual(candidate.authorize(), version)
                self.assertTrue(api.call_args_list[1].args[0][-1].endswith("/commits/tags/v" + version))
        rows = [f"dev.ocelle.pulse:{module}::jar:0.1.0" for module in ("pulse-domain", "pulse-local", "pulse-sqlite")]
        with self.assertRaises(ValueError):
            candidate.check_versions(["app/pulse-quarkus-0.1.0.jar"], rows, "0.3.0")

    def test_stable_tags_only(self):
        sha = "a" * 40
        for tag in ("v1", "v1.2", "V1.2.3", "1.2.3", "v1.02.3", "v1.2.3-SNAPSHOT", "v1.2.3+build",
                    "v1.2.3/extra", "v1.2.x", "v1.2.3.4", "v1.2.3\n", "v1.2.٣"):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                candidate.check_refs("refs/tags/" + tag, sha, sha, sha)

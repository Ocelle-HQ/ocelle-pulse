# SPDX-License-Identifier: EUPL-1.2
import unittest
import yaml
from contract import SOURCE, verify


class CompatibilityTest(unittest.TestCase):
    def setUp(self):
        self.document = yaml.safe_load(SOURCE.read_text(encoding="utf-8"))

    def test_reference(self):
        verify(self.document)

    def test_removed_security(self):
        del self.document["paths"]["/v2/presence"]["get"]["security"]
        with self.assertRaisesRegex(ValueError, "paths"):
            verify(self.document)

    def test_removed_header(self):
        del self.document["paths"]["/v2/presence/events"]["get"]["responses"]["200"]["headers"]
        with self.assertRaisesRegex(ValueError, "paths"):
            verify(self.document)

    def test_altered_schema(self):
        media = self.document["paths"]["/v2/presence"]["get"]["responses"]["200"]["content"]
        media["application/json"]["schema"] = {"type": "string"}
        with self.assertRaisesRegex(ValueError, "paths"):
            verify(self.document)

    def test_removed_event_path(self):
        del self.document["paths"]["/v2/presence/events"]
        with self.assertRaisesRegex(ValueError, "paths"):
            verify(self.document)

    def test_changed_scheme(self):
        self.document["components"]["securitySchemes"]["localToken"]["scheme"] = "basic"
        with self.assertRaisesRegex(ValueError, "components"):
            verify(self.document)

    def test_boolean_cannot_be_replaced_with_number(self):
        media = self.document["paths"]["/v2/presence"]["get"]["responses"]["200"]["content"]
        media["application/json"]["schema"]["additionalProperties"] = 0
        with self.assertRaisesRegex(ValueError, "paths"):
            verify(self.document)

    def test_missing_document(self):
        with self.assertRaisesRegex(ValueError, "top-level"):
            verify(None)

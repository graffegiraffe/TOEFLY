"""Tests of normalize-openapi.py; ci-ios runs them with `python3 -m unittest discover -s scripts`."""
import importlib.util
import pathlib
import unittest

_spec = importlib.util.spec_from_file_location(
    "normalize_openapi", pathlib.Path(__file__).resolve().parent / "normalize-openapi.py"
)
normalize_openapi = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(normalize_openapi)

SCHEMAS = """components:
  schemas:
    OptionId:
      type: string
    Task:
      type: object
      properties:
{properties}
"""


def body(text: str) -> str:
    return normalize_openapi.normalize(text).split("\n", 2)[2]


class NormalizeTest(unittest.TestCase):
    def test_nullable_property_becomes_a_plain_ref(self):
        text = SCHEMAS.format(
            properties="""        taskType:
          oneOf:
            - { $ref: '#/components/schemas/TaskType' }
            - { type: 'null' }"""
        )
        self.assertIn("        taskType:\n          $ref: '#/components/schemas/TaskType'\n", body(text))

    def test_description_after_one_of_stays(self):
        text = SCHEMAS.format(
            properties="""        section:
          oneOf:
            - { $ref: '#/components/schemas/Section' }
            - { type: 'null' }
          description: "`null` for grammar." """
        )
        self.assertIn(
            "        section:\n          $ref: '#/components/schemas/Section'\n"
            '          description: "`null` for grammar." \n',
            body(text),
        )

    def test_description_before_one_of_stays(self):
        # planning WeekTask.addedBy (5e8aa5c) broke the iOS job with this shape.
        text = SCHEMAS.format(
            properties="""        addedBy:
          description: Who added the task; `null` — part of the week.
          oneOf:
            - { $ref: '#/components/schemas/WeekTaskAddedBy' }
            - { type: 'null' }"""
        )
        self.assertIn(
            "        addedBy:\n          description: Who added the task; `null` — part of the week.\n"
            "          $ref: '#/components/schemas/WeekTaskAddedBy'\n",
            body(text),
        )

    def test_nullable_string_item_becomes_a_type_list(self):
        text = SCHEMAS.format(
            properties="""        fragmentIds:
          type: array
          items:
            oneOf:
              - { $ref: '#/components/schemas/OptionId' }
              - { type: 'null' }"""
        )
        self.assertIn("          items: { type: [string, 'null'] }\n", body(text))

    def test_inline_nullable_ref_keeps_its_siblings(self):
        text = SCHEMAS.format(
            properties="""        evaluation: { oneOf: [{ $ref: '#/components/schemas/Evaluation' }, { type: 'null' }], description: AI. }
        agreement: { oneOf: [{ $ref: '#/components/schemas/Agreement' }, { type: 'null' }] }"""
        )
        normalized = body(text)
        self.assertIn("        evaluation: { $ref: '#/components/schemas/Evaluation', description: AI. }\n", normalized)
        self.assertIn("        agreement: { $ref: '#/components/schemas/Agreement' }", normalized)

    def test_flow_one_of_line_becomes_a_ref(self):
        text = SCHEMAS.format(
            properties="""        context:
          description: The screen.
          oneOf: [{ $ref: '#/components/schemas/ChatContext' }, { type: 'null' }]"""
        )
        self.assertIn(
            "        context:\n          description: The screen.\n          $ref: '#/components/schemas/ChatContext'",
            body(text),
        )

    def test_unknown_shape_fails(self):
        text = SCHEMAS.format(
            properties="""        answer:
          oneOf:
            - { $ref: '#/components/schemas/Answer' }
            - { $ref: '#/components/schemas/Other' }
            - { type: 'null' }"""
        )
        with self.assertRaises(SystemExit):
            normalize_openapi.normalize(text)

    def test_service_contracts_normalize(self):
        for source in normalize_openapi.TARGETS.values():
            with self.subTest(source=source.name):
                self.assertNotIn("type: 'null' }", normalize_openapi.normalize(source.read_text()))


if __name__ == "__main__":
    unittest.main()

"""gen_forms: a required field's own words (joget-spec-kit METHOD-2026-11-05-185, R99; MT-DM's request 28 of
8 December 2026, item 2).

The kit's spec carries a form field's `required_message` as `requiredMessage`; the generator writes it as the `message`
of the platform's DefaultValidator, which the platform says in place of its own words where a mandatory value is left
empty (wflow-core 9.0.7, DefaultValidator.validateMandatory: `form.defaultvalidator.err.missingValue` only where the
message is null or empty). A field without the key, and one that is not required, is written exactly as before.
"""
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import gen_forms  # noqa: E402

WORDS = "Say who holds the case."
DEFAULT = "org.joget.apps.form.lib.DefaultValidator"


def test_a_required_fields_own_words_are_the_validators_message():
    v = gen_forms.validator({"id": "holder", "required": True, "requiredMessage": WORDS})
    assert v == {"className": DEFAULT, "properties": {"mandatory": "true", "type": "", "message": WORDS}}


def test_the_words_ride_on_the_element_the_field_is_written_as():
    el = gen_forms.element({"id": "holder", "type": "textfield", "label": "Held by", "required": True,
                            "requiredMessage": WORDS})
    assert el["properties"]["validator"]["properties"] == {"mandatory": "true", "type": "", "message": WORDS}


def test_control_a_required_field_without_the_key_is_written_as_before():
    v = gen_forms.validator({"id": "holder", "required": True})
    assert v == {"className": DEFAULT, "properties": {"mandatory": "true", "type": "", "message": ""}}


def test_control_a_field_that_is_not_required_says_no_words_of_a_missing_value():
    v = gen_forms.validator({"id": "amount", "storeNumeric": True, "requiredMessage": WORDS})
    assert v == {"className": DEFAULT, "properties": {"mandatory": "", "type": "double", "message": ""}}
    assert gen_forms.validator({"id": "holder", "requiredMessage": WORDS}) == gen_forms.V_NONE

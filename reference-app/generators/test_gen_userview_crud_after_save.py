"""The page after the save of a CRUD menu (joget-spec-kit METHOD-2026-11-05-149, R81; MT-DM's request 22, item 2): a
crud menu whose spec carries `after_save` {menu, param, field, modes} is written with the platform's own redirection
for each mode named - CrudMenu (Joget DX 9.0.7, properties/userview/crudMenu.json; submitDataForm, getRedirectUrl):
`<mode>-afterSaved: redirect`, `<mode>-afterSavedRedirectUrl`, `<mode>-afterSavedRedirectParamName` and
`<mode>-afterSavedRedirectParamvalue`. A crud menu without the key is written as before, byte for byte. The cases
named `test_still_...` pass before the change and after; the others fail before it."""
import json
import pathlib
import sys

import pytest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import gen_userview as g

MENU = {"type": "crud", "label": "Lower the amounts", "formId": "frmWriteOffLower", "datalistId": "lsWriteOffToLower",
        "add": False, "delete": False}
AFTER = {"menu": "lsWriteOffToLower_crud", "param": "write_off_reference", "field": "write_off_reference",
         "modes": ["edit"]}


def test_the_edit_mode_goes_back_to_the_list_with_its_parameter():
    props = g.crud_menu(dict(MENU, after_save=AFTER))["properties"]
    assert props["edit-afterSaved"] == "redirect"
    assert props["edit-afterSavedRedirectUrl"] == "lsWriteOffToLower_crud"
    assert props["edit-afterSavedRedirectParamName"] == "write_off_reference"
    assert props["edit-afterSavedRedirectParamvalue"] == "write_off_reference"
    assert props["add-afterSaved"] == "list" and "add-afterSavedRedirectUrl" not in props


def test_both_modes_where_both_are_named():
    props = g.crud_menu(dict(MENU, add=True, after_save=dict(AFTER, modes=["edit", "add"])))["properties"]
    for mode in ("edit", "add"):
        assert props[f"{mode}-afterSaved"] == "redirect"
        assert props[f"{mode}-afterSavedRedirectParamName"] == "write_off_reference"


def test_a_mode_a_crud_menu_does_not_save_in_is_refused():
    with pytest.raises(ValueError, match="mode"):
        g.crud_menu(dict(MENU, after_save=dict(AFTER, modes=["list"])))


def test_an_after_save_naming_no_parameter_is_refused():
    with pytest.raises(ValueError, match="parameter"):
        g.crud_menu(dict(MENU, after_save=dict(AFTER, param="")))


# what the generator wrote for MENU before the change (printed by the generator at 3fc367c, the library's HEAD at R81's
# start), byte for byte once sorted
BEFORE = ('{"className": "org.joget.plugin.enterprise.CrudMenu", "properties": {"add-afterSaved": "list", "addFormId": '
          '"", "buttonPosition": "bothLeft", "checkboxPosition": "", "customId": "lsWriteOffToLower_crud", "datalistId": '
          '"lsWriteOffToLower", "edit-afterSaved": "list", "editFormId": "frmWriteOffLower", "iconIncluded": false, '
          '"id": "6a27fdbc-4067-5773-a1e5-b2bfa848bbf8", "label": "Lower the amounts", "list-showDeleteButton": "", '
          '"rowCount": "true", "selectionType": ""}}')


def test_still_a_crud_menu_without_the_key_as_before():
    assert json.dumps(g.crud_menu(dict(MENU)), sort_keys=True) == BEFORE

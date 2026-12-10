"""joget-spec-kit METHOD-2026-11-05-135 (R76): what the generators write for the kit's landings - the page after a save
that merged (`merged`, the mark `_kit_merged=1` in the redirection's address), a landing that carries nothing
(`carries: none`), a CRUD menu's own redirection after an edit (`edit_after_save`), and a section drawn only once a
field holds a value (`visibility`). Each fails on the generators as they stood before the round; the `test_still_`
cases pass on both."""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import gen_forms as gf  # noqa: E402
import gen_userview as g  # noqa: E402


def test_the_redirection_after_a_merged_save_is_marked():
    p = g.after_save_props({"menu": "frmCaseWorkspace", "param": "debt_case", "carries": "field",
                            "field": "case_number", "merged": True}, "frmCaseOpen")
    assert p["redirectUrlAfterComplete"] == "frmCaseWorkspace?_kit_merged=1"
    assert (p["fieldPassover"], p["paramName"], p["fieldPassoverMethod"]) == ("case_number", "debt_case", "param")


def test_still_a_redirection_by_key_is_written_as_before():
    p = g.after_save_props({"menu": "frmCaseWorkspace", "param": "debt_case", "carries": "field",
                            "field": "case_number"}, "frmCaseOpen")
    assert p["redirectUrlAfterComplete"] == "frmCaseWorkspace" and p["fieldPassover"] == "case_number"


def test_a_landing_that_carries_nothing_passes_no_field_over():
    p = g.after_save_props({"menu": "lsMyWorklist", "carries": "none"}, "actContact")
    assert p["redirectUrlAfterComplete"] == "lsMyWorklist" and p["fieldPassover"] == "" and p["paramName"] == ""
    # MT-DM's worklist is a CRUD menu's list (lsMyWorklist_crud): opened on its list, never in edit mode on no record
    q = g.after_save_props({"menu": "lsMyWorklist_crud", "mode": "list", "carries": "none"}, "actContact")
    assert q["redirectUrlAfterComplete"] == "lsMyWorklist_crud"


def test_a_crud_menu_redirects_after_an_edit_where_the_kit_names_the_page():
    m = g.crud_menu({"type": "crud", "label": "Review before dispatch", "formId": "frmNoticeReview",
                     "datalistId": "lsCaseNotices", "add": False, "delete": False,
                     "edit_after_save": {"menu": "frmCaseWorkspace", "param": "debt_case", "carries": "field",
                                         "field": "debt_case"}})["properties"]
    assert m["edit-afterSaved"] == "redirect"
    assert (m["edit-afterSavedRedirectUrl"], m["edit-afterSavedRedirectParamName"],
            m["edit-afterSavedRedirectParamvalue"]) == ("frmCaseWorkspace", "debt_case", "debt_case")
    assert m["add-afterSaved"] == "list"


def test_still_a_crud_menu_without_it_returns_to_its_list():
    m = g.crud_menu({"type": "crud", "label": "Cases", "formId": "frmCase", "datalistId": "lsCases"})["properties"]
    assert m["edit-afterSaved"] == "list" and "edit-afterSavedRedirectUrl" not in m


def _spec(vis=None):
    sec = {"id": "the_review", "label": "Why it is withheld", "columns": 1,
           "fields": [{"id": "review_reason", "type": "textarea", "label": "Reason"}]}
    if vis:
        sec["visibility"] = vis
    return {"form": {"id": "frmX", "name": "X", "table": "x"},
            "sections": [{"id": "head", "columns": 1, "fields": [{"id": "review_act", "type": "textfield",
                                                                  "label": "Act"}]}, sec]}


def test_a_section_is_drawn_only_once_a_field_holds_a_value():
    props = gf.build_form(_spec({"control": "review_act", "value": ".+"}))["elements"][1]["properties"]
    assert (props["visibilityControl"], props["visibilityValue"], props["regex"]) == ("review_act", ".+", "true")


def test_still_a_section_without_it_carries_no_rule():
    props = gf.build_form(_spec())["elements"][1]["properties"]
    assert set(props) == {"id", "label"}

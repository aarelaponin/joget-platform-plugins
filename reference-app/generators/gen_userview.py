#!/usr/bin/env python3
"""Project-neutral reference userview generator.

The delivery userview generators (per project) fork this shape and add project-specific
policy — category buckets, role maps, per-form save overrides, theme JavaScript, a
project-namespaced uuid seed. This reference generator keeps ONLY the project-neutral
structural core, so it can serve as the round-trip oracle for spec-to-code projectors
(joget-spec-kit) without embedding any project content:

  * categories emitted AS AUTHORED (no bucket collapse / reordering);
  * per-category GroupPermission from an optional `role` (absent = open);
  * CrudMenu / DataListMenu / FormMenu — the platform-neutral menu shapes;
  * a clean Dx8TrimedaTheme (PWA/push disabled per delta D-045) with NO project JS/CSS;
  * deterministic ids: uuid5 over a neutral namespace (same spec → same JSON).

The JSON shapes are extracted from a production-proven delivery generator, so the output
is valid Joget userview definition JSON; the policy that made that generator project-
specific is exactly what is left out.

Spec (YAML):
    userview:
      id: uvExample
      name: "Example"
      footer: "Example"            # optional
      categories:
        - id: cat_ops
          label: "Operations"
          role: "group_officer"    # optional → GroupPermission allowedGroupIds; absent = open
          hide: false              # optional (0.11.0): true → hidden from the menu (hide "yes");
                                   # its menus still open by address, under the same permission
          menus:
            - {type: crud,     label: "Cases",  formId: frmCase, datalistId: list_frmCase}
            - {type: datalist, label: "Queue",  datalistId: list_queue}
            - {type: form,     label: "About",  formId: frmAbout}
            # 0.11.0 (METHOD-2026-09-26-02, point 3), each optional: a form menu's `submit_label`
            # (the words on its button) and `readonly` (written as the platform's "Yes"); a crud
            # menu's `edit_readonly` (the record it opens is only read: no Save). Absent the two
            # new keys, the emission is as before
            - {type: form,     label: "Close the case", formId: actCaseClose,
               submit_label: "Close the case"}
            # METHOD-2026-10-09-05, item 7, optional on a crud or list menu: `chosen_actions:
            # true` — the list declares an act on the rows a person chooses, so the menu draws the
            # box on each row (checkboxPosition left, selectionType multiple) without a Delete.
            - {type: crud,     label: "My cases", formId: frmWork, datalistId: lsMine,
               delete: false, chosen_actions: true}

Usage:  gen_userview.py <spec.yml> <out_dir>
"""
import json
import os
import sys
import uuid

import yaml

NS = uuid.UUID("6ba7b810-9dad-11d1-80b4-00c04fd430c8")
SEED = "joget-userview:"   # neutral namespace (NOT a project prefix)


def uid(name):
    return str(uuid.uuid5(NS, SEED + name))


def _consumes(m, delete_default):
    """Whether the menu offers an action that takes the rows a person chooses: its Delete, or an
    act on chosen rows that its list declares — the spec's `chosen_actions: true`, which the
    kit's projector writes where the model's list carries `chosen_actions` (METHOD-2026-10-09-05,
    item 7: the menu's own empty checkboxPosition overrode the list's, and the act's button stood
    over a list with no box to choose a row by)."""
    return bool(m.get("delete", delete_default)) or bool(m.get("chosen_actions"))


def _selection(consumes):
    """The selection column (checkbox) belongs ONLY when a selection-consuming action
    exists on the menu — the delete action, or an act on chosen rows (`_consumes`).
    Without one, the checkboxes are a dead surface the user cannot act on (A001; STA-01/05).
    Returns (checkboxPosition, selectionType). T3 (on jdx7): confirm empty strings suppress
    the column on CrudMenu/DataListMenu 9.0.7 — the design's proposed 'off' value."""
    return ("left", "multiple") if consumes else ("", "")


def crud_menu(m):
    fid = m["formId"]
    dl = m.get("datalistId", f"list_{fid}")
    # customId keyed by the DATALIST: two crud menus may expose the same form over
    # different lists (worklist vs all-cases) — form-keyed ids would collide.
    # 0.9.9: editFormId is its own key. It was `fid` — the SAME form the menu adds with —
    # since the generator was written, so a menu could not create with one form and edit
    # with another. That is not an exotic need: a `purpose: create` form carries no
    # lifecycle Action select (project_forms.is_create, and rightly — a create advances
    # nothing), so EVERY entity with a lifecycle needs a different form to advance it.
    # The tax-clearance applicant could open their own draft and had no control to submit
    # it; the model said `dlMyRequests.source.form: frmClearanceMine` and the menu edited
    # with frmClearanceApply anyway. Absent `editFormId` the behaviour is unchanged.
    # add=False -> no addFormId -> CrudMenu renders no New button (engine/audited-path
    # creation only); delete=False -> delete button off (e.g. case history retention).
    # Selection column rides on a consuming action (delete on, the default) — delete:false
    # with no bulk action gets no dead checkbox column (A001).
    cbpos, seltype = _selection(_consumes(m, True))
    props = {
        "id": uid("menu:" + dl + ":" + fid), "label": m["label"],
        "addFormId": fid if m.get("add", True) else "",
        "editFormId": m.get("editFormId") or fid,
        "datalistId": dl, "customId": f"{dl}_crud",
        "add-afterSaved": "list", "edit-afterSaved": "list",
        "list-showDeleteButton": "yes" if m.get("delete", True) else "", "rowCount": "true",
        "buttonPosition": "bothLeft", "checkboxPosition": cbpos,
        "selectionType": seltype, "iconIncluded": False}
    if m.get("edit_readonly"):
        # 0.11.0 (METHOD-2026-09-26-02, point 3): a record the menu opens only to be read. The
        # platform's own edit-mode read-only (CrudMenu, Joget DX 9.0.7: "yes".equalsIgnoreCase(
        # edit-readonly)) shows the form with no Save; its values read as labels, and no Edit
        # button turns it back into a form to change. Absent the key, the emission is as before.
        props.update({"edit-readonly": "yes", "edit-readonlyLabel": "true",
                      "edit-showEditButton": ""})
    if m.get("after_save"):
        props.update(crud_after_save_props(m["after_save"], dl))
    if m.get("edit_after_save"):
        # joget-spec-kit METHOD-2026-11-05-135 (R76; MT-DM's W15-W1-4): after an edit is saved, the CRUD menu's own
        # redirection (CrudMenu `edit-afterSaved: redirect`, its URL and the parameter it passes, named by the
        # property names form-creator-api's JsonProcessingService writes) to the page the kit names, handed the value
        # of the field it names under the parameter that page reads. Absent the key, the emission is as before.
        e = m["edit_after_save"]
        props.update({"edit-afterSaved": "redirect", "edit-afterSavedRedirectUrl": str(e["menu"]),
                      "edit-afterSavedRedirectParamName": str(e.get("param") or "id"),
                      "edit-afterSavedRedirectParamvalue": str(e.get("field") or "id")})
    return {"className": "org.joget.plugin.enterprise.CrudMenu", "properties": props}


def crud_after_save_props(after, dl):
    """The page after the save of a CRUD menu (joget-spec-kit METHOD-2026-11-05-149, R81; MT-DM's request 22, item 2):
    for each mode the spec names (`edit`, `add`), the platform's own redirection in place of the return to the list at
    the menu's bare address (`<mode>-afterSaved: list`, which loses the parameter that narrowed the list). CrudMenu,
    Joget DX 9.0.7 (jw-enterprise-plugins-9.0.7.jar, properties/userview/crudMenu.json; CrudMenu.submitDataForm and
    getRedirectUrl): `<mode>-afterSaved` `redirect` sends the person to `<mode>-afterSavedRedirectUrl`, with
    `?<...ParamName>=<value>` appended (`&` where the address already holds a `?`), the value that of the field
    `<mode>-afterSavedRedirectParamvalue` in the form saved (the row's primary key for `id`). `after`, as the kit
    projects it: `menu` the address (the menu's own, `<list>_crud`), `param` the parameter, `field` the field, `modes`
    the modes. Absent the key, the menu is emitted as before."""
    menu, param, field = str(after["menu"]), str(after.get("param") or ""), str(after.get("field") or "")
    if not (menu and param and field):
        raise ValueError(f"crud menu '{dl}': after_save names no menu, parameter or field")
    out = {}
    for mode in after.get("modes") or ["edit"]:
        if mode not in ("edit", "add"):
            raise ValueError(f"crud menu '{dl}': after_save names the mode {mode!r}; a CRUD menu saves in edit or add")
        out.update({f"{mode}-afterSaved": "redirect", f"{mode}-afterSavedRedirectUrl": menu,
                    f"{mode}-afterSavedRedirectParamName": param, f"{mode}-afterSavedRedirectParamvalue": field})
    return out


def datalist_menu(m):
    dl = m["datalistId"]
    # a read-list menu carries no delete by default; selection UI only if a bulk action
    # (or an explicit delete) is declared, else the checkbox column is dead (A001).
    cbpos, seltype = _selection(_consumes(m, False))
    return {"className": "org.joget.apps.userview.lib.DataListMenu", "properties": {
        "id": uid("menu:dl:" + dl), "customId": dl, "label": m["label"], "datalistId": dl,
        "rowCount": "", "buttonPosition": "bothLeft", "checkboxPosition": cbpos,
        "selectionType": seltype, "iconIncluded": False}}


def form_menu(m):
    """A FormMenu the user can actually SUBMIT, unless the spec asks for a display-only one.

    0.9.7: `readonly` was hardcoded "true" here, so every form menu the kit has ever emitted
    rendered uneditable — "New registration" could not be filled in. The acceptance suites never
    saw it because they drive the data API, which is a different door; the defect is only visible
    to a person clicking. Found 2026-08-02 by the owner, on the fifteenth deployment of an app
    whose gate was green.
    Read-only stays expressible (`readonly: true` on the menu) because a display-only form menu is
    a real thing — a printable summary, a confirmation page. It is now a choice rather than the
    only possible outcome.
    """
    fid = m["formId"]
    ro = bool(m.get("readonly", False))
    props = {
        "id": uid("menu:form:" + fid), "customId": fid, "label": m["label"],
        # 0.11.0 (METHOD-2026-09-26-02, point 3): FormMenu reads its read-only checkbox as "Yes"
        # (Joget DX 9.0.7, FormMenu: "Yes".equalsIgnoreCase(readonly)); the "true" written here
        # since 0.9.7 was read as not read-only, and a form placed only for reading ended in Save
        "formId": fid, "readonly": "Yes" if ro else "", "readonlyLabel": "",
        "messageShowAfterComplete": "", "iconIncluded": False}
    if m.get("submit_label"):
        # 0.11.0: the words on the form's button (FormMenu `submitButtonLabel`; the platform
        # writes its own "Save" when it is empty). Absent the key, the emission is as before.
        props["submitButtonLabel"] = str(m["submit_label"])
    if m.get("after_save"):
        props.update(after_save_props(m["after_save"], fid))
    return {"className": "org.joget.apps.userview.lib.FormMenu", "properties": props}


def after_save_props(after, fid):
    """The page after the save (joget-spec-kit METHOD-2026-10-23-03 and METHOD-2026-10-24-01, the
    plan for fixing the method's third construct): the form menu's own redirection after the form
    is saved, in place of the platform's "Form Submitted" (FormMenu, Joget DX 9.0.7: its
    `redirectUrlAfterComplete`, with the value of one field of the form saved passed over by
    `fieldPassover` — `id`, the row saved, read by Form.getPrimaryKeyValue — and the method
    `param`, which writes `?` or `&`, `paramName`, `=` and the value after the address; the
    method `append` writes `/` and the value). `after`, as the kit projects it:
    `menu` the address of the page (a CRUD menu, `<list>_crud`, opened in edit mode on the
    record; or a form or list menu, given the record under `param`); `carries` `saved` (the row
    just saved, its `id`), `opened` (the record the form was opened with, the field `from`) or
    `field` (the field `field` of the form). Absent the key, the menu is emitted as before."""
    menu = str(after["menu"])
    param = str(after.get("param") or "id")
    crud = menu.endswith("_crud") or after.get("mode") == "edit"
    if after.get("mode") == "list" or after.get("carries") == "none":
        # joget-spec-kit METHOD-2026-11-05-135 (R76; W15-W1-3): a list the kit lands on, a CRUD menu's among them, is
        # opened as its menu opens it, on its list, never in edit mode on no record
        crud = False
    url = menu + ("?_mode=edit" if crud else "")
    if after.get("merged"):
        # joget-spec-kit METHOD-2026-11-05-135 (R76; MT-DM's request 19): the page after the save is marked, so that it
        # looks the key passed over up once in the redirect the form's post-processor writes (the kit's
        # `_merged_landing` on that page reads the mark and takes it off)
        url += ("&" if "?" in url else "?") + "_kit_merged=1"
    carries = after.get("carries", "saved")
    if carries == "none":
        # joget-spec-kit METHOD-2026-11-05-135 (R76; W15-W1-3): the page opened as its menu opens it, carrying nothing
        # (FormMenu passes no field over where `fieldPassover` is empty)
        return {"actionAfterSaved": "", "redirectUrlAfterComplete": url,
                "redirectTargetOnComplete": "", "fieldPassover": "",
                "fieldPassoverMethod": "param", "paramName": ""}
    if carries == "opened":
        field = str(after.get("from") or "")
    elif carries == "field":
        field = str(after.get("field") or "")
    else:
        field = "id"
    if not field:
        raise ValueError(f"form menu '{fid}': after_save carries {carries!r} and names no field")
    return {"actionAfterSaved": "", "redirectUrlAfterComplete": url,
            "redirectTargetOnComplete": "", "fieldPassover": field,
            "fieldPassoverMethod": "param", "paramName": param}


def inbox_menu(m):
    """Workflow task inbox (assigned activities). Empty processId/assignmentToDisplay = all
    assignments across the running processes; a processId scopes it to one process."""
    slug = "".join(c if c.isalnum() else "_" for c in m["label"]).strip("_").lower() or "inbox"
    return {"className": "org.joget.apps.userview.lib.InboxMenu", "properties": {
        "id": uid("menu:inbox:" + m["label"]), "customId": "inbox_" + slug, "label": m["label"],
        "assignmentToDisplay": "", "processId": m.get("processId", ""),
        "rowCount": "", "buttonPosition": "bothLeft", "showPopup": "", "iconIncluded": False}}


MENU_BUILDERS = {"crud": crud_menu, "datalist": datalist_menu, "form": form_menu,
                 "inbox": inbox_menu}


def permission(role):
    if not role:
        return {"className": "", "properties": {}}
    # DX GroupPermission reads a ;-delimited multiselect property `allowedGroupIds` (delta D-044).
    return {"className": "org.joget.apps.userview.lib.GroupPermission",
            "properties": {"allowedGroupIds": role}}


def report_menu(m, reports_dir):
    """A report menu inlines the generated JasperReportsMenu (jrxml already embedded by
    gen_reports). Exposing a report is just placing that element into the category; the
    navigation label wins over the report's own name."""
    rid = m["reportId"]
    if not reports_dir:
        raise ValueError(f"report menu '{rid}' needs the reports dir (gen_reports output)")
    path = os.path.join(reports_dir, rid + ".json")
    if not os.path.exists(path):
        raise ValueError(f"report menu '{rid}': {path} not found — run gen_reports first")
    el = json.load(open(path))
    el["properties"]["label"] = m["label"]
    return el


def dashboard_menus(m, dashboards_dir):
    """A dashboard menu inlines the generated dashboard's chart menus (SqlChartMenu elements
    already emitted by gen_dashboards) into the category — one dashboard expands to N chart
    menus (parallel to report_menu, 1→N). If the dashboard has exactly one chart, the nav
    label wins over the chart's own label; with several, each chart keeps its label."""
    did = m["dashboardId"]
    if not dashboards_dir:
        raise ValueError(f"dashboard menu '{did}' needs the dashboards dir (gen_dashboards output)")
    path = os.path.join(dashboards_dir, did + ".json")
    if not os.path.exists(path):
        raise ValueError(f"dashboard menu '{did}': {path} not found — run gen_dashboards first")
    charts = json.load(open(path)).get("menus", [])
    if len(charts) == 1 and m.get("label"):
        charts[0]["properties"]["label"] = m["label"]
    return charts


def _hidden(cat):
    """0.11.0: the category's `hide` as the spec gives it — true (or "yes"/"true") hides it.
    Up to 0.10.0 `hide` was written empty whatever the spec said, so a category the model hides
    (the kit's categories of the forms that belong to a record, among them) was shown in the
    menu, where such a form opens on nothing (joget-spec-kit totality T112)."""
    v = cat.get("hide")
    return v is True or str(v).strip().lower() in ("yes", "true")


def category(cat, reports_dir=None, dashboards_dir=None):
    menus = []
    for m in cat["menus"]:
        if m.get("type") == "report":
            menus.append(report_menu(m, reports_dir)); continue
        if m.get("type") == "dashboard":
            menus.extend(dashboard_menus(m, dashboards_dir)); continue
        builder = MENU_BUILDERS.get(m.get("type"))
        if builder is None:
            raise ValueError(f"unknown menu type '{m.get('type')}' in category '{cat['id']}'")
        menus.append(builder(m))
    return {"className": "org.joget.apps.userview.model.UserviewCategory",
            "menus": menus, "properties": {
                "hide": "yes" if _hidden(cat) else "",
                "permission": permission(cat.get("role")), "comment": "",
                "id": "category-" + uid("category:" + cat["id"]),
                "label": cat["label"], "iconIncluded": ""}}


# R71 (METHOD-2026-11-05-129; MT-DM's request 4 of 16 November 2026): a spec's `home_crumb` is the words of the theme's
# first crumb. Dx8TrimedaTheme draws its breadcrumb as `<ul class="breadcrumb"><li> <a href="<home>">` + the message
# theme.universal.home ("Home") + `</a> ...` (wflow-core 9.0.7, Dx8TrimedaTheme.getBreadcrumb, javap -v constant #793),
# and runs the theme's `js` property on every page (UniversalTheme.getJs). The script writes the words into that link,
# whenever the page draws its crumb again; the link still leads where it led. A spec without the key writes `js` "" as
# before, byte for byte.
_HOME_CRUMB_JS = """(function () {
  /* R71: the first crumb's words, the record's own */
  var W = %s;
  function crumb() {
    var as = document.querySelectorAll("ul.breadcrumb > li:first-child > a");
    for (var i = 0; i < as.length; i++) { if (as[i].textContent !== W) { as[i].textContent = W; } }
  }
  if (document.readyState === "loading") { document.addEventListener("DOMContentLoaded", crumb); } else { crumb(); }
  try { new MutationObserver(crumb).observe(document.documentElement, {childList: true, subtree: true}); } catch (e) {}
})();"""


def home_crumb_js(words):
    """R71: the theme's script that writes `words` as the first crumb, or "" where the spec names none."""
    if words is None:
        return ""
    if not isinstance(words, str) or not words.strip() or "\n" in words or "\r" in words:
        raise ValueError("a userview's home_crumb is one line of words, not %r" % (words,))
    return _HOME_CRUMB_JS % json.dumps(words, ensure_ascii=False).replace("<", "\\u003c").replace(">", "\\u003e")


def build_userview(spec, reports_dir=None, dashboards_dir=None):
    uv = spec["userview"]
    uv_id, uv_name = uv["id"], uv["name"]
    return {"className": "org.joget.apps.userview.model.Userview",
            "categories": [category(c, reports_dir, dashboards_dir) for c in uv["categories"]],
            "properties": {"logoutText": "Logout", "welcomeMessage": "",
                           "name": uv_name, "description": "",
                           "footerMessage": uv.get("footer", ""), "id": uv_id},
            "setting": {"properties": {
                "tempDisablePermissionChecking": "", "userviewDescription": "",
                "userviewId": uv_id, "hideThisUserviewInAppCenter": "",
                "userview_thumbnail": "", "userview_category": "",
                "theme": {"className": "org.joget.apps.userview.lib.Dx8TrimedaTheme",
                          "properties": {"disablePwa": "true", "disablePush": "true",
                                         "js": home_crumb_js(uv.get("home_crumb")), "css": ""}},
                "permission": {"className": "", "properties": {}},
                "userviewName": uv_name}}}


def main():
    spec_path, out_dir = sys.argv[1], sys.argv[2]
    reports_dir = sys.argv[3] if len(sys.argv) > 3 else None    # optional: gen_reports output
    dashboards_dir = sys.argv[4] if len(sys.argv) > 4 else None  # optional: gen_dashboards output
    spec = yaml.safe_load(open(spec_path))
    uv = build_userview(spec, reports_dir, dashboards_dir)
    os.makedirs(out_dir, exist_ok=True)
    out = os.path.join(out_dir, uv["properties"]["id"] + ".json")
    with open(out, "w") as f:
        json.dump(uv, f, indent=2)
    n = sum(len(c["menus"]) for c in uv["categories"])
    print(f"userview {uv['properties']['id']}: {len(uv['categories'])} categories, {n} menus -> {out}")


if __name__ == "__main__":
    main()

"""R71 (METHOD-2026-11-05-129): the generators' half of MT-DM's request 4 (the first crumb's words, gen_userview) and of
its request 16c (a column of several kinds, gen_datalists 0.18.0, kinded_format). Each fails on the generators as they
stood before the round and passes after; a spec without the new keys is written as before."""
import json
import os
import pathlib
import subprocess
import sys

import pytest
import yaml

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import gen_datalists as gd  # noqa: E402
import gen_userview as gu  # noqa: E402


def _uv(**extra):
    return {"userview": {"id": "uvT", "name": "T", **extra,
                         "categories": [{"id": "c", "label": "C", "menus": [{"type": "form", "label": "F",
                                                                              "formId": "frmF"}]}]}}


def test_the_first_crumb_reads_the_specs_words():
    js = gu.build_userview(_uv(home_crumb="Back to the worklist"))["setting"]["properties"]["theme"]["properties"]["js"]
    assert '"Back to the worklist"' in js and "ul.breadcrumb > li:first-child > a" in js, js


def test_a_spec_without_the_crumb_writes_the_theme_as_before():
    theme = gu.build_userview(_uv())["setting"]["properties"]["theme"]
    assert theme == {"className": "org.joget.apps.userview.lib.Dx8TrimedaTheme",
                     "properties": {"disablePwa": "true", "disablePush": "true", "js": "", "css": ""}}


def test_the_crumbs_words_cannot_close_the_script():
    js = gu.home_crumb_js("</script><b>x")
    assert "</script>" not in js.split("var W = ", 1)[1].split(";", 1)[0]
    with pytest.raises(ValueError):
        gu.home_crumb_js("two\nlines")


KINDED = {"type": "kinded", "by": "action",
          "options": [{"value": "open", "label": "Open"}, {"value": "in_progress", "label": "In Progress"}],
          "person": {"when": ["moved to another officer"], "formDefId": "recUser", "tableName": "mtcadm_user",
                     "keyColumn": "directory_identifier", "wordsColumn": "name"}}


def _gen(tmp_path, fmt):
    spec = {"datalist": {"id": "lsH", "name": "H", "binder": {"type": "form", "formDefId": "recH"},
                         "columns": [{"id": "action", "label": "What"}, {"id": "value_before", "label": "Before",
                                                                          "formatter": fmt}]}}
    (tmp_path / "in").mkdir()
    (tmp_path / "in" / "DL-lsH.spec.yml").write_text(yaml.safe_dump(spec), encoding="utf-8")
    r = subprocess.run([sys.executable, "-B", str(HERE / "gen_datalists.py"), str(tmp_path / "in"), str(tmp_path / "out")],
                       capture_output=True, text=True)
    assert r.returncode == 0, r.stdout + r.stderr
    return json.loads((tmp_path / "out" / "lsH.json").read_text(encoding="utf-8"))


def test_a_kinded_column_is_written_as_the_platforms_beanshell_formatter(tmp_path):
    col = _gen(tmp_path, KINDED)["columns"][1]
    fmt = col["format"]
    assert fmt["className"] == "org.joget.plugin.enterprise.BeanShellFormatter", fmt
    s = fmt["properties"]["script"]
    assert 'evaluateColumnValueFromRow(row,"action")' in s and 'ps.add("moved to another officer");' in s, s
    assert 'd.find("recUser","mtcadm_user","WHERE e.customProperties.directory_identifier = ?"' in s, s
    assert 'w.put("in_progress","In Progress");' in s and 'getProperty("name")' in s, s


def test_a_kinded_column_missing_its_person_is_refused():
    bad = json.loads(json.dumps(KINDED))
    del bad["person"]["wordsColumn"]
    with pytest.raises(ValueError):
        gd.kinded_format(bad)


# ------------------------------------------------------------- the script, run by the platform's own formatter
try:
    from test_gen_datalists_file_column import JARS, JAVA, NEEDS, RUN_JAVA, TOMCAT
except Exception:                                   # noqa: BLE001 - the harness is R53's; without it, skipped
    NEEDS = pytest.mark.skip(reason="R53's harness of the platform's formatters is not there")
    JARS = JAVA = RUN_JAVA = TOMCAT = None


@NEEDS
def test_the_script_words_each_kind_on_the_platforms_beanshell_formatter(tmp_path):
    """On the installation's own BeanShellFormatter (R53's harness: no request, no app, no database): a state by its
    words, a value no list holds as stored, an empty value empty, and a person's key - whose record cannot be read here,
    with no database - as stored, the script's fallback."""
    hx = lambda s: s.encode("utf-8").hex()
    cases = [("state", "in_progress", "moved"), ("words", "paid; in part", "changed"), ("empty", "", "moved"),
             ("person", "joseph.camilleri", "moved to another officer")]
    lines = ["\t".join([label, "-", "-", hx(val), f"action={hx(kind)}"]) for label, val, kind in cases]
    (tmp_path / "cases.txt").write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    (tmp_path / "Run.java").write_text(RUN_JAVA, encoding="utf-8", newline="\n")
    (tmp_path / "script.bsh").write_text(gd.kinded_format(KINDED)["properties"]["script"], encoding="utf-8",
                                         newline="\n")
    cp = os.pathsep.join([str(JARS / "*"), str(TOMCAT / "lib" / "*")])
    r = subprocess.run([JAVA, "-cp", cp, str(tmp_path / "Run.java"), "column", str(tmp_path / "script.bsh"),
                        "value_before", str(tmp_path / "cases.txt"), str(tmp_path / "out.txt")],
                       capture_output=True, timeout=600)
    assert r.returncode == 0, (r.stdout + r.stderr).decode("utf-8", "replace")[-4000:]
    got = {}
    for ln in (tmp_path / "out.txt").read_text(encoding="utf-8").splitlines():
        label, h = ln.split("\t")
        got[label] = None if h == "<null>" else bytes.fromhex(h).decode("utf-8")
    assert got == {"state": "In Progress", "words": "paid; in part", "empty": "", "person": "joseph.camilleri"}, got


# ------------------------------------------------------------ every part of the two generators' rules, one case each
# Added by version 10 of the round (METHOD-2026-11-05-129): each refusal of home_crumb_js and kinded_format, the person
# keyed by the row identifier, and every value written into the script as a string of its own. Each fails on the
# generators as they stood before the round, which had neither function.

def test_parts_the_crumbs_words_are_one_line_of_words_or_none():
    assert gu.home_crumb_js(None) == ""
    for bad in ("   ", 5, "two\rlines"):
        with pytest.raises(ValueError):
            gu.home_crumb_js(bad)


def test_parts_a_kinded_column_names_its_kind_its_person_and_the_kinds_of_a_person():
    for path, value in ((("by",), "a b"), (("by",), None), (("person", "formDefId"), "rec User"),
                        (("person", "tableName"), None), (("person", "keyColumn"), "x;y"),
                        (("person", "when"), []), (("person", "when"), ["moved", ""]), (("person", "when"), "moved")):
        bad = json.loads(json.dumps(KINDED))
        d = bad
        for k in path[:-1]:
            d = d[k]
        d[path[-1]] = value
        with pytest.raises(ValueError):
            gd.kinded_format(bad)


def test_parts_a_person_keyed_by_the_row_identifier_is_read_by_it_and_each_value_is_a_string_of_its_own():
    k = json.loads(json.dumps(KINDED))
    k["person"]["keyColumn"] = "id"
    k["options"].append({"value": 'a"b', "label": 'The "quoted" \\ one'})
    s = gd.kinded_format(k)["properties"]["script"]
    assert '"WHERE e.id = ?"' in s and "customProperties.id" not in s, s
    assert 'w.put("a\\"b","The \\"quoted\\" \\\\ one");' in s, s

"""R82 (METHOD-2026-11-05-151; MT-DM's request 22, item 6): build_jwa puts the build's environment variables - the
reference counters the kit's build_app writes beside the build as environment_variables.json - into the app's
environmentVariableList, each with its id, its value (the last number taken) and its remarks; a build without the
file keeps the list empty, as before; and the platform's own reader of an app's export (simple-xml's Persister over
the platform's own AppDefinition, as AppServiceImpl reads appDefinition.xml) reads each counter back with its value,
where an installation of the platform stands to be read (JOGET_PLATFORM_LIB: its WEB-INF/lib)."""
import json
import os
import pathlib
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

import pytest

HERE = pathlib.Path(__file__).resolve().parent
PLATFORM = pathlib.Path(os.environ.get("JOGET_PLATFORM_LIB") or
                        "C:/Users/aarel/joget-enterprise-linux-9.0.7-10/apache-tomcat-11.0.21/webapps/jw/WEB-INF/lib")
CLASSES = pathlib.Path(os.environ.get("JOGET_PLATFORM_CLASSES") or PLATFORM.parent / "classes")
JAVA = shutil.which("java")
ENVS = [{"id": "notice_reference_DN_2026", "value": "19999", "remarks": "the counter of notice <DN> & co"},
        {"id": "notice_reference_DN_2025", "value": "31552", "remarks": ""}]


def build(tmp_path, envs):
    gen = tmp_path / "gen"
    for sub in ("forms", "datalists", "userviews"):
        (gen / sub).mkdir(parents=True)
    if envs is not None:
        (gen / "environment_variables.json").write_text(json.dumps(envs), encoding="utf-8")
    jwa = tmp_path / "app.jwa"
    r = subprocess.run([sys.executable, str(HERE / "build_jwa.py"), str(gen), "r82App", "R82 & co", str(jwa)],
                       capture_output=True, text=True)
    assert r.returncode == 0, r.stderr
    with zipfile.ZipFile(jwa) as z:
        raw = z.read("appDefinition.xml")
    return ET.fromstring(raw), r.stdout, raw


def test_the_counters_go_into_the_environment_variable_list(tmp_path):
    root, said, _raw = build(tmp_path, ENVS)
    got = [(e.findtext("id"), e.findtext("appId"), e.findtext("appVersion"), e.findtext("value"), e.findtext("remarks"))
           for e in root.find("environmentVariableList")]
    assert got == [("notice_reference_DN_2026", "r82App", "1", "19999", "the counter of notice <DN> & co"),
                   ("notice_reference_DN_2025", "r82App", "1", "31552", "")]
    assert "environment variables 2" in said


def test_without_the_file_the_list_stays_empty(tmp_path):
    root, said, _raw = build(tmp_path, None)
    assert list(root.find("environmentVariableList")) == []
    assert "environment variables 0" in said


READER = r"""
import org.joget.apps.app.model.AppDefinition;
import org.joget.apps.app.model.EnvironmentVariable;
public class R82Import {
    public static void main(String[] a) throws Exception {
        // as the platform reads an export's appDefinition.xml (AppServiceImpl.importApp, Joget DX 9.0.7): simple-xml's
        // Persister over a RegistryMatcher that binds java.util.Date to the platform's CustomDateFormatTransformer,
        // reading its own AppDefinition not strictly (Serializer.read(Class, InputStream, false)), so that an element
        // the class does not map, such as the export's <published>, is passed over as the platform passes it over
        org.simpleframework.xml.transform.RegistryMatcher m = new org.simpleframework.xml.transform.RegistryMatcher();
        m.bind(java.util.Date.class, new org.joget.apps.app.service.CustomDateFormatTransformer());
        AppDefinition app = new org.simpleframework.xml.core.Persister(m).read(AppDefinition.class,
                new java.io.FileInputStream(a[0]), false);
        java.io.PrintStream o = new java.io.PrintStream(System.out, true, "UTF-8");
        o.println("app|" + app.getId() + "|" + app.getVersion());
        java.util.Collection<EnvironmentVariable> l = app.getEnvironmentVariableList();
        if (l != null) { for (EnvironmentVariable e : l) { o.println("env|" + e.getId() + "|" + e.getValue() + "|" + e.getRemarks()); } }
    }
}
"""


@pytest.mark.skipif(JAVA is None or not (PLATFORM / "wflow-core-9.0.7.jar").is_file(),
                    reason="no java, or no installation of the platform (JOGET_PLATFORM_LIB: its WEB-INF/lib) to "
                           "read the export with")
def test_the_platforms_own_reader_reads_the_counters_back(tmp_path):
    _root, _said, raw = build(tmp_path, ENVS)
    (tmp_path / "appDefinition.xml").write_bytes(raw)
    (tmp_path / "R82Import.java").write_text(READER, encoding="utf-8", newline="\n")
    cp = os.pathsep.join([str(CLASSES), str(PLATFORM / "*")])
    r = subprocess.run([JAVA, "-Dfile.encoding=UTF-8", "-cp", cp, str(tmp_path / "R82Import.java"),
                        str(tmp_path / "appDefinition.xml")],
                       capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=600)
    print(r.stdout, r.stderr)
    assert r.returncode == 0, r.stderr[-2000:]
    lines = [ln for ln in r.stdout.splitlines() if ln.startswith(("app|", "env|"))]
    assert lines[0] == "app|r82App|1"
    assert lines[1] == "env|notice_reference_DN_2026|19999|the counter of notice <DN> & co"
    # an empty <remarks/> is read as no remark: the platform's reader gives null for it
    assert lines[2] in ("env|notice_reference_DN_2025|31552|", "env|notice_reference_DN_2025|31552|null")
    assert len(lines) == 3

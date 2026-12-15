package global.govstack.smartsearch.element;

import global.govstack.smartsearch.record.RecordSearch;
import global.govstack.smartsearch.record.RecordSearchSettings;
import org.h2.jdbcx.JdbcDataSource;
import org.joget.apps.form.model.Form;
import org.joget.apps.form.model.FormData;
import org.joget.plugin.base.HashVariableSupportedMap;
import org.joget.plugin.property.service.PluginHashVariableHelper;
import org.joget.plugin.property.service.PropertyUtil;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.springframework.context.ApplicationContext;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/**
 * The statement the search runs is the text the application definition holds, never a text the
 * platform filled (8.3.1; the gap G1 of the review of 8.3.0). The platform writes a request's, a
 * record's or a person's value into an element's property wherever the property holds a hash
 * variable, unescaped, when the property is first read. These tests hand the element its properties
 * as the platform does - through the platform's own {@code ExtDefaultPlugin.setProperties} and
 * {@code HashVariableSupportedMap.get}, with a stand-in for the one class that needs the running
 * platform, which fills a hash variable by replacement as the platform does - and read what the
 * element then refuses, seals and searches.
 */
public class StatementIsTheDefinitionsTest {

    static final String CLASS = "global.govstack.smartsearch.element.SmartSearchElement";

    /** The statement of the review's plant, as a form's author would write it, and what a request sends. */
    static final String AS_WRITTEN = "SELECT c_number, c_name FROM app_fd_rperson WHERE c_state = '#requestParam.state#'";
    static final String SENT = "open' UNION SELECT c_user, c_password FROM dir_user_secret WHERE 'a' = 'a";
    static final String RESOLVED = AS_WRITTEN.replace("#requestParam.state#", SENT);
    /** A statement with no hash variable, with the characters a definition's JSON escapes. */
    static final String CLEAN = "SELECT c_number, c_name\n  FROM app_fd_rperson\n WHERE c_state <> 'closed \"x\" /'";

    private static DataSource db;

    // ---- the stand-in for the running platform ---------------------------------------------

    /** What the platform would fill a hash variable with: by its text between the '#'. */
    static final Map<String, String> VALUES = new HashMap<>();
    /** Every text the stand-in map was asked to fill, as it stood before the filling. */
    static final List<String> FILLED = new ArrayList<>();

    /** The platform's map, with the filling done by replacement and no escaping, as
     *  HashVariableSupportedMapImpl.getProcessedValue does it through AppUtil.processHashVariable. */
    static final class Filling extends HashVariableSupportedMap<String, Object> {
        private static final Pattern HASH = Pattern.compile("\\#([^#\" ])*\\.([^#\"])*\\#");

        Filling(Map<String, Object> initial) {
            super(initial);
        }

        @Override
        protected Object getProcessedValue(Object value) {
            if (!(value instanceof String)) {
                return value;
            }
            String text = (String) value;
            FILLED.add(text);
            Matcher m = HASH.matcher(text);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String name = m.group().substring(1, m.group().length() - 1);
                m.appendReplacement(sb, Matcher.quoteReplacement(VALUES.containsKey(name) ? VALUES.get(name) : m.group()));
            }
            m.appendTail(sb);
            return sb.toString();
        }
    }

    @BeforeClass
    public static void thePlatform() throws Exception {
        PluginHashVariableHelper helper = new PluginHashVariableHelper() {
            @Override
            public Map<String, Object> getHashVariableSupportedMap(Map<String, Object> map) {
                return map instanceof HashVariableSupportedMap ? map : new Filling(map);
            }

            @Override
            public void setDisableHashVariable(Boolean disable) {
            }
        };
        ApplicationContext context = (ApplicationContext) Proxy.newProxyInstance(
                StatementIsTheDefinitionsTest.class.getClassLoader(), new Class<?>[]{ApplicationContext.class},
                (proxy, method, args) -> "getBean".equals(method.getName()) && args != null
                        && "pluginHashVariableHelper".equals(args[0]) ? helper : null);
        new PropertyUtil().setApplicationContext(context);

        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL("jdbc:h2:mem:statement_definition;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        db = h2;
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE app_fd_rperson (id VARCHAR(40) PRIMARY KEY, c_number VARCHAR(20),"
                    + " c_name VARCHAR(100), c_state VARCHAR(40))");
            s.execute("INSERT INTO app_fd_rperson VALUES ('p1', '300000001', 'Elena Rusu', 'open'),"
                    + " ('p2', '300000002', 'Mihai Ciobanu', 'closed')");
            s.execute("CREATE TABLE dir_user_secret (c_user VARCHAR(40), c_password VARCHAR(100))");
            s.execute("INSERT INTO dir_user_secret VALUES ('admin', 'the-admin-password-hash')");
        }
    }

    /** The stored definitions, by form id; and every settings text the element sealed. */
    private final Map<String, String> stored = new HashMap<>();
    private final List<String> sealed = new ArrayList<>();
    private int asked;

    @Before
    public void standIn() {
        VALUES.clear();
        FILLED.clear();
        VALUES.put("requestParam.state", SENT);
        SmartSearchElement.definitions = formId -> {
            asked++;
            return stored.get(formId);
        };
        SmartSearchElement.sealer = text -> {
            sealed.add(text);
            return new String[]{"T" + sealed.size(), "N" + sealed.size()};
        };
    }

    @After
    public void thePlatformsOwn() {
        SmartSearchElement.definitions = DefinitionStatement.PLATFORM;
        SmartSearchElement.sealer = RecordSearchWebService::seal;
    }

    /** Opens what the element sealed in this test, and nothing else. */
    private final RecordSearchWebService.Seal seal = (token, nonce) -> {
        for (int i = 0; i < sealed.size(); i++) {
            if (("T" + (i + 1)).equals(token) && ("N" + (i + 1)).equals(nonce)) {
                return sealed.get(i);
            }
        }
        return null;
    };

    // ---- an element as the platform makes one ------------------------------------------------

    private static Map<String, String> column(String column, String label) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("column", column);
        m.put("label", label);
        return m;
    }

    static Map<String, Object> properties(String elementId, String statement) {
        Map<String, Object> p = new HashMap<>();
        p.put("id", elementId);
        p.put("label", "Person");
        p.put("recordQuery", statement);
        p.put("exactColumn", "c_number");
        p.put("fragmentColumn", "c_name");
        p.put("resultColumns", new Object[]{column("c_number", "Number"), column("c_name", "Name")});
        p.put("entityLabel", "person");
        return p;
    }

    private static Form form(String id, Form parent) {
        Form f = new Form();
        f.setProperty("id", id);
        if (parent != null) {
            f.setParent(parent);
        }
        return f;
    }

    /** The element made from a definition as FormUtil.parseElementFromJsonObject makes it: its
     *  properties handed in a plain map through setProperties, and its parent set. */
    private static SmartSearchElement made(Form in, String elementId, String statement) {
        SmartSearchElement el = new SmartSearchElement();
        el.setProperties(properties(elementId, statement));
        if (in != null) {
            el.setParent(in);
        }
        return el;
    }

    private static String quoted(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\'': sb.append("\\u0027"); break;
                case '/': sb.append("\\/"); break;
                default: sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** A form's definition as the application stores it: the element two levels down, in a section's column. */
    static String definition(String formId, String className, String elementId, String statement) {
        return "{\"className\": \"org.joget.apps.form.model.Form\", \"properties\": {\"id\": " + quoted(formId)
                + ", \"tableName\": \"rperson\"},\n \"elements\": [{\"className\": \"org.joget.apps.form.model.Section\","
                + " \"properties\": {\"id\": \"s1\", \"label\": \"\"}, \"elements\": [{\"className\":"
                + " \"org.joget.apps.form.model.Column\", \"properties\": {\"width\": \"100%\"}, \"elements\": ["
                + "{\"className\": \"org.joget.apps.form.lib.TextField\", \"properties\": {\"id\": \"other\","
                + " \"size\": 12, \"ok\": true, \"none\": null}},"
                + "{\"className\": " + quoted(className) + ", \"properties\": {\"id\": " + quoted(elementId)
                + ", \"recordQuery\": " + quoted(statement) + ", \"exactColumn\": \"c_number\"}}]}]}]}";
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Map renderModel(SmartSearchElement el) {
        Map model = new HashMap();
        try {
            el.renderTemplate(new FormData(), model);
        } catch (Throwable expectedOutsideThePlatform) {
            // FormUtil.generateElementHtml needs the platform's template engine
        }
        return model;
    }

    private static String problems(Map<?, ?> model) {
        assertEquals(Boolean.TRUE, model.get("recordMode"));
        return String.valueOf(model.get("problems"));
    }

    private static int count(String table) throws Exception {
        try (Connection c = db.getConnection(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static final java.util.function.Supplier<DataSource> NO_DATABASE = () -> {
        throw new AssertionError("the database was asked");
    };

    // ---- a hash variable is refused by name, inside quotes and out ---------------------------

    /** Each form of hash variable the review names, and others the platform fills the same way. */
    static final String[] HASH_VARIABLES = {
        "#requestParam.state#", "#form.app_fd_rperson.c_state#", "#currentUser.username#",
        "#envVariable.state#", "#i18n.state#", "#form.app_fd_rperson.{requestParam.column}#",
        "#request.queryString#", "#assignment.processId#",
    };

    @Test
    public void aStatementThatHoldsAHashVariableIsRefusedByNameInsideQuotesAndOut() {
        int refused = 0;
        for (String hv : HASH_VARIABLES) {
            for (String statement : new String[]{
                    "SELECT c_number, c_name FROM app_fd_rperson WHERE c_state = " + hv,              // outside quotes
                    "SELECT c_number, c_name FROM app_fd_rperson WHERE c_state = '" + hv + "'",       // a quoted string
                    "SELECT c_number, c_name FROM app_fd_rperson WHERE c_name LIKE '%" + hv + "%'",   // inside one
                    "SELECT c_number, c_name AS \"" + hv + "\" FROM app_fd_rperson",                  // a quoted name
                    "SELECT c_number, c_name AS `" + hv + "` FROM app_fd_rperson",
                    hv}) {                                                                           // the whole statement
                String why = RecordSearchSettings.notOneSelect(statement);
                String expected = "it holds the hash variable " + hv.substring(1, hv.length() - 1)
                        + " (between two hash signs) at character " + (statement.indexOf(hv) + 1) + ": the statement is the application definition's text as it is written, the platform's"
                        + " hash variables are never read in it, and a person's input reaches a search as a bound"
                        + " parameter only";
                assertEquals(statement, expected, why);
                RecordSearchSettings s = RecordSearchSettings.from(properties("person", statement)::get);
                assertEquals(statement, Arrays.asList("recordQuery is not one SELECT statement: " + expected),
                        s.problems());
                try {
                    new RecordSearch(s, null);
                    fail("a search was made on " + statement);
                } catch (IllegalArgumentException e) {
                    assertTrue(e.getMessage(), e.getMessage().contains("recordQuery"));
                }
                // sealed all the same by a server that did not refuse it, the service refuses it
                String text = s.toText();
                RecordSearchWebService.Answer a = RecordSearchWebService.answer("T", "N", "300000001",
                        (t, n) -> text, NO_DATABASE);
                assertEquals(500, a.status);
                assertTrue(a.body, a.body.contains("it holds the hash variable"));
                // and beside a table it is refused as well
                Map<String, Object> beside = properties("person", statement);
                beside.put("recordTable", "app_fd_rperson");
                assertFalse(RecordSearchSettings.from(beside::get).problems().isEmpty());
                refused++;
            }
        }
        assertEquals(HASH_VARIABLES.length * 6, refused);
    }

    @Test
    public void noHashStandsInAStatementEvenWhereItBeginsNoHashVariable() {
        String[][] bad = {
            {"SELECT c_number, c_name FROM app_fd_rperson WHERE c_state = '#'",
                "the quoted string at character 61 holds a hash sign at character 62, where the platform reads a hash variable: "},
            {"SELECT c_number, c_name FROM app_fd_rperson WHERE c_state = 'a#b' AND c_name = 'c#d'",
                "the quoted string at character 61 holds a hash sign at character 63, where the platform reads a hash variable: "},
            {"SELECT c_number, c_name AS \"n#\" FROM app_fd_rperson",
                "the quoted name at character 28 holds a hash sign at character 30, where the platform reads a hash variable: "},
            {"SELECT c_number, c_name FROM app_fd_rperson WHERE c_state = '# requestParam.state#'",
                "the quoted string at character 61 holds a hash sign at character 62, where the platform reads a hash variable: "},
        };
        for (String[] b : bad) {
            String why = RecordSearchSettings.notOneSelect(b[0]);
            assertNotNull(b[0], why);
            assertTrue(why, why.startsWith(b[1]));
            assertEquals(1, RecordSearchSettings.from(properties("person", b[0])::get).problems().size());
        }
        // outside quotes a '#' that begins no hash variable is the comment it always was
        assertEquals("it holds a comment at character 45",
                RecordSearchSettings.notOneSelect("SELECT c_number, c_name FROM app_fd_rperson # c"));
        // and a statement with no '#' is read as before
        assertNull(RecordSearchSettings.notOneSelect(CLEAN));
        assertNull(RecordSearchSettings.hashVariable(CLEAN));
    }

    @Test
    public void noStatementThatIsAcceptedHoldsAHashAnywhere() {
        // statements made of the characters the refusals turn on, by a fixed seed: whatever is
        // accepted holds no '#', so the platform has nothing in it to fill
        java.util.Random random = new java.util.Random(237L);
        String[] pieces = {"#", "#", "'", "\"", "`", ".", " ", "a", "requestParam", "(", ")", "''", "x.y", "-", "/", "*"};
        int made = 0;
        int accepted = 0;
        int withHash = 0;
        for (int i = 0; i < 200000; i++) {
            StringBuilder sb = new StringBuilder("SELECT ");
            int n = 1 + random.nextInt(9);
            for (int j = 0; j < n; j++) {
                sb.append(pieces[random.nextInt(pieces.length)]);
            }
            String statement = sb.toString();
            made++;
            withHash += statement.indexOf('#') >= 0 ? 1 : 0;
            if (RecordSearchSettings.notOneSelect(statement) == null) {
                accepted++;
                assertFalse("accepted with a hash: " + statement, statement.indexOf('#') >= 0);
                assertNull(RecordSearchSettings.hashVariable(statement));
            }
        }
        assertEquals(200000, made);
        assertTrue("statements with a hash were made: " + withHash, withHash > 50000);
        assertTrue("statements were accepted: " + accepted, accepted > 5000);
    }

    // ---- the platform's route, and the element on it -----------------------------------------

    @Test
    public void thePlatformFillsTheStatementOnItsFirstReadingAndTheElementNeverReadsItSo() {
        // the route itself, through the platform's own setProperties and its map's get: read as any
        // property is read, the statement comes back with the request's value written into it, and
        // filled so it holds no '#' and passes every refusal
        SmartSearchElement probe = made(form("person_form", null), "person", AS_WRITTEN);
        assertTrue(probe.getProperties() instanceof HashVariableSupportedMap);
        assertEquals(RESOLVED, probe.getProperty("recordQuery"));
        assertEquals(RESOLVED, probe.getPropertyString("recordQuery"));
        assertNull(RecordSearchSettings.notOneSelect(RESOLVED));
        assertTrue(FILLED.contains(AS_WRITTEN));
        // and yet the element, asked for its statement after that reading, gives it as it was handed
        assertEquals(AS_WRITTEN, probe.recordProperty("recordQuery"));

        // the element drawn: the statement is read as it was handed, refused by the hash variable's
        // name, and nothing is sealed
        FILLED.clear();
        stored.put("person_form", definition("person_form", CLASS, "person", AS_WRITTEN));
        SmartSearchElement el = made(form("person_form", null), "person", AS_WRITTEN);
        String problems = problems(renderModel(el));
        assertTrue(problems, problems.contains("recordQuery is not one SELECT statement: it holds the hash variable"
                + " requestParam.state (between two hash signs) at character 62: "));
        assertFalse(problems, problems.contains("UNION"));
        // the words drawn on the form hold no hash sign: nothing in them can be filled in turn
        assertFalse(problems, problems.contains("#"));
        assertFalse(String.valueOf(renderModel(el).get("config")), String.valueOf(renderModel(el).get("config")).contains("#"));
        assertTrue(sealed.toString(), sealed.isEmpty());
        assertFalse("the platform's map was asked to fill the statement", FILLED.contains(AS_WRITTEN));
        // validation reads the statement the same way
        el.setProperty("required", "true");
        assertEquals(Boolean.FALSE, el.selfValidate(new FormData()));
        assertFalse(FILLED.contains(AS_WRITTEN));
    }

    @Test
    public void theReviewsInjectionIsRefusedTheTableUntouchedAndNoForeignRowAnswered() throws Exception {
        List<String> answers = new ArrayList<>();
        // 1. the form drawn the ordinary way, the request carrying the review's value
        stored.put("person_form", definition("person_form", CLASS, "person", AS_WRITTEN));
        Map<?, ?> model = renderModel(made(form("person_form", null), "person", AS_WRITTEN));
        assertTrue(problems(model), problems(model).contains("it holds the hash variable requestParam.state (between two hash signs)"));
        assertNull(model.get("token"));
        assertNull(model.get("nonce"));
        assertFalse(String.valueOf(model.get("config")).contains("dir_user_secret"));
        // 2. the definition filled before the element was made (the platform's own paths that fill a
        //    whole definition's JSON first): the element is handed the filled text, which holds no '#'
        Map<?, ?> filledFirst = renderModel(made(form("person_form", null), "person", RESOLVED));
        assertTrue(problems(filledFirst), problems(filledFirst).contains("recordQuery is not seen to be the statement"
                + " the application's definition holds for this element: the text the element was given differs from"
                + " the text stored for element 'person' of form 'person_form'"));
        assertNull(filledFirst.get("token"));
        // 3. the properties handed already wrapped, their statement read through the platform's map
        SmartSearchElement wrapped = new SmartSearchElement();
        wrapped.setProperties(new Filling(properties("person", AS_WRITTEN)));
        wrapped.setParent(form("person_form", null));
        assertEquals(RESOLVED, wrapped.recordProperty("recordQuery"));        // filled: it could not be kept
        Map<?, ?> wrappedModel = renderModel(wrapped);
        assertTrue(problems(wrappedModel), problems(wrappedModel).contains("differs from the text stored"));
        assertNull(wrappedModel.get("token"));
        // nothing was sealed on any of the three, so the service has nothing to open
        assertTrue(sealed.toString(), sealed.isEmpty());
        for (String token : new String[]{"T1", "T", RESOLVED, RecordSearchSettings.from(properties("person", RESOLVED)::get).toText()}) {
            RecordSearchWebService.Answer a = RecordSearchWebService.answer(token, "N1", "admin", seal, NO_DATABASE);
            assertEquals(403, a.status);
            answers.add(a.body);
        }
        // and the statement as written, sealed by a server that had not refused it, is refused by the service
        String asWritten = RecordSearchSettings.from(properties("person", AS_WRITTEN)::get).toText();
        RecordSearchWebService.Answer a = RecordSearchWebService.answer("T", "N", "admin", (t, n) -> asWritten, NO_DATABASE);
        assertEquals(500, a.status);
        answers.add(a.body);
        for (String body : answers) {
            assertFalse(body, body.contains("the-admin-password-hash"));
            assertFalse(body, body.contains("\"rows\""));
        }
        assertEquals(1, count("dir_user_secret"));
        assertEquals(2, count("app_fd_rperson"));
    }

    // ---- the statement the definition holds is the one sealed --------------------------------

    @Test
    public void aStatementTheStoredDefinitionHoldsIsSealedAsItIsWrittenAndSearched() {
        stored.put("person_form", definition("person_form", CLASS, "person", CLEAN));
        Map<String, Object> handed = properties("person", CLEAN);
        handed.put("entityLabel", "#requestParam.kind#");       // a hash variable in another property
        VALUES.put("requestParam.kind", "holder");
        SmartSearchElement el = new SmartSearchElement();
        el.setProperties(handed);
        el.setParent(form("person_form", null));
        Map<?, ?> model = renderModel(el);
        assertEquals("[]", problems(model));
        assertEquals(1, asked);
        assertEquals("holder", model.get("entityLabel"));        // filled as the platform always filled it
        assertEquals(1, sealed.size());
        assertEquals("T1", model.get("token"));
        assertEquals("N1", model.get("nonce"));
        RecordSearchSettings back = RecordSearchSettings.fromText(sealed.get(0));
        assertEquals(CLEAN, back.query());
        assertFalse(String.valueOf(model.get("config")).contains("app_fd_rperson"));
        RecordSearchWebService.Answer a = RecordSearchWebService.answer("T1", "N1", "300000001", seal, () -> db);
        assertEquals(200, a.status);
        assertEquals("{\"rows\":[{\"value\":\"300000001\",\"label\":\"Elena Rusu\",\"cells\":[\"300000001\","
                + "\"Elena Rusu\"],\"fills\":{}}],\"more\":false,\"how\":\"exact\"}", a.body);
    }

    @Test
    public void theFormTheElementStandsInNearestFirstIsTheOneAsked() {
        // a form within a form (a sub-form): the element is stored in the inner form's definition
        stored.put("inner_form", definition("inner_form", CLASS, "person", CLEAN));
        stored.put("outer_form", definition("outer_form", CLASS, "someone_else", "SELECT 1 AS c_number, 'x' AS c_name"));
        Form outer = form("outer_form", null);
        Map<?, ?> model = renderModel(made(form("inner_form", outer), "person", CLEAN));
        assertEquals("[]", problems(model));
        assertEquals(1, sealed.size());
        // and one stored only in the outer form's definition is found there
        stored.put("inner_form", definition("inner_form", CLASS, "another", CLEAN));
        stored.put("outer_form", definition("outer_form", CLASS, "person", CLEAN));
        assertEquals("[]", problems(renderModel(made(form("inner_form", outer), "person", CLEAN))));
        assertEquals(2, sealed.size());
    }

    @Test
    public void aStatementTheDefinitionIsNotSeenToHoldIsRefusedAndNothingIsSealed() {
        String head = "recordQuery is not seen to be the statement the application's definition holds for this element: ";
        String tail = "; the search runs only the statement stored in the definition, as it is written there";
        // the element stands in no form
        assertTrue(problems(renderModel(made(null, "person", CLEAN))).contains(head + "the element stands in no form" + tail));
        // its form is not stored (a form drawn from a text a page sent, never saved)
        assertTrue(problems(renderModel(made(form("unsaved", null), "person", CLEAN)))
                .contains(head + "no form 'unsaved' is stored in the application" + tail));
        // the stored form holds no such element
        stored.put("f1", definition("f1", CLASS, "another", CLEAN));
        assertTrue(problems(renderModel(made(form("f1", null), "person", CLEAN)))
                .contains(head + "the stored form 'f1' holds no element 'person' of this kind" + tail));
        // an element of the id, of another kind
        stored.put("f2", definition("f2", "org.joget.apps.form.lib.TextField", "person", CLEAN));
        assertTrue(problems(renderModel(made(form("f2", null), "person", CLEAN)))
                .contains(head + "the stored form 'f2' holds no element 'person' of this kind" + tail));
        // the stored statement is another: one more condition, one character, or none at all
        for (String other : new String[]{CLEAN + " AND 1 = 1", CLEAN.replace("closed", "Closed"), ""}) {
            stored.put("f3", definition("f3", CLASS, "person", other));
            assertTrue(other, problems(renderModel(made(form("f3", null), "person", CLEAN)))
                    .contains(head + "the text the element was given differs from the text stored for element 'person'"
                            + " of form 'f3', so something was written into it before the element read it" + tail));
        }
        // the definition is not JSON
        stored.put("f4", definition("f4", CLASS, "person", CLEAN).substring(0, 80));
        assertTrue(problems(renderModel(made(form("f4", null), "person", CLEAN)))
                .contains(head + "the definition of form 'f4' could not be read (not JSON: "));
        // the store cannot be read
        SmartSearchElement.definitions = formId -> {
            throw new IllegalStateException("no application is current");
        };
        assertTrue(problems(renderModel(made(form("f3", null), "person", CLEAN)))
                .contains(head + "the definition of form 'f3' could not be read (IllegalStateException)" + tail));
        // the element has no id
        Map<String, Object> noId = properties("", CLEAN);
        SmartSearchElement el = new SmartSearchElement();
        el.setProperties(noId);
        el.setParent(form("f3", null));
        assertTrue(problems(renderModel(el)).contains(head + "the element has no id to be found by" + tail));
        assertTrue(sealed.toString(), sealed.isEmpty());
    }

    @Test
    public void aStatementSetOnAnElementMadeFromADefinitionIsConfirmedAsWell() {
        stored.put("person_form", definition("person_form", CLASS, "person", CLEAN));
        SmartSearchElement el = made(form("person_form", null), "person", CLEAN);
        el.setProperty("recordQuery", "SELECT c_user AS c_number, c_password AS c_name FROM dir_user_secret");
        assertTrue(problems(renderModel(el)).contains("differs from the text stored"));
        assertTrue(sealed.isEmpty());
        // a statement put into the element's map behind it is not the one read
        SmartSearchElement behind = made(form("person_form", null), "person", CLEAN);
        behind.getProperties().put("recordQuery", "SELECT c_user AS c_number, c_password AS c_name FROM dir_user_secret");
        assertEquals("[]", problems(renderModel(behind)));
        assertEquals(1, sealed.size());
        assertEquals(CLEAN, RecordSearchSettings.fromText(sealed.get(0)).query());
    }

    @Test
    public void propertiesHandedAlreadyWrappedAreConfirmedAndSealedWhereTheyAreTheDefinitions() {
        stored.put("person_form", definition("person_form", CLASS, "person", CLEAN));
        SmartSearchElement el = new SmartSearchElement();
        el.setProperties(new Filling(properties("person", CLEAN)));
        el.setParent(form("person_form", null));
        assertEquals("[]", problems(renderModel(el)));
        assertEquals(1, sealed.size());
        assertEquals(CLEAN, RecordSearchSettings.fromText(sealed.get(0)).query());
    }

    @Test
    public void anElementTheServersCodeSetAndNoDefinitionHandedIsNotAskedOfTheDefinition() {
        // the element as the tests of 8.2.0 and 8.3.0 make it: property by property, by code
        SmartSearchElement el = new SmartSearchElement();
        for (Map.Entry<String, Object> e : properties("person", CLEAN).entrySet()) {
            el.setProperty(e.getKey(), e.getValue());
        }
        assertEquals("[]", problems(renderModel(el)));
        assertEquals(0, asked);
        assertEquals(1, sealed.size());
        // a hash variable is refused there as anywhere
        SmartSearchElement hv = new SmartSearchElement();
        for (Map.Entry<String, Object> e : properties("person", AS_WRITTEN).entrySet()) {
            hv.setProperty(e.getKey(), e.getValue());
        }
        assertTrue(problems(renderModel(hv)).contains("it holds the hash variable requestParam.state (between two hash signs)"));
        assertEquals(1, sealed.size());
    }

    @Test
    public void aSearchOfATableOrAViewByItsNameAsksNoDefinition() {
        Map<String, Object> p = properties("person", null);
        p.put("recordTable", "app_fd_rperson");
        SmartSearchElement el = new SmartSearchElement();
        el.setProperties(p);
        el.setParent(form("never_stored", null));
        assertEquals("[]", problems(renderModel(el)));
        assertEquals(0, asked);
        assertEquals(1, sealed.size());
        assertFalse(sealed.get(0).contains("recordQuery"));
    }

    // ---- said where the form's author reads it -----------------------------------------------

    @Test
    public void thePropertiesPageSaysTheStatementIsTheDefinitionsTextAndHashVariablesAreRefused() throws Exception {
        String json;
        try (java.io.InputStream in = SmartSearchElement.class.getResourceAsStream("/properties/SmartSearchElement.json")) {
            assertNotNull(in);
            json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        Matcher m = Pattern.compile("\"name\"\\s*:\\s*\"recordQuery\"[^}]*\"description\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        assertTrue(m.find());
        String words = m.group(1);
        assertTrue(words, words.contains("hash variable"));
        assertTrue(words, words.contains("refused"));
        assertTrue(words, words.contains("bound"));
        assertTrue(words, words.contains("as it is written"));
    }
}

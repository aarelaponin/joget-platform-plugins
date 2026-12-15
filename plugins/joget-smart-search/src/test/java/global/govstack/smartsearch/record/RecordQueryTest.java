package global.govstack.smartsearch.record;

import global.govstack.smartsearch.element.RecordSearchWebService;
import global.govstack.smartsearch.element.SmartSearchElement;
import org.h2.jdbcx.JdbcDataSource;
import org.joget.apps.form.model.FormData;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The record given as a statement, {@code recordQuery} (8.3.0): a view an application realises in its
 * readers and never makes in the database is searched as {@code FROM (<statement>) r}. Three cases:
 * the statement given, searched as the view of the same statement is; the statement empty, the view's
 * name read exactly as before; and a statement that is not one SELECT, refused at the element's
 * configuration, by name, before any search.
 */
public class RecordQueryTest {

    private static DataSource db;

    /** The view's statement, as a model would carry it: two tables joined, one condition, a string
     *  that holds the characters the refusals look for, which inside quotes are the string's own. */
    static final String STATEMENT = "SELECT p.c_number, p.c_name, k.c_label AS c_kind\n"
            + "  FROM app_fd_qperson p JOIN app_fd_qkind k ON k.id = p.c_kind_id\n"
            + " WHERE p.c_state <> 'closed; -- /* ? $ (' AND (p.c_number IS NOT NULL)";

    @BeforeClass
    public static void register() throws Exception {
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL("jdbc:h2:mem:record_query;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        db = h2;
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE app_fd_qkind (id VARCHAR(40) PRIMARY KEY, c_label VARCHAR(40))");
            s.execute("INSERT INTO app_fd_qkind VALUES ('k1', 'natural'), ('k2', 'legal')");
            s.execute("CREATE TABLE app_fd_qperson (id VARCHAR(40) PRIMARY KEY, c_number VARCHAR(20),"
                    + " c_name VARCHAR(100), c_kind_id VARCHAR(40), c_state VARCHAR(40))");
            s.execute("INSERT INTO app_fd_qperson VALUES"
                    + " ('p1', '300000001', 'Elena Rusu', 'k1', 'open'),"
                    + " ('p2', '300000002', 'Elena Rusu', 'k2', 'open'),"
                    + " ('p3', '300000003', 'Rusu Holdings', 'k2', 'closed; -- /* ? $ ('),"
                    + " ('p4', '300000004', 'Mihai Ciobanu', 'k1', 'open'),"
                    + " ('p5', '300000005', '50% Rusu', 'k2', 'open')");
            // the view of the same statement, as a database that makes views would hold it
            s.execute("CREATE VIEW v_qperson AS " + STATEMENT);
        }
    }

    static Map<String, String> column(String column, String label) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("column", column);
        m.put("label", label);
        return m;
    }

    /** The settings a model gives the element for the view: by its name, or by its statement. */
    static Map<String, Object> settings(String table, String query) {
        Map<String, Object> p = new HashMap<>();
        if (table != null) {
            p.put("recordTable", table);
        }
        if (query != null) {
            p.put("recordQuery", query);
        }
        p.put("exactColumn", "c_number");
        p.put("fragmentColumn", "c_name");
        p.put("resultColumns", new Object[]{column("c_number", "Number"), column("c_name", "Name"),
                column("c_kind", "Kind")});
        p.put("populate", "c_kind:shown_kind");
        p.put("entityLabel", "person");
        return p;
    }

    private static RecordSearchSettings ok(Map<String, Object> p) {
        RecordSearchSettings s = RecordSearchSettings.from(p::get);
        assertTrue("the settings can search: " + s.problems(), s.problems().isEmpty());
        assertTrue(s.isRecordMode());
        return s;
    }

    private static String rows(RecordSearch.Result r) {
        StringBuilder sb = new StringBuilder(r.how).append(r.more ? " more" : "");
        for (RecordSearch.Row row : r.rows) {
            sb.append(" | ").append(row.value).append(' ').append(row.label).append(' ').append(row.cells)
              .append(' ').append(row.fills);
        }
        return sb.append(r.message == null ? "" : " | " + r.message).toString();
    }

    private static int count(String table) throws Exception {
        try (Connection c = db.getConnection(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    // ---- given ------------------------------------------------------------------------------

    @Test
    public void aStatementGivenIsReadAsADerivedTableWhereTheNameStood() {
        RecordSearchSettings s = ok(settings(null, STATEMENT));
        assertEquals("(" + STATEMENT + ") r", s.fromClause());
        assertEquals(STATEMENT, s.query());
        assertEquals("SELECT c_number, c_name, c_kind FROM (" + STATEMENT + ") r WHERE c_number = ?"
                + " ORDER BY c_name, c_number LIMIT 21", new RecordSearch(s, db).sql("c_number = ?"));
    }

    @Test
    public void aStatementGivenFindsWhatTheViewOfTheSameStatementFinds() throws Exception {
        RecordSearchSettings byName = ok(settings("v_qperson", null));
        RecordSearchSettings byStatement = ok(settings(null, STATEMENT));
        List<String> asked = Arrays.asList("300000002", "rusu", "ELENA", "50%", "300000003", "nobody", "Mihai");
        List<String> seen = new ArrayList<>();
        for (String typed : asked) {
            String view = rows(new RecordSearch(byName, db).search(typed));
            String statement = rows(new RecordSearch(byStatement, db).search(typed));
            assertEquals("asked " + typed, view, statement);
            seen.add(statement);
        }
        // and what they found is what the rows hold: exactly by number, else by a fragment of the name
        assertEquals("exact | 300000002 Elena Rusu [300000002, Elena Rusu, legal] {shown_kind=legal}",
                seen.get(0));
        assertEquals("fragment | 300000005 50% Rusu [300000005, 50% Rusu, legal] {shown_kind=legal}"
                + " | 300000001 Elena Rusu [300000001, Elena Rusu, natural] {shown_kind=natural}"
                + " | 300000002 Elena Rusu [300000002, Elena Rusu, legal] {shown_kind=legal}", seen.get(1));
        // the row the statement's own condition leaves out is found by neither
        assertEquals("none | Nothing was found for 300000003.", seen.get(4));
    }

    @Test
    public void aStatementGivenBesideATableIsTheOneRead() throws Exception {
        RecordSearchSettings s = ok(settings("app_fd_no_such_table", STATEMENT));
        assertEquals("(" + STATEMENT + ") r", s.fromClause());
        assertEquals(1, new RecordSearch(s, db).search("300000004").rows.size());
    }

    @Test
    public void whatIsTypedIsBoundAndNeverWrittenIntoTheStatement() throws Exception {
        RecordSearchSettings s = ok(settings(null, STATEMENT));
        RecordSearch search = new RecordSearch(s, db);
        assertFalse(search.sql("c_number = ?").contains("') r; DROP"));
        RecordSearch.Result r = search.search("x') r; DROP TABLE app_fd_qperson; --");
        assertTrue(r.rows.isEmpty());
        assertEquals(5, count("app_fd_qperson"));
    }

    @Test
    public void aStatementTravelsSealedToTheServiceAndBackUnchanged() {
        RecordSearchSettings s = ok(settings(null, STATEMENT));
        assertTrue(s.toText(), s.toText().contains("recordQuery=SELECT p.c_number"));
        RecordSearchSettings back = RecordSearchSettings.fromText(s.toText());
        assertEquals(s, back);
        assertEquals(STATEMENT, back.query());               // its line breaks kept
        assertEquals(s.toText(), back.toText());
        assertTrue(back.problems().isEmpty());
        assertNotEquals(s, ok(settings(null, STATEMENT + " AND 1 = 1")));
    }

    @Test
    public void theServiceSearchesTheStatementItsSealOpens() {
        String text = ok(settings(null, STATEMENT)).toText();
        RecordSearchWebService.Seal seal = (token, nonce) -> "T".equals(token) && "N".equals(nonce) ? text : null;
        RecordSearchWebService.Answer a = RecordSearchWebService.answer("T", "N", "Mihai", seal, () -> db);
        assertEquals(200, a.status);
        assertEquals("{\"rows\":[{\"value\":\"300000004\",\"label\":\"Mihai Ciobanu\",\"cells\":[\"300000004\","
                + "\"Mihai Ciobanu\",\"natural\"],\"fills\":{\"shown_kind\":\"natural\"}}],\"more\":false,"
                + "\"how\":\"fragment\"}", a.body);
    }

    @Test
    public void theServiceRefusesARefusedStatementItsSealOpensAndAsksNoDatabase() {
        String text = RecordSearchSettings.from(settings(null, "SELECT 1; DROP TABLE app_fd_qperson")::get).toText();
        RecordSearchWebService.Seal seal = (token, nonce) -> "T".equals(token) && "N".equals(nonce) ? text : null;
        RecordSearchWebService.Answer a = RecordSearchWebService.answer("T", "N", "Mihai", seal, () -> {
            throw new AssertionError("the database was asked");
        });
        assertEquals(500, a.status);
        assertTrue(a.body, a.body.contains("recordQuery is not one SELECT statement: it holds ';' at character 9"));
    }

    @Test
    public void aStatementAloneSetsTheElementToSearchARecord() {
        Map<?, ?> model = renderModel(element(STATEMENT));
        assertEquals(Boolean.TRUE, model.get("recordMode"));
        assertTrue(String.valueOf(model.get("problems")), ((List<?>) model.get("problems")).isEmpty());
        // the statement is not drawn into the page: only the sealed settings carry it
        assertNotNull(model.get("config"));
        assertFalse(String.valueOf(model.get("config")).contains("app_fd_qperson"));
    }

    // ---- empty ------------------------------------------------------------------------------

    @Test
    public void anEmptyStatementLeavesTheViewsNameReadExactlyAsBefore() {
        Map<String, Object> without = settings("v_qperson", null);
        String before = "SELECT c_number, c_name, c_kind FROM v_qperson WHERE c_number = ? ORDER BY c_name,"
                + " c_number LIMIT 21";
        for (String empty : new String[]{null, "", "   ", "\n"}) {
            Map<String, Object> p = settings("v_qperson", empty);
            RecordSearchSettings s = ok(p);
            assertNull(s.query());
            assertEquals("v_qperson", s.fromClause());
            assertEquals("v_qperson", s.record());
            assertEquals(before, new RecordSearch(s, db).sql("c_number = ?"));
            // sealed as the settings were sealed before 8.3.0: no line for the statement
            assertEquals(RecordSearchSettings.from(without::get).toText(), s.toText());
            assertFalse(s.toText().contains("recordQuery"));
        }
    }

    @Test
    public void anEmptyStatementWithNoTableIsTheFarmerSearch() {
        Map<String, Object> p = new HashMap<>();
        p.put("recordQuery", "  ");
        p.put("populate", "firstName:first_name");
        assertFalse(RecordSearchSettings.from(p::get).isRecordMode());
    }

    // ---- refused ----------------------------------------------------------------------------

    /** Each statement that is not one SELECT, with the words its refusal gives. */
    static final String[][] REFUSED = {
        {"DELETE FROM app_fd_qperson", "it does not begin with SELECT"},
        {"WITH x AS (SELECT 1 AS c_number) SELECT * FROM x", "it does not begin with SELECT"},
        {"(SELECT c_number FROM app_fd_qperson)", "it does not begin with SELECT"},
        {"SELECTc_number FROM app_fd_qperson", "it does not begin with SELECT"},
        {"SELECT * FROM app_fd_qperson; DROP TABLE app_fd_qperson",
            "it holds ';' at character 29, which would begin another statement"},
        {"SELECT * FROM app_fd_qperson;", "it holds ';' at character 29, which would begin another statement"},
        {"SELECT * FROM app_fd_qperson -- the rest", "it holds a comment at character 30"},
        {"SELECT * FROM app_fd_qperson /* c */", "it holds a comment at character 30"},
        {"SELECT * FROM app_fd_qperson # c", "it holds a comment at character 30"},
        {"SELECT * FROM app_fd_qperson WHERE c_name = ?", "it holds '?' at character 45, a parameter the search does not bind"},
        {"SELECT $$a$$ AS c_name", "it holds '$' at character 8"},
        {"SELECT * FROM app_fd_qperson WHERE c_name = E'\\x'", "the quoted string at character 46 holds a backslash"},
        {"SELECT c_number \\ 2 FROM app_fd_qperson", "it holds a backslash at character 17"},
        {"SELECT 'a\\' AS c_name", "the quoted string at character 8 holds a backslash"},
        {"SELECT \"a\\\" FROM app_fd_qperson", "the quoted name at character 8 holds a backslash"},
        {"SELECT * FROM app_fd_qperson) r UNION SELECT * FROM (app_fd_qperson",
            "the ')' at character 29 closes a parenthesis it did not open"},
        {"SELECT * FROM (SELECT * FROM app_fd_qperson", "1 '(' is not closed"},
        {"SELECT 'open", "a quoted string opened at character 8 is not closed"},
        {"SELECT \"open", "a quoted name opened at character 8 is not closed"},
        {"SELECT `open", "a quoted name opened at character 8 is not closed"},
    };

    @Test
    public void aStatementThatIsNotOneSelectIsRefusedByNameAtConfiguration() {
        for (String[] bad : REFUSED) {
            List<String> problems = RecordSearchSettings.from(settings(null, bad[0])::get).problems();
            assertEquals(bad[0], Arrays.asList("recordQuery is not one SELECT statement: " + bad[1]), problems);
            assertEquals(bad[0], bad[1], RecordSearchSettings.notOneSelect(bad[0]));
            // beside a table it is refused all the same: a statement set is never passed over
            assertFalse(bad[0], RecordSearchSettings.from(settings("v_qperson", bad[0])::get).problems().isEmpty());
        }
        assertEquals("it is empty", RecordSearchSettings.notOneSelect("  "));
    }

    @Test
    public void aRefusedStatementIsNeverSearched() throws Exception {
        for (String[] bad : REFUSED) {
            RecordSearchSettings s = RecordSearchSettings.from(settings(null, bad[0])::get);
            try {
                new RecordSearch(s, null);                    // no database: none is reached
                fail("a search was made on " + bad[0]);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("recordQuery"));
            }
            // and settings sealed with it are refused again when the service opens them
            assertFalse(RecordSearchSettings.fromText(s.toText()).problems().isEmpty());
        }
        assertEquals(5, count("app_fd_qperson"));
    }

    @Test
    public void aStatementReadOneWayOnEveryDatabaseIsAccepted() {
        for (String good : new String[]{
                STATEMENT,
                "select c_number, c_name, 'x' AS c_kind from app_fd_qperson",
                "SELECT c_number, c_name, c_state AS c_kind FROM app_fd_qperson WHERE c_name <> 'O''Brien'",
                "SELECT \"c_number\", c_name, c_state AS c_kind FROM app_fd_qperson",
                "SELECT c_number, c_name, 'a' AS c_kind FROM app_fd_qperson"
                        + " UNION ALL SELECT c_number, c_name, 'b' FROM app_fd_qperson",
                "SELECT\n c_number, c_name, (SELECT c_label FROM app_fd_qkind k WHERE k.id = c_kind_id) AS c_kind"
                        + "\nFROM app_fd_qperson"}) {
            assertNull(good, RecordSearchSettings.notOneSelect(good));
            assertTrue(good, RecordSearchSettings.from(settings(null, good)::get).problems().isEmpty());
        }
    }

    @Test
    public void aRefusedStatementIsSaidOnTheFormByItsPropertysName() {
        Map<?, ?> model = renderModel(element("SELECT * FROM app_fd_qperson; DELETE FROM app_fd_qperson"));
        assertEquals(Boolean.TRUE, model.get("recordMode"));
        String problems = String.valueOf(model.get("problems"));
        assertTrue(problems, problems.contains("recordQuery is not one SELECT statement: it holds ';'"));
    }

    @Test
    public void thePropertiesPageDeclaresTheStatement() throws Exception {
        String json;
        try (java.io.InputStream in = SmartSearchElement.class.getResourceAsStream("/properties/SmartSearchElement.json")) {
            assertNotNull(in);
            json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        assertTrue(json.contains("\"name\": \"recordQuery\""));
    }

    // ---- the element, reached through its properties and its rendering's data model ---------

    private static SmartSearchElement element(String query) {
        SmartSearchElement el = new SmartSearchElement();
        el.setProperty("id", "person_number");
        el.setProperty("label", "Person");
        el.setProperty("recordQuery", query);
        el.setProperty("exactColumn", "c_number");
        el.setProperty("fragmentColumn", "c_name");
        el.setProperty("resultColumns", new Object[]{column("c_number", "Number"), column("c_name", "Name")});
        el.setProperty("entityLabel", "person");
        return el;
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
}

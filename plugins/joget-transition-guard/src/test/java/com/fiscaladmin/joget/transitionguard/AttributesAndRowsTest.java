package com.fiscaladmin.joget.transitionguard;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fiscaladmin.joget.eventchain.CaseEventWriter;
import com.fiscaladmin.joget.statusmanager.MmConfigService;
import com.fiscaladmin.joget.statusmanager.StatusManager;
import org.joget.apps.form.dao.FormDataDao;
import org.joget.apps.form.model.FormRow;
import org.joget.apps.form.model.FormRowSet;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Two attributes compared in a guard's term over another record's rows (1.13.0; METHOD-2026-11-05-133, R75; MT-DM's
 * wave 14, item 6, F46, and request 18, UC-DM-12 1a6b).
 *
 * <p>In the condition of {@code none(...)} or {@code some(...)}, {@code <attribute> <op> this.<attribute>} sets an
 * attribute of the other record's row against an attribute of the record moved, and {@code <attribute> <op> <attribute>}
 * against a second attribute of the same row. The rest of the condition finds the rows ({@code dao.find}); each is then
 * judged by the comparisons ({@link TransitionGuard#meets}). Here the find is made by {@link Rows}, which reads the
 * guard's own HQL over rows of the test's own (each form {@code condition} writes for equality, a list and emptiness, and
 * the empty condition; any other fails the test). The table {@link #TERMS} is the round's table of planted terms, the
 * same rows, in the same order, with the same verdicts as the kit's
 * (tests/test_the_guard_compares_attributes_and_rows.py, {@code TERMS}).
 */
public class AttributesAndRowsTest {

    /** BR-DM-030's third fact, as MT-DM's hand-off of 15 November 2026 writes it (w14_1, stop 1). */
    static final String OBJECTION = "none(enforcement_exclusion where debt_case = this and ground = pending_objection"
            + " and end is null and disputed_amount ge this.outstanding_amount)";
    /** UC-DM-12 1a6b: no line asks to write off more than it holds outstanding. */
    static final String LINES = "none(write_off_line where write_off = this and amount_written_off gt amount_outstanding)";
    /** A line against its parent: no line asks more than the write-off's total. */
    static final String LINE_AND_PARENT = "none(write_off_line where write_off = this and amount_written_off gt this.total_amount)";
    static final Instant MORNING = Instant.parse("2026-11-19T10:00:00Z");

    /**
     * The round's table of planted terms: a condition inside {@code none(action where ...)} (or, the one row marked so, a
     * related line's condition), and the verdict both the kit and the guard give it. The guard's verdict is read on one
     * action of the case: kind visit, cost 250.00, cap 100, note abc, visits 3; the case: case_number DC-1, amount 1000.00.
     */
    static final String[][] TERMS = {
        {"dcase = this and cost ge this.amount", "accepted"},
        {"dcase = this and cost gt cap", "accepted"},
        {"dcase = this and visits le this.amount", "accepted"},
        {"dcase = this and note eq this.case_number", "accepted"},
        {"dcase = this and cost ne cap", "accepted"},
        {"dcase = this and cost lt this.amount and kind = visit", "accepted"},
        {"dcase = this and cost eq this.amount", "accepted"},
        {"dcase = this and cost ge this.amount and cap le this.amount", "accepted"},
        {"cost ge cap", "accepted"},
        {"dcase = this and note eq cost", "accepted"},
        {"dcase = this and cost gte this.amount", "refused"},
        {"dcase = this and cost ge this.", "refused"},
        {"dcase = this and cost ge that.amount", "refused"},
        {"dcase = this and cost ge 100", "accepted"},   // METHOD-2026-11-05-145 (R80): a comparison with a number
        {"dcase = this and cost >= this.amount", "refused"},
        {"dcase = this and kind gt this.amount", "refused"},
        {"dcase = this and note lt cap", "refused"},
        {"related: dcase = this and cost ge this.amount", "refused"},
        {"dcase = this and cost ge this.amount ge cap", "refused"},
        {"dcase = this and this.amount le cost", "refused"},
        {"dcase = this and cost  ge this.amount", "refused"},
        {"dcase = this", "accepted"},
        {"dcase = this and visits ge cap", "accepted"},
        // R249 (1.17.0; R230's decision on MT-DM's request 18): through a reference of the row, one hop - the action's
        // reference to its case, `dcase`, the record `references` names (action.dcase>dcase>case_number)
        {"dcase = this and cost ge dcase.amount", "accepted"},
        {"dcase = this and note eq dcase.case_number", "accepted"},
        {"dcase = this and kind gt dcase.amount", "refused"},
        {"dcase = this and cost ge kind.amount", "refused"},
        {"dcase = this and cost ge dcase.amount.more", "refused"},
        {"related: dcase = this and cost ge dcase.amount", "refused"},
        // N2 of R230's review: `=` compares with the word as written, so the guard reads `dcase.case_number` as a fixed
        // word, as it always has; the kit refuses the term by name and tells the writer to write `eq` (its verdict
        // "refused"), so that no configuration it generates holds it
        {"dcase = this and note = dcase.case_number", "word"},
    };

    private FormDataDao dao;
    private MmConfigService cfg;
    private StatusManager sm;
    private FormRow dcase;

    static final RowStamp.Who ANNA = new RowStamp.Who() {
        public String username() { return "anna"; }
        public String fullName() { return "Anna Grech"; }
    };

    static FormRow row(String id, String... kv) {
        FormRow r = new FormRow();
        r.setId(id);
        for (int i = 0; i < kv.length; i += 2) if (kv[i + 1] != null) r.setProperty(kv[i], kv[i + 1]);
        return r;
    }

    static FormRowSet set(FormRow... rs) {
        FormRowSet s = new FormRowSet();
        s.addAll(Arrays.asList(rs));
        return s;
    }

    private TransitionGuard guard() {
        return new TransitionGuard(Clock.fixed(MORNING, ZoneId.of("Europe/Malta")), ANNA);
    }

    /** A move of `entity` by its trigger form, guarded by `guard`, its other records `records`. */
    private static Map<String, String> trigger(String entity, String table, String key, String move, String guard,
                                               String records) {
        Map<String, String> p = new HashMap<String, String>();
        p.put("entity", entity);
        p.put("tableName", table);
        p.put("statusField", "state");
        p.put("actionField", "lc_action");
        p.put("recordId", "act-1");
        p.put("transitions", move + ">moved>>" + guard + ">");
        p.put("records", records);
        p.put("thisKey", key);
        p.put("targetField", "record_key");
        p.put("targetKeyColumn", key);
        p.put("targetForm", "frmTarget");
        p.put("actForm", "actMove");
        p.put("actTable", table + "_act");
        p.put("checkRoles", "false");
        p.put("copyFields", "");
        return p;
    }

    /** The record moved, at state `open`, keyed `key`=`value`, with its other values, and its act. */
    private FormRow theRecord(String entity, String table, String move, String key, String value, String... kv) {
        FormRow act = row("act-1", "lc_action", move, "record_key", value);
        String[] all = new String[kv.length + 4];
        all[0] = key; all[1] = value; all[2] = "state"; all[3] = "open";
        System.arraycopy(kv, 0, all, 4, kv.length);
        FormRow r = row("rec-" + value, all);
        when(dao.load("actMove", table + "_act", "act-1")).thenReturn(act);
        when(dao.find(eq("frmTarget"), eq(table), eq("WHERE e.customProperties." + key + " = ?1"),
                any(Object[].class), isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(r));
        when(cfg.entityScopeHasRules(entity, "DEFAULT")).thenReturn(true);
        when(cfg.entityTransitions(entity, "DEFAULT")).thenReturn(set(row("m1", "fromStatus", "open",
                "toStatus", "moved", "transitionCode", move, "roles", "officer")));
        return r;
    }

    /** The rows of the other record a find reads, through `form` and `table`. */
    private Rows theRows(String form, String table, FormRow... rows) {
        Rows rs = new Rows(rows);
        when(dao.find(eq(form), eq(table), anyString(), any(Object[].class), isNull(), isNull(), isNull(), isNull()))
                .thenAnswer(inv -> rs.find(inv.getArgument(2), inv.getArgument(3)));
        when(dao.count(eq(form), eq(table), anyString(), any(Object[].class)))
                .thenAnswer(inv -> (long) rs.find(inv.getArgument(2), inv.getArgument(3)).size());
        return rs;
    }

    @Before
    public void setUp() {
        dao = mock(FormDataDao.class);
        cfg = mock(MmConfigService.class);
        sm = new StatusManager(dao, cfg, mock(CaseEventWriter.class));
        dcase = row("c1", "case_number", "DC-1", "amount", "1000.00");
    }

    // ------------------------------------------------------------------------------------------ the grammar, read

    @Test
    public void aComparisonOfTwoAttributesIsLeftOutOfTheHqlAndCollected() {
        List<Object> params = new ArrayList<Object>();
        List<String[]> pairs = new ArrayList<String[]>();
        assertEquals("WHERE e.customProperties.debt_case = ?1 AND e.customProperties.ground = ?2 AND "
                        + "(e.customProperties.end IS NULL OR e.customProperties.end = '')",
                TransitionGuard.condition("debt_case = this and ground = pending_objection and end is null and "
                        + "disputed_amount ge this.outstanding_amount", "DC-1", "2026-11-19", params, pairs));
        assertEquals(Arrays.<Object>asList("DC-1", "pending_objection"), params);
        assertEquals(1, pairs.size());
        assertArrayEquals(new String[]{"disputed_amount", "ge", "this.", "outstanding_amount"}, pairs.get(0));
        // two attributes of the row, and a condition of such comparisons alone: every row of the record
        pairs.clear();
        assertEquals("", TransitionGuard.condition("amount_written_off gt amount_outstanding", "WO-1", null,
                new ArrayList<Object>(), pairs));
        assertArrayEquals(new String[]{"amount_written_off", "gt", "", "amount_outstanding"}, pairs.get(0));
        // without a list to collect them in (a related line's condition), such a comparison cannot be read
        assertNull(TransitionGuard.condition("debt_case = this and disputed_amount ge this.outstanding_amount", "DC-1",
                "2026-11-19", new ArrayList<Object>()));
        assertNull(TransitionGuard.condition("disputed_amount ge this.outstanding_amount", "DC-1", "2026-11-19",
                new ArrayList<Object>(), null));
    }

    @Test
    public void everyOldConditionIsWrittenExactlyAsBeforeWithAListForPairsGiven() {
        String[] old = {"dcase = this", "kind = visit", "kind != visit", "kind in (visit, contact)",
                "kind not in (visit, contact)", "ended_on is null", "ended_on is not null",
                "dcase = this and due before today", "due not before today", "kind like visit", "due before tomorrow",
                "dcase = this.amount"};
        for (String c : old) {
            for (String today : new String[]{null, "2026-11-19"}) {
                List<Object> a = new ArrayList<Object>(), b = new ArrayList<Object>();
                List<String[]> pairs = new ArrayList<String[]>();
                assertEquals(c, TransitionGuard.condition(c, "SELF", today, a),
                        TransitionGuard.condition(c, "SELF", today, b, pairs));
                assertEquals(c, a, b);
                assertTrue(c, pairs.isEmpty());
            }
        }
        // `= this.amount` is a comparison with a word, as before 1.13.0, never with the record moved's amount
        List<Object> params = new ArrayList<Object>();
        assertEquals("WHERE e.customProperties.dcase = ?1", TransitionGuard.condition("dcase = this.amount", "S", null, params));
        assertEquals(Arrays.<Object>asList("this.amount"), params);
    }

    @Test
    public void aTermWithoutAComparisonOfTwoAttributesIsCountedAsBefore() {
        Map<String, String> p = trigger("dcase", "patmin_case", "case_number", "close", "", "action>frmAction>patmin_action");
        theRows("frmAction", "patmin_action", row("a1", "dcase", "DC-1", "kind", "visit"));
        String none = "none(action where dcase = this and kind = visit)";
        assertEquals("guard failed: " + none + " (1 row(s) of action)", guard().evalOther(none, dcase, "c1", p, dao, null));
        verify(dao).count(eq("frmAction"), eq("patmin_action"), eq("WHERE e.customProperties.dcase = ?1 AND "
                + "e.customProperties.kind = ?2"), any(Object[].class));
        verify(dao, never()).find(anyString(), anyString(), anyString(), any(Object[].class), any(), any(), any(), any());
    }

    // ------------------------------------------------------------------------------------------ the table of planted terms

    /** The guard's verdict on a planted term: refused where it cannot be read, or a row cannot be compared as it asks. */
    private String verdict(String cond) {
        Map<String, String> p = trigger("dcase", "patmin_case", "case_number", "close", "",
                "action>frmAction>patmin_action\ndcase>frmCase>patmin_case");
        // R249 (1.17.0): the lines the kit writes for a comparison through the action's reference to its case
        p.put("references", "action.dcase>dcase>case_number");
        when(dao.find(eq("frmCase"), eq("patmin_case"), eq("WHERE e.customProperties.case_number = ?1"),
                aryEq(new Object[]{"DC-1"}), isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(dcase));
        theRows("frmAction", "patmin_action", row("a1", "dcase", "DC-1", "kind", "visit", "cost", "250.00", "cap", "100",
                "note", "abc", "visits", "3"));
        if (cond.contains(" = dcase.")) {
            // N2: a comparison with `=` reads the word as written, a fixed word of the HQL, never through the reference
            List<Object> params = new ArrayList<Object>();
            String hql = TransitionGuard.condition(cond, "DC-1", "2026-11-19", params, new ArrayList<String[]>());
            return hql != null && params.contains(cond.substring(cond.indexOf(" = dcase.") + 3)) ? "word" : "not a word";
        }
        if (cond.startsWith("related: ")) {
            p.put("related", "close>action>" + cond.substring(9) + ">kind='contact'");
            String said = guard().writeRelated(p, dao, "dcase", dcase, "c1", "close",
                    new TransitionGuard.Move("OK: moved", true, false, "open", "moved", "", guard().stampNow()));
            return said.contains("NOT written") ? "refused" : "accepted";
        }
        String fail = guard().evalOther("none(action where " + cond + ")", dcase, "c1", p, dao, "2026-11-19");
        return fail != null && (fail.startsWith("guard unparseable") || fail.contains("cannot be compared"))
                ? "refused" : "accepted";
    }

    @Test
    public void everyPlantedTermIsJudgedAsTheKitJudgesIt() {
        List<String> wrong = new ArrayList<String>();
        for (String[] t : TERMS) {
            setUp();
            String v = verdict(t[0]);
            System.out.println("AGREEMENT|" + t[0] + "|" + t[1] + "|" + v);
            if (!v.equals(t[1])) wrong.add(t[0] + ": " + v + ", the table says " + t[1]);
        }
        assertTrue(wrong.toString(), wrong.isEmpty());
        assertEquals(30, TERMS.length);         // R249: 23 and seven through a reference of the row
    }

    // ------------------------------------------------------------------------------------------ the comparison

    @Test
    public void numbersAreComparedAsNumbersAnEmptySideAsNoughtAndWordsAsWords() {
        assertEquals(Boolean.TRUE, TransitionGuard.compare("1000", "eq", "1000.00"));
        assertEquals(Boolean.TRUE, TransitionGuard.compare("5240.30", "ge", "5240.30"));
        assertEquals(Boolean.FALSE, TransitionGuard.compare("1500.00", "ge", "4200.00"));
        assertEquals(Boolean.TRUE, TransitionGuard.compare("", "lt", "0.01"));
        assertEquals(Boolean.TRUE, TransitionGuard.compare("", "eq", "0"));
        assertEquals(Boolean.TRUE, TransitionGuard.compare("10", "gt", "9.99"));      // never as words ("10" < "9.99")
        assertEquals(Boolean.TRUE, TransitionGuard.compare("abc", "eq", "abc"));
        assertEquals(Boolean.TRUE, TransitionGuard.compare("abc", "ne", "250.00"));
        assertNull(TransitionGuard.compare("abc", "gt", "1"));
        assertNull(TransitionGuard.compare("1", "le", "visit"));
        assertNull(TransitionGuard.compare("1", "like", "1"));
    }

    @Test
    public void aRowThatCannotBeComparedRefusesTheMoveByName() {
        Map<String, String> p = trigger("dcase", "patmin_case", "case_number", "close", "", "action>frmAction>patmin_action");
        theRows("frmAction", "patmin_action", row("a1", "dcase", "DC-1", "kind", "visit"));
        String t = "some(action where dcase = this and kind gt this.amount)";
        assertEquals("guard '" + t + "': a row of action cannot be compared as the term asks (kind 'visit' gt "
                + "this.amount '1000.00')", guard().evalOther(t, dcase, "c1", p, dao, null));
    }

    // ------------------------------------------------------------------------------------------ MT-DM's cases

    @Test
    public void anObjectionHoldingBackTheWholeDebtRefusesTheEscalationAndAPartialOneDoesNot() {
        String rec = "enforcement_exclusion>recExclusion>mtcadm_exclusion";
        String[][] cases = {
            // the case's outstanding amount, the objection's ground, end, disputed amount; the outcome
            {"5240.30", "pending_objection", "", "5240.30", "REJECTED"},   // the whole debt held back
            {"4200.00", "pending_objection", "", "1500.00", "OK"},         // UC-DM-10 extension 3a: a part of it
            {"4200.00", "pending_objection", "", "4200.01", "REJECTED"},   // more than the whole
            {"4200.00", "pending_objection", "2026-11-01", "4200.00", "OK"},  // the objection decided: held no longer
            {"4200.00", "instalment_agreement", "", "4200.00", "OK"},      // another ground
            {"4200.00", "pending_objection", "", "", "OK"},               // no disputed amount: nought
        };
        for (String[] c : cases) {
            setUp();
            FormRow theCase = theRecord("debt_case", "mtcadm_debt_case", "escalate_by_hand", "case_number",
                    "DC-2026-019906", "outstanding_amount", c[0]);
            theRows("recExclusion", "mtcadm_exclusion", row("x1", "debt_case", "DC-2026-019906", "ground", c[1],
                    "end", c[2], "disputed_amount", c[3]), row("x2", "debt_case", "DC-OTHER", "ground",
                    "pending_objection", "disputed_amount", "999999.00"));
            String result = guard().run(trigger("debt_case", "mtcadm_debt_case", "case_number", "escalate_by_hand",
                    OBJECTION, rec), dao, cfg, sm, u -> Arrays.asList("officer"), "anna");
            assertTrue(Arrays.toString(c) + ": " + result, result.startsWith(c[4]));
            assertEquals(Arrays.toString(c), "OK".equals(c[4]) ? "moved" : "open", theCase.getProperty("state"));
            if ("REJECTED".equals(c[4]))
                assertEquals("REJECTED: guard failed: " + OBJECTION + " (1 row(s) of enforcement_exclusion)", result);
        }
    }

    @Test
    public void approvalIsRefusedUntilEveryWriteOffLineAdmitsIt() {
        String rec = "write_off_line>frmWriteOffLine>mtcadm_write_off_line";
        String[][] cases = {
            // two lines of WO-1: (written off, outstanding) each; the outcome
            {"100.00", "150.00", "150.00", "150.00", "OK"},
            {"100.00", "150.00", "200.00", "150.00", "REJECTED"},
            {"150.00", "150", "", "0", "OK"},
        };
        for (String[] c : cases) {
            setUp();
            FormRow wo = theRecord("write_off", "mtcadm_write_off", "approve", "write_off_reference", "WO-1",
                    "total_amount", "300.00");
            theRows("frmWriteOffLine", "mtcadm_write_off_line",
                    row("l1", "write_off", "WO-1", "amount_written_off", c[0], "amount_outstanding", c[1]),
                    row("l2", "write_off", "WO-1", "amount_written_off", c[2], "amount_outstanding", c[3]),
                    row("l3", "write_off", "WO-2", "amount_written_off", "9999", "amount_outstanding", "1"));
            String result = guard().run(trigger("write_off", "mtcadm_write_off", "write_off_reference", "approve", LINES,
                    rec), dao, cfg, sm, u -> Arrays.asList("officer"), "anna");
            assertTrue(Arrays.toString(c) + ": " + result, result.startsWith(c[4]));
            assertEquals("OK".equals(c[4]) ? "moved" : "open", wo.getProperty("state"));
        }
        // a line against its parent: a line asking more than the write-off's total
        setUp();
        theRecord("write_off", "mtcadm_write_off", "approve", "write_off_reference", "WO-1", "total_amount", "300.00");
        theRows("frmWriteOffLine", "mtcadm_write_off_line",
                row("l1", "write_off", "WO-1", "amount_written_off", "300.01"));
        assertTrue(guard().run(trigger("write_off", "mtcadm_write_off", "write_off_reference", "approve",
                LINE_AND_PARENT, rec), dao, cfg, sm, u -> Arrays.asList("officer"), "anna")
                .startsWith("REJECTED: guard failed: " + LINE_AND_PARENT + " (1 row(s) of write_off_line)"));
    }

    // ------------------------------------------------------------------------------------------ MoveRefusal

    @Test
    public void moveRefusalSaysAComparisonOfTwoAttributesInWordsAndEveryOldTermAsBefore() {
        assertEquals("Escalate this case now is refused: it is made only while there is no enforcement exclusion where "
                + "debt case is this record and ground = pending objection and end is null and disputed amount is at "
                + "least this record's outstanding amount, and 1 is found.",
                MoveRefusal.guardWords("Escalate this case now", OBJECTION,
                        "guard failed: " + OBJECTION + " (1 row(s) of enforcement_exclusion)", dcase));
        assertEquals("Approve is refused: it is made only while there is no write off line where write off is this "
                + "record and amount written off is more than its amount outstanding, and 2 are found.",
                MoveRefusal.guardWords("Approve", LINES, "guard failed: " + LINES + " (2 row(s) of write_off_line)", dcase));
        // a condition with no such comparison is worded exactly as before
        String none = "none(action where dcase = this and kind = visit)";
        assertEquals("Close is refused: it is made only while there is no action where dcase is this record and "
                + "kind = visit, and 1 is found.",
                MoveRefusal.guardWords("Close", none, "guard failed: " + none + " (1 row(s) of action)", dcase));
        assertEquals(none.substring(5, none.length() - 1).split(" where ", 2)[1].replace(" = this", " is this record")
                .replace('_', ' '), MoveRefusal.conditionWords("dcase = this and kind = visit"));
    }

    @Test
    public void theRowThatBreaksATermWithAComparisonIsTheFirstThatMeetsIt() {
        Map<String, String> p = trigger("write_off", "mtcadm_write_off", "write_off_reference", "approve", LINES,
                "write_off_line>frmWriteOffLine>mtcadm_write_off_line");
        FormRow wo = row("w1", "write_off_reference", "WO-1", "total_amount", "300.00");
        theRows("frmWriteOffLine", "mtcadm_write_off_line",
                row("l1", "write_off", "WO-1", "tax_period", "2024", "amount_written_off", "100", "amount_outstanding", "150"),
                row("l2", "write_off", "WO-1", "tax_period", "2025", "amount_written_off", "200", "amount_outstanding", "150"));
        FormRow b = MoveRefusal.breaker(LINES, wo, p, dao, null);
        assertNotNull(b);
        assertEquals("l2", b.getId());
        assertEquals("Line 2025 asks more than it owes.",                 // R181: the one filling
                MoveRefusal.filledWhole("Line {tax_period} asks more than it owes.", b, "write_off_line", null, null));
    }

    // ------------------------------------------------------------------------------------------ a related line

    @Test
    public void aRelatedLineHoldingAComparisonOfTwoAttributesIsNotWritten() {
        Map<String, String> p = trigger("dcase", "patmin_case", "case_number", "close", "", "action>frmAction>patmin_action");
        p.put("related", "close>action>dcase = this and cost ge this.amount>kind='contact'");
        theRows("frmAction", "patmin_action", row("a1", "dcase", "DC-1", "cost", "2000"));
        String said = guard().writeRelated(p, dao, "dcase", dcase, "c1", "close",
                new TransitionGuard.Move("OK: moved", true, false, "open", "moved", "", guard().stampNow()));
        assertTrue(said, said.contains("action NOT written: unparseable"));
        verify(dao, never()).saveOrUpdate(anyString(), anyString(), any(FormRowSet.class));
    }

    @Test
    public void bothClassesReportTheBundlesNewVersion() {
        // METHOD-2026-11-05-145 (R80): the bundle's version moved to 1.14.0 with ReasonAndAmountsTest's reason and numbers
        // METHOD-2026-11-05-185 (R99): the bundle's version moved on to 1.15.0
        // METHOD-2026-11-05-215 (R114): and to 1.16.0 with ChainInRelatedLineTest's chains of references
        // METHOD-2026-11-05-349 (R181): and to 1.16.1 with ServerAndPageSayTheSameRefusalTest
        // METHOD-2026-11-05-485 (R249): and to 1.17.0 with ALineAgainstTheRecordItRefersToTest
        assertEquals("1.17.0", new TransitionGuard().getVersion());
        assertEquals("1.17.0", new MoveRefusal().getVersion());
    }

    /**
     * Rows of a table, and those that meet a condition the guard writes ({@link TransitionGuard#condition}) as the
     * database would read it over the stored strings: equality, inequality, a list and emptiness, joined by AND, and the
     * empty condition (every row). Any other form fails the test.
     */
    static final class Rows {
        private final List<FormRow> rows;
        private static final String C = "e\\.customProperties\\.([A-Za-z0-9_]+)";
        private static final Pattern EQ = Pattern.compile("^" + C + " = \\?(\\d+)$");
        private static final Pattern NE = Pattern.compile("^\\(" + C + " <> \\?(\\d+) OR " + C + " IS NULL\\)$");
        private static final Pattern IN = Pattern.compile("^" + C + " IN \\(([?0-9, ]+)\\)$");
        private static final Pattern NUL = Pattern.compile("^\\(" + C + " IS NULL OR " + C + " = ''\\)$");
        private static final Pattern NNUL = Pattern.compile("^\\(" + C + " IS NOT NULL AND " + C + " <> ''\\)$");

        Rows(FormRow... rows) { this.rows = Arrays.asList(rows); }

        FormRowSet find(String cond, Object[] params) {
            FormRowSet out = new FormRowSet();
            if (cond.isEmpty()) { out.addAll(rows); return out; }
            assertTrue(cond, cond.startsWith("WHERE "));
            List<String> parts = SomeAndTodayTest.Rows.ands(cond.substring(6));
            for (FormRow r : rows) {
                boolean all = true;
                for (String part : parts) all &= meets(r, part.trim(), params);
                if (all) out.add(r);
            }
            return out;
        }

        private static boolean meets(FormRow r, String part, Object[] p) {
            Matcher m;
            if ((m = EQ.matcher(part)).matches()) return p[i(m, 2)].equals(r.getProperty(m.group(1)));
            if ((m = NE.matcher(part)).matches()) {
                String v = r.getProperty(m.group(1));
                return v == null || !v.equals(p[i(m, 2)]);
            }
            if ((m = IN.matcher(part)).matches()) {
                List<Object> vs = new ArrayList<Object>();
                for (String x : m.group(2).split(",")) vs.add(p[Integer.parseInt(x.trim().substring(1)) - 1]);
                return vs.contains(r.getProperty(m.group(1)));
            }
            if ((m = NUL.matcher(part)).matches()) return empty(r.getProperty(m.group(1)));
            if ((m = NNUL.matcher(part)).matches()) return !empty(r.getProperty(m.group(1)));
            fail("a condition the test cannot read: " + part);
            return false;
        }

        private static int i(Matcher m, int g) { return Integer.parseInt(m.group(g)) - 1; }

        private static boolean empty(String v) { return v == null || v.isEmpty(); }
    }
}

package com.fiscaladmin.joget.transitionguard;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
 * A line judged against the record it refers to, at a move (1.17.0; METHOD-2026-11-05-485, R249; R230's decision on
 * MT-DM's request 18, UC-DM-12 1a6b).
 *
 * <p>In the condition of a term {@code none(...)} or {@code some(...)}, {@code <attribute> <op> <ref>.<attribute>}
 * sets an attribute of the other record's row against an attribute of the record a reference of that row names, one
 * hop: MT-DM's {@code none(write_off_line where write_off = this and amount_written_off gt
 * case_scope_line.amount_outstanding)} on the move {@code approve}. The record is found through the reference's line of
 * {@code references} and its own line of {@code records}, as the kit writes them for the term (R230's trial,
 * {@code write_off_line.case_scope_line>debt_case_scope_line>}, its key empty: the reference holds the row id), and
 * read as it stands when the move is judged. Fail closed: what cannot be read refuses the move by name. The rows of the
 * line's table are found by {@link AttributesAndRowsTest.Rows}, which reads the guard's own HQL; the scope lines are
 * loaded by their row id, or found by a key where the line names one.
 */
public class ALineAgainstTheRecordItRefersToTest {

    static final String TERM = "none(write_off_line where write_off = this and amount_written_off gt "
            + "case_scope_line.amount_outstanding)";
    static final String RECORDS = "write_off_line>recWriteOffLine>mtcadm_write_off_line\n"
            + "debt_case_scope_line>recCaseScopeLine>mtcadm_case_scope_line";
    static final String REFERENCES = "write_off_line.case_scope_line>debt_case_scope_line>";
    static final Instant MORNING = Instant.parse("2026-12-15T10:00:00Z");

    private FormDataDao dao;
    private MmConfigService cfg;
    private StatusManager sm;
    private FormRow wo;

    static FormRow row(String id, String... kv) {
        return AttributesAndRowsTest.row(id, kv);
    }

    private TransitionGuard guard() {
        return new TransitionGuard(Clock.fixed(MORNING, ZoneId.of("Europe/Malta")), AttributesAndRowsTest.ANNA);
    }

    private static Map<String, String> props(String references) {
        Map<String, String> p = new HashMap<String, String>();
        p.put("entity", "write_off");
        p.put("tableName", "mtcadm_write_off");
        p.put("statusField", "state");
        p.put("actionField", "lc_action");
        p.put("recordId", "act-1");
        p.put("transitions", "approve>approved>>" + TERM + ">");
        p.put("records", RECORDS);
        p.put("references", references);
        p.put("thisKey", "write_off_reference");
        p.put("targetField", "record_key");
        p.put("targetKeyColumn", "write_off_reference");
        p.put("targetForm", "recWriteOff");
        p.put("actForm", "actWriteOffApprove");
        p.put("actTable", "mtcadm_write_off_act");
        p.put("checkRoles", "false");
        p.put("copyFields", "");
        return p;
    }

    /** The write-off's lines, each (row id, write-off, amount asked, the scope line it refers to). */
    private void lines(String[]... ls) {
        List<FormRow> rows = new ArrayList<FormRow>();
        for (String[] l : ls)
            rows.add(row(l[0], "write_off", l[1], "amount_written_off", l[2], "case_scope_line", l[3]));
        AttributesAndRowsTest.Rows rs = new AttributesAndRowsTest.Rows(rows.toArray(new FormRow[0]));
        when(dao.find(eq("recWriteOffLine"), eq("mtcadm_write_off_line"), anyString(), any(Object[].class),
                isNull(), isNull(), isNull(), isNull())).thenAnswer(inv -> rs.find(inv.getArgument(2), inv.getArgument(3)));
    }

    /** A scope line, loaded by its row id. */
    private FormRow scope(String id, String outstanding) {
        FormRow s = row(id, "amount_outstanding", outstanding, "tax_type", "VAT");
        when(dao.load("recCaseScopeLine", "mtcadm_case_scope_line", id)).thenReturn(s);
        return s;
    }

    private String judge(Map<String, String> p) {
        return guard().evalOther(TERM, wo, "w1", p, dao, "2026-12-15");
    }

    @Before
    public void setUp() {
        dao = mock(FormDataDao.class);
        cfg = mock(MmConfigService.class);
        sm = new StatusManager(dao, cfg, mock(CaseEventWriter.class));
        wo = row("w1", "write_off_reference", "WO-2026-019830", "state", "submitted", "total_amount", "460.00");
    }

    // ------------------------------------------------------------------------------------------ the grammar, read

    @Test
    public void theComparisonIsKeptWithItsReferenceAndLeftOutOfTheHql() {
        List<Object> params = new ArrayList<Object>();
        List<String[]> pairs = new ArrayList<String[]>();
        assertEquals("WHERE e.customProperties.write_off = ?1", TransitionGuard.condition(
                "write_off = this and amount_written_off gt case_scope_line.amount_outstanding", "WO-1", null, params,
                pairs));
        assertEquals(Arrays.<Object>asList("WO-1"), params);
        assertEquals(1, pairs.size());
        assertArrayEquals(new String[]{"amount_written_off", "gt", "@case_scope_line", "amount_outstanding"},
                pairs.get(0));
        // `this.` stays R75's, the record moved; two hops and a related line's condition are not read
        pairs.clear();
        TransitionGuard.condition("amount_written_off gt this.total_amount", "WO-1", null, new ArrayList<Object>(), pairs);
        assertArrayEquals(new String[]{"amount_written_off", "gt", "this.", "total_amount"}, pairs.get(0));
        assertNull(TransitionGuard.condition("amount_written_off gt case_scope_line.debt_case.outstanding_amount", "WO-1",
                null, new ArrayList<Object>(), new ArrayList<String[]>()));
        assertNull(TransitionGuard.condition("amount_written_off gt case_scope_line.amount_outstanding", "WO-1", null,
                new ArrayList<Object>(), null));
    }

    @Test
    public void thePatternIsTheKitsOwn() {
        // tools/project_forms.py `_PAIR_REF`, the same expression
        assertEquals("^([a-z][a-z0-9_]*) (eq|ne|gt|lt|ge|le) ([a-z][a-z0-9_]*)\\.([a-z][a-z0-9_]*)$",
                TransitionGuard.PAIR_REF.pattern());
    }

    // ------------------------------------------------------------------------------------------ over, equal, under

    @Test
    public void aLineAskingMoreThanIsOutstandingRefusesAndOneAskingAsMuchOrLessDoesNot() {
        String[][] cases = {
            // asked, outstanding on the scope line it refers to; whether the move is refused
            {"310.00", "150.00", "refused"},       // B4, WO-2026-019830
            {"150.00", "150.00", "made"},          // equal
            {"100.00", "150.00", "made"},          // under
            {"150", "150.00", "made"},             // numbers as numbers
            {"0.01", "", "refused"},               // an outstanding amount left empty is nought
        };
        for (String[] c : cases) {
            setUp();
            lines(new String[]{"wl-1", "WO-2026-019830", c[0], "sl-1"});
            scope("sl-1", c[1]);
            String fail = judge(props(REFERENCES));
            assertEquals(Arrays.toString(c), "refused".equals(c[2]) ? "guard failed: " + TERM + " (1 row(s) of "
                    + "write_off_line)" : null, fail);
        }
    }

    @Test
    public void anotherWriteOffsLineIsNotJudged() {
        lines(new String[]{"wl-1", "WO-2026-019830", "100.00", "sl-1"},
              new String[]{"wl-9", "WO-OTHER", "9999.00", "sl-1"});
        scope("sl-1", "150.00");
        assertNull(judge(props(REFERENCES)));
    }

    @Test
    public void theStoredAmountLoweredBetweenTwoJudgementsIsReadAsItThenStands() {
        // T08: the page drawn, the move judged; a payment read into the scope line; the save judged again
        lines(new String[]{"wl-1", "WO-2026-019830", "1850.00", "sl-1"});
        FormRow s = scope("sl-1", "2000.00");
        assertNull(judge(props(REFERENCES)));
        s.setProperty("amount_outstanding", "1350.00");
        assertEquals("guard failed: " + TERM + " (1 row(s) of write_off_line)", judge(props(REFERENCES)));
        verify(dao, times(2)).load("recCaseScopeLine", "mtcadm_case_scope_line", "sl-1");
    }

    @Test
    public void twoLinesOfOneScopeLineReadItOnceInAJudgement() {
        lines(new String[]{"wl-1", "WO-2026-019830", "100.00", "sl-1"},
              new String[]{"wl-2", "WO-2026-019830", "40.00", "sl-1"});
        scope("sl-1", "150.00");
        assertNull(judge(props(REFERENCES)));
        verify(dao, times(1)).load("recCaseScopeLine", "mtcadm_case_scope_line", "sl-1");
    }

    // ------------------------------------------------------------------------------------------ fail closed

    private String cannot(String why) {
        return "guard '" + TERM + "': a row of write_off_line cannot be compared as the term asks (" + why + ")";
    }

    @Test
    public void anEmptyReferenceRefusesTheMoveByName() {
        lines(new String[]{"wl-1", "WO-2026-019830", "310.00", ""});
        assertEquals(cannot("amount_written_off '310.00' gt case_scope_line.amount_outstanding: the write_off_line "
                + "row's case_scope_line is empty, so it names no debt_case_scope_line record"), judge(props(REFERENCES)));
    }

    @Test
    public void aRecordGoneRefusesTheMoveByName() {
        lines(new String[]{"wl-1", "WO-2026-019830", "310.00", "sl-gone"});
        assertEquals(cannot("amount_written_off '310.00' gt case_scope_line.amount_outstanding: "
                + "write_off_line.case_scope_line names the debt_case_scope_line record 'sl-gone', and none is found"),
                judge(props(REFERENCES)));
    }

    @Test
    public void twoRecordsForOneKeyRefuseTheMoveByName() {
        // a reference that holds a key: the record is the one holding it, never one of two
        lines(new String[]{"wl-1", "WO-2026-019830", "310.00", "SL-0001"});
        when(dao.find(eq("recCaseScopeLine"), eq("mtcadm_case_scope_line"), eq("WHERE e.customProperties.line_key = ?1"),
                aryEq(new Object[]{"SL-0001"}), isNull(), eq(Boolean.FALSE), eq(0), eq(2)))
                .thenReturn(AttributesAndRowsTest.set(row("a", "amount_outstanding", "150.00"),
                        row("b", "amount_outstanding", "900.00")));
        assertEquals(cannot("amount_written_off '310.00' gt case_scope_line.amount_outstanding: "
                + "write_off_line.case_scope_line names the debt_case_scope_line record 'SL-0001', and more than one is "
                + "found"), judge(props("write_off_line.case_scope_line>debt_case_scope_line>line_key")));
    }

    @Test
    public void aRecordFoundByItsKeyIsJudged() {
        lines(new String[]{"wl-1", "WO-2026-019830", "310.00", "SL-0001"});
        when(dao.find(eq("recCaseScopeLine"), eq("mtcadm_case_scope_line"), eq("WHERE e.customProperties.line_key = ?1"),
                aryEq(new Object[]{"SL-0001"}), isNull(), eq(Boolean.FALSE), eq(0), eq(2)))
                .thenReturn(AttributesAndRowsTest.set(row("a", "amount_outstanding", "400.00")));
        assertNull(judge(props("write_off_line.case_scope_line>debt_case_scope_line>line_key")));
    }

    @Test
    public void aSideThatIsNoNumberRefusesTheMoveByName() {
        lines(new String[]{"wl-1", "WO-2026-019830", "310.00", "sl-1"});
        scope("sl-1", "n/a");
        assertEquals(cannot("amount_written_off '310.00' gt case_scope_line.amount_outstanding 'n/a'"),
                judge(props(REFERENCES)));
    }

    @Test
    public void aReferenceOrARecordTheGuardIsNotToldOfRefusesTheMoveByName() {
        lines(new String[]{"wl-1", "WO-2026-019830", "310.00", "sl-1"});
        scope("sl-1", "150.00");
        assertEquals(cannot("amount_written_off '310.00' gt case_scope_line.amount_outstanding: the guard is not told "
                + "what record write_off_line.case_scope_line names (references)"), judge(props("")));
        Map<String, String> p = props(REFERENCES);
        p.put("records", "write_off_line>recWriteOffLine>mtcadm_write_off_line");
        assertEquals(cannot("amount_written_off '310.00' gt case_scope_line.amount_outstanding: the guard is not told "
                + "where 'debt_case_scope_line' is kept (records)"), judge(p));
    }

    @Test
    public void aRecordThatCannotBeReadRefusesTheMoveByName() {
        lines(new String[]{"wl-1", "WO-2026-019830", "310.00", "sl-1"});
        when(dao.load("recCaseScopeLine", "mtcadm_case_scope_line", "sl-1")).thenThrow(new RuntimeException("no table"));
        assertEquals(cannot("amount_written_off '310.00' gt case_scope_line.amount_outstanding: "
                + "write_off_line.case_scope_line names the debt_case_scope_line record 'sl-1', which could not be read: "
                + "no table"), judge(props(REFERENCES)));
    }

    // ------------------------------------------------------------------------------------------ the move, made or not

    private FormRow theWriteOff() {
        FormRow act = row("act-1", "lc_action", "approve", "record_key", "WO-2026-019830");
        when(dao.load("actWriteOffApprove", "mtcadm_write_off_act", "act-1")).thenReturn(act);
        when(dao.find(eq("recWriteOff"), eq("mtcadm_write_off"), eq("WHERE e.customProperties.write_off_reference = ?1"),
                any(Object[].class), isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(AttributesAndRowsTest.set(wo));
        when(cfg.entityScopeHasRules("write_off", "DEFAULT")).thenReturn(true);
        when(cfg.entityTransitions("write_off", "DEFAULT")).thenReturn(AttributesAndRowsTest.set(row("m1", "fromStatus",
                "submitted", "toStatus", "approved", "transitionCode", "approve", "roles", "officer")));
        return wo;
    }

    @Test
    public void thePostProcessorRefusesB4sApprovalAndMakesItOnceTheLineIsLowered() {
        theWriteOff();
        lines(new String[]{"wl-1", "WO-2026-019830", "310.00", "sl-1"});
        scope("sl-1", "150.00");
        String result = guard().run(props(REFERENCES), dao, cfg, sm, u -> Arrays.asList("officer"), "anna");
        assertEquals("REJECTED: guard failed: " + TERM + " (1 row(s) of write_off_line)", result);
        assertEquals("submitted", wo.getProperty("state"));
        setUp();
        theWriteOff();
        lines(new String[]{"wl-1", "WO-2026-019830", "150.00", "sl-1"});
        scope("sl-1", "150.00");
        result = guard().run(props(REFERENCES), dao, cfg, sm, u -> Arrays.asList("officer"), "anna");
        assertTrue(result, result.startsWith("OK"));
        assertEquals("approved", wo.getProperty("state"));
    }

    // ------------------------------------------------------------------------------------------ MoveRefusal's words

    @Test
    public void theGuardsOwnWordsSayTheComparisonThroughTheReference() {
        assertEquals("write off is this record and amount written off is more than its case scope line's amount "
                + "outstanding", MoveRefusal.conditionWords("write_off = this and amount_written_off gt "
                + "case_scope_line.amount_outstanding"));
    }

    @Test
    public void theRowThatBreaksTheTermIsTheFirstThatMeetsItAndItsWordsReadTheRecordItRefersTo() {
        lines(new String[]{"wl-1", "WO-2026-019830", "100.00", "sl-1"},
              new String[]{"wl-2", "WO-2026-019830", "310.00", "sl-2"});
        scope("sl-1", "150.00");
        scope("sl-2", "150.00");
        Map<String, String> p = props(REFERENCES);
        FormRow b = MoveRefusal.breaker(TERM, wo, p, dao, "2026-12-15");
        assertNotNull(b);
        assertEquals("wl-2", b.getId());
        assertEquals("310.00 asked, 150.00 outstanding", MoveRefusal.filledWhole(
                "{amount_written_off} asked, {case_scope_line.amount_outstanding} outstanding", b, "write_off_line",
                null, dao, p));
        // without the guard's properties no record is read through a reference: the words cannot be said whole
        assertNull(MoveRefusal.filledWhole("{case_scope_line.amount_outstanding} outstanding", b, "write_off_line",
                null, dao));
    }
}

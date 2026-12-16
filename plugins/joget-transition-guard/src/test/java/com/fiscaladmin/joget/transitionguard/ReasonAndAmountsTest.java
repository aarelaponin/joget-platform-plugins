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
import org.mockito.ArgumentCaptor;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A reason from the caller, and amounts compared (1.14.0; METHOD-2026-11-05-145, R80; MT-DM's request 21 of 19 November
 * 2026, as SDD answered it the same day).
 *
 * <p>(a) A move made on the record's own form - a run's system move - has no act to read its reason from. The guard reads
 * the reason the caller gives: its property {@code reason}, else the line of {@code reasons} naming the move, which the
 * kit writes from a system move's {@code run_reason}; an act's field governs where an act is given, as before. MT-DM's
 * cases: AmountsRefresh's withdrawal of the acts and the case's move to Pending Closure (UC-DM-10 *b), the waiting
 * write-off cancelled (UC-DM-12 1a6c), and "Reopen unresolved" (REPORT_WALK_v91 N-8), each history row with its
 * Justification. (b) A comparison of an attribute with a number is read as numbers and never as words, over the record
 * moved and in a condition of {@code none(...)} and {@code some(...)}. MT-DM's cases: "the case's balance is nought"
 * guarding the acts' withdrawal (UC-DM-10 *b) and {@code write_off.cancel_balance_paid} (UC-DM-12 1a6c).
 *
 * <p>The table {@link #TERMS} is the round's table of planted terms, the same rows, in the same order, with the same
 * verdicts as the kit's (tests/test_a_reason_from_the_caller_and_amounts_compared.py, {@code TERMS}). Rows are found by
 * {@link AttributesAndRowsTest.Rows}, which reads the guard's own HQL over the test's rows.
 */
public class ReasonAndAmountsTest {

    static final Instant MORNING = Instant.parse("2026-11-20T03:00:00Z");
    /** The clock's run: nobody signed in (the platform's roleAnonymous), as a run on the solution's clock is. */
    static final RowStamp.Who NOBODY = new RowStamp.Who() {
        public String username() { return "roleAnonymous"; }
        public String fullName() { return ""; }
    };
    static final String HISTORY = "recAuditTrail";
    static final String HISTORY_TABLE = "mtcadm_audit_trail";

    /** MT-DM's history line, as dm.app.yaml writes it for each of these moves (justification=reason). */
    static String audit(String move, String key) {
        return move + ">" + HISTORY + ">" + HISTORY_TABLE + ">moment=moment,action=move,record_reference=attr:" + key
                + ",value_before=from,value_after=to,justification=reason,made_by=actor,debt_case=attr:debt_case";
    }

    /** UC-DM-10 *b and UC-DM-12 1a6c: the case's balance is nought, read from the case the record names. */
    static final String BALANCE_NOUGHT = "some(debt_case where case_number eq this.debt_case and outstanding_amount eq 0)";
    /** UC-DM-10 *b, the case's own move: no liability of the case holds an amount outstanding. */
    static final String LINES_PAID = "none(debt_case_scope_line where debt_case = this and amount_outstanding gt 0)";

    /**
     * The round's table of planted terms: {@code own: <term>} a term over the record moved, {@code related: <condition>} a
     * related line's condition, and else a condition inside {@code none(action where ...)}; and the verdict both the kit
     * and the guard give it. The guard's verdict is read on the case DC-1 (amount 1000.00, paid empty, visits 3, note abc,
     * holder carmen) and its one action (kind visit, cost 250.00, cap 100, note abc, visits 3, spent empty).
     */
    static final String[][] TERMS = {
        {"own: amount eq 0", "accepted"},
        {"own: amount le 1000.00", "accepted"},
        {"own: amount gt -5", "accepted"},
        {"own: visits ge 2.5", "accepted"},
        {"own: paid eq 0", "accepted"},
        {"own: amount eq -0.5", "accepted"},
        {"own: amount eq 0 and visits gt 1", "accepted"},
        {"own: amount gt open", "refused"},
        {"own: note gt 5", "refused"},
        {"own: holder eq 0", "refused"},
        {"own: amount ge 1,000.00", "refused"},
        {"own: amount >= 0", "refused"},
        {"own: amount gte 0", "refused"},
        {"dcase = this and cost gt 0", "accepted"},
        {"dcase = this and cost eq 250", "accepted"},
        {"dcase = this and visits le 2.5", "accepted"},
        {"dcase = this and cost ge -1", "accepted"},
        {"dcase = this and cap lt 100.01", "accepted"},
        {"dcase = this and spent eq 0", "accepted"},
        {"dcase = this and cost = 0", "accepted"},
        {"dcase = this and note gt 5", "refused"},
        {"dcase = this and kind eq 1", "refused"},
        {"dcase = this and cost ge 1,5", "refused"},
        {"dcase = this and cost ge .5", "refused"},
        {"dcase = this and cost eq 1e3", "refused"},
        {"related: dcase = this and cost gt 0", "refused"},
        {"dcase = this and cost ge this.amount", "accepted"},
        {"dcase = this and cost gt cap", "accepted"},
        {"dcase = this and kind gt this.amount", "refused"},
        {"dcase = this and note lt cap", "refused"},
        {"dcase = this and cost ge this.", "refused"},
    };

    private FormDataDao dao;
    private MmConfigService cfg;
    private CaseEventWriter events;
    private StatusManager sm;

    @Before
    public void setUp() {
        dao = mock(FormDataDao.class);
        cfg = mock(MmConfigService.class);
        events = mock(CaseEventWriter.class);
        sm = new StatusManager(dao, cfg, events);
    }

    private TransitionGuard guard() {
        return new TransitionGuard(Clock.fixed(MORNING, ZoneId.of("Europe/Malta")), NOBODY);
    }

    private static FormRow row(String id, String... kv) { return AttributesAndRowsTest.row(id, kv); }

    private static FormRowSet set(FormRow... rs) { return AttributesAndRowsTest.set(rs); }

    /** A move made on the record's own form: the saved row is the record, its action field the move. */
    private static Map<String, String> own(String entity, String table, String move, String to, String guard,
                                           String audit) {
        Map<String, String> p = new HashMap<String, String>();
        p.put("entity", entity);
        p.put("tableName", table);
        p.put("statusField", "state");
        p.put("actionField", "lc_action");
        p.put("recordId", "rec-1");
        p.put("transitions", move + ">" + to + ">>" + guard + ">");
        if (audit != null) p.put("audit", audit);
        return p;
    }

    /** The record moved, at `from`, its action field holding `move`; the state machine allowing the move. */
    private FormRow theRecord(String entity, String table, String move, String from, String to, String... kv) {
        String[] all = new String[kv.length + 4];
        all[0] = "lc_action"; all[1] = move; all[2] = "state"; all[3] = from;
        System.arraycopy(kv, 0, all, 4, kv.length);
        FormRow r = row("rec-1", all);
        when(dao.load(entity, table, "rec-1")).thenReturn(r);
        when(cfg.entityScopeHasRules(entity, "DEFAULT")).thenReturn(true);
        when(cfg.entityTransitions(entity, "DEFAULT")).thenReturn(set(row("m1", "fromStatus", from, "toStatus", to,
                "transitionCode", move, "roles", "")));
        return r;
    }

    private AttributesAndRowsTest.Rows theRows(String form, String table, FormRow... rows) {
        AttributesAndRowsTest.Rows rs = new AttributesAndRowsTest.Rows(rows);
        when(dao.find(eq(form), eq(table), anyString(), any(Object[].class), isNull(), isNull(), isNull(), isNull()))
                .thenAnswer(inv -> rs.find(inv.getArgument(2), inv.getArgument(3)));
        when(dao.count(eq(form), eq(table), anyString(), any(Object[].class)))
                .thenAnswer(inv -> (long) rs.find(inv.getArgument(2), inv.getArgument(3)).size());
        return rs;
    }

    /** The one history row written, by the move's audit line. */
    private FormRow history() {
        ArgumentCaptor<FormRowSet> rows = ArgumentCaptor.forClass(FormRowSet.class);
        verify(dao, atLeastOnce()).saveOrUpdate(eq(HISTORY), eq(HISTORY_TABLE), rows.capture());
        List<FormRowSet> all = rows.getAllValues();
        assertEquals("one history row", 1, all.size());
        return all.get(0).get(0);
    }

    // ================================================================== (a) a reason from the caller

    @Test
    public void aRunsWithdrawalOfTheActsWritesTheReasonItGives() {
        // UC-DM-10 *b: AmountsRefresh withdraws an authorised act once the case's balance is nought, giving the payment
        // as the reason (AmountsRefresh.java: gp.put("reason", why))
        theRecord("enforcement_action", "mtcadm_enforcement_action", "withdraw_on_payment", "authorised", "withdrawn",
                "action_reference", "EA-2026-019900", "debt_case", "DC-2026-019900");
        Map<String, String> p = own("enforcement_action", "mtcadm_enforcement_action", "withdraw_on_payment",
                "withdrawn", "", audit("withdraw_on_payment", "action_reference"));
        p.put("reason", "withdrawn: the payment cleared the debt");
        String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
        assertTrue(result, result.startsWith("OK: withdrawn"));
        FormRow h = history();
        assertEquals("withdrawn: the payment cleared the debt", h.getProperty("justification"));
        assertEquals("system", h.getProperty("made_by"));
        assertEquals("withdraw_on_payment", h.getProperty("action"));
    }

    @Test
    public void theCasesMoveToPendingClosureWritesTheRunsReason() {
        // UC-DM-10 *b: the case itself moves to Pending Closure, paid in full; the run gives the reason in words
        theRecord("debt_case", "mtcadm_debt_case", "paid_in_full", "open", "pending_closure",
                "case_number", "DC-2026-019900", "debt_case", "DC-2026-019900", "outstanding_amount", "0.00");
        Map<String, String> p = own("debt_case", "mtcadm_debt_case", "paid_in_full", "pending_closure",
                "outstanding_amount eq 0", audit("paid_in_full", "case_number"));
        p.put("reason", "paid in full: the register reads 0.00");
        String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
        assertTrue(result, result.startsWith("OK: pending_closure"));
        assertEquals("paid in full: the register reads 0.00", history().getProperty("justification"));
    }

    @Test
    public void aWriteOffCancelledWhileItAwaitedApprovalWritesItsReason() {
        // UC-DM-12 1a6c: the balance was paid while the write-off awaited approval
        theRecord("write_off", "mtcadm_write_off", "cancel_balance_paid", "awaiting_approval", "cancelled",
                "write_off_reference", "WO-2026-019900", "debt_case", "DC-2026-019900", "total_amount", "1850.00");
        Map<String, String> p = own("write_off", "mtcadm_write_off", "cancel_balance_paid", "cancelled", "",
                audit("cancel_balance_paid", "write_off_reference"));
        p.put("reason", "the balance was paid meanwhile");
        String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
        assertTrue(result, result.startsWith("OK: cancelled"));
        assertEquals("the balance was paid meanwhile", history().getProperty("justification"));
    }

    @Test
    public void reopenUnresolvedWritesTheReasonTheKitDeclaresForIt() {
        // REPORT_WALK_v91 N-8: "Reopen unresolved" drew an empty Justification; the kit writes the move's run_reason as
        // its line of `reasons`, read where the caller gives no reason of its own
        theRecord("debt_case", "mtcadm_debt_case", "reopen_unresolved", "pending_closure", "in_progress",
                "case_number", "DC-2026-019921", "debt_case", "DC-2026-019921");
        Map<String, String> p = own("debt_case", "mtcadm_debt_case", "reopen_unresolved", "in_progress", "",
                audit("reopen_unresolved", "case_number"));
        p.put("reasons", "paid_in_full>paid in full\nreopen_unresolved>a balance or a pending action is found unresolved");
        String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
        assertTrue(result, result.startsWith("OK: in_progress"));
        assertEquals("a balance or a pending action is found unresolved", history().getProperty("justification"));
    }

    @Test
    public void theCallersOwnReasonIsReadBeforeTheLineTheKitDeclares() {
        theRecord("debt_case", "mtcadm_debt_case", "reopen_unresolved", "pending_closure", "in_progress",
                "case_number", "DC-2026-019921", "debt_case", "DC-2026-019921");
        Map<String, String> p = own("debt_case", "mtcadm_debt_case", "reopen_unresolved", "in_progress", "",
                audit("reopen_unresolved", "case_number"));
        p.put("reasons", "reopen_unresolved>found unresolved");
        p.put("reason", "the category rose from C1 to C3 on the register's copy");
        guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
        assertEquals("the category rose from C1 to C3 on the register's copy", history().getProperty("justification"));
    }

    @Test
    public void whereNeitherGivesAReasonTheRowIsWrittenEmptyAsBefore() {
        theRecord("debt_case", "mtcadm_debt_case", "reopen_unresolved", "pending_closure", "in_progress",
                "case_number", "DC-2026-019921", "debt_case", "DC-2026-019921");
        Map<String, String> p = own("debt_case", "mtcadm_debt_case", "reopen_unresolved", "in_progress", "",
                audit("reopen_unresolved", "case_number"));
        p.put("reasons", "paid_in_full>paid in full");                  // another move's line is not read
        String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
        assertTrue(result, result.startsWith("OK: in_progress"));
        assertEquals("", history().getProperty("justification"));
    }

    @Test
    public void whereAnActIsGivenItsFieldGovernsAsBefore() {
        // a trigger form: the act carries the reason; the property `reason` is not read
        FormRow act = row("act-1", "lc_action", "close", "record_key", "DC-1", "reason", "paid by the debtor");
        FormRow rec = row("case-1", "case_number", "DC-1", "state", "open", "amount", "0", "debt_case", "DC-1");
        when(dao.load("actDcaseClose", "patmin_case_act", "act-1")).thenReturn(act);
        when(dao.find(eq("frmCase"), eq("patmin_case"), eq("WHERE e.customProperties.case_number = ?1"),
                any(Object[].class), isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(rec));
        when(cfg.entityScopeHasRules("dcase", "DEFAULT")).thenReturn(true);
        when(cfg.entityTransitions("dcase", "DEFAULT")).thenReturn(set(row("m1", "fromStatus", "open", "toStatus",
                "closing", "transitionCode", "close", "roles", "")));
        Map<String, String> p = own("dcase", "patmin_case", "close", "closing", "amount eq 0", audit("close", "case_number"));
        p.put("recordId", "act-1");
        p.put("targetField", "record_key");
        p.put("targetKeyColumn", "case_number");
        p.put("targetForm", "frmCase");
        p.put("actForm", "actDcaseClose");
        p.put("actTable", "patmin_case_act");
        p.put("reasonField", "reason");
        p.put("reason", "words a caller gave");
        p.put("reasons", "close>words the kit declared");
        String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "anna");
        assertTrue(result, result.startsWith("OK: closing"));
        assertEquals("paid by the debtor", history().getProperty("justification"));
        // and an act whose reason field is empty gives none, as before, whatever the properties say
        setUp();
        FormRow act2 = row("act-1", "lc_action", "close", "record_key", "DC-1");
        when(dao.load("actDcaseClose", "patmin_case_act", "act-1")).thenReturn(act2);
        when(dao.find(eq("frmCase"), eq("patmin_case"), eq("WHERE e.customProperties.case_number = ?1"),
                any(Object[].class), isNull(), eq(Boolean.FALSE), eq(0), eq(2)))
                .thenReturn(set(row("case-1", "case_number", "DC-1", "state", "open", "amount", "0", "debt_case", "DC-1")));
        when(cfg.entityScopeHasRules("dcase", "DEFAULT")).thenReturn(true);
        when(cfg.entityTransitions("dcase", "DEFAULT")).thenReturn(set(row("m1", "fromStatus", "open", "toStatus",
                "closing", "transitionCode", "close", "roles", "")));
        guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "anna");
        assertEquals("", history().getProperty("justification"));
    }

    // ================================================================== (b) amounts compared

    @Test
    public void theCasesBalanceIsNoughtGuardsTheActsWithdrawal() {
        // UC-DM-10 *b: an act is withdrawn on payment only where the case it belongs to reads nought
        String[][] cases = {
            // the case's outstanding amount; the outcome
            {"0.00", "OK"}, {"0", "OK"}, {"", "OK"}, {"0.01", "REJECTED"}, {"1200.00", "REJECTED"}, {"-5.00", "REJECTED"},
        };
        for (String[] c : cases) {
            setUp();
            theRecord("enforcement_action", "mtcadm_enforcement_action", "withdraw_on_payment", "authorised",
                    "withdrawn", "action_reference", "EA-1", "debt_case", "DC-2026-019900");
            theRows("frmDebtCase", "mtcadm_debt_case",
                    row("c1", "case_number", "DC-2026-019900", "outstanding_amount", c[0]),
                    row("c2", "case_number", "DC-OTHER", "outstanding_amount", "0.00"));
            Map<String, String> p = own("enforcement_action", "mtcadm_enforcement_action", "withdraw_on_payment",
                    "withdrawn", BALANCE_NOUGHT, null);
            p.put("records", "debt_case>frmDebtCase>mtcadm_debt_case");
            p.put("thisKey", "action_reference");
            String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
            assertTrue(Arrays.toString(c) + ": " + result, result.startsWith(c[1]));
        }
    }

    @Test
    public void theCasesBalanceIsNoughtGuardsTheWriteOffsCancellation() {
        // UC-DM-12 1a6c: write_off.cancel_balance_paid, while the write-off keeps the amount it asked for
        String[][] cases = {{"0.00", "OK"}, {"350.00", "REJECTED"}, {"abc", "REJECTED"}};
        for (String[] c : cases) {
            setUp();
            theRecord("write_off", "mtcadm_write_off", "cancel_balance_paid", "awaiting_approval", "cancelled",
                    "write_off_reference", "WO-1", "debt_case", "DC-2026-019900", "total_amount", "1850.00");
            theRows("frmDebtCase", "mtcadm_debt_case",
                    row("c1", "case_number", "DC-2026-019900", "outstanding_amount", c[0]));
            Map<String, String> p = own("write_off", "mtcadm_write_off", "cancel_balance_paid", "cancelled",
                    BALANCE_NOUGHT, null);
            p.put("records", "debt_case>frmDebtCase>mtcadm_debt_case");
            p.put("thisKey", "write_off_reference");
            String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
            assertTrue(Arrays.toString(c) + ": " + result, result.startsWith(c[1]));
            if ("abc".equals(c[0]))
                assertEquals("REJECTED: guard '" + BALANCE_NOUGHT + "': a row of debt_case cannot be compared as the "
                        + "term asks (outstanding_amount 'abc' eq 0, no number)", result);
        }
    }

    @Test
    public void everyLiabilityPaidGuardsTheCasesMoveToPendingClosure() {
        // UC-DM-10 *b, the case's own move: no scope line of the case holds an amount outstanding
        String[][] cases = {{"0.00", "0", "OK"}, {"0.00", "12.50", "REJECTED"}, {"", "0.000", "OK"}};
        for (String[] c : cases) {
            setUp();
            theRecord("debt_case", "mtcadm_debt_case", "all_resolved", "in_progress", "pending_closure",
                    "case_number", "DC-2026-019900", "outstanding_amount", "0.00");
            theRows("frmScopeLine", "mtcadm_scope_line",
                    row("l1", "debt_case", "DC-2026-019900", "amount_outstanding", c[0]),
                    row("l2", "debt_case", "DC-2026-019900", "amount_outstanding", c[1]),
                    row("l3", "debt_case", "DC-OTHER", "amount_outstanding", "999.00"));
            Map<String, String> p = own("debt_case", "mtcadm_debt_case", "all_resolved", "pending_closure",
                    "outstanding_amount le 0 and " + LINES_PAID, null);
            p.put("records", "debt_case_scope_line>frmScopeLine>mtcadm_scope_line");
            p.put("thisKey", "case_number");
            String result = guard().run(p, dao, cfg, sm, u -> Arrays.<String>asList(), "system");
            assertTrue(Arrays.toString(c) + ": " + result, result.startsWith(c[2]));
        }
    }

    @Test
    public void aTermOverTheRecordMovedReadsNumbersAsNumbersAndNeverAsWords() {
        FormRow r = row("rec-1", "amount", "12345678901234567.01", "note", "abc", "paid", "");
        TransitionGuard g = guard();
        // exact decimals: two amounts a double cannot tell apart
        assertNotNull(g.evalTerm("amount eq 12345678901234567.00", r));
        assertNull(g.evalTerm("amount gt 12345678901234567.00", r));
        assertNull(g.evalTerm("paid eq 0", r));                                // empty, nought
        // a value that is no number: refused by name, never compared as a word
        assertEquals("guard 'note ne 0' cannot be compared as numbers: note holds 'abc', no number",
                g.evalTerm("note ne 0", r));
        // a word where the number stands: read as before
        assertNull(g.evalTerm("note eq abc", r));
        assertEquals("guard operator 'gt' needs numeric operands ('abc' gt 'abd')", g.evalTerm("note gt abd", r));
        // version 8: a literal the grammar does not write as a number and Java reads as one is compared as before 1.14.0
        // (the kit refuses such a term in the model: test_a_name_or_a_type_only_the_kit_knows_is_refused_by_the_kit)
        FormRow q = row("rec-2", "rate", "0.75");
        assertNull(g.evalTerm("rate gt .5", q));
        assertEquals("guard failed: rate gt 1e3 (actual rate=0.75)", g.evalTerm("rate gt 1e3", q));
    }

    @Test
    public void severalTermsOverTheRecordMovedAreReadTermByTerm() {
        FormRow r = row("rec-1", "amount", "0.00", "visits", "3");
        Map<String, String> p = new HashMap<String, String>();
        TransitionGuard g = guard();
        assertNull(g.evalGuard("amount eq 0 and visits gt 1", r, "rec-1", p, dao, "2026-11-20"));
        assertEquals("guard failed: visits gt 5 (actual visits=3)",
                g.evalGuard("amount eq 0 and visits gt 5", r, "rec-1", p, dao, "2026-11-20"));
        // one term is read exactly as before
        assertEquals("guard failed: amount eq 1 (actual amount=0.00)", g.evalGuard("amount eq 1", r, "rec-1", p, dao, null));
    }

    @Test
    public void moveRefusalSaysAComparisonWithANumberInWords() {
        assertEquals("debt case is this record and amount outstanding is more than 0",
                MoveRefusal.conditionWords("debt_case = this and amount_outstanding gt 0"));
        assertEquals("case number is this record's debt case and outstanding amount is 0",
                MoveRefusal.conditionWords("case_number eq this.debt_case and outstanding_amount eq 0"));
    }

    @Test
    public void bothClassesReportTheBundlesNewVersion() {
        // METHOD-2026-11-05-185 (R99): the bundle's version moved on to 1.15.0
        // METHOD-2026-11-05-215 (R114): and to 1.16.0 with ChainInRelatedLineTest's chains of references
        // METHOD-2026-11-05-349 (R181): and to 1.16.1 with ServerAndPageSayTheSameRefusalTest
        // METHOD-2026-11-05-485 (R249): and to 1.17.0 with ALineAgainstTheRecordItRefersToTest
        assertEquals("1.17.0", new TransitionGuard().getVersion());
        assertEquals("1.17.0", new MoveRefusal().getVersion());
    }

    // ================================================================== the table of planted terms

    /** The guard's verdict on a planted term: refused where it cannot be read, or a value cannot be compared as asked. */
    private String verdict(String term) {
        FormRow dcase = row("c1", "case_number", "DC-1", "amount", "1000.00", "paid", "", "visits", "3", "note", "abc",
                "holder", "carmen");
        Map<String, String> p = own("dcase", "patmin_case", "close", "closing", "", null);
        p.put("records", "action>frmAction>patmin_action");
        p.put("thisKey", "case_number");
        theRows("frmAction", "patmin_action", row("a1", "dcase", "DC-1", "kind", "visit", "cost", "250.00", "cap",
                "100", "note", "abc", "visits", "3", "spent", ""));
        String fail;
        if (term.startsWith("related: ")) {
            p.put("related", "close>action>" + term.substring(9) + ">kind='contact'");
            String said = guard().writeRelated(p, dao, "dcase", dcase, "c1", "close",
                    new TransitionGuard.Move("OK: closing", true, false, "open", "closing", "", guard().stampNow()));
            return said.contains("NOT written") ? "refused" : "accepted";
        } else if (term.startsWith("own: ")) {
            fail = guard().evalGuard(term.substring(5), dcase, "c1", p, dao, "2026-11-20");
        } else {
            fail = guard().evalOther("none(action where " + term + ")", dcase, "c1", p, dao, "2026-11-20");
        }
        return fail != null && (fail.startsWith("guard unparseable") || fail.contains("cannot be compared")
                || fail.contains("needs numeric operands") || fail.startsWith("guard unknown operator"))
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
        assertEquals(31, TERMS.length);
    }
}

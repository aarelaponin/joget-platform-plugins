package com.fiscaladmin.joget.transitionguard;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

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
 * A refusal's words say a code by its words, and name the row that breaks a term in a stated order (1.15.0;
 * METHOD-2026-11-05-185, R99; MT-DM's request 28 of 8 December 2026, item 1).
 *
 * <p>Up to 1.14.0 {@code MoveRefusal.fill} wrote each {@code {attribute}} as the row stores it, so that words written
 * "Cannot close: {action_reference} is {standing}" read "is in_progress"; and where several rows of the other record
 * broke a term {@code none(...)}, the words named the first row the platform returned, read with no order
 * ({@code dao.find(form, table, condition, params, null, null, 0, 1)}). From 1.15.0 the kit gives the validator two
 * optional keys: {@code words}, one line for each attribute the words name that holds a code - its words fixed
 * ({@code =}) or read from the table of a list the administration maintains ({@code @}) - and {@code firstBy}, for a
 * term {@code none(...)} the attribute its rows are read in the order of. Every case drives the validator through
 * {@code refuse}, as the page does, so that it compiles against 1.14.0 and fails there by what the page would say.
 * FormDataDao is mocked.
 */
public class RefusalWordsAndOrderTest {

    static final String NONE_TERM = "none(action where dcase = this and standing not in (concluded, withdrawn))";
    static final String OWE = "Cannot close: {case_number} is {state} and still owes {amount}";
    static final String OPEN_ACTION = "Cannot close: {action_reference} is {standing}";

    private FormDataDao dao;
    private FormRow record;

    private static FormRow row(String id, String... kv) {
        FormRow r = new FormRow();
        r.setId(id);
        for (int i = 0; i < kv.length; i += 2) r.setProperty(kv[i], kv[i + 1]);
        return r;
    }

    private static FormRowSet set(FormRow... rs) {
        FormRowSet s = new FormRowSet();
        s.addAll(Arrays.asList(rs));
        return s;
    }

    /** The validator's properties as the kit projects them for the move `close`, without the two new keys. */
    private static Map<String, String> props() {
        Map<String, String> p = new HashMap<String, String>();
        p.put("entity", "dcase");
        p.put("tableName", "patmin_case");
        p.put("statusField", "state");
        p.put("actionField", "lc_action");
        p.put("transitions", "close>closing>>amount eq 0 and " + NONE_TERM + ">");
        p.put("targetField", "record_key");
        p.put("targetKeyColumn", "case_number");
        p.put("targetForm", "frmCase");
        p.put("records", "action>frmAction>patmin_action");
        p.put("thisKey", "case_number");
        p.put("fromState", "open");
        p.put("refusals", "amount eq 0|" + OWE + "\n" + NONE_TERM + "|" + OPEN_ACTION);
        return p;
    }

    @Before
    public void setUp() {
        dao = mock(FormDataDao.class);
        record = row("case-uuid", "case_number", "DC-000001", "state", "open", "amount", "250.00");
        when(dao.find(eq("frmCase"), eq("patmin_case"), eq("WHERE e.customProperties.case_number = ?1"),
                aryEq(new Object[]{"DC-000001"}), isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(record));
        when(dao.count(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class))).thenReturn(0L);
    }

    /** Two rows break the term; the platform, asked with no order, returns the later reference first. */
    private void twoOpenActions() {
        record.setProperty("amount", "0");
        when(dao.count(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class))).thenReturn(2L);
        FormRow late = row("a9", "action_reference", "EA-000009", "standing", "planned", "dcase", "DC-000001");
        FormRow early = row("a2", "action_reference", "EA-000002", "standing", "in_progress", "dcase", "DC-000001");
        when(dao.find(eq("frmAction"), eq("patmin_action"), startsWith("WHERE e.customProperties.dcase = ?1"),
                any(Object[].class), isNull(), isNull(), eq(0), eq(1))).thenReturn(set(late));
        when(dao.find(eq("frmAction"), eq("patmin_action"), startsWith("WHERE e.customProperties.dcase = ?1"),
                any(Object[].class), eq("action_reference"), eq(Boolean.FALSE), eq(0), eq(1))).thenReturn(set(early));
    }

    // ---- the option's words ------------------------------------------------------------------------------------

    @Test
    public void aStateOfTheRecordMovedIsSaidByItsNameAndAPlainValueAsStored() {
        Map<String, String> p = props();
        p.put("words", "this|state|=|open=Open&closing=Being%20closed&closed=Closed");
        assertEquals("Cannot close: DC-000001 is Open and still owes 250.00",
                new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
    }

    @Test
    public void aCodeOfTheRowThatBreaksATermIsSaidByItsWords() {
        twoOpenActions();
        Map<String, String> p = props();
        p.put("words", "this|state|=|open=Open\naction|standing|=|planned=Planned&in_progress=In%20progress");
        assertEquals("Cannot close: EA-000009 is Planned", new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
    }

    @Test
    public void theWordsOfAListTheAdministrationMaintainsAreReadFromItsTableWhileTheMoveIsJudged() {
        twoOpenActions();
        when(dao.find(eq("lovStanding"), eq("patmin_lv_standing"), eq("WHERE e.customProperties.code = ?1"),
                aryEq(new Object[]{"planned"}), isNull(), isNull(), eq(0), eq(1)))
                .thenReturn(set(row("lv1", "code", "planned", "name", "Planned, not yet begun")));
        Map<String, String> p = props();
        p.put("words", "action|standing|@|lovStanding|patmin_lv_standing|code|name");
        assertEquals("Cannot close: EA-000009 is Planned, not yet begun",
                new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
    }

    @Test
    public void aCodeWhoseWordsHoldTheLinesOwnSeparatorsIsReadBackWhole() {
        Map<String, String> p = props();
        // the words "Open | 50% = half & more", percent-encoded as the kit writes them
        p.put("words", "this|state|=|open=Open%20%7C%2050%25%20%3D%20half%20%26%20more&closed=Closed");
        assertEquals("Cannot close: DC-000001 is Open | 50% = half & more and still owes 250.00",
                new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
    }

    // ---- what stays as stored (controls: these hold on 1.14.0 as well) ------------------------------------------

    @Test
    public void aCodeItsListDoesNotHoldIsSaidAsStored() {
        twoOpenActions();
        Map<String, String> p = props();
        p.put("words", "action|standing|=|concluded=Concluded&withdrawn=Withdrawn");
        assertEquals("Cannot close: EA-000009 is planned", new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
    }

    @Test
    public void aListThatCannotBeReadLeavesTheValueAsStoredAndTheMoveRefused() {
        twoOpenActions();
        when(dao.find(eq("lovStanding"), anyString(), anyString(), any(Object[].class), isNull(), isNull(), eq(0), eq(1)))
                .thenThrow(new RuntimeException("the list's table is not there"));
        Map<String, String> p = props();
        p.put("words", "action|standing|@|lovStanding|patmin_lv_standing|code|name");
        assertEquals("Cannot close: EA-000009 is planned", new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
    }

    @Test
    public void aConfigurationWithNeitherKeyIsReadWithNoOrderAndFilledAsStored() {
        twoOpenActions();
        assertEquals("Cannot close: EA-000009 is planned",
                new MoveRefusal().refuse(props(), dao, "anna", "DC-000001", ""));
        verify(dao).find(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class),
                isNull(), isNull(), eq(0), eq(1));
    }

    // ---- a stated order ----------------------------------------------------------------------------------------

    @Test
    public void theRowThatBreaksATermIsTheFirstByTheAttributeTheKitNames() {
        twoOpenActions();
        Map<String, String> p = props();
        p.put("firstBy", NONE_TERM + "|action_reference");
        assertEquals("Cannot close: EA-000002 is in_progress",
                new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
        // asked of the platform in that order, ascending, one row: FormDataDao.find's sort and desc
        verify(dao).find(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class),
                eq("action_reference"), eq(Boolean.FALSE), eq(0), eq(1));
        verify(dao, never()).find(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class),
                isNull(), isNull(), eq(0), eq(1));
    }

    @Test
    public void theFirstRowInTheStatedOrderIsSaidByItsWords() {
        twoOpenActions();
        Map<String, String> p = props();
        p.put("firstBy", NONE_TERM + "|action_reference");
        p.put("words", "action|standing|=|planned=Planned&in_progress=In%20progress");
        assertEquals("Cannot close: EA-000002 is In progress",
                new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
    }

    // ---- a stated order where the term compares two attributes (R75's 1.13.0; merged by R99 version 7) -----------

    static final String LINES = "none(write_off_line where write_off = this and amount_written_off gt amount_outstanding)";

    /** The close refused over lines that ask more than they owe; the platform, asked with no order, gives 2025 first. */
    private Map<String, String> linesAskingMore() {
        Map<String, String> p = props();
        p.put("transitions", "close>closing>>" + LINES + ">");
        p.put("records", "write_off_line>frmWriteOffLine>patmin_write_off_line");
        p.put("refusals", LINES + "|Cannot close: the line of {tax_period} asks more than it owes");
        FormRow l9 = row("l9", "write_off", "DC-000001", "tax_period", "2025", "amount_written_off", "200",
                "amount_outstanding", "150");
        FormRow l2 = row("l2", "write_off", "DC-000001", "tax_period", "2024", "amount_written_off", "300",
                "amount_outstanding", "150");
        when(dao.find(eq("frmWriteOffLine"), eq("patmin_write_off_line"), anyString(), any(Object[].class),
                isNull(), isNull(), isNull(), isNull())).thenReturn(set(l9, l2));
        when(dao.find(eq("frmWriteOffLine"), eq("patmin_write_off_line"), anyString(), any(Object[].class),
                eq("tax_period"), eq(Boolean.FALSE), isNull(), isNull())).thenReturn(set(l2, l9));
        return p;
    }

    @Test
    public void theRowsThatBreakATermWithAComparisonAreReadInTheStatedOrder() {
        Map<String, String> p = linesAskingMore();
        p.put("firstBy", LINES + "|tax_period");
        assertEquals("Cannot close: the line of 2024 asks more than it owes",
                new MoveRefusal().refuse(p, dao, "anna", "DC-000001", ""));
    }

    @Test
    public void aTermWithAComparisonAndNoStatedOrderIsReadAsBefore() {
        // control: holds on 1.14.0 as well - the first row the platform returns that meets the comparison
        assertEquals("Cannot close: the line of 2025 asks more than it owes",
                new MoveRefusal().refuse(linesAskingMore(), dao, "anna", "DC-000001", ""));
    }
}

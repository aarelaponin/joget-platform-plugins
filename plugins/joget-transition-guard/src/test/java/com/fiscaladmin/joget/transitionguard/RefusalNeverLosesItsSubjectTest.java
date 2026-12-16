package com.fiscaladmin.joget.transitionguard;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.joget.apps.form.dao.FormDataDao;
import org.joget.apps.form.model.FormRow;
import org.joget.apps.form.model.FormRowSet;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.Assert.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The server's refusal never loses its subject (R172; METHOD-2026-11-05-331; R158 version 2's report, found, not
 * fixed, item 5).
 *
 * <p>Up to this change {@code MoveRefusal} filled the model's words with {@code fill}, which writes an attribute the
 * row leaves empty as nothing: words written "Cannot close: {channel} has not confirmed the amount" were said, on a
 * record with no channel, as "Cannot close:  has not confirmed the amount" - a sentence without its subject, where the
 * kit's page, by R158's rule, draws the act's own label with "not available". Now the refusal follows the page: where
 * a name the words carry is empty on the row they are filled from, it says the move's name with "not available"; a
 * name that is filled reads as before. Every case drives the validator through {@code refuse}, as the page does, and
 * reads what it says; the history entry marked for a refusal is read where it carries the words. The file compiles
 * against the plugin before this change, and its cases of an empty name fail there by what the refusal says.
 * FormDataDao is mocked.
 */
public class RefusalNeverLosesItsSubjectTest {

    static final String NONE_TERM = "none(action where dcase = this and kind = visit)";
    static final String SUBJECT = "Cannot close: {channel} has not confirmed the amount";
    static final String MIDDLE = "Cannot close: case {case_number} on channel {channel} still owes";
    static final String VISIT = "Cannot close: the visit {action_reference} is planned for {planned_for}";
    static final String PLAIN = "Cannot close: an amount is still owed";
    static final String HISTORY = "close>case_history>patmin_history>dcase=attr:case_number,"
            + "made_by=actor,value_before=from,trigger_kind='refused',words=words";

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

    /** The validator's properties as the kit projects them for the move `close`, its words for `amount eq 0` given. */
    private static Map<String, String> props(String amountWords) {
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
        p.put("moveName", "Close the case");
        p.put("refused", "audit>" + HISTORY);
        p.put("refusals", "amount eq 0|" + amountWords + "\n" + NONE_TERM + "|" + VISIT);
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

    private String refuse(Map<String, String> p) {
        return new MoveRefusal().refuse(p, dao, "anna", "DC-000001", "");
    }

    private FormRow history() {
        ArgumentCaptor<FormRowSet> rows = ArgumentCaptor.forClass(FormRowSet.class);
        verify(dao, atLeastOnce()).saveOrUpdate(eq("case_history"), eq("patmin_history"), rows.capture());
        assertEquals(1, rows.getAllValues().size());
        return rows.getValue().get(0);
    }

    /** One visit breaks the term none(...); the row the words are filled from is `visit`. */
    private void oneVisit(FormRow visit) {
        record.setProperty("amount", "0");
        when(dao.count(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class))).thenReturn(1L);
        when(dao.find(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class),
                isNull(), isNull(), eq(0), eq(1))).thenReturn(set(visit));
    }

    // ---- an empty name: the move's name with "not available", never a sentence with a hole ----------------------

    @Test
    public void aNameThatIsTheSubjectAndIsEmptyOnTheRecordGivesTheMovesNameNotAvailable() {
        record.setProperty("channel", "");
        String words = refuse(props(SUBJECT));
        assertEquals("Close the case: not available", words);
        assertNotEquals("the sentence the server said before this change", "Cannot close:  has not confirmed the amount",
                words);
        // the history entry marked for a refusal carries the same whole sentence, and nothing moved
        FormRow h = history();
        assertEquals("refused", h.getProperty("trigger_kind"));
        assertEquals("Close the case: not available", h.getProperty("words"));
        verify(dao, never()).saveOrUpdate(eq("frmCase"), anyString(), any(FormRowSet.class));
    }

    @Test
    public void aNameInTheMiddleThatTheRecordDoesNotHoldAtAllGivesTheMovesNameNotAvailable() {
        // the record carries no attribute `channel`: FormRow.getProperty answers null
        assertEquals("Close the case: not available", refuse(props(MIDDLE)));
    }

    @Test
    public void aNameWhoseValueIsOnlySpacesIsEmptyToo() {
        record.setProperty("channel", "   ");
        assertEquals("Close the case: not available", refuse(props(SUBJECT)));
    }

    @Test
    public void withoutTheMovesNameTheMoveIsNamedByItsIdentifierInWords() {
        Map<String, String> p = props(SUBJECT);
        p.remove("moveName");
        record.setProperty("channel", "");
        assertEquals("Close: not available", refuse(p));
    }

    @Test
    public void aNameOfTheRowThatBreaksATermOverAnotherRecordThatIsEmptyGivesTheMovesNameNotAvailable() {
        oneVisit(row("a1", "action_reference", "EA-000007", "planned_for", "", "kind", "visit", "dcase", "DC-000001"));
        assertEquals("Close the case: not available", refuse(props(SUBJECT)));
    }

    @Test
    public void anEmptyCodeOfAListIsAnEmptyNameWhateverItsWords() {
        record.setProperty("channel", "");
        Map<String, String> p = props(SUBJECT);
        p.put("words", "this|channel|=|web=the%20web%20portal");
        assertEquals("Close the case: not available", refuse(p));
    }

    @Test
    public void theWordsOfAMoveWithheldFromItsRequesterThatNameAnEmptyValueGiveTheMovesNameNotAvailable() {
        Map<String, String> p = props(SUBJECT);
        p.put("withheld", "close>requested_by");
        p.put("refusals", "withheld_from|{requested_by} asked for the closing of {case_number} on {asked_on}");
        record.setProperty("requested_by", "anna");
        assertEquals("Close the case: not available", refuse(p));
    }

    // ---- a filled name: the words as before ---------------------------------------------------------------------

    @Test
    public void aNameThatIsFilledReadsAsBefore() {
        record.setProperty("channel", "web");
        String words = refuse(props(SUBJECT));
        assertEquals("Cannot close: web has not confirmed the amount", words);
        // R181: the one filling, which R172's fill was a copy of
        assertEquals("what the one filling gives", MoveRefusal.filledWhole(SUBJECT, record, MoveRefusal.THIS, null, dao),
                words);
        assertEquals("Cannot close: web has not confirmed the amount", history().getProperty("words"));
    }

    @Test
    public void everyNameFilledInTheMiddleReadsAsBefore() {
        record.setProperty("channel", "web");
        assertEquals("Cannot close: case DC-000001 on channel web still owes", refuse(props(MIDDLE)));
    }

    @Test
    public void aFilledValueIsSaidAsStoredSpacesAndAll() {
        record.setProperty("channel", " web ");
        assertEquals("Cannot close:  web  has not confirmed the amount", refuse(props(SUBJECT)));
    }

    @Test
    public void wordsThatNameNothingAreSaidAsWritten() {
        assertEquals(PLAIN, refuse(props(PLAIN)));
    }

    @Test
    public void theFilledRowThatBreaksATermOverAnotherRecordReadsAsBefore() {
        oneVisit(row("a1", "action_reference", "EA-000007", "planned_for", "2026-10-20", "kind", "visit",
                "dcase", "DC-000001"));
        assertEquals("Cannot close: the visit EA-000007 is planned for 2026-10-20", refuse(props(SUBJECT)));
    }

    @Test
    public void aCodeSaidByItsWordsReadsAsBefore() {
        record.setProperty("channel", "web");
        Map<String, String> p = props(SUBJECT);
        p.put("words", "this|channel|=|web=the%20web%20portal");
        assertEquals("Cannot close: the web portal has not confirmed the amount", refuse(p));
    }

    @Test
    public void theFilledWordsOfAMoveWithheldFromItsRequesterReadAsBefore() {
        Map<String, String> p = props(SUBJECT);
        p.put("withheld", "close>requested_by");
        p.put("refusals", "withheld_from|{requested_by} asked for the closing of {case_number}");
        record.setProperty("requested_by", "anna");
        assertEquals("anna asked for the closing of DC-000001", refuse(p));
    }

    @Test
    public void theTermTheModelGivesNoWordsIsSaidAsThePageSaysIt() {
        // R181 (1.16.1): no longer in the guard's words, "Close the case is refused: amount must be 0, and it is 250.00."
        Map<String, String> p = props(SUBJECT);
        p.put("refusals", NONE_TERM + "|" + VISIT);              // no words for `amount eq 0`
        assertEquals("Close the case: not available", refuse(p));
    }

    @Test
    public void theOneFillingNeverGivesWordsWithAHole() {
        // R181: R172's fill, which wrote an empty name as nothing, is gone; the one filling answers null instead
        assertNull(MoveRefusal.filledWhole("x {missing} y", row("r"), MoveRefusal.THIS, null, null));
        assertNull(MoveRefusal.filledWhole(SUBJECT, row("r", "channel", ""), MoveRefusal.THIS, null, null));
        assertEquals("Cannot close: web has not confirmed the amount",
                MoveRefusal.filledWhole(SUBJECT, row("r", "channel", "web"), MoveRefusal.THIS, null, null));
    }

    @Test
    public void aNameReadThroughAReferenceThatIsEmptyGivesTheMovesNameNotAvailableNeverAHole() {
        // R249 (1.17.0): {<ref>.<attribute>} of a row's words, filled from the record the row's reference names; where
        // that record leaves it empty, cannot be read, or the row names none, the words are not said whole
        Map<String, String> p = new HashMap<String, String>();
        p.put("records", "write_off_line>recWriteOffLine>mtcadm_write_off_line\n"
                + "debt_case_scope_line>recCaseScopeLine>mtcadm_case_scope_line");
        p.put("references", "write_off_line.case_scope_line>debt_case_scope_line>");
        String words = "A line asks {amount_written_off} where {case_scope_line.amount_outstanding} is outstanding";
        when(dao.load("recCaseScopeLine", "mtcadm_case_scope_line", "sl-1"))
                .thenReturn(row("sl-1", "amount_outstanding", "150.00"));
        when(dao.load("recCaseScopeLine", "mtcadm_case_scope_line", "sl-2"))
                .thenReturn(row("sl-2", "amount_outstanding", ""));
        assertEquals("A line asks 310.00 where 150.00 is outstanding", MoveRefusal.filledWhole(words,
                row("l1", "amount_written_off", "310.00", "case_scope_line", "sl-1"), "write_off_line", null, dao, p));
        for (FormRow line : new FormRow[]{row("l2", "amount_written_off", "310.00", "case_scope_line", "sl-2"),
                row("l3", "amount_written_off", "310.00", "case_scope_line", "sl-gone"),
                row("l4", "amount_written_off", "310.00", "case_scope_line", "")})
            assertNull(line.getId(), MoveRefusal.filledWhole(words, line, "write_off_line", null, dao, p));
        p.put("moveName", "Approve");
        assertEquals("Approve: not available", MoveRefusal.wholeOrNotAvailable(words,
                row("l2", "amount_written_off", "310.00", "case_scope_line", "sl-2"), "write_off_line", null, dao, p,
                "approve"));
    }
}

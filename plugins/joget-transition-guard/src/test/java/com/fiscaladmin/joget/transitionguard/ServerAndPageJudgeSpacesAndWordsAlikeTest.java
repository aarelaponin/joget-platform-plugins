package com.fiscaladmin.joget.transitionguard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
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
 * The server and the page judge spaces and words alike (R182; METHOD-2026-11-05-351; the review of R181, its
 * found-not-fixed 2 to 4). The server's half of one rule each, of which the kit's suite holds the page's half with the
 * same tables (joget-spec-kit, tests/test_r182_the_server_and_the_page_judge_spaces_and_words_alike.py):
 * <ol>
 *   <li>a term's value is read as Java's {@code String.trim} leaves it ({@link TransitionGuard#evalTerm}): every
 *       character up to the space, U+0000 to U+0020, taken from its ends and no other, so that a value of a no-break
 *       space is no number and one of control characters alone is empty, and nought;</li>
 *   <li>a name of the model's words is filled with the value as stored, spaces and all ({@link MoveRefusal#filledWhole});
 *       a value empty as the page reads one says the move's name with "not available" (R181);</li>
 *   <li>a term of the move's guard the model gives no words is refused as the move's name with "not available", over
 *       the record's own attribute, whatever field of a page shows a value under the same name.</li>
 * </ol>
 * The kit's written rule (application-model.schema.yaml: {@code offered_when.terms}, "a term over an attribute is read
 * as the move's guard reads one on the save"; {@code refusal}, "every other attribute is filled as stored") names the
 * server in the first two, and in the third the rule was silent and the server was followed: the server is the side
 * R182 leaves as it is, and every case here passes on it before and after; the page was changed to agree. Each case
 * drives the guard's {@code evalTerm}, or the validator through {@code refuse}, and reads what it answers. FormDataDao,
 * MmConfigService and the event writer are mocked. The characters are written as numbers, never as themselves.
 */
public class ServerAndPageJudgeSpacesAndWordsAlikeTest {

    static final String NONE_TERM = "none(action where dcase = this and kind = visit)";
    static final String OWES = "Cannot close: the case still owes its amount";
    static final String SUBJECT = "Cannot close: {channel} has not confirmed the amount";
    static final String NOT_AVAILABLE = "Close the case: not available";

    /** A text of the characters given by their numbers. */
    static String s(int... cs) {
        StringBuilder b = new StringBuilder();
        for (int c : cs) b.append((char) c);
        return b.toString();
    }

    static String hex(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) b.append(i == 0 ? "" : " ").append(String.format("U+%04X", (int) v.charAt(i)));
        return "[" + b + "]";
    }

    static Object[] term(String value, String op, String literal, boolean goes) {
        return new Object[]{value, op, literal, goes};
    }

    /** (the value, the operator, the literal, whether the move goes): the kit's table SPACES, term for term. */
    static final Object[][] SPACES = {
            term(s(0x00A0), "eq", "0", false), term(s(0x3000), "eq", "0", false), term(s(0xFEFF), "eq", "0", false),
            term(s(0x2028), "eq", "0", false), term(s(0x00A0), "ne", "0", false), term(s(0x00A0) + "5", "gt", "0", false),
            term("5" + s(0x3000), "eq", "5", false), term(s(0x00A0), "lt", "1e3", false),
            term(s(0x0001), "eq", "0", true), term(s(0x001F), "ne", "0", false), term(s(0x0001, 0x001F), "le", "0", true),
            term(s(0x0001) + "5" + s(0x001F), "eq", "5", true), term(s(0x0001), "lt", "1e3", true),
            term("\t 5 \n", "gt", "0", true), term("   ", "eq", "0", true), term(s(0x00A0), "ne", "C3", true),
            term(s(0x0001), "eq", "C3", false), term(s(0x0001), "ne", "C3", true),
    };

    /** (the value of `channel`, what the refusal says): the kit's table FILLS, case for case. */
    static final String[][] FILLS = {
            {" web ", "Cannot close:  web  has not confirmed the amount"},
            {s(0x00A0) + "web" + s(0x00A0), "Cannot close: " + s(0x00A0) + "web" + s(0x00A0) + " has not confirmed the amount"},
            {"web\t", "Cannot close: web\t has not confirmed the amount"},
            {"web", "Cannot close: web has not confirmed the amount"},
            {"   ", NOT_AVAILABLE},
            {s(0x00A0), NOT_AVAILABLE},
    };

    private FormDataDao dao;
    private FormRow record;

    private static FormRow rec(String id, String... kv) {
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

    /** The validator's properties as the kit projects them for the move `close` (F-actDcaseClose), with words given. */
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
        if (amountWords != null) p.put("refusals", "amount eq 0|" + amountWords);
        return p;
    }

    @Before
    public void setUp() {
        dao = mock(FormDataDao.class);
        record = rec("case-uuid", "case_number", "DC-000001", "state", "open", "amount", "250.00");
        when(dao.find(eq("frmCase"), eq("patmin_case"), eq("WHERE e.customProperties.case_number = ?1"),
                aryEq(new Object[]{"DC-000001"}), isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(record));
        when(dao.count(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class))).thenReturn(0L);
    }

    private String refuse(Map<String, String> p) {
        return new MoveRefusal().refuse(p, dao, "anna", "DC-000001", "");
    }

    // ---- 1. a term's value, read as Java's trim leaves it -----------------------------------------------------------

    @Test
    public void everyTermReadsAValueOfSpacesAsJavasTrimLeavesIt() {
        TransitionGuard g = new TransitionGuard();
        List<String> wrong = new ArrayList<String>();
        for (Object[] t : SPACES) {
            boolean goes = g.evalTerm("amount " + t[1] + " " + t[2], rec("r", "amount", (String) t[0])) == null;
            if (goes != (Boolean) t[3]) wrong.add(hex((String) t[0]) + " " + t[1] + " " + t[2] + ": goes " + goes);
        }
        assertTrue("terms the guard reads otherwise than the kit's table: " + wrong, wrong.isEmpty());
    }

    @Test
    public void aNoBreakSpaceIsNoNumberToTheMoveAndAControlCharacterAloneIsNought() {
        record.setProperty("amount", s(0x00A0));
        assertEquals(OWES, refuse(props(OWES)));
        record.setProperty("amount", s(0x0001));
        assertNull(refuse(props(OWES)));
    }

    // ---- 2. a name of the words, filled with the value as stored ----------------------------------------------------

    @Test
    public void aNameIsFilledWithTheValueAsStoredSpacesAndAll() {
        List<String> wrong = new ArrayList<String>();
        for (String[] c : FILLS) {
            record.setProperty("channel", c[0]);
            String said = refuse(props(SUBJECT));
            if (!c[1].equals(said)) wrong.add(hex(c[0]) + ": said [" + said + "]");
        }
        assertTrue("words the server fills otherwise than the kit's table: " + wrong, wrong.isEmpty());
    }

    // ---- 3. a term of the guard without words, whatever a page shows under its name ---------------------------------

    @Test
    public void aTermOfTheGuardTheModelGivesNoWordsIsRefusedAsTheMoveWithNotAvailable() {
        // the move's page as the kit projects it for a model whose page shows a value named `amount` and gives the
        // guard's term `amount eq 0` no words: no line of `refusals`; the record's own amount is read
        assertEquals(NOT_AVAILABLE, refuse(props(null)));
        record.setProperty("amount", "0");
        assertNull(refuse(props(null)));
    }
}

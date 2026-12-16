package com.fiscaladmin.joget.transitionguard;

import java.io.File;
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
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The server and the page say the same refusal (R181; METHOD-2026-11-05-349; R172's report, section 3, items 1 to 3,
 * and its review, section 8, items 1 to 4).
 *
 * <p>Four things in which the server ({@code MoveRefusal} and the guard's own filling of a template) parted from the
 * kit's page (joget-spec-kit, tools/acts.py, {@code termOwn} and {@code termWhy}, R158 version 2):
 * <ol>
 *   <li>a failed term the model gives no words: the page draws the act's label with "not available"; the server said
 *       the condition in words ("Close the case is refused: amount must be 0, and it is 250.00.");</li>
 *   <li>a value made only of spaces the page's {@code String(v).trim()} removes and Java's {@code String.trim} does
 *       not (the no-break space, the ideographic space): empty on the page, filled on the server; and a value of a
 *       control character Java's trim removes and the page's keeps: filled on the page, empty on the server;</li>
 *   <li>a template's merge field nothing fills (history entries and alerts): left as the raw {@code {name}};</li>
 *   <li>the bundle's version, 1.16.0, the number of a JAR already built on 9 December.</li>
 * </ol>
 * Every case drives the validator through {@code refuse}, or the guard through {@code run}, and reads what they say or
 * write. The file compiles against the plugin before this change, where the cases of the four things fail by what the
 * server said; the controls pass on both. FormDataDao, MmConfigService and the event writer are mocked; the state
 * machine is real. The characters are written as numbers, never as themselves.
 */
public class ServerAndPageSayTheSameRefusalTest {

    static final String NONE_TERM = "none(action where dcase = this and kind = visit)";
    static final String SUBJECT = "Cannot close: {channel} has not confirmed the amount";
    static final String VISIT = "Cannot close: the visit {action_reference} is planned for {planned_for}";
    static final String HISTORY = "close>case_history>patmin_history>dcase=attr:case_number,"
            + "made_by=actor,value_before=from,trigger_kind='refused',words=words";
    static final String TEMPLATES = "frmTemplate>patmin_template>name>content";
    static final String NOTIFY = "close>attr:holder>case_closed>alert>patmin_alert>"
            + "addressed_to=recipient,template=template_key,summary=content";
    static final String NOT_AVAILABLE = "Close the case: not available";

    /**
     * Every character the page's {@code String.prototype.trim} removes: ECMAScript's WhiteSpace (tab, line tabulation,
     * form feed, the byte order mark and every space separator of Unicode, the space, the no-break space, U+1680,
     * U+2000 to U+200A, U+202F, U+205F and the ideographic space) and its LineTerminator (line feed, carriage return,
     * the line and the paragraph separators).
     */
    static final int[] PAGE_SPACES = {0x0009, 0x000A, 0x000B, 0x000C, 0x000D, 0x0020, 0x00A0, 0x1680, 0x2000, 0x2001,
            0x2002, 0x2003, 0x2004, 0x2005, 0x2006, 0x2007, 0x2008, 0x2009, 0x200A, 0x2028, 0x2029, 0x202F, 0x205F,
            0x3000, 0xFEFF};
    /**
     * Characters the page's trim keeps: control characters Java's {@code String.trim} removes (U+0001, U+001C,
     * U+001F), the next line U+0085, the Mongolian vowel separator U+180E (no space separator since Unicode 6.3), the
     * zero width space U+200B and the word joiner U+2060.
     */
    static final int[] PAGE_KEEPS = {0x0001, 0x001C, 0x001F, 0x0085, 0x180E, 0x200B, 0x2060};

    private FormDataDao dao;
    private MmConfigService cfg;
    private StatusManager sm;
    private FormRow record;

    static String ch(int c) { return String.valueOf((char) c); }

    static String hex(int c) { return String.format("U+%04X", c); }

    static boolean pageTrims(int c) {
        for (int s : PAGE_SPACES) if (s == c) return true;
        return false;
    }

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

    /** The guard's properties as a post-processor, for the move `close` that the record's nought amount lets through. */
    private static Map<String, String> trigger() {
        Map<String, String> p = new HashMap<String, String>();
        p.put("entity", "dcase");
        p.put("tableName", "patmin_case");
        p.put("statusField", "state");
        p.put("actionField", "lc_action");
        p.put("recordId", "act-1");
        p.put("transitions", "close>closing>closed_on@date>amount eq 0>");
        p.put("targetField", "record_key");
        p.put("targetKeyColumn", "case_number");
        p.put("targetForm", "frmCase");
        p.put("actForm", "actDcaseClose");
        p.put("actTable", "patmin_case_act");
        p.put("reasonField", "reason");
        p.put("copyFields", "");
        p.put("templates", TEMPLATES);
        p.put("notify", NOTIFY);
        return p;
    }

    @Before
    public void setUp() {
        dao = mock(FormDataDao.class);
        cfg = mock(MmConfigService.class);
        sm = new StatusManager(dao, cfg, mock(CaseEventWriter.class));
        record = row("case-uuid", "case_number", "DC-000001", "state", "open", "amount", "250.00",
                "holder", "carmen.abela");
        when(dao.find(eq("frmCase"), eq("patmin_case"), eq("WHERE e.customProperties.case_number = ?1"),
                aryEq(new Object[]{"DC-000001"}), isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(record));
        when(dao.count(eq("frmAction"), eq("patmin_action"), anyString(), any(Object[].class))).thenReturn(0L);
        FormRow act = row("act-1", "lc_action", "close", "record_key", "DC-000001", "reason", "paid in full");
        when(dao.load("actDcaseClose", "patmin_case_act", "act-1")).thenReturn(act);
        when(cfg.entityScopeHasRules("dcase", "DEFAULT")).thenReturn(true);
        when(cfg.entityTransitions("dcase", "DEFAULT")).thenReturn(set(
                row("m1", "fromStatus", "open", "toStatus", "closing", "transitionCode", "close")));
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

    /** The alert's summary the guard writes for the applied move `close`, from a template of {@code content}. */
    private String closedAlert(String content) {
        record.setProperty("amount", "0");
        when(dao.find(eq("frmTemplate"), eq("patmin_template"), eq("WHERE e.customProperties.name = ?1"),
                aryEq(new Object[]{"case_closed"}), isNull(), eq(Boolean.FALSE), eq(0), eq(2)))
                .thenReturn(set(row("tpl-0007", "name", "case_closed", "content", content)));
        String result = new TransitionGuard().run(trigger(), dao, cfg, sm, u -> Arrays.asList("officer"), "anna");
        assertTrue(result, result.startsWith("OK: closing"));
        ArgumentCaptor<FormRowSet> rows = ArgumentCaptor.forClass(FormRowSet.class);
        verify(dao, atLeastOnce()).saveOrUpdate(eq("alert"), eq("patmin_alert"), rows.capture());
        assertEquals("one alert", 1, rows.getAllValues().size());
        return rows.getValue().get(0).getProperty("summary");
    }

    // ---- 1. a failed term the model gives no words: the move's name with "not available", as the page says it -----

    @Test
    public void aTermOverTheRecordTheModelGivesNoWordsIsSaidAsThePageSaysIt() {
        Map<String, String> p = props(SUBJECT);
        p.put("refusals", NONE_TERM + "|" + VISIT);              // no words for `amount eq 0`
        String words = refuse(p);
        assertEquals(NOT_AVAILABLE, words);
        assertNotEquals("the words the server said before this change",
                "Close the case is refused: amount must be 0, and it is 250.00.", words);
        assertEquals("the history entry marked for a refusal carries the same words", NOT_AVAILABLE,
                history().getProperty("words"));
    }

    @Test
    public void aTermOverAnotherRecordTheModelGivesNoWordsIsSaidAsThePageSaysIt() {
        oneVisit(row("a1", "action_reference", "EA-000007", "planned_for", "2026-10-20", "kind", "visit",
                "dcase", "DC-000001"));
        Map<String, String> p = props(SUBJECT);
        p.put("refusals", "amount eq 0|" + SUBJECT);             // no words for the term none(...)
        assertEquals(NOT_AVAILABLE, refuse(p));
    }

    @Test
    public void withoutTheMovesNameATermWithoutWordsNamesTheMoveByItsIdentifier() {
        Map<String, String> p = props(SUBJECT);
        p.remove("moveName");
        p.put("refusals", "");
        assertEquals("Close: not available", refuse(p));
    }

    @Test
    public void aTermTheModelGivesWordsIsSaidInThemAsBefore() {
        record.setProperty("channel", "web");
        assertEquals("Cannot close: web has not confirmed the amount", refuse(props(SUBJECT)));
    }

    // ---- 2. a value empty on the page is empty on the server, and one filled there is filled, by one rule ---------

    @Test
    public void aNoBreakSpaceAloneIsEmptyAsOnThePage() {
        record.setProperty("channel", ch(0x00A0));
        assertEquals(NOT_AVAILABLE, refuse(props(SUBJECT)));
    }

    @Test
    public void anIdeographicSpaceAloneIsEmptyAsOnThePage() {
        record.setProperty("channel", ch(0x3000));
        assertEquals(NOT_AVAILABLE, refuse(props(SUBJECT)));
    }

    @Test
    public void everySpaceThePageTrimsIsEmptyToTheServer() {
        List<String> wrong = new ArrayList<String>();
        StringBuilder all = new StringBuilder();
        for (int c : PAGE_SPACES) {
            all.append(ch(c));
            record.setProperty("channel", ch(c) + ch(c));
            String said = refuse(props(SUBJECT));
            if (!NOT_AVAILABLE.equals(said)) wrong.add(hex(c) + " said [" + said + "]");
        }
        record.setProperty("channel", all.toString());
        String said = refuse(props(SUBJECT));
        if (!NOT_AVAILABLE.equals(said)) wrong.add("all together said [" + said + "]");
        assertTrue(wrong.size() + " value(s) of page spaces filled on the server: " + wrong, wrong.isEmpty());
    }

    @Test
    public void everyCharacterThePageKeepsIsFilledByTheServer() {
        List<String> wrong = new ArrayList<String>();
        for (int c : PAGE_KEEPS) {
            record.setProperty("channel", ch(c));
            String said = refuse(props(SUBJECT));
            String filled = "Cannot close: " + ch(c) + " has not confirmed the amount";
            if (!filled.equals(said)) wrong.add(hex(c) + " said [" + said + "]");
        }
        assertTrue(wrong.size() + " value(s) the page fills not filled on the server: " + wrong, wrong.isEmpty());
    }

    @Test
    public void aWordBetweenPageSpacesIsSaidAsStored() {
        String v = ch(0x00A0) + "web" + ch(0x3000);
        record.setProperty("channel", v);
        assertEquals("Cannot close: " + v + " has not confirmed the amount", refuse(props(SUBJECT)));
    }

    // ---- 3. one filling: a template's field nothing fills is named, never left raw, by the refusal's own rule ------

    @Test
    public void aTemplatesFieldNothingFillsIsNamedWithNotAvailableNeverLeftRaw() {
        String s = closedAlert("{senior_officer_name}, case {case_number} is closed");
        assertEquals("senior officer name: not available, case DC-000001 is closed", s);
        assertFalse("no raw field reaches the row: " + s, s.contains("{") || s.contains("}"));
    }

    @Test
    public void aTemplatesFieldOfPageSpacesIsNamedToo() {
        record.setProperty("taxpayer_name", ch(0x00A0) + ch(0x3000));
        assertEquals("Case DC-000001 of taxpayer name: not available",
                closedAlert("Case {case_number} of {taxpayer_name}"));
    }

    @Test
    public void aTemplatesFieldThePageReadsAsFilledIsFilled() {
        record.setProperty("taxpayer_name", ch(0x001F));
        assertEquals("Case DC-000001 of " + ch(0x001F) + ".", closedAlert("Case {case_number} of {taxpayer_name}."));
    }

    @Test
    public void aTemplateWhoseEveryFieldIsFilledReadsAsBefore() {
        assertEquals("Case DC-000001, closed by anna for carmen.abela: paid in full",
                closedAlert("Case {case_number}, closed by {actor} for {recipient}: {reason}\n"));
    }

    @Test
    public void theRefusalAndTheTemplateReadTheSameValuesAsEmptyAsThePageDoes() {
        List<String> wrong = new ArrayList<String>();
        List<Integer> every = new ArrayList<Integer>();
        for (int c : PAGE_SPACES) every.add(c);
        for (int c : PAGE_KEEPS) every.add(c);
        for (int c : every) {
            setUp();
            record.setProperty("channel", ch(c));
            boolean refusalEmpty = NOT_AVAILABLE.equals(refuse(props(SUBJECT)));
            setUp();
            record.setProperty("channel", ch(c));
            boolean templateEmpty = "Channel channel: not available.".equals(closedAlert("Channel {channel}."));
            if (refusalEmpty != pageTrims(c) || templateEmpty != pageTrims(c))
                wrong.add(hex(c) + " page empty " + pageTrims(c) + ", refusal empty " + refusalEmpty
                        + ", template empty " + templateEmpty);
        }
        assertTrue(wrong.size() + " value(s) read otherwise than the page reads them: " + wrong, wrong.isEmpty());
    }

    // ---- 4. the bundle's version raised past the JAR already built under 1.16.0 ------------------------------------

    @Test
    public void theBundlesVersionIsRaisedPastTheOneAlreadyBuilt() throws Exception {
        String b = System.getProperty("basedir");
        File base = new File(b != null ? b : System.getProperty("user.dir")).getAbsoluteFile();
        String pom = EveryClassReportsItsBundleVersionTest.pomVersion(new File(base, "pom.xml"));
        // METHOD-2026-11-05-485 (R249): 1.17.0, a line judged against the record it refers to
        assertEquals("the pom's own version", "1.17.0", pom);
        assertEquals(pom, new TransitionGuard().getVersion());
        assertEquals(pom, new MoveRefusal().getVersion());
    }

    // ---- 5. R249 (1.17.0): B4's write-off line, the server's words and the page's the same ----------------------------

    /** UC-DM-12 1a6b as MT-DM writes it (R230): no line asks more than the scope line it refers to holds outstanding. */
    static final String B4_TERM = "none(write_off_line where write_off = this and amount_written_off gt "
            + "case_scope_line.amount_outstanding)";
    static final String B4_WORDS = "A line asks {amount_written_off} to be written off where "
            + "{case_scope_line.amount_outstanding} is outstanding on its liability now. Lower the line, then approve.";
    /** The two strings the kit's page draws for B4 (joget-spec-kit, tests/test_r249_..., the bar run by node). */
    static final String B4_SAID = "A line asks 310.00 to be written off where 150.00 is outstanding on its liability "
            + "now. Lower the line, then approve.";
    static final String B4_EMPTY = "Approve: not available";

    /** MoveRefusal's properties for `approve` of a write-off, as the kit projects them for B4 (R230's trial, K2). */
    static Map<String, String> b4() {
        Map<String, String> p = new HashMap<String, String>();
        p.put("entity", "write_off");
        p.put("tableName", "mtcadm_write_off");
        p.put("statusField", "state");
        p.put("actionField", "lc_action");
        p.put("transitions", "approve>approved>>" + B4_TERM + ">");
        p.put("targetField", "record_key");
        p.put("targetKeyColumn", "write_off_reference");
        p.put("targetForm", "recWriteOff");
        p.put("records", "write_off_line>recWriteOffLine>mtcadm_write_off_line\n"
                + "debt_case_scope_line>recCaseScopeLine>mtcadm_case_scope_line");
        p.put("references", "write_off_line.case_scope_line>debt_case_scope_line>");
        p.put("thisKey", "write_off_reference");
        p.put("fromState", "submitted");
        p.put("moveName", "Approve");
        p.put("refusals", B4_TERM + "|" + B4_WORDS);
        p.put("firstBy", B4_TERM + "|amount_written_off");
        return p;
    }

    /**
     * WO-2026-019830 with its lines, and the scope lines they refer to, as the database answers: a find in a stated
     * order returns the rows in the order of that column's stored text (a column of the platform's tables is text),
     * a find with none in the order the rows were stored. `lines` are (row id, amount asked, scope line's id).
     */
    private void b4Rows(String[][] lines, FormRow... scope) {
        FormRow wo = row("wo-1", "write_off_reference", "WO-2026-019830", "state", "submitted");
        when(dao.find(eq("recWriteOff"), eq("mtcadm_write_off"), eq("WHERE e.customProperties.write_off_reference = ?1"),
                aryEq(new Object[]{"WO-2026-019830"}), isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(wo));
        final List<FormRow> stored = new ArrayList<FormRow>();
        for (String[] l : lines)
            stored.add(row(l[0], "write_off", "WO-2026-019830", "amount_written_off", l[1], "case_scope_line", l[2]));
        when(dao.find(eq("recWriteOffLine"), eq("mtcadm_write_off_line"), anyString(), any(Object[].class),
                any(), any(), isNull(), isNull())).thenAnswer(inv -> {
                    String sort = inv.getArgument(4);
                    List<FormRow> out = new ArrayList<FormRow>(stored);
                    if (sort != null) out.sort((a, b) -> String.valueOf(a.getProperty(sort))
                            .compareTo(String.valueOf(b.getProperty(sort))));
                    FormRowSet s = new FormRowSet();
                    s.addAll(out);
                    return s;
                });
        for (FormRow s : scope)
            when(dao.load("recCaseScopeLine", "mtcadm_case_scope_line", s.getId())).thenReturn(s);
    }

    @Test
    public void b4sLineIsRefusedInTheWordsThePageDrawsTheAmountsFilledFromTheRecordTheLineRefersTo() {
        b4Rows(new String[][]{{"wl-1", "310.00", "sl-1"}}, row("sl-1", "amount_outstanding", "150.00", "tax_type", "VAT"));
        assertEquals(B4_SAID, refuseB4(b4()));
    }

    @Test
    public void b4sLineWhoseOutstandingAmountIsEmptyIsRefusedAsTheMovesNameWithNotAvailable() {
        // the empty amount reads as nought, so the line breaks the term; the words cannot be said whole
        b4Rows(new String[][]{{"wl-1", "310.00", "sl-1"}}, row("sl-1", "amount_outstanding", "", "tax_type", "VAT"));
        assertEquals(B4_EMPTY, refuseB4(b4()));
    }

    @Test
    public void b4sLineLoweredToWhatIsOutstandingIsNotRefused() {
        b4Rows(new String[][]{{"wl-1", "150.00", "sl-1"}}, row("sl-1", "amount_outstanding", "150.00", "tax_type", "VAT"));
        assertNull(refuseB4(b4()));
    }

    @Test
    public void ofTwoBreakingLinesTheFirstInTextOrderIsNamedNeverTheFirstAsANumber() {
        // N3 of R230's review: two lines over, stored 310.00 first; the server asks the rows by amount_written_off, and
        // the column's text puts "1850.00" before "310.00" - the page's query that shows the line reads that order too
        b4Rows(new String[][]{{"wl-1", "310.00", "sl-1"}, {"wl-2", "1850.00", "sl-2"}},
                row("sl-1", "amount_outstanding", "150.00"), row("sl-2", "amount_outstanding", "1350.00"));
        assertEquals("A line asks 1850.00 to be written off where 1350.00 is outstanding on its liability now. Lower "
                + "the line, then approve.", refuseB4(b4()));
        // with no stated order, the first stored that breaks the term: the order the kit's firstBy exists to fix
        Map<String, String> unordered = b4();
        unordered.remove("firstBy");
        assertEquals(B4_SAID, refuseB4(unordered));
    }

    @Test
    public void aCodeOfTheRecordTheLineRefersToIsSaidByItsWords() {
        Map<String, String> p = b4();
        p.put("refusals", B4_TERM + "|The line of {case_scope_line.tax_type} asks {amount_written_off}");
        p.put("words", "write_off_line|case_scope_line.tax_type|=|VAT=Value%20added%20tax&CIT=Corporate%20income%20tax");
        b4Rows(new String[][]{{"wl-1", "310.00", "sl-1"}}, row("sl-1", "amount_outstanding", "150.00", "tax_type", "VAT"));
        assertEquals("The line of Value added tax asks 310.00", refuseB4(p));
    }

    private String refuseB4(Map<String, String> p) {
        return new MoveRefusal().refuse(p, dao, "anna", "WO-2026-019830", "");
    }
}

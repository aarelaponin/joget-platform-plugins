package com.fiscaladmin.joget.transitionguard;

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
 * A related line whose condition takes a value through a chain of references (1.16.0; METHOD-2026-11-05-215, R114;
 * MT-DM's request 17, UC-DM-03 8a). Since R76 the kit writes, in a move's {@code related} line, a comparison
 * {@code <attribute> = this:<ref>[.<ref>...].<attribute>}: MT-DM's {@code fail_delivery} marks the debtor's contact
 * preference whose {@code tin} is the TIN of the notice's debt case. The guard reads the chain hop by hop, from the
 * record moved, each reference through its line of {@code references} ({@code <entity>.<ref>><entity it names>><its
 * key, empty for the row id>}) and the place its line of {@code records} gives, and takes the last attribute; where a
 * hop finds no record, or reaches no value, it refuses the move by name and writes nothing. FormDataDao,
 * MmConfigService and the event writer are mocked; the state machine is real.
 */
public class ChainInRelatedLineTest {

    /** MT-DM's own line, as the kit writes it for UC-DM-03 8a (R76 v17's review, B5). */
    static final String MTDM_LINE = "fail_delivery>debtor_contact_preference>tin = this:debt_case.tin"
            + ">postal_address_undeliverable='true'";
    static final String RECORDS = "notification>recNotification>mtcadm_notification\n"
            + "debtor_contact_preference>recContactPref>mtcadm_contact_pref\n"
            + "debt_case>recDebtCase>mtcadm_debt_case\n"
            + "taxpayer>recTaxpayer>mtcadm_taxpayer";
    static final String REFERENCES = "notice.debt_case>debt_case>case_number\n"
            + "debt_case.debtor>taxpayer>";
    static final String BY_CASE_NUMBER = "WHERE e.customProperties.case_number = ?1";
    static final String BY_TIN = "WHERE e.customProperties.tin = ?1";

    private FormDataDao dao;
    private MmConfigService cfg;
    private StatusManager sm;
    private FormRow act;
    private FormRow notice;
    private FormRow debtCase;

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

    /** A person's "the post came back" on notice NT-000001, by its act. */
    private static Map<String, String> trigger(String related) {
        Map<String, String> p = new HashMap<String, String>();
        p.put("entity", "notice");
        p.put("tableName", "mtcadm_notice");
        p.put("statusField", "status");
        p.put("actionField", "lc_action");
        p.put("recordId", "act-1");
        p.put("transitions", "fail_delivery>delivery_failed>>>");
        p.put("records", RECORDS);
        p.put("references", REFERENCES);
        p.put("thisKey", "notice_reference");
        p.put("related", related);
        p.put("targetField", "record_key");
        p.put("targetKeyColumn", "notice_reference");
        p.put("targetForm", "recNotice");
        p.put("actForm", "actNoticeFailDelivery");
        p.put("actTable", "mtcadm_notice_act");
        p.put("checkRoles", "true");
        p.put("reasonField", "reason");
        p.put("copyFields", "");
        return p;
    }

    private static GroupLookup holds(String... groups) {
        return username -> Arrays.asList(groups);
    }

    @Before
    public void setUp() {
        dao = mock(FormDataDao.class);
        cfg = mock(MmConfigService.class);
        sm = new StatusManager(dao, cfg, mock(CaseEventWriter.class));
        act = row("act-1", "lc_action", "fail_delivery", "record_key", "NT-000001", "reason", "returned by the post");
        notice = row("notice-uuid", "notice_reference", "NT-000001", "status", "dispatched",
                "debt_case", "DC-2020-002214");
        debtCase = row("case-uuid", "case_number", "DC-2020-002214", "tin", "MT-12345678", "debtor", "tp-uuid");
        when(dao.load("actNoticeFailDelivery", "mtcadm_notice_act", "act-1")).thenReturn(act);
        when(dao.find(eq("recNotice"), eq("mtcadm_notice"),
                eq("WHERE e.customProperties.notice_reference = ?1"), any(Object[].class),
                isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(notice));
        when(cfg.entityScopeHasRules("notice", "DEFAULT")).thenReturn(true);
        when(cfg.entityTransitions("notice", "DEFAULT")).thenReturn(set(row("m1", "fromStatus", "dispatched",
                "toStatus", "delivery_failed", "transitionCode", "fail_delivery", "roles", "officer")));
    }

    private void theCaseIs(FormRow... rows) {
        when(dao.find(eq("recDebtCase"), eq("mtcadm_debt_case"), eq(BY_CASE_NUMBER), any(Object[].class),
                isNull(), eq(Boolean.FALSE), eq(0), eq(2))).thenReturn(set(rows));
    }

    private void thePreferenceIs(FormRow... rows) {
        when(dao.find(eq("recContactPref"), eq("mtcadm_contact_pref"), eq(BY_TIN), any(Object[].class),
                isNull(), isNull(), isNull(), isNull())).thenReturn(set(rows));
    }

    private String run(Map<String, String> p) {
        return new TransitionGuard().run(p, dao, cfg, sm, holds("officer"), "anna");
    }

    /** Nothing of the move was written: neither the notice, nor any preference. */
    private void nothingWritten() {
        assertEquals("dispatched", notice.getProperty("status"));
        verify(dao, never()).saveOrUpdate(eq("recNotice"), anyString(), any(FormRowSet.class));
        verify(dao, never()).saveOrUpdate(eq("recContactPref"), anyString(), any(FormRowSet.class));
        verify(dao, never()).find(eq("recContactPref"), anyString(), anyString(), any(Object[].class),
                any(), any(), any(), any());
    }

    // ------------------------------------------------- T1: the chain read

    @Test
    public void mtdmsLineMarksThePreferenceOfTheNoticesCasesTaxpayer() {
        theCaseIs(debtCase);
        FormRow pref = row("pref-1", "tin", "MT-12345678", "postal_address_undeliverable", "false", "email", "x@y.mt");
        thePreferenceIs(pref);
        String result = run(trigger(MTDM_LINE));
        assertEquals("OK: delivery_failed", result);
        ArgumentCaptor<Object[]> byCase = ArgumentCaptor.forClass(Object[].class);
        verify(dao).find(eq("recDebtCase"), eq("mtcadm_debt_case"), eq(BY_CASE_NUMBER), byCase.capture(),
                isNull(), eq(Boolean.FALSE), eq(0), eq(2));
        assertArrayEquals(new Object[]{"DC-2020-002214"}, byCase.getValue());          // hop 1: the notice's case
        ArgumentCaptor<Object[]> byTin = ArgumentCaptor.forClass(Object[].class);
        verify(dao).find(eq("recContactPref"), eq("mtcadm_contact_pref"), eq(BY_TIN), byTin.capture(),
                isNull(), isNull(), isNull(), isNull());
        assertArrayEquals(new Object[]{"MT-12345678"}, byTin.getValue());               // hop 2: the case's tin
        ArgumentCaptor<FormRowSet> saved = ArgumentCaptor.forClass(FormRowSet.class);
        verify(dao).saveOrUpdate(eq("recContactPref"), eq("mtcadm_contact_pref"), saved.capture());
        assertEquals(1, saved.getValue().size());
        FormRow w = saved.getValue().get(0);
        assertEquals("pref-1", w.getId());
        assertEquals("true", w.getProperty("postal_address_undeliverable"));
        assertEquals("x@y.mt", w.getProperty("email"));                                 // nothing else touched
        assertEquals("delivery_failed", notice.getProperty("status"));
        verify(dao, never()).saveOrUpdate(eq("recDebtCase"), anyString(), any(FormRowSet.class));   // the case is read only
    }

    @Test
    public void aChainOfTwoReferencesIsReadHopByHop() {
        theCaseIs(debtCase);
        when(dao.load("recTaxpayer", "mtcadm_taxpayer", "tp-uuid"))
                .thenReturn(row("tp-uuid", "tin", "MT-87654321"));
        thePreferenceIs(row("pref-2", "tin", "MT-87654321"));
        String result = run(trigger("fail_delivery>debtor_contact_preference>tin = this:debt_case.debtor.tin"
                + ">postal_address_undeliverable='true'"));
        assertEquals("OK: delivery_failed", result);
        ArgumentCaptor<Object[]> byTin = ArgumentCaptor.forClass(Object[].class);
        verify(dao).find(eq("recContactPref"), eq("mtcadm_contact_pref"), eq(BY_TIN), byTin.capture(),
                isNull(), isNull(), isNull(), isNull());
        assertArrayEquals(new Object[]{"MT-87654321"}, byTin.getValue());
        verify(dao).saveOrUpdate(eq("recContactPref"), eq("mtcadm_contact_pref"), any(FormRowSet.class));
    }

    @Test
    public void aChainBesideOtherComparisonsIsReadWithThem() {
        List<Object> params = new ArrayList<Object>();
        Map<String, String> chains = new HashMap<String, String>();
        chains.put("debt_case.tin", "MT-12345678");
        String cond = TransitionGuard.condition("tin = this:debt_case.tin and channel = post and returned_on is null",
                "NT-000001", "2026-12-09", params, null, chains);
        assertEquals("WHERE e.customProperties.tin = ?1 AND e.customProperties.channel = ?2 AND "
                + "(e.customProperties.returned_on IS NULL OR e.customProperties.returned_on = '')", cond);
        assertArrayEquals(new Object[]{"MT-12345678", "post"}, params.toArray());
    }

    @Test
    public void aChainNotReadIsNoConditionAsBefore() {
        // a condition given no chain's value, as a guard's term none(...) or some(...) is, cannot be read
        assertNull(TransitionGuard.condition("tin = this:debt_case.tin", "NT-000001", "2026-12-09",
                new ArrayList<Object>(), null, null));
        assertNull(TransitionGuard.condition("tin = this:debt_case.tin", "NT-000001", "2026-12-09",
                new ArrayList<Object>(), new ArrayList<String[]>()));
        // a chain compared otherwise than by = is no chain the guard reads
        Map<String, String> chains = new HashMap<String, String>();
        chains.put("debt_case.tin", "MT-12345678");
        assertNull(TransitionGuard.condition("tin != this:debt_case.tin", "NT-000001", "2026-12-09",
                new ArrayList<Object>(), null, chains));
    }

    @Test
    public void theEngineSurfaceReadsTheChainToo() {
        Map<String, String> p = trigger(MTDM_LINE);
        for (String k : new String[]{"targetField", "targetKeyColumn", "targetForm", "actForm", "actTable",
                "checkRoles", "reasonField", "copyFields"}) p.remove(k);
        p.put("recordId", "notice-uuid");
        notice.setProperty("lc_action", "fail_delivery");
        when(dao.load("notice", "mtcadm_notice", "notice-uuid")).thenReturn(notice);
        theCaseIs(debtCase);
        thePreferenceIs(row("pref-1", "tin", "MT-12345678"));
        String result = new TransitionGuard().run(p, dao, cfg, sm, mock(GroupLookup.class), "system");
        assertEquals("OK: delivery_failed", result);
        verify(dao).saveOrUpdate(eq("recContactPref"), eq("mtcadm_contact_pref"), any(FormRowSet.class));
    }

    @Test
    public void theOtherLinesOfTheMoveAreReadAsBefore() {
        theCaseIs(debtCase);
        thePreferenceIs(row("pref-1", "tin", "MT-12345678"));
        String plain = "fail_delivery>notification>notice = this and channel = post and returned_on is null"
                + ">returned='true',returned_on=today,delivery_status='returned'";
        String asBefore = "WHERE e.customProperties.notice = ?1 AND e.customProperties.channel = ?2 AND "
                + "(e.customProperties.returned_on IS NULL OR e.customProperties.returned_on = '')";
        when(dao.find(eq("recNotification"), eq("mtcadm_notification"), eq(asBefore), any(Object[].class),
                isNull(), isNull(), isNull(), isNull())).thenReturn(set(row("nf-1", "notice", "NT-000001")));
        String result = run(trigger(plain + "\n" + MTDM_LINE));
        assertEquals("OK: delivery_failed", result);
        ArgumentCaptor<Object[]> params = ArgumentCaptor.forClass(Object[].class);
        verify(dao).find(eq("recNotification"), eq("mtcadm_notification"), eq(asBefore), params.capture(),
                isNull(), isNull(), isNull(), isNull());
        assertArrayEquals(new Object[]{"NT-000001", "post"}, params.getValue());
        verify(dao).saveOrUpdate(eq("recNotification"), eq("mtcadm_notification"), any(FormRowSet.class));
        verify(dao).saveOrUpdate(eq("recContactPref"), eq("mtcadm_contact_pref"), any(FormRowSet.class));
    }

    // ------------------------------------------------- T2: a broken hop refused

    @Test
    public void aCaseThatIsNotThereRefusesTheMoveByName() {
        theCaseIs();                                                    // no debt case DC-2020-002214
        String result = run(trigger(MTDM_LINE));
        assertTrue(result, result.startsWith("REJECTED: "));
        assertTrue(result, result.contains("hop 1"));
        assertTrue(result, result.contains("no debt_case record 'DC-2020-002214'"));
        assertTrue(result, result.contains("debtor_contact_preference"));
        nothingWritten();
        assertEquals(result, act.getProperty(TransitionGuard.RESULT_FIELD));     // said on the act
    }

    @Test
    public void twoCasesOfOneNumberRefuseTheMove() {
        theCaseIs(debtCase, row("case-2", "case_number", "DC-2020-002214", "tin", "MT-0"));
        String result = run(trigger(MTDM_LINE));
        assertTrue(result, result.startsWith("REJECTED: "));
        assertTrue(result, result.contains("more than one debt_case record 'DC-2020-002214'"));
        nothingWritten();
    }

    @Test
    public void aNoticeNamingNoCaseRefusesTheMove() {
        notice.setProperty("debt_case", "");
        String result = run(trigger(MTDM_LINE));
        assertTrue(result, result.startsWith("REJECTED: "));
        assertTrue(result, result.contains("hop 1"));
        assertTrue(result, result.contains("debt_case is empty"));
        nothingWritten();
        verify(dao, never()).find(eq("recDebtCase"), anyString(), anyString(), any(Object[].class),
                any(), any(), any(), any());
    }

    @Test
    public void aCaseWithNoTinRefusesTheMove() {
        debtCase.setProperty("tin", "");
        theCaseIs(debtCase);
        String result = run(trigger(MTDM_LINE));
        assertTrue(result, result.startsWith("REJECTED: "));
        assertTrue(result, result.contains("hop 2"));
        assertTrue(result, result.contains("tin"));
        nothingWritten();
    }

    @Test
    public void aSecondHopThatFindsNoRecordRefusesTheMove() {
        theCaseIs(debtCase);
        when(dao.load("recTaxpayer", "mtcadm_taxpayer", "tp-uuid")).thenReturn(null);
        String result = run(trigger("fail_delivery>debtor_contact_preference>tin = this:debt_case.debtor.tin"
                + ">postal_address_undeliverable='true'"));
        assertTrue(result, result.startsWith("REJECTED: "));
        assertTrue(result, result.contains("hop 2"));
        assertTrue(result, result.contains("no taxpayer record 'tp-uuid'"));
        nothingWritten();
    }

    @Test
    public void aReferenceTheGuardIsNotToldOfRefusesTheMove() {
        Map<String, String> p = trigger(MTDM_LINE);
        p.remove("references");
        String result = run(p);
        assertTrue(result, result.startsWith("REJECTED: "));
        assertTrue(result, result.contains("notice.debt_case"));
        assertTrue(result, result.contains("(references)"));
        nothingWritten();
    }

    @Test
    public void aRecordTheGuardIsNotToldWhereToFindRefusesTheMove() {
        Map<String, String> p = trigger(MTDM_LINE);
        p.put("records", "debtor_contact_preference>recContactPref>mtcadm_contact_pref");
        String result = run(p);
        assertTrue(result, result.startsWith("REJECTED: "));
        assertTrue(result, result.contains("'debt_case'"));
        assertTrue(result, result.contains("(records)"));
        nothingWritten();
    }

    @Test
    public void aHopThatCannotBeReadRefusesTheMove() {
        when(dao.find(eq("recDebtCase"), anyString(), anyString(), any(Object[].class), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("no such table"));
        String result = run(trigger(MTDM_LINE));
        assertTrue(result, result.startsWith("REJECTED: "));
        assertTrue(result, result.contains("could not be read"));
        nothingWritten();
    }

    @Test
    public void aMoveRefusedByItsGuardReadsNoChain() {
        Map<String, String> p = trigger(MTDM_LINE);
        p.put("transitions", "fail_delivery>delivery_failed>>channel eq email>");
        notice.setProperty("channel", "post");
        String result = run(p);
        assertTrue(result, result.startsWith("REJECTED: guard failed"));
        verify(dao, never()).find(eq("recDebtCase"), anyString(), anyString(), any(Object[].class),
                any(), any(), any(), any());
        nothingWritten();
    }

    @Test
    public void anotherMovesChainIsNotRead() {
        Map<String, String> p = trigger(MTDM_LINE.replace("fail_delivery>", "deliver>"));
        theCaseIs();                                                    // would refuse, were it read
        String result = run(p);
        assertEquals("OK: delivery_failed", result);
        verify(dao, never()).find(eq("recDebtCase"), anyString(), anyString(), any(Object[].class),
                any(), any(), any(), any());
    }
}

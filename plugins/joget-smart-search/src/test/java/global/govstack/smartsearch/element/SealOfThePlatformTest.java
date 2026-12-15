package global.govstack.smartsearch.element;

import global.govstack.smartsearch.record.RecordSearchSettings;
import org.h2.jdbcx.JdbcDataSource;
import org.joget.commons.util.NonceGenerator;
import org.joget.commons.util.SecurityUtil;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The service's own seal, the platform's ({@code RecordSearchWebService.PLATFORM}), run here with the
 * platform's own {@code SecurityUtil} (8.3.1). Outside a running platform that class has no nonce
 * generator and no data encryption, which is how it stands on a platform that has neither: it
 * verifies every nonce and gives a text back as it came. There the service must open nothing a
 * request sends - a statement least of all.
 */
public class SealOfThePlatformTest {

    private static DataSource db;

    @BeforeClass
    public static void register() throws Exception {
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL("jdbc:h2:mem:platform_seal;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        db = h2;
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE app_fd_rperson (id VARCHAR(40) PRIMARY KEY, c_number VARCHAR(20), c_name VARCHAR(100))");
            s.execute("INSERT INTO app_fd_rperson VALUES ('p1', '300000001', 'Elena Rusu')");
            s.execute("CREATE TABLE dir_user_secret (c_user VARCHAR(40), c_password VARCHAR(100))");
            s.execute("INSERT INTO dir_user_secret VALUES ('admin', 'the-admin-password-hash')");
        }
    }

    @Before
    @After
    public void noGenerator() {
        new SecurityUtil().setNonceGenerator(null);
    }

    /** Settings a page makes up: the table or the statement of its own choosing. */
    private static String settings(String table, String statement, String exact, String shown) {
        Map<String, Object> p = new HashMap<>();
        p.put("recordTable", table);
        p.put("recordQuery", statement);
        p.put("exactColumn", exact);
        Map<String, String> a = new LinkedHashMap<>();
        a.put("column", exact);
        a.put("label", "A");
        Map<String, String> b = new LinkedHashMap<>();
        b.put("column", shown);
        b.put("label", "B");
        p.put("resultColumns", new Object[]{a, b});
        RecordSearchSettings s = RecordSearchSettings.from(p::get);
        assertTrue(s.problems().toString(), s.problems().isEmpty());
        return s.toText();
    }

    static final String A_STATEMENT = "SELECT c_user AS c_number, c_password AS c_name FROM dir_user_secret";

    @Test
    public void whereThePlatformHasNoNonceGeneratorNothingARequestSendsIsOpened() {
        // the platform's own class, as it stands with no nonce generator: every nonce is verified,
        // and a text that was never encrypted comes back from decrypt as it is
        assertNull(SecurityUtil.getNonceGenerator());
        String forged = settings(null, A_STATEMENT, "c_number", "c_name");
        assertTrue(SecurityUtil.verifyNonce("anything", new String[]{RecordSearchWebService.NONCE_NAME, forged}));
        assertEquals(forged, SecurityUtil.decrypt(forged));
        // so the service opens nothing there: a page's own statement, and a page's own table
        for (String text : new String[]{forged, settings("dir_user_secret", null, "c_user", "c_password")}) {
            assertNull(RecordSearchWebService.PLATFORM.open(text, "anything"));
            RecordSearchWebService.Answer a = RecordSearchWebService.answer(text, "anything", "admin",
                    RecordSearchWebService.PLATFORM, () -> db);
            assertEquals(a.body, 403, a.status);
            assertFalse(a.body, a.body.contains("the-admin-password-hash"));
            assertFalse(a.body, a.body.contains("\"rows\""));
        }
    }

    @Test
    public void whereThePlatformIssuesNoncesWhatItSealedIsOpenedAndNothingElse() {
        String sealedByTheServer = settings("app_fd_rperson", null, "c_number", "c_name");
        List<String> verified = new ArrayList<>();
        new SecurityUtil().setNonceGenerator(new NonceGenerator() {
            @Override
            public String generateNonce(String[] attributes, int hours) {
                return "N1";
            }

            @Override
            public boolean verifyNonce(String nonce, String[] attributes) {
                verified.add(nonce + " " + attributes[0]);
                return "N1".equals(nonce) && Arrays.equals(attributes,
                        new String[]{RecordSearchWebService.NONCE_NAME, sealedByTheServer});
            }

            @Override
            public void clearNonces(int hours) {
            }
        });
        RecordSearchWebService.Answer a = RecordSearchWebService.answer(sealedByTheServer, "N1", "300000001",
                RecordSearchWebService.PLATFORM, () -> db);
        assertEquals(a.body, 200, a.status);
        assertTrue(a.body, a.body.contains("\"value\":\"300000001\""));
        // the same nonce over a text of the page's own is not the server's seal
        String forged = settings(null, A_STATEMENT, "c_number", "c_name");
        RecordSearchWebService.Answer b = RecordSearchWebService.answer(forged, "N1", "admin",
                RecordSearchWebService.PLATFORM, () -> {
                    throw new AssertionError("the database was asked");
                });
        assertEquals(403, b.status);
        assertEquals(Arrays.asList("N1 RecordSearch", "N1 RecordSearch"), verified);
    }
}

package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.xml.Cp1252CharRefs;

import cbit.sql.Table;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;

/**
 * VCML saved to Oracle keeps characters that Windows-1252 lacks.
 *
 * <p>The shared Oracle database is {@code WE8MSWIN1252}: a VARCHAR2 or CLOB column holds only Windows-1252
 * characters, and Oracle replaces any other character on write. This test saves a BioModel whose annotation holds
 * such characters (superscripts, a Greek mu, CJK, an emoji) through the real save path
 * ({@link DatabaseServerImpl#saveBioModelAs}) and loads it back through the real load path
 * ({@link DatabaseServerImpl#getBioModelXML}).
 *
 * <p>The Oracle Free test image is AL32UTF8 and keeps every character, so a round trip alone proves nothing (and
 * the gvenzl image cannot be created with another character set). The test therefore checks what was sent to the
 * columns: every character stored in the cached VCML and in the VCMetaData must be a Windows-1252 character, and
 * the VCML must still parse to the original text after the substitution WE8MSWIN1252 would make on the way in.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image.
 */
@Tag("Oracle_IT")
public class VcmlCp1252SaveSqlTest {

	private static final String IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String PASSWORD = "vcelltest";

	/** Superscript minus and six (best-fit to '6'), Greek mu (best-fit to the micro sign), CJK, an emoji. */
	static final String OUTSIDE_CP1252 = "10\u207B\u2076 to 10\u207B\u00B3 \u03BCm\u00B2/s; \u4E2D\u6587 \uD83D\uDE00";
	/** Only Windows-1252: micro sign, superscript two, e-acute, en-dash, trade mark. */
	static final String INSIDE_CP1252 = "5 \u00B5m\u00B2/s \u00E9 \u2013 \u2122";

	private static GenericContainer<?> oracle;
	private static String url;
	private static DatabaseServerImpl dbServer;
	private static final User user = new User(PropertyLoader.TESTACCOUNT_USERID, new KeyValue("3"));
	private static String savedSoftwareVersion;

	@BeforeAll
	public static void startOracle() throws Exception {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker for the Oracle container");
		// a save records the software version of the server
		savedSoftwareVersion = System.getProperty(PropertyLoader.vcellSoftwareVersion);
		System.setProperty(PropertyLoader.vcellSoftwareVersion, "Rel_Version_8.3.0_build_1");
		oracle = new GenericContainer<>(IMAGE)
				.withExposedPorts(1521)
				.withEnv("ORACLE_PASSWORD", PASSWORD)
				.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1)
						.withStartupTimeout(Duration.ofMinutes(10)));
		oracle.start();
		url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD); Statement s = con.createStatement()) {
			StringWriter script = new StringWriter();
			SQLCreateAllTables.writeScript(DatabaseSyntax.ORACLE, true, script);
			for (String ddl : script.toString().split(";\\s*\\n")) {
				if (!ddl.isBlank()) s.execute(ddl.strip());
			}
			// the bootstrap rows took keys 0..8 by hand; start the sequence past them
			s.execute("DROP SEQUENCE " + Table.SEQ);
			s.execute("CREATE SEQUENCE " + Table.SEQ + " START WITH 1000");
		}
		dbServer = new DatabaseServerImpl(new Connections(), new OracleKeyFactory());
	}

	@AfterAll
	public static void stopOracle() {
		if (oracle != null) oracle.stop();
		if (savedSoftwareVersion == null) {
			System.clearProperty(PropertyLoader.vcellSoftwareVersion);
		} else {
			System.setProperty(PropertyLoader.vcellSoftwareVersion, savedSoftwareVersion);
		}
	}

	@Test
	public void charactersOutsideCp1252SurviveSaveAndLoad() throws Exception {
		String text = OUTSIDE_CP1252;
		KeyValue key = save("charrefs", text);

		String storedVcml = readClob("SELECT bmxml FROM vc_biomodelxml WHERE biomodelRef = ?", key);
		assertCp1252Only(storedVcml, "cached VCML (vc_biomodelxml)");
		assertTrue(storedVcml.contains("10&#8315;&#8310; to 10&#8315;\u00B3 &#956;m\u00B2/s; &#20013;&#25991; &#x1f600;"),
				"characters outside Windows-1252 are stored as decimal character references (JDOM already writes an emoji as a hex reference)");
		String storedMetaData = readMetaData(key);
		assertCp1252Only(storedMetaData, "VCMetaData (vc_metadata)");

		// what a WE8MSWIN1252 column would have kept: the same, as the stored text is all Windows-1252
		assertEquals(text, freeText(XmlHelper.XMLToBioModel(new XMLSource(asWe8mswin1252(storedVcml)))));
		// and the real load path decodes the references
		assertEquals(text, freeText(XmlHelper.XMLToBioModel(new XMLSource(dbServer.getBioModelXML(user, key).toString()))));
	}

	/** ASCII and Windows-1252 text is stored exactly as the server generated it, character for character. */
	@Test
	public void cp1252TextIsStoredUnchanged() throws Exception {
		String saved = saveXml("cp1252", INSIDE_CP1252);
		KeyValue key = XmlHelper.XMLToBioModel(new XMLSource(saved)).getVersion().getVersionKey();
		String storedVcml = readClob("SELECT bmxml FROM vc_biomodelxml WHERE biomodelRef = ?", key);
		assertEquals(saved, storedVcml);
		assertSame(saved, Cp1252CharRefs.escape(saved));
		assertEquals(INSIDE_CP1252, freeText(XmlHelper.XMLToBioModel(new XMLSource(dbServer.getBioModelXML(user, key).toString()))));
	}

	private static KeyValue save(String name, String annotation) throws Exception {
		return XmlHelper.XMLToBioModel(new XMLSource(saveXml(name, annotation))).getVersion().getVersionKey();
	}

	private static String saveXml(String name, String annotation) throws Exception {
		BioModel bioModel = new BioModel(null);
		bioModel.getModel().addFeature("cyt");
		bioModel.getVCMetaData().setFreeTextAnnotation(bioModel, annotation);
		String vcml = XmlHelper.bioModelToXML(bioModel);
		return dbServer.saveBioModelAs(user, new BigString(vcml), "cp1252 test " + name, null).toString();
	}

	private static String freeText(BioModel bioModel) {
		return bioModel.getVCMetaData().getFreeTextAnnotation(bioModel);
	}

	private static void assertCp1252Only(String stored, String what) {
		CharsetEncoder cp1252 = Charset.forName("windows-1252").newEncoder();
		for (int i = 0; i < stored.length(); i++) {
			char c = stored.charAt(i);
			assertTrue(cp1252.canEncode(c), what + " holds U+" + String.format("%04X", (int) c)
					+ " at " + i + ", which a WE8MSWIN1252 column replaces: ..."
					+ stored.substring(Math.max(0, i - 30), Math.min(stored.length(), i + 30)) + "...");
		}
	}

	/** The substitution a WE8MSWIN1252 column makes: every character outside Windows-1252 becomes an inverted '?'. */
	static String asWe8mswin1252(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		s.codePoints().forEach(cp -> sb.append(cp <= 0xFFFF && Cp1252CharRefs.isCp1252((char) cp) ? (char) cp : '\u00BF'));
		return sb.toString();
	}

	private static String readMetaData(KeyValue bioModelKey) throws Exception {
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD);
			 PreparedStatement ps = con.prepareStatement(
					 "SELECT vcMetaDataSmall, vcMetaDataLarge FROM vc_metadata WHERE bioModelRef = ?")) {
			ps.setBigDecimal(1, new java.math.BigDecimal(bioModelKey.toString()));
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next(), "a VCMetaData row");
				String small = rs.getString(1);
				return small != null ? small : clobToString(rs.getClob(2));
			}
		}
	}

	private static String readClob(String sql, KeyValue key) throws Exception {
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD);
			 PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, new java.math.BigDecimal(key.toString()));
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next(), "a row for " + key);
				return clobToString(rs.getClob(1));
			}
		}
	}

	private static String clobToString(Clob clob) throws Exception {
		StringBuilder sb = new StringBuilder();
		try (Reader r = clob.getCharacterStream()) {
			char[] buf = new char[8192];
			int n;
			while ((n = r.read(buf)) != -1) sb.append(buf, 0, n);
		}
		return sb.toString();
	}

	/** A new connection per request, as the pooled factory would hand out. */
	static class Connections implements ConnectionFactory {
		private final KeyFactory keyFactory = new OracleKeyFactory();
		@Override public Connection getConnection(Object lock) throws SQLException {
			Connection con = DriverManager.getConnection(url, "system", PASSWORD);
			con.setAutoCommit(false);
			return con;
		}
		@Override public void release(Connection con, Object lock) throws SQLException { con.close(); }
		@Override public void failed(Connection con, Object lock) throws SQLException { con.close(); }
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { return keyFactory; }
		@Override public DatabaseSyntax getDatabaseSyntax() { return DatabaseSyntax.ORACLE; }
	}
}

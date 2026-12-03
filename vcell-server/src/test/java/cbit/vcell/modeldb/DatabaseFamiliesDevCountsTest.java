package cbit.vcell.modeldb;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The read-only dev-database counts of docs/api-v2-database-families-design.md §7 step 1:
 * <ol>
 *   <li><b>hidden group members</b>: {@code vc_group} rows hidden from the owner, and the BioModel, MathModel, geometry
 *   and image versions whose {@code privacy} points at such a group (P4-3: a {@code PUT …/access} must preserve them);</li>
 *   <li><b>shared with the support account</b>: versions whose group contains the support account, as a normal or a
 *   hidden member (§1.1: in v2 the {@code vcellSupport} claim grants no read of them);</li>
 *   <li><b>cached VCML older than a sharing change</b> (§1.2, §2.6 step 5), BioModels and MathModels:
 *     <ul>
 *       <li>(a) always: versions shared with a group created after their cached row was written (the group id and the
 *       cache row id come from the same key sequence), a lower bound;</li>
 *       <li>(b) only with {@code VCELL_DEVDB_XMLCHECK=1}: the access and flag in each cached row's own
 *       {@code <Version>} compared with the version row. The database searches every cached CLOB for the version's
 *       key and returns 1,300 characters around it; nothing else of the CLOB leaves the database;</li>
 *     </ul></li>
 *   <li><b>the curators' backlog</b> under the tightened publish (§2.7): BioModel and MathModel versions listed in
 *   not-yet-published publications (a publication with a linked version that is not published), by curation state
 *   and whether they are public. Only "archived and public" ones could be published after step 4b.</li>
 * </ol>
 * <b>Gated, never in CI</b>, exactly as {@link DevDatabaseCountsTest}: {@link #countOnTheDevDatabase} runs only with
 * {@code VCELL_DEVDB_COUNTS=1} (or {@code -Dvcell.devdb.counts=true}), tagged {@code live-database}, which no CI group
 * selects. Same settings ({@code VCELL_DEVDB_URL}, {@code _USER}, {@code _PASSWORD}, optional {@code _SCHEMA}), plus
 * optional {@code VCELL_DEVDB_SUPPORT_USER} (default {@code VCellSupport}) and {@code VCELL_DEVDB_XMLCHECK=1}. Same
 * account rule: {@code vcell_dev}, one connection attempt; {@code vcell} and {@code vcell_service} are refused before
 * connecting. Read-only connection and transaction ({@code SET TRANSACTION READ ONLY} on Oracle), {@code SELECT}s
 * only, rolled back. For example:
 * <pre>
 *   VCELL_DEVDB_COUNTS=1 VCELL_DEVDB_URL=... VCELL_DEVDB_USER=vcell_dev VCELL_DEVDB_PASSWORD='...' \
 *   mvn test -pl vcell-server -am -Dtest=DatabaseFamiliesDevCountsTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * The counts are printed; nothing is asserted about them.
 */
public class DatabaseFamiliesDevCountsTest {

	/** Version tables of the four top-level document types that can be shared (DbDriver.permissionInit). */
	static final String[] SHAREABLE = {"vc_biomodel", "vc_mathmodel", "vc_geometry", "vc_image"};
	/** (version table, cached VCML table, its reference column, its CLOB column). */
	static final String[][] CACHED = {
			{"vc_biomodel", "vc_biomodelxml", "biomodelRef", "bmxml"},
			{"vc_mathmodel", "vc_mathmodelxml", "mathmodelRef", "mmxml"}};
	/** Characters of the cached VCML returned before the version key, and in all (Oracle's SQL limit is 4,000 bytes). */
	static final int BEFORE = 600, WINDOW = 1300;
	static final int ARCHIVED = 1, PUBLISHED = 3;   // VersionFlag

	/** The access ({@code GroupAccess Type}, the privacy value) and flag of a cached VCML's own version. */
	record CachedVersion(BigDecimal privacy, int flag) {}

	private static final Pattern FLAG = Pattern.compile("\\sArchived=\"(\\d+)\"");
	private static final Pattern ACCESS = Pattern.compile("<GroupAccess\\s[^>]*?Type=\"(\\d+)\"");

	/**
	 * Reads the {@code <Version>} element whose {@code KeyValue} is the document's key out of a window of its cached
	 * VCML: the flag from the start tag, the access from its {@code GroupAccess} child. Null when the window does not
	 * hold that element whole.
	 */
	static CachedVersion cachedVersionOf(String window, String key) {
		if (window == null) return null;
		int at = window.indexOf("KeyValue=\"" + key + "\"");
		if (at < 0) return null;
		int start = window.lastIndexOf("<Version", at);
		if (start < 0 || window.substring(start, at).indexOf('>') >= 0) return null;   // the key is not this tag's
		int tagEnd = window.indexOf('>', at);
		if (tagEnd < 0) return null;
		Matcher flag = FLAG.matcher(window.substring(start, tagEnd));
		int close = window.indexOf("</Version>", tagEnd);
		if (!flag.find() || close < 0) return null;
		Matcher access = ACCESS.matcher(window.substring(tagEnd, close));
		if (!access.find()) return null;
		return new CachedVersion(new BigDecimal(access.group(1)), Integer.parseInt(flag.group(1)));
	}

	@Test
	@Tag("Fast")
	public void refusesTheOwnerAndServiceAccounts() {
		assertThrows(IllegalArgumentException.class, () -> DevDatabaseCountsTest.account("vcell"));
		assertThrows(IllegalArgumentException.class, () -> DevDatabaseCountsTest.account("Vcell_Service"));
		assertEquals("vcell_dev", DevDatabaseCountsTest.account("vcell_dev"));
	}

	@Test
	@Tag("Fast")
	public void readsTheDocumentsOwnVersionFromACachedVcmlWindow() {
		String simulation = "<Version Name=\"sim\" KeyValue=\"900\" BranchId=\"1\" Archived=\"0\" FromVersionable=\"false\">"
				+ "<Owner Name=\"o\" Identifier=\"3\" /><GroupAccess Type=\"1\" /></Version>";
		String document = "<Version Name=\"a &gt; b\" KeyValue=\"1234\" BranchPointRef=\"1200\" BranchId=\"1100\" Archived=\"1\""
				+ " Date=\"01-Dec-2026 01:02:03\" FromVersionable=\"false\">\n  <Owner Name=\"owner\" Identifier=\"3\" />\n"
				+ "  <GroupAccess Type=\"5550\" Hash=\"-77\">\n    <User Name=\"m\" KeyValue=\"5\" Hidden=\"false\" />\n"
				+ "  </GroupAccess>\n</Version>";
		assertEquals(new CachedVersion(new BigDecimal(5550), 1), cachedVersionOf(simulation + document, "1234"));
		assertEquals(new CachedVersion(BigDecimal.ONE, 0), cachedVersionOf(simulation + document, "900"));
		assertNull(cachedVersionOf(simulation + document, "123"), "a key prefix is not the key");
		assertNull(cachedVersionOf("<SimulationRef KeyValue=\"1234\" />" + simulation, "1234"), "a reference is not a version");
		assertNull(cachedVersionOf(document.substring(0, document.indexOf("<GroupAccess")), "1234"), "cut before the access");
		assertNull(cachedVersionOf(null, "1234"));
	}

	@Test
	@Tag("live-database")
	public void countOnTheDevDatabase() throws Exception {
		Assumptions.assumeTrue("1".equals(System.getenv("VCELL_DEVDB_COUNTS")) || Boolean.getBoolean("vcell.devdb.counts"),
				"dev-database counts skipped: set VCELL_DEVDB_COUNTS=1 (read-only, vcell_dev)");
		String url = DevDatabaseCountsTest.setting("url");
		String user = DevDatabaseCountsTest.account(DevDatabaseCountsTest.setting("user"));
		String password = DevDatabaseCountsTest.setting("password");
		assertTrue(url != null && password != null, "set VCELL_DEVDB_URL and VCELL_DEVDB_PASSWORD");
		String schema = DevDatabaseCountsTest.setting("schema") == null ? "VCELL" : DevDatabaseCountsTest.setting("schema");
		assertTrue(schema.matches("[A-Za-z_][A-Za-z0-9_$]*"), "schema must be a plain identifier");
		String supportUser = DevDatabaseCountsTest.setting("supportUser") == null ? "VCellSupport" : DevDatabaseCountsTest.setting("supportUser");
		boolean xmlCheck = "1".equals(DevDatabaseCountsTest.setting("xmlcheck")) || "true".equals(DevDatabaseCountsTest.setting("xmlcheck"));
		UnaryOperator<String> t = table -> schema + "." + table;

		DriverManager.setLoginTimeout(30);
		try (Connection c = DriverManager.getConnection(url, user, password)) {  // one attempt, no retry
			c.setAutoCommit(false);
			c.setReadOnly(true);
			boolean oracle = c.getMetaData().getDatabaseProductName().toLowerCase().contains("oracle");
			if (oracle) {
				try (Statement s = c.createStatement()) { s.execute("SET TRANSACTION READ ONLY"); }
			}
			try {
				hiddenMembers(c, t);
				sharedWithSupport(c, t, supportUser);
				cacheOlderThanANewGroup(c, t);
				if (xmlCheck) {
					cacheAccessDiffers(c, t, oracle);
				} else {
					System.out.println("count 3b skipped: set VCELL_DEVDB_XMLCHECK=1 to compare every cached VCML's access");
				}
				curatorsBacklog(c, t);
			} finally {
				c.rollback();
			}
		}
	}

	private static long[] longs(Connection c, String sql, Object... binds) throws Exception {
		try (PreparedStatement ps = c.prepareStatement(sql)) {
			for (int i = 0; i < binds.length; i++) ps.setObject(i + 1, binds[i]);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				long[] values = new long[rs.getMetaData().getColumnCount()];
				for (int i = 0; i < values.length; i++) values[i] = rs.getLong(i + 1);
				return values;
			}
		}
	}

	private static void hiddenMembers(Connection c, UnaryOperator<String> t) throws Exception {
		long[] g = longs(c, "SELECT COUNT(*), COUNT(DISTINCT groupid), COUNT(DISTINCT userRef) FROM " + t.apply("vc_group")
				+ " WHERE isHiddenFromOwner = 1");
		System.out.println("count 1: vc_group rows hidden from the owner: " + g[0] + " (groups " + g[1] + ", users " + g[2] + ")");
		for (String table : SHAREABLE) {
			long[] v = longs(c, "SELECT COUNT(*), COUNT(DISTINCT ownerRef) FROM " + t.apply(table) + " WHERE privacy IN"
					+ " (SELECT groupid FROM " + t.apply("vc_group") + " WHERE isHiddenFromOwner = 1)");
			System.out.println("count 1: " + table + " versions shared with a group that has a hidden member: " + v[0]
					+ " (owners " + v[1] + ")");
		}
	}

	private static void sharedWithSupport(Connection c, UnaryOperator<String> t, String supportUser) throws Exception {
		Long supportKey = null;
		try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + t.apply("vc_userinfo") + " WHERE userid = ?")) {
			ps.setString(1, supportUser);
			try (ResultSet rs = ps.executeQuery()) { if (rs.next()) supportKey = rs.getLong(1); }
		}
		if (supportKey == null) {
			System.out.println("count 2 skipped: no user '" + supportUser + "' (set VCELL_DEVDB_SUPPORT_USER)");
			return;
		}
		for (String table : SHAREABLE) {
			String in = " privacy IN (SELECT groupid FROM " + t.apply("vc_group") + " WHERE userRef = ? AND isHiddenFromOwner = ";
			long[] v = longs(c, "SELECT COUNT(*), COUNT(DISTINCT ownerRef),"
					+ " SUM(CASE WHEN" + in + "0) THEN 1 ELSE 0 END), SUM(CASE WHEN" + in + "1) THEN 1 ELSE 0 END),"
					+ " SUM(CASE WHEN versionFlag = " + PUBLISHED + " THEN 1 ELSE 0 END)"
					+ " FROM " + t.apply(table) + " WHERE privacy IN (SELECT groupid FROM " + t.apply("vc_group") + " WHERE userRef = ?)",
					supportKey, supportKey, supportKey);
			System.out.println("count 2: " + table + " versions shared with " + supportUser + ": " + v[0] + " (owners " + v[1]
					+ "; as a normal member " + v[2] + ", as a hidden member " + v[3] + "; published " + v[4] + ")");
		}
	}

	private static void cacheOlderThanANewGroup(Connection c, UnaryOperator<String> t) throws Exception {
		for (String[] x : CACHED) {
			long[] v = longs(c, "SELECT COUNT(*), SUM(CASE WHEN v.privacy > 1 THEN 1 ELSE 0 END),"
					+ " SUM(CASE WHEN v.privacy > 1 AND v.privacy > x.id THEN 1 ELSE 0 END)"
					+ " FROM " + t.apply(x[1]) + " x JOIN " + t.apply(x[0]) + " v ON v.id = x." + x[2]);
			System.out.println("count 3a: " + x[1] + " rows " + v[0] + "; version shared with a group: " + v[1]
					+ "; of those, the group was created after the cached row (stale for certain): " + v[2]);
		}
	}

	private static void cacheAccessDiffers(Connection c, UnaryOperator<String> t, boolean oracle) throws Exception {
		for (String[] x : CACHED) {
			String pattern = "'KeyValue=\"' || " + (oracle ? "TO_CHAR(x." + x[2] + ")" : "x." + x[2]) + " || '\"'";
			String pos = oracle ? "DBMS_LOB.INSTR(x." + x[3] + ", " + pattern + ")" : "strpos(x." + x[3] + ", " + pattern + ")";
			String window = oracle
					? "DBMS_LOB.SUBSTR(s.xml, " + WINDOW + ", GREATEST(s.pos - " + BEFORE + ", 1))"
					: "substr(s.xml, GREATEST(s.pos - " + BEFORE + ", 1), " + WINDOW + ")";
			String sql = "SELECT v.id, v.privacy, v.versionFlag, CASE WHEN s.pos > 0 THEN " + window + " END"
					+ " FROM (SELECT x." + x[2] + " AS ref, x." + x[3] + " AS xml, " + pos + " AS pos FROM " + t.apply(x[1]) + " x) s"
					+ " JOIN " + t.apply(x[0]) + " v ON v.id = s.ref";
			long rows = 0, undetermined = 0, accessDiffers = 0, flagDiffers = 0;
			Map<String, Long> byChange = new TreeMap<>();
			try (Statement s = c.createStatement()) {
				s.setFetchSize(500);
				try (ResultSet rs = s.executeQuery(sql)) {
					while (rs.next()) {
						rows++;
						CachedVersion cached = cachedVersionOf(rs.getString(4), rs.getBigDecimal(1).toPlainString());
						if (cached == null) { undetermined++; continue; }
						BigDecimal privacy = rs.getBigDecimal(2);
						if (cached.privacy().compareTo(privacy) != 0) {
							accessDiffers++;
							byChange.merge(kind(cached.privacy()) + " -> " + kind(privacy), 1L, Long::sum);
						}
						if (cached.flag() != rs.getInt(3)) flagDiffers++;
					}
				}
			}
			System.out.println("count 3b: " + x[1] + " rows " + rows + "; cached access differs from the row: " + accessDiffers
					+ " " + byChange + "; cached flag differs: " + flagDiffers + "; own <Version> not found: " + undetermined);
		}
	}

	private static String kind(BigDecimal privacy) {
		return privacy.signum() == 0 ? "public" : BigDecimal.ONE.compareTo(privacy) == 0 ? "private" : "shared";
	}

	private static void curatorsBacklog(Connection c, UnaryOperator<String> t) throws Exception {
		long publications = longs(c, "SELECT COUNT(*) FROM " + t.apply("vc_publication"))[0];
		// one row per (publication, linked version): its type, key, flag and privacy
		String sql = "SELECT l.pubRef, 'biomodel', b.id, b.versionFlag, b.privacy FROM " + t.apply("vc_publicationmodellink") + " l"
				+ " JOIN " + t.apply("vc_biomodel") + " b ON b.id = l.biomodelRef"
				+ " UNION ALL SELECT l.pubRef, 'mathmodel', m.id, m.versionFlag, m.privacy FROM " + t.apply("vc_publicationmodellink") + " l"
				+ " JOIN " + t.apply("vc_mathmodel") + " m ON m.id = l.mathmodelRef";
		Map<Long, Boolean> pubFullyPublished = new HashMap<>();
		Map<Long, Set<String>> versionsByPub = new HashMap<>();
		Map<String, String> stateOfVersion = new HashMap<>();
		try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			while (rs.next()) {
				long pub = rs.getLong(1);
				String version = rs.getString(2) + " " + rs.getLong(3);
				int flag = rs.getInt(4);
				boolean isPublic = rs.getBigDecimal(5).signum() == 0;
				pubFullyPublished.merge(pub, flag == PUBLISHED, Boolean::logicalAnd);
				versionsByPub.computeIfAbsent(pub, k -> new HashSet<>()).add(version);
				String state = flag == PUBLISHED ? "published" : flag == ARCHIVED ? "archived" : "current";
				stateOfVersion.put(version, rs.getString(2) + " " + state + (isPublic ? " public" : " not public"));
			}
		}
		Set<String> backlog = new HashSet<>();
		long notYetPublished = 0;
		for (Map.Entry<Long, Boolean> e : pubFullyPublished.entrySet()) {
			if (e.getValue()) continue;
			notYetPublished++;
			for (String version : versionsByPub.get(e.getKey())) {
				if (!stateOfVersion.get(version).contains("published")) backlog.add(version);
			}
		}
		Map<String, Long> byState = new TreeMap<>();
		for (String version : backlog) byState.merge(stateOfVersion.get(version), 1L, Long::sum);
		System.out.println("count 4: publications " + publications + "; with a linked version: " + pubFullyPublished.size()
				+ "; not yet published (a linked version is not published): " + notYetPublished
				+ "; their unpublished versions: " + backlog.size() + " " + byState
				+ " (only 'archived public' could be published after step 4b)");
	}
}

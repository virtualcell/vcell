package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;
import org.vcell.util.Coordinate;
import org.vcell.util.TokenMangler;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.image.VCPixelClass;
import cbit.sql.Field;
import cbit.sql.InsertHashtable;
import cbit.sql.Table;
import cbit.vcell.data.DataSymbol.DataSymbolType;
import cbit.vcell.data.FieldDataSymbol;
import cbit.vcell.geometry.AnalyticSubVolume;
import cbit.vcell.geometry.Geometry;
import cbit.vcell.geometry.SubVolume;
import cbit.vcell.geometry.SurfaceClass;
import cbit.vcell.geometry.surface.SurfaceGeometricRegion;
import cbit.vcell.geometry.surface.VolumeGeometricRegion;
import cbit.vcell.mapping.CurrentDensityClampStimulus;
import cbit.vcell.mapping.Electrode;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.mapping.SpeciesContextSpec;
import cbit.vcell.model.Diagram;
import cbit.vcell.model.Feature;
import cbit.vcell.model.Membrane;
import cbit.vcell.model.Model;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.parser.Expression;
import cbit.vcell.units.VCUnitDefinition;

/**
 * The model and geometry save path writes names taken from the saved VCML (diagram, species context and its SBML
 * name, membrane voltage, surface class, pixel class, stimulus, geometric regions and their units, filament,
 * subvolume, data symbol and its field data variable) as bind parameters, on Oracle and PostgreSQL. Each table's own
 * {@code getSQLValueList} builds the statement exactly as its driver does; the test runs it the way the driver does
 * ({@link DbDriver#updateBoundSQL}, or {@link DbDriver#varchar2_CLOB_update} for the diagram) and reads the row back:
 * the stored text equals the input exactly, one row is written, and no other row changes. Stand-in tables have each
 * table's real columns and types (from its {@link Field}s), without the foreign keys.
 *
 * <p>Also {@link DbDriver#placeholdersBefore}, which places the diagram's VCML among the bound values.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image. Set {@code -DmodelSaveBindingTest.only=postgres}
 * to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class ModelSaveBindingSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	/** Quoted text that, pasted into a quoted literal, would become an expression. */
	static final String CONCAT = "x' || (SELECT 1 FROM dual) || '";
	/** Quoted text that, pasted into a value list, would close it and start another statement. */
	static final String CLOSE = "y'); DELETE FROM vc_sentinel; --";
	/** An apostrophe and other punctuation in an ordinary name. */
	static final String APOSTROPHE = "O'Brien \"region\" (1)";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("modelSaveBindingTest.only"))) {
			oracle = new GenericContainer<>(ORACLE_IMAGE)
					.withExposedPorts(1521)
					.withEnv("ORACLE_PASSWORD", PASSWORD)
					.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1)
							.withStartupTimeout(Duration.ofMinutes(10)));
			oracle.start();
		}
		postgres = new PostgreSQLContainer<>(POSTGRES_IMAGE)
				.withUsername("vcell").withPassword(PASSWORD).withDatabaseName("vcelltest");
		postgres.start();
	}

	@AfterAll
	public static void stopDatabases() {
		if (oracle != null) oracle.stop();
		if (postgres != null) postgres.stop();
	}

	@Test
	public void oracle() throws Exception {
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (modelSaveBindingTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, DatabaseSyntax.ORACLE, new OracleKeyFactory());
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			try (Statement stmt = con.createStatement()) {
				// as in VCell's PostgreSQL schema (SQLCreateAllTables.POSTGRES_DUAL_VIEW)
				stmt.executeUpdate("CREATE VIEW dual AS SELECT 'X'::varchar AS dummy");
			}
			checkAll(con, DatabaseSyntax.POSTGRES, new PostgresKeyFactory());
		}
	}

	@Test
	public void placeholdersOutsideLiteralsAreCounted() {
		assertEquals(0, DbDriver.placeholdersBefore("(1,'a?b',", 9));
		assertEquals(2, DbDriver.placeholdersBefore("(?,'it&apos;s?',?,X", 18));
		assertEquals(1, DbDriver.placeholdersBefore("(?,X,?)", 4));
	}

	private static final Table[] TABLES = {
			DiagramTable.table, SpeciesContextModelTable.table, StructTable.table, SurfaceClassTable.table,
			ImageRegionTable.table, StimulusTable.table, GeometricRegionTable.table, FilamentTable.table,
			SubVolumeTable.table, SpeciesContextSpecTable.table, DataSymbolTable.table,
			SimContextTable.table, BioModelSimContextLinkTable.table };

	/**
	 * Stored text equals the value the model object holds. Most keep the caller's text exactly (asserted at the end
	 * of each pass), so the stored text is exactly the input; a few setters already normalize it (an SBML name's quotes
	 * become underscores, and species context names must be identifiers), and that text is what is stored, as before.
	 */
	private static void checkAll(Connection con, DatabaseSyntax syntax, KeyFactory keys) throws Exception {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate(keys.getCreateSQL());
			for (Table table : TABLES) {
				stmt.executeUpdate(standInDDL(table, syntax));
			}
			stmt.executeUpdate("CREATE TABLE vc_sentinel (id INTEGER)");
			stmt.executeUpdate("INSERT INTO vc_sentinel VALUES (1)");
		}
		con.setAutoCommit(false);

		Model model = new Model("model");
		Feature cyt = model.addFeature("cyt");
		Membrane pm = model.addMembrane("pm");
		SpeciesContext sc = model.createSpeciesContext(cyt);
		Geometry geometry = new Geometry("geometry", 0);
		SimulationContext simContext = new SimulationContext(model, geometry);
		VCUnitDefinition volumeUnit = model.getUnitSystem().getVolumeUnit();
		VCUnitDefinition areaUnit = model.getUnitSystem().getAreaUnit();
		InsertHashtable hash = new InsertHashtable();
		hash.put(sc.getSpecies(), new KeyValue("11"));
		hash.put(cyt, new KeyValue("12"));
		KeyValue modelKey = new KeyValue("13");
		KeyValue geomKey = new KeyValue("14");
		KeyValue simContextKey = new KeyValue("15");

		for (String name : new String[]{CONCAT, CLOSE, APOSTROPHE}) {
			// diagram (VARCHAR2 and CLOB/TEXT branches)
			checkDiagram(con, syntax, new Diagram(cyt, name));

			// species context name and SBML name
			// species context names are identifiers (the model refuses a quote); the SBML name is free text
			SpeciesContext named = new SpeciesContext(null, "sc", sc.getSpecies(), cyt);
			named.setSbmlName(name);
			KeyValue scKey = nextKey(con, keys);
			List<Object> binds = new ArrayList<>();
			insert(con, SpeciesContextModelTable.table, SpeciesContextModelTable.table.getSQLValueList(hash, scKey, named, modelKey, binds), binds);
			assertStored(con, SpeciesContextModelTable.table, scKey, SpeciesContextModelTable.table.sbmlName, named.getSbmlName());
			assertStored(con, SpeciesContextModelTable.table, scKey, SpeciesContextModelTable.table.name, named.getName());

			// filament
			KeyValue filamentKey = nextKey(con, keys);
			binds = new ArrayList<>();
			insert(con, FilamentTable.table, FilamentTable.table.getSQLValueList(filamentKey, name, geomKey, binds), binds);
			assertStored(con, FilamentTable.table, filamentKey, FilamentTable.table.filamentName, name);

			// pixel class
			KeyValue pixelKey = nextKey(con, keys);
			binds = new ArrayList<>();
			VCPixelClass pixelClass = new VCPixelClass(null, name, 3);
			insert(con, ImageRegionTable.table, ImageRegionTable.table.getSQLValueList(pixelKey, new KeyValue("16"), pixelClass, binds), binds);
			assertStored(con, ImageRegionTable.table, pixelKey, ImageRegionTable.table.regionName, pixelClass.getPixelClassName());

			// subvolume, surface class and geometric regions
			SubVolume sv1 = new AnalyticSubVolume(null, "sv1", new Expression(1.0), 1);
			SubVolume sv2 = new AnalyticSubVolume(null, "sv2", new Expression(1.0), 2);
			KeyValue sv1Key = nextKey(con, keys);
			binds = new ArrayList<>();
			insert(con, SubVolumeTable.table, SubVolumeTable.table.getSQLValueList(hash, sv1Key, geometry, sv1, geomKey, 0, binds), binds);
			assertStored(con, SubVolumeTable.table, sv1Key, SubVolumeTable.table.name, "sv1");
			hash.put(sv1, sv1Key);
			hash.put(sv2, new KeyValue("17"));
			Set<SubVolume> adjacent = new LinkedHashSet<>(List.of(sv1, sv2));
			KeyValue surfaceClassKey = nextKey(con, keys);
			binds = new ArrayList<>();
			SurfaceClass surfaceClass = new SurfaceClass(adjacent, null, name);
			insert(con, SurfaceClassTable.table, SurfaceClassTable.table.getSQLValueList(hash, surfaceClassKey, geometry, surfaceClass, geomKey, binds), binds);
			assertStored(con, SurfaceClassTable.table, surfaceClassKey, SurfaceClassTable.table.name, surfaceClass.getName());

			KeyValue volumeRegionKey = nextKey(con, keys);
			binds = new ArrayList<>();
			VolumeGeometricRegion volumeRegion = new VolumeGeometricRegion(name, 1.5, volumeUnit, sv1, 0);
			insert(con, GeometricRegionTable.table, GeometricRegionTable.table.getSQLValueList(volumeRegionKey, volumeRegion, sv1Key, geomKey, binds), binds);
			assertStored(con, GeometricRegionTable.table, volumeRegionKey, GeometricRegionTable.table.name, volumeRegion.getName());
			assertStored(con, GeometricRegionTable.table, volumeRegionKey, GeometricRegionTable.table.sizeUnit, volumeUnit.getSymbol());
			KeyValue surfaceRegionKey = nextKey(con, keys);
			binds = new ArrayList<>();
			SurfaceGeometricRegion surfaceRegion = new SurfaceGeometricRegion(name, 2.5, areaUnit);
			insert(con, GeometricRegionTable.table, GeometricRegionTable.table.getSQLValueList(surfaceRegionKey, surfaceRegion, volumeRegionKey, volumeRegionKey, geomKey, binds), binds);
			assertStored(con, GeometricRegionTable.table, surfaceRegionKey, GeometricRegionTable.table.name, surfaceRegion.getName());
			assertStored(con, GeometricRegionTable.table, surfaceRegionKey, GeometricRegionTable.table.sizeUnit, areaUnit.getSymbol());

			// stimulus
			KeyValue stimulusKey = nextKey(con, keys);
			binds = new ArrayList<>();
			CurrentDensityClampStimulus stimulus = new CurrentDensityClampStimulus(new Electrode(cyt, new Coordinate(1, 2, 3)), name, new Expression(0.0), simContext);
			insert(con, StimulusTable.table, StimulusTable.table.getSQLValueList(hash, stimulusKey, simContextKey, stimulus, binds), binds);
			assertStored(con, StimulusTable.table, stimulusKey, StimulusTable.table.name, stimulus.getName());

			// data symbol and its field data variable (its id comes from the key sequence in the statement)
			binds = new ArrayList<>();
			FieldDataSymbol dataSymbol = new FieldDataSymbol(name, DataSymbolType.GENERIC_SYMBOL, simContext.getDataContext(), volumeUnit,
					new ExternalDataIdentifier(new KeyValue("18"), new User("owner", new KeyValue("19")), "fd"), name, "Volume", 0.0);
			insert(con, DataSymbolTable.table, DataSymbolTable.table.getSQLValueList(dataSymbol, simContextKey, keys, binds), binds);
			KeyValue storedDataSymbolKey = new KeyValue(String.valueOf(maxId(con, DataSymbolTable.table)));
			assertStored(con, DataSymbolTable.table, storedDataSymbolKey, DataSymbolTable.table.dataSymbolName, dataSymbol.getName());
			assertStored(con, DataSymbolTable.table, storedDataSymbolKey, DataSymbolTable.table.fieldDataVarName, dataSymbol.getFieldDataVarName());
			assertStored(con, DataSymbolTable.table, storedDataSymbolKey, DataSymbolTable.table.fieldDataVarType, "Volume");

			for (String[] kept : new String[][]{
					{"diagram", new Diagram(cyt, name).getName()}, {"filament", name}, {"pixel class", pixelClass.getPixelClassName()},
					{"surface class", surfaceClass.getName()}, {"volume region", volumeRegion.getName()},
					{"surface region", surfaceRegion.getName()}, {"stimulus", stimulus.getName()},
					{"data symbol", dataSymbol.getName()}, {"field data variable", dataSymbol.getFieldDataVarName()}}) {
				assertEquals(name, kept[1], kept[0] + " keeps the caller's text, so the stored text is exactly the input");
			}
			con.commit();
		}

		// a name the model leaves null is stored as the text "null", as the quoted literal stored it before
		KeyValue unnamedPixelKey = nextKey(con, keys);
		List<Object> unnamedBinds = new ArrayList<>();
		insert(con, ImageRegionTable.table, ImageRegionTable.table.getSQLValueList(unnamedPixelKey, new KeyValue("16"), new VCPixelClass(null, null, 9), unnamedBinds), unnamedBinds);
		assertStored(con, ImageRegionTable.table, unnamedPixelKey, ImageRegionTable.table.regionName, "null");
		KeyValue unnamedFilamentKey = nextKey(con, keys);
		unnamedBinds = new ArrayList<>();
		insert(con, FilamentTable.table, FilamentTable.table.getSQLValueList(unnamedFilamentKey, null, geomKey, unnamedBinds), unnamedBinds);
		assertStored(con, FilamentTable.table, unnamedFilamentKey, FilamentTable.table.filamentName, "null");
		con.commit();

		// membrane voltage name (a symbol name, so an identifier) and a species context spec with no SpringSaLaD
		// site attributes (those three columns stay NULL)
		KeyValue structKey = nextKey(con, keys);
		List<Object> binds = new ArrayList<>();
		insert(con, StructTable.table, StructTable.table.getSQLValueList(structKey, pm, null, null, null, null, binds), binds);
		assertStored(con, StructTable.table, structKey, StructTable.table.memVoltName, pm.getMembraneVoltage().getName());
		assertStored(con, StructTable.table, structKey, StructTable.table.strName, TokenMangler.getSQLEscapedString("pm"));
		SpeciesContextSpec scs = simContext.getReactionContext().getSpeciesContextSpec(sc);
		KeyValue scsKey = nextKey(con, keys);
		binds = new ArrayList<>();
		insert(con, SpeciesContextSpecTable.table, SpeciesContextSpecTable.table.getSQLValueList(scsKey, simContextKey, scs, new KeyValue("20"), binds), binds);
		assertStored(con, SpeciesContextSpecTable.table, scsKey, SpeciesContextSpecTable.table.internalLinks, null);
		con.commit();

		assertEquals(3, count(con, "vc_diagram") / 2, "two diagrams (VARCHAR2 and CLOB) per name");
		assertEquals(3, count(con, "vc_modelsc"));
		assertEquals(4, count(con, "vc_filament"));
		assertEquals(4, count(con, "vc_imageregion"));
		assertEquals(3, count(con, "vc_surfaceclass"));
		assertEquals(6, count(con, "vc_geometricregion"));
		assertEquals(3, count(con, "vc_stimulus"));
		assertEquals(3, count(con, "vc_datasymbol"));
		assertEquals(1, count(con, "vc_sentinel"), "no other table changed");

		checkModelGeometryOP(con, keys);
	}

	/**
	 * {@code ModelGeometryOP} finds an application's geometry by the application name, which is stored escaped
	 * (VersionTable), so a name with an apostrophe matches; quoted text is just a name that is not found.
	 */
	private static void checkModelGeometryOP(Connection con, KeyFactory keys) throws Exception {
		String simContexts = SimContextTable.table.getTableName();
		String links = BioModelSimContextLinkTable.table.getTableName();
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("INSERT INTO " + simContexts + " (id, name, geometryRef) VALUES (501, '" + TokenMangler.getSQLEscapedString("it's an app") + "', 77)");
			stmt.executeUpdate("INSERT INTO " + simContexts + " (id, name, geometryRef) VALUES (502, 'other', 78)");
			stmt.executeUpdate("INSERT INTO " + links + " (id, bioModelRef, simContextRef) VALUES (601, 5, 501)");
			stmt.executeUpdate("INSERT INTO " + links + " (id, bioModelRef, simContextRef) VALUES (602, 5, 502)");
		}
		con.commit();
		User owner = new User("owner", new KeyValue("19"));
		org.vcell.util.document.BioModelInfo bioModelInfo = new org.vcell.util.document.BioModelInfo(
				new org.vcell.util.document.Version(new KeyValue("5"), "bm", owner, new org.vcell.util.document.GroupAccessNone(),
						null, java.math.BigDecimal.ONE, new java.util.Date(), org.vcell.util.document.VersionFlag.Current, null),
				(org.vcell.util.document.BioModelChildSummary) null, null);
		cbit.vcell.numericstest.ModelGeometryOPResults found = (cbit.vcell.numericstest.ModelGeometryOPResults)
				DbDriver.testSuiteOP(new cbit.vcell.numericstest.ModelGeometryOP(bioModelInfo, "it's an app"), con, owner, keys);
		assertEquals(new KeyValue("77"), found.getGeometryKey());
		for (String name : new String[]{"x' OR '1'='1", CONCAT, CLOSE, null}) {
			org.vcell.util.DataAccessException notFound = org.junit.jupiter.api.Assertions.assertThrows(org.vcell.util.DataAccessException.class,
					() -> DbDriver.testSuiteOP(new cbit.vcell.numericstest.ModelGeometryOP(bioModelInfo, name), con, owner, keys));
			assertTrue(notFound.getMessage().contains("No Geometry found"), notFound.getMessage());
		}
		con.rollback();
		assertEquals(1, count(con, "vc_sentinel"));
	}

	/**
	 * The diagram as {@code ModelDbDriver.insertDiagramSQL} writes it: the name bound, the VCML in the VARCHAR2 column
	 * (escaped) or, for long VCML, in the CLOB/TEXT column (as given).
	 */
	private static void checkDiagram(Connection con, DatabaseSyntax syntax, Diagram diagram) throws Exception {
		DiagramTable t = DiagramTable.table;
		KeyValue key = new KeyValue(String.valueOf(maxId(con, t) + 1));
		List<Object> binds = new ArrayList<>();
		String sql = "INSERT INTO " + t.getTableName() + " " + t.getSQLColumnList() + " VALUES "
				+ t.getSQLValueList(key, diagram, new KeyValue("13"), new KeyValue("12"), syntax, binds);
		assertTrue(sql.contains(DbDriver.INSERT_VARCHAR2_HERE), "a small diagram goes in the VARCHAR2 column");
		String vcml = diagram.getVCML() + "<!-- it's -->";
		DbDriver.varchar2_CLOB_update(con, sql, vcml, t, key, t.diagramLarge, t.diagramSmall, syntax, binds.toArray());
		assertStored(con, t, key, t.name, diagram.getName());
		assertStored(con, t, key, t.diagramSmall, TokenMangler.getSQLEscapedString(vcml));

		KeyValue largeKey = new KeyValue(String.valueOf(maxId(con, t) + 1));
		binds = new ArrayList<>();
		String largeSql = "INSERT INTO " + t.getTableName() + " " + t.getSQLColumnList() + " VALUES "
				+ t.getSQLValueList(largeKey, diagram, new KeyValue("13"), new KeyValue("12"), syntax, binds);
		largeSql = largeSql.replace("null," + DbDriver.INSERT_VARCHAR2_HERE, DbDriver.INSERT_CLOB_HERE + ",null");
		String largeVcml = vcml + "x".repeat(5000);
		DbDriver.varchar2_CLOB_update(con, largeSql, largeVcml, t, largeKey, t.diagramLarge, t.diagramSmall, syntax, binds.toArray());
		assertStored(con, t, largeKey, t.name, diagram.getName());
		assertStored(con, t, largeKey, t.diagramLarge, largeVcml);
		assertStored(con, t, largeKey, t.diagramSmall, null);
	}

	/** CREATE TABLE with the table's own columns and types, no constraints. */
	static String standInDDL(Table table, DatabaseSyntax syntax) {
		StringBuilder sb = new StringBuilder("CREATE TABLE " + table.getTableName() + " (");
		Field[] fields = table.getFields();
		for (int i = 0; i < fields.length; i++) {
			if (i > 0) sb.append(", ");
			sb.append(fields[i].getUnqualifiedColName()).append(' ').append(fields[i].getSqlType(syntax));
		}
		return sb.append(')').toString();
	}

	/** Runs the statement the way the drivers now do. */
	private static void insert(Connection con, Table table, String valueList, List<Object> binds) throws SQLException {
		String sql = "INSERT INTO " + table.getTableName() + " " + table.getSQLColumnList() + " VALUES " + valueList;
		assertFalse(binds.isEmpty() && valueList.contains("?"), "every placeholder has a value");
		assertEquals(1, DbDriver.updateBoundSQL(con, sql, DbDriver.UpdateExpectation.ROW_UPDATE_IS_EXPECTED, binds.toArray()));
	}

	private static void assertStored(Connection con, Table table, KeyValue key, Field column, String expected) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("SELECT " + column.getUnqualifiedColName() + " FROM " + table.getTableName() + " WHERE id = ?")) {
			ps.setLong(1, Long.parseLong(key.toString()));
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next(), table.getTableName() + " row " + key);
				String stored = rs.getString(1);
				if (expected == null) {
					assertNull(stored, table.getTableName() + "." + column.getUnqualifiedColName());
				} else {
					assertEquals(expected, stored, table.getTableName() + "." + column.getUnqualifiedColName());
				}
				assertFalse(rs.next());
			}
		}
	}

	private static KeyValue nextKey(Connection con, KeyFactory keys) throws SQLException {
		return keys.getNewKey(con);
	}

	private static long maxId(Connection con, Table table) throws SQLException {
		try (Statement stmt = con.createStatement(); ResultSet rs = stmt.executeQuery("SELECT MAX(id) FROM " + table.getTableName())) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static int count(Connection con, String table) throws SQLException {
		try (Statement stmt = con.createStatement(); ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) {
			rs.next();
			return rs.getInt(1);
		}
	}
}

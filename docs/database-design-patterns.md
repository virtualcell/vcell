# VCell Database Design Patterns

This document describes the database design patterns used throughout VCell for table definitions, CRUD operations, connection management, and access control. New tables should follow these patterns for consistency.

## Architecture Overview

The database layer follows a three-tier pattern:

```
DatabaseServerImpl (public API, wraps TopLevel)
    └── DBTopLevel / AdminDBTopLevel (connection + transaction management)
        └── DbDriver subclasses (SQL generation + execution)
            └── Table subclasses (schema definition + value mapping)
```

## Table Definitions

### Class hierarchy

```
cbit.sql.Table (abstract)
  ├── cbit.vcell.modeldb.VersionTable (abstract) — versioned entities with privacy/curation
  │   ├── BioModelTable
  │   ├── SimulationTable
  │   ├── MathModelTable
  │   ├── GeometryTable
  │   └── ...
  └── Direct subclasses — operational/non-versioned data
      ├── SimulationJobTable
      ├── UserTable
      ├── ApiClientTable
      └── ...
```

**Versioned tables** (`VersionTable` subclasses) store domain model objects (BioModels, Simulations) with built-in `privacy` (access control) and `versionFlag` (curation status) columns.

**Operational tables** (direct `Table` subclasses) store runtime/transactional data like job records, user sessions, etc. These typically don't need privacy or versioning. **The new `vc_optjob` table falls into this category**, similar to `SimulationJobTable`.

### Field declarations

Each table declares its columns as `public final Field` members. The `Field` class carries the column name, data type, and constraints:

```java
public class SimulationJobTable extends Table {
    private static final String TABLE_NAME = "vc_simulationjob";
    public static final String REF_TYPE = "REFERENCES " + TABLE_NAME + "(id)";

    // Singleton instance
    public static final SimulationJobTable table = new SimulationJobTable();

    // Column declarations
    public final Field simRef      = new Field("simRef",      SQLDataType.integer,      "NOT NULL " + SimulationTable.REF_TYPE + " ON DELETE CASCADE");
    public final Field submitDate  = new Field("submitDate",  SQLDataType.date,         "NOT NULL");
    public final Field taskID      = new Field("taskID",      SQLDataType.integer,      "NOT NULL");
    public final Field statusMsg   = new Field("statusMsg",   SQLDataType.varchar_4000, "");
    public final Field serverID    = new Field("serverID",    SQLDataType.varchar_20,   "NOT NULL");
    public final Field pbsJobID    = new Field("pbsJobID",    SQLDataType.varchar_100,  "");

    private SimulationJobTable() {
        super(TABLE_NAME);
        addFields(new Field[] { simRef, submitDate, taskID, ... });
    }
}
```

**Key conventions:**
- Each table class has a `public static final` singleton instance (`table`)
- Fields are `public final` for direct access in SQL generation
- The base `Table` class provides the `id` field (bigint primary key) automatically
- `SQLDataType` enum maps to database-agnostic types: `integer`, `varchar_255`, `varchar_4000`, `date`, `clob_text`, etc.
- Constraints include `NOT NULL`, `REFERENCES`, and `ON DELETE CASCADE`

### Available SQLDataType values

There are two naming conventions for varchar types in `Field.SQLDataType`:
- **`varchar2_*`** — Oracle-native names (e.g. `varchar2_32`). Oracle generates `VARCHAR2(N)`, PostgreSQL generates `varchar(N)`.
- **`varchar_*`** — PostgreSQL-native names (e.g. `varchar_128`). Both Oracle and PostgreSQL generate `varchar(N)`.

Either convention works for both databases. Prefer the `varchar2_*` variants for consistency with existing tables.

| SQLDataType | Oracle | PostgreSQL |
|---|---|---|
| `integer` | NUMBER | bigint |
| `number_as_integer` | number | bigint |
| `number_as_real` | number | numeric |
| `varchar2_5` | VARCHAR2(5) | varchar(5) |
| `varchar2_10` | VARCHAR2(10) | varchar(10) |
| `varchar2_20` | VARCHAR2(20) | varchar(20) |
| `varchar2_32` | VARCHAR2(32) | varchar(32) |
| `varchar2_40` | VARCHAR2(40) | varchar(40) |
| `varchar2_64` | VARCHAR2(64) | varchar(64) |
| `varchar2_128` | VARCHAR2(128) | varchar(128) |
| `varchar2_255` | VARCHAR2(255) | varchar(255) |
| `varchar2_256` | VARCHAR2(256) | varchar(256) |
| `varchar2_512` | VARCHAR2(512) | varchar(512) |
| `varchar2_1024` | VARCHAR2(1024) | varchar(1024) |
| `varchar2_2000` | VARCHAR2(2000) | varchar(2000) |
| `varchar2_4000` | VARCHAR2(4000) | varchar(4000) |
| `varchar_10` ... `varchar_4000` | varchar(N) | varchar(N) |
| `date` | date | timestamp |
| `clob_text` | CLOB | text |
| `blob_bytea` | BLOB | bytea |
| `numeric` | NUMBER | numeric |
| `char_1` | CHAR(1) | char(1) |

## CRUD Operations

Each `Table` subclass implements three methods for SQL generation:

### INSERT — `getSQLValueList()`

Generates the VALUES clause for an INSERT statement. Takes a `KeyValue` (the new row's primary key) and the domain object to persist:

```java
public String getSQLValueList(KeyValue key, SimulationJobStatus jobStatus, DatabaseSyntax dbSyntax) {
    return "(" +
        key + "," +
        jobStatus.getVCSimulationIdentifier().getSimulationKey() + "," +
        "current_timestamp" + "," +
        jobStatus.getTaskID() + "," +
        jobStatus.getSchedulerStatus().getDatabaseNumber() + "," +
        "'" + TokenMangler.getSQLEscapedString(statusMsg) + "'" + "," +
        // ... more fields
    ")";
}
```

**Conventions:**
- First value is always the primary key
- Timestamps use `current_timestamp` for server-generated times
- Caller-supplied strings (names and other text from a saved document or a request) are bind parameters: the value list
  holds `?` and the method appends the value to a `List<Object> bindValues` parameter; the driver runs the statement
  with `DbDriver.updateBoundSQL(con, sql, ROW_UPDATE_IS_EXPECTED, bindValues.toArray())` (see
  [Caller-supplied values in SQL](#caller-supplied-values-in-sql))
- Strings a table already stores escaped (version names and annotations, structure names, expressions, XML fragments)
  keep `TokenMangler.getSQLEscapedString()`; readers restore them with `getSQLRestoredString()`, so the stored format
  must not change
- Dates the caller gives are bound `java.sql.Timestamp`s, not `VersionTable.formatDateToOracle()` literals (see
  [Dates: bound timestamps, not `TO_DATE` literals](#dates-bound-timestamps-not-to_date-literals)). `SimulationJobTable`
  does this; five tables still write the literal (#2310)
- Null values written as literal `null`
- Enum values stored as integers via `.getDatabaseNumber()`

### UPDATE — `getSQLUpdateList()`

Generates the SET clause for an UPDATE statement:

```java
public String getSQLUpdateList(SimulationJobStatus jobStatus, DatabaseSyntax dbSyntax) {
    return
        schedulerStatus + "=" + jobStatus.getSchedulerStatus().getDatabaseNumber() + "," +
        statusMsg + "='" + TokenMangler.getSQLEscapedString(msg) + "'," +
        latestUpdateDate + "=" + "current_timestamp";
    // Note: last field has NO trailing comma
}
```

### Conditional UPDATE — guarding a state machine's invariant

When rows belong to a state machine and more than one process (or a cache) can hold a stale copy of a
row's state, put the state machine's rule in the UPDATE's WHERE clause and check the row count, rather
than trusting the writer's copy. `SimulationJobDbDriver.updateSimulationJobStatus` updates a
`vc_simulationjob` row only while it is not done:

```sql
UPDATE vc_simulationjob SET ... WHERE simRef=? AND jobIndex=? AND taskID=?
   AND schedulerStatus NOT IN (4, 5, 6)   -- COMPLETED, STOPPED, FAILED
```

The driver returns the row count; `AdminDBTopLevel` turns 0 into `UpdateSynchronizationException`, and
`SimulationDatabaseDirect` drops its cache entry for that job so the next read sees the database. Plain
SQL on an integer column, identical on Oracle and PostgreSQL; covered by `SimulationJobDoneIsFinalSqlTest`
(Oracle_IT, both databases). Background: `docs/sched-status-guard-proposal.md`.

### SELECT — `getXxx(ResultSet)`

Reads a domain object from a `ResultSet`:

```java
public SimulationJobStatus getSimulationJobStatus(ResultSet rset) throws SQLException {
    KeyValue key = new KeyValue(rset.getBigDecimal(id.toString()));
    KeyValue simRef = new KeyValue(rset.getBigDecimal(this.simRef.toString()));
    Date submitDate = rset.getTimestamp(this.submitDate.toString());
    int schedulerStatusInt = rset.getInt(this.schedulerStatus.toString());
    SchedulerStatus status = SchedulerStatus.fromDatabaseNumber(schedulerStatusInt);
    String statusMsg = rset.getString(this.statusMsg.toString());
    // ... reconstruct domain object
    return new SimulationJobStatus(...);
}
```

**Conventions:**
- Access columns by `field.toString()` (the column name)
- Use `rset.wasNull()` after `getInt()` to distinguish 0 from NULL
- Convert BigDecimal → KeyValue for foreign keys
- Convert int → enum via `fromDatabaseNumber()` static method
- Nullable fields checked with `rset.wasNull()` or null reference check
- A date that is compared again later (a keyset position, a date bound) is read and bound as `LocalDateTime`, never
  through `java.sql.Timestamp` ("Wall-clock dates" under "Cross-database SQL patterns" below)

## DbDriver Layer

DbDriver subclasses contain the actual SQL execution logic for a group of related tables. They are organized by domain area:

- `SimulationJobDbDriver` — simulation job CRUD
- `BioModelDbDriver` — biomodel CRUD + related tables
- `AdminDBTopLevel` — administrative operations

### Standard method signatures

```java
// INSERT
public KeyValue insertSimulationJobStatus(Connection con, SimulationJobStatus jobStatus)
    throws SQLException {
    KeyValue key = keyFactory.getNewKey(con);
    String sql = "INSERT INTO " + SimulationJobTable.table.getTableName() +
                 " " + SimulationJobTable.table.getSQLColumnList() +
                 " VALUES " + SimulationJobTable.table.getSQLValueList(key, jobStatus, dbSyntax);
    executeUpdate(con, sql);
    return key;
}

// UPDATE
public void updateSimulationJobStatus(Connection con, KeyValue key, SimulationJobStatus jobStatus)
    throws SQLException {
    String sql = "UPDATE " + SimulationJobTable.table.getTableName() +
                 " SET " + SimulationJobTable.table.getSQLUpdateList(jobStatus, dbSyntax) +
                 " WHERE " + SimulationJobTable.table.id + "=" + key;
    executeUpdate(con, sql);
}

// SELECT
public SimulationJobStatus[] getSimulationJobStatus(Connection con, KeyValue simKey)
    throws SQLException {
    String sql = "SELECT * FROM " + SimulationJobTable.table.getTableName() +
                 " WHERE " + SimulationJobTable.table.simRef + "=" + simKey;
    Statement stmt = con.createStatement();
    try {
        ResultSet rset = stmt.executeQuery(sql);
        while (rset.next()) {
            results.add(SimulationJobTable.table.getSimulationJobStatus(rset));
        }
    } finally {
        stmt.close();
    }
    return results.toArray(...);
}
```

### Helper method

```java
protected void executeUpdate(Connection con, String sql) throws SQLException {
    if (lg.isDebugEnabled()) lg.debug(sql);
    Statement stmt = con.createStatement();
    try {
        int rowCount = stmt.executeUpdate(sql);
        if (rowCount != 1) {
            throw new SQLException("Expected 1 row, got " + rowCount);
        }
    } finally {
        stmt.close();
    }
}
```

### Caller-supplied values in SQL

Much of `DbDriver` still assembles SQL as text. Any value that comes from a caller (a search string, a name, a
condition, anything carried in an RPC or REST request) must reach the database in one of these forms, never by
concatenation:

| Value | How it enters SQL |
|---|---|
| Any value, in new code | a `?` placeholder: `DbDriver.updateBoundSQL` / `DbDriver.bindParameters` with a `PreparedStatement`, or a `BoundQuery` (the SQL and its values in placeholder order) from a method that builds the statement |
| Text, in code that still builds SQL as a string | `DbDriver.sqlLiteral(value)`: a quoted literal with embedded quotes doubled (`NULL` for null). For `LIKE`, pair it with `ESCAPE '/'` |
| A database key or other number | a `KeyValue`/`BigDecimal`, or a string parsed as a number first (`DictionaryDbDriver.numericId`); refuse anything that does not parse |
| A whole condition or `WHERE` fragment | never from a caller. Build it from structured parameters on the server |

Table, column and keyword text comes only from `Table`/`Field` definitions, never from a request. Each of these rules
has a Fast test with a hostile value next to the code it protects (`UserSqlBindingTest`, `SearchQueryLiteralTest`).

When converting a concatenated statement to bind parameters, keep what it matched:

- **Exact matches stay exact.** `DbDriver.getUserFromUserid` binds the user name as `userid = ?`: the same
  case-sensitive equality as the quoted literal it replaced, and a name with an apostrophe (`o'brien`) now resolves
  instead of failing.
- **Values stored escaped are bound escaped.** Version names and dictionary aliases are written through
  `TokenMangler.getSQLEscapedString` (`'` stored as `&apos;`), so `DbDriver.isNameUsed` and the dictionary alias
  searches bind the escaped form; binding the raw text would stop matching stored rows.
- **Numeric columns get typed binds.** Bind a number with `setLong`/`setInt` (or a `BigDecimal`), and a null with
  `setNull(i, Types.INTEGER)`. A `String`, or `bindParameters`' VARCHAR null, is converted implicitly by Oracle but
  refused by PostgreSQL for an integer column. `DbDriver.savePublicationRep` parses the endnote id and wittid into
  numbers before binding them, and refuses one that does not parse.
- **`LIKE` patterns keep their escape character.** The dictionary searches bind their patterns
  (`DictionaryDbDriver.getDatabaseSpecies`: `UPPER(col) LIKE ? ESCAPE '/'`; `ReactStepTable.getUserReactionListQuery`:
  `upper(name) LIKE upper(?)`, no `ESCAPE`, so PostgreSQL's default, the backslash, still escapes and Oracle has
  none) and their keys as `long`s (`getReactionStepInfosQuery`; a `numeric` bind would keep PostgreSQL off the key
  indexes), each returning a `BoundQuery`. A bound pattern matches the rows the
  quoted literal matched: `DictionaryLikeBindingSqlTest` (Oracle_IT, both databases) compares the two forms for names and
  patterns with `'`, `%`, `_`, `\` and `/`.
- **Dates are bound as text into the same conversion.** `TO_DATE(?, 'yyyy-MM-dd')` with the server-formatted date, so
  both databases store what they stored before.

`CallerValueBindingSqlTest` (Oracle_IT, both databases) covers the user-name lookup (directly and through
`groupAddUser`/`groupRemoveUser`), the publication save and delete and `isNameUsed`, with values containing quotes,
comment markers and statement separators: each is stored or compared as plain text, and no other row changes.

**Insert value lists bind caller-supplied strings.** The model and geometry save path writes names taken from the
saved VCML through `getSQLValueList(..., bindValues)`: diagram, species context name and SBML name, membrane voltage
name, SpringSaLaD site and link strings of a species context spec, surface class, pixel class, stimulus, geometric
region name and size unit, filament, subvolume, data symbol and its field data variable. These columns stored the raw
text before, so they keep storing it exactly (no escaping); only the way it reaches the database changed. The value
is bound as `String.valueOf(value)`: the old quoted literal stored a missing name as the text `null`, and several of
these columns are `NOT NULL`, so binding a SQL NULL would make such a save fail where it used to succeed. A statement
that also carries a VARCHAR2/CLOB marker (the diagram) goes through the `varchar2_CLOB_update` overload that takes
`bindValues`; it places the document text among them by counting the `?` placeholders before the marker
(`DbDriver.placeholdersBefore`, which skips quoted literals). `ModelSaveBindingSqlTest` (Oracle_IT) writes each of these
with quotes and SQL text in the name and reads it back.

Matching a stored escaped value means escaping the caller's text first: `ModelGeometryOP` binds
`TokenMangler.getSQLEscapedString(applicationName)`, because application names are stored escaped (a null name binds
as NULL and matches nothing).

Code that hands `DbDriver` a condition string can bind values too: `DatabaseServerImpl.getBioModelReps(user,
conditions, conditionValues, ...)` binds `conditionValues` to the conditions' `?` placeholders, between the user keys
and the row limits. A page is rows `startRow` to `startRow + numRows - 1` (1-based, inclusive) on both databases:
Oracle binds `rownum <= startRow+numRows-1` and `rnum >= startRow`, PostgreSQL `LIMIT numRows OFFSET startRow-1`. The legacy `/api/v0` BioModel query uses it for the owner, the user's own name, the name pattern
and the saved-date bounds; the dates are parsed strictly (`setLenient(false)`, the whole text must be a date) and a bad
one is a 400. It parses a BioModel id from the request path into a `KeyValue`. `BioModelRepsConditionBindingTest`
(Oracle_IT) covers the bound listing.

The Oracle_IT tests run in `regression.yml` (merge queue, nightly, manual dispatch), not in the fast lane.

### Dates: bound timestamps, not `TO_DATE` literals

`VersionTable.formatDateToOracle(date)` writes `TO_DATE('02-Dec-2026 21:35:42','DD-MON-YYYY HH24:MI:SS')`. Oracle keeps
the time of day. PostgreSQL's `to_date` returns a `date`, so the `timestamp` column stores midnight (#2310).

**`SimulationJobTable` binds its dates.** `getSQLValueList(key, status, bindValues)` and
`getSQLUpdateList(status, bindValues)` write a `?` for each date the status gives (submit, queue, start, end) and
append a `java.sql.Timestamp` to `bindValues`; `SimulationJobDbDriver` runs the insert and the guarded update as a
`PreparedStatement`. Dates the database supplies stay `current_timestamp`: `latestUpdateDate` on every write, and the
submit, queue, start and end dates in the cases that used it before (no date given, e.g. a done job with no end date).
To keep Oracle's stored value what it was:

- **Whole seconds.** `SimulationJobTable.boundDate` cuts the instant to the second, as the literal's format did and as
  an Oracle `DATE` holds. A fractional `TIMESTAMP` bound into a `DATE` would leave Oracle to round or truncate it.
- **The JVM's zone.** The driver writes a `Timestamp` as wall-clock time in the JVM's default zone, the zone the literal
  was formatted in, so Oracle stores the same wall-clock time as before; PostgreSQL's zone-less `timestamp` gets the same.
- **Typed, non-null binds only.** A missing date is still the literal `null` or `current_timestamp`; nothing binds a
  SQL NULL into a date column.

`SimulationJobDatesSqlTest` (Oracle_IT, both databases) inserts and updates a job with known dates and reads them back
through `getTimestamp` and as `TO_CHAR` wall-clock text. `SchedEventLogSqlTest` compares every date of the job row with
its event on both databases, including the explicit end date sched writes for a stop (#2373).

**Still literals (#2310, a separate change):** `VersionTable` (the save date of every versioned document),
`UserTable` (insert), `ApiAccessTokenTable` (creation and expiration), `UserLogTable`, and `ResultSetMetaDataTable`
(commented-out code). On PostgreSQL these still store midnight.

### Cross-database SQL patterns (Oracle and PostgreSQL)

Introduced by `ReferencingDocumentsQuery` (#2357, API v2 Phase 4 step 5) and tested on both databases by
`ReferencingDocumentsSqlTest` (`Oracle_IT`). The SQL text is chosen by `DatabaseSyntax`; the values are bound.

- **Recursive common table expressions.** PostgreSQL needs `WITH RECURSIVE`; Oracle takes a plain `WITH` whose
  name carries a column list: `WITH fam (id) AS (… UNION ALL …)`. Write the column list on both, and only the
  keyword differs.
- **Keyset comparisons written out in full.** Page with `a < ? OR (a = ? AND b < ?) OR (a = ? AND b = ? AND c < ?)`,
  not a row-value comparison `(a, b, c) < (?, ?, ?)`, which Oracle does not accept; the written-out form runs as
  written on both. Each value is bound once per use (six binds for three columns).
- **Wall-clock dates as `LocalDateTime`, not `java.sql.Timestamp`.** A `versionDate` is a wall-clock time (Oracle
  `DATE`, PostgreSQL `timestamp`). `Timestamp` converts through the JVM's zone (pods run with
  `-Duser.timezone=America/New_York`), which moves a time inside a daylight-saving gap by an hour, so a keyset page
  could repeat or skip rows. Read with `rs.getObject(column, LocalDateTime.class)`. Bind on Oracle with
  `ps.setObject(i, localDateTime)` against `CAST(? AS DATE)`; on PostgreSQL bind the value's text with `setString`
  against `CAST(? AS TIMESTAMP)`, because pgjdbc sends a `LocalDateTime` with an offset taken from the JVM's zone
  (`ReferencingDocumentsQuery.bindDate`).

The v2 job query (`SimulationJobQueryDbDriver`) follows the same pattern since round 7 (#2367): its keyset position
and its `submittedFrom`/`submittedTo` bounds are read as `LocalDateTime` and bound with `bindDate`.
`SimulationJobQuerySqlTest` and `ReferencingDocumentsSqlTest` each have a daylight-saving-gap case.

## Connection & Transaction Management

### ConnectionFactory

`org.vcell.db.ConnectionFactory` provides connection pooling. In Quarkus (`vcell-rest`), this is implemented by `AgroalConnectionFactory` which delegates to Agroal/JDBC datasources.

**Usage pattern:**
```java
Object lock = new Object();
Connection con = connectionFactory.getConnection(lock);
try {
    // ... perform operations
    con.commit();
} catch (SQLException e) {
    con.rollback();
    throw e;
} finally {
    connectionFactory.release(con, lock);
}
```

### DBTopLevel / AdminDBTopLevel

These classes wrap DbDriver calls with connection management and retry logic:

```java
public SimulationJobStatus[] getSimulationJobStatus(KeyValue simKey, boolean bEnableRetry)
    throws DataAccessException, SQLException {
    Object lock = new Object();
    Connection con = conFactory.getConnection(lock);
    try {
        return dbDriver.getSimulationJobStatus(con, simKey);
    } catch (Throwable e) {
        handle_DataAccessException_SQLException(e);
        if (bEnableRetry && isBadConnection(con)) {
            conFactory.failed(con, lock);
            return getSimulationJobStatus(simKey, false); // retry once
        }
        throw e;
    } finally {
        conFactory.release(con, lock);
    }
}
```

**Key features:**
- Automatic retry on bad connections (once). Every write follows it, including both
  `insertSimulationJobStatus` variants since #2442 (until then they reported the connection failed and returned
  without retrying or rethrowing, so the row was silently lost). A retried write whose first commit did happen
  but whose outcome was lost is not undone: a retried insert of a job row then fails on
  `UNIQUE(simref, jobindex, taskid)` and that error is thrown, although the row exists.
- Connection release in `finally` block
- Exception conversion: `SQLException` → `DataAccessException`

### DatabaseServerImpl

The public API that Quarkus services call. Wraps `DBTopLevel`/`AdminDBTopLevel`:

```java
@ApplicationScoped
public class DatabaseServerImpl {
    private final DBTopLevel dbTopLevel;
    private final AdminDBTopLevel adminDbTopLevel;

    public DatabaseServerImpl(AgroalConnectionFactory connectionFactory, KeyFactory keyFactory) {
        this.dbTopLevel = new DBTopLevel(connectionFactory);
        this.adminDbTopLevel = new AdminDBTopLevel(connectionFactory);
    }

    public SimulationJobStatus[] getSimulationJobStatus(KeyValue simKey)
        throws DataAccessException, SQLException {
        return adminDbTopLevel.getSimulationJobStatus(simKey, true);
    }
}
```

## Key Generation

All primary keys come from a shared database sequence (`newSeq`). The key is generated **before** the INSERT:

```java
KeyValue key = keyFactory.getNewKey(con);  // SELECT nextval('newSeq')
String sql = "INSERT INTO table VALUES (" + key + ", ...)";
```

The `KeyValue` class wraps a `BigDecimal` and is used throughout the codebase for all database IDs.

## Access Control (Versioned Tables Only)

Versioned tables (`VersionTable` subclasses) have two orthogonal concepts:

### Privacy (GroupAccess)

Controls who can read/modify a record:
- `GroupAccess.GROUPACCESS_ALL` (groupid=0) — public, anyone can read
- `GroupAccess.GROUPACCESS_NONE` (groupid=1) — private, owner only
- Other groupid values — shared with a specific group

A group is a set of `vc_group` rows `(groupid, userRef, isHiddenFromOwner, groupMemberHash)`, shared between
documents and never edited. A sharing change (`DbDriver.groupAddUser`, `groupRemoveUser`) reuses a group only when
its member rows match the new member set exactly, hidden flags included (`DbDriver.findGroupWithExactMembers`, bind
parameters); otherwise it inserts a new group. `groupMemberHash` (a CRC32 of the members) only narrows the search.
`vc_group` has no declared index on `groupMemberHash` (only `grp_grpid` on `groupid`), so the lookup scans the table.
Tests: `GroupExactMembersSqlTest` (Oracle_IT, Oracle and PostgreSQL), `SharingGroupReuseTest` (vcell-rest).

`/api/v2`'s `PUT …/access` replaces a version's whole setting with `DbDriver.groupReplace` (Phase 4 design §2.6), in
one transaction and with bind parameters only: the same group rule (the current group kept when its rows equal the
target set; otherwise an exact match through `findGroupWithExactMembers`, or a new group with RPC's columns and hash),
the hidden members of the group read kept by a `shared` replace, then `UPDATE … SET privacy = ? WHERE id = ? AND
versionFlag <> Published AND privacy = <the value read> AND ownerRef = ?` with one row expected, then the delete of the
version's cached VCML row. Before it, `/api/v2` takes the row lock with `DocumentAccessRow.readForUpdate` and confirms
the row is as read. **The wait for the version row's lock is bounded, and the bound is set in the database, not with a
JDBC query timeout**: `SELECT … FOR UPDATE WAIT n` on Oracle (ORA-30006); `SELECT … FOR NO KEY UPDATE` after
`set_config('lock_timeout', ?, true)` for the transaction on PostgreSQL (SQLState `55P03`). `DbDriver.isLockTimeout`
recognizes both. `setQueryTimeout` did not end an Oracle statement waiting for a row lock against the test container.
The bound covers the version row's lock only: on Oracle the cached VCML delete can still wait briefly for a cached VCML
row that a concurrent cache writer holds. **On PostgreSQL, lock a parent row `FOR NO KEY UPDATE` when only its
non-key columns change:** a child-row insert (here a `vc_biomodelxml` row, or a new version's `versionPRef`) takes
`FOR KEY SHARE` on the parent, which `FOR UPDATE` conflicts with (a deadlock with a concurrent cache write, SQLState
`40P01`); `FOR NO KEY UPDATE` still excludes every other writer of the row. A deadlock the database breaks is answered
`503` like a lock timeout (`DbDriver.isDeadlock`). The reads behind it are `DocumentAccessRow` (the version row; a group's members with their
names, by group id; users by exact name), which bypasses `getGroupAccessFromGroupID`'s process-wide cache of every
group. Tests: `GroupReplaceSqlTest` (Oracle_IT, Oracle and PostgreSQL), `DocumentAccessResourceTest` (vcell-rest, with
the races and an equivalence run against the RPC calls).

Enforced in SELECT queries via `DatabasePolicySQL.enforceOwnershipSelect()`.

`/api/v2` decides reads with `org.vcell.access.AccessPolicy` (vcell-server; style guide §10.2-§10.4, §10.7)
instead: the same owner / public / group-member rule on BioModel and MathModel versions, written as bind-parameter
SQL; a simulation's results are readable through any readable document version that links it or one of its
children (`parentSimRef`, with the same owner: results are stored under the owner), or by the simulation's owner, never through `vc_simulation.privacy`, which is not maintained; admin is the `admins`
claim in `vc_specialusers` (`AccessPolicy.isAdmin`, the single admin check). A `vc_group` row for group 1
(private) grants nothing there. Decisions are cached per (caller, object) for 60 s. Its queries use the
`vc_biomodelsim_simref`, `vc_mathmodelsim_simref` and `vc_simulation_prntsimref` indexes (prod's names; DDL log
below).

Geometries and images (`canReadGeometry`, `canReadImage`; Phase 4 design Q-1) are read by their own owner, privacy
and group, or by reach through a readable document version:
- BioModel → `vc_biomodelsimcontext` → `vc_simcontext.geometryRef`;
- MathModel → `vc_mathmodel.mathRef` → `vc_math.geometryRef`;
- an image through `vc_geometry.imageRef`, either from a geometry readable by its own access or from one of those
  chains.

These are the legacy links (`GeometryTable.getParentsPermissionSQL`). Each rule runs in two steps, with bind
parameters:
1. the object's own row, a primary-key lookup;
2. only if that says no, one `UNION ALL` reach statement.

The reach statement uses the declared `geom_imageref`, `mathdesc_geomref`, `vc_simcontext_geometryref`,
`vc_bmsimcont_simcontextref` and `vc_mathmodel_mathref` indexes (the last three under prod's names). Oracle runs every
branch of the union, and would scan a table whose lookup is unindexed. The read-only check in the DDL log below ran on
prod on 2026-12-01: prod has all five, so no DDL was needed and endpoints may use these rules. Tests: `AccessPolicySqlTest`
(Oracle_IT, Oracle and PostgreSQL; with PostgreSQL plans and a comparison with the legacy geometry check),
`AccessPolicyWiringTest` (vcell-rest, `init.sql`). After the policy allows a
document, the v2 document status views list the simulations it links, with their owners, with `DocumentSimulationsDbDriver`
(one statement: `vc_biomodelsim` / `vc_mathmodelsim` by document key joined to `vc_simulation` and `vc_userinfo`, bind
parameters, no CLOB read); that read decides nothing about access.

After access is decided on the simulation a caller names, v1 and v2 stop, status, run-request reads and result reads
(export, field data from a simulation) use its **data simulation** (run-control design §2.9; starts always use the named
key): its `parentSimRef` when the parent row exists, has the same `ownerRef`, and the simulation was never started (no
`vc_simulationjob` row and no `vc_simrunrequest` row has its key), else itself; one hop (the save path never chains
parents). `DataSimulationDbDriver` holds this as one select-list expression over a `LEFT JOIN` to the parent row by
primary key, with two bounded `NOT EXISTS` probes served by `sim_job_task_unique` (leading `simRef`) and
`simrunreq_simref`; it is used by the one-simulation lookup and inside `DocumentSimulationsDbDriver`'s single
statement. Keys bound as numbers, no CLOB read, the same SQL on Oracle and PostgreSQL; no new index. Tests:
`DataSimulationDbDriverSqlTest` (Oracle_IT, Oracle and PostgreSQL, with plans). It decides nothing about access either.

Field data (`vc_externaldata`) is readable by its owner and admins only (`AccessPolicy.canReadFieldData`, DM-17). After
that check allows a read, `/api/v2`'s field data endpoints (field-values design §9 step 10) read the row's owner and
name with `FieldDataDbDriver.fieldData`: one primary-key lookup of `vc_externaldata` joined to `vc_userinfo` for the
owner's `userid`, a bound key, no CLOB read, the same SQL on Oracle and PostgreSQL, no new index. It decides nothing
about access. Tests: `FieldDataDbDriverSqlTest` (Oracle_IT, Oracle and PostgreSQL, with the PostgreSQL plan on both
primary keys) and vcell-rest's field data endpoint tests (PostgreSQL, `init.sql`).

The legacy RPC data reads use the same decisions (`org.vcell.access.RpcDataReadAccess`, vcell-server, called by vcell-api's
`RpcRestlet` before a call reaches the data service): `canReadResults` for each simulation a call names (a CSV export's
further simulations included), `canReadFieldData` for field data. The owner a call names locates the files, so it is
compared with the database's: for a simulation one primary-key lookup of `vc_simulation` joined to `vc_userinfo`
(`ownerRef`, `userid`; a bound key, the same SQL on Oracle and PostgreSQL, no new index), for field data
`FieldDataDbDriver.fieldData`. Owners never change, so they are cached (10 minutes, 10,000 entries) beside the policy's
own cache. Tests: `RpcDataReadAccessTest` (Fast) and `RpcDataReadAccessSqlTest` (Oracle_IT, Oracle and PostgreSQL).

The legacy RPC dictionary methods that return saved model content use the same decisions as their `/api/v2`
counterparts (`org.vcell.access.RpcDictionaryReadAccess`, vcell-server, called by `DatabaseServerImpl`):
`getReactionStepAsModel` returns a reaction's model only when `canReadPhysiology` allows the model the reaction belongs
to (one primary-key lookup of `vc_reactstep.modelRef`, then the policy), and otherwise answers as for an unknown
reaction; the species-name search of `getDatabaseSpecies` lists only the BioModel versions `listPredicate` (every scope)
allows, in one statement with an `EXISTS` per pattern on `vc_modelsc` (bound values, the same SQL on Oracle and
PostgreSQL, no new index). `getUserReactionDescriptions` and `getReactionStepInfos` apply the version's own access in
their SQL (`enforceOwnershipSelect` with the permission check on). Tests: `RpcDictionaryReadAccessSqlTest` (Oracle_IT,
Oracle and PostgreSQL) and vcell-rest's `RpcDictionaryReadAccessTest` (PostgreSQL, `init.sql`).

**Documents: owner, lists and support staff** (`AccessPolicy`; documents design §5.3, Q-12, build step 2). The four
document types are BioModel, MathModel, geometry and image versions (`vc_biomodel`, `vc_mathmodel`, `vc_geometry`,
`vc_image`). Everything below reads only the version row and `vc_group`, `vc_specialusers` and `vc_userinfo`, with bind
parameters, the same SQL on Oracle and PostgreSQL:

- **`isOwner(caller, type, key)`** is the one owner check for a change of a version (a new version of it, its delete):
  `SELECT 1 FROM <table> WHERE id = ? AND ownerRef = ?`, a primary-key lookup. Ownership is the row's `ownerRef`, never
  the owner named in a submitted document. Admins and support staff own only what they saved. Not cached; a change
  still re-checks against the row it locks in its own transaction.
- **`listPredicate(caller, type, alias, scopes)`** returns a boolean condition and its binds (`ListPredicate`: `Long`
  keys bound with `setLong`, `String` names with `setString`) for `SELECT … FROM <table> <alias> WHERE <condition> …`.
  It selects the versions the caller can read by the version's **own** access, as a union of the scopes asked for:
  `MINE` (`ownerRef = ?`), `PUBLIC` (`privacy = 0`), and `SHARED_WITH_ME` (another owner's version whose `privacy` is
  neither 0 nor 1, with an `EXISTS` on `vc_group` by `groupid` for a row of the caller). An anonymous caller gets
  `PUBLIC` only, and a set with no scope that applies is `1 = 0`. An admin gets a user's list (the admin read of every
  version is for single reads). Reach does not add a geometry or image to a list. With all three scopes the list equals
  `canReadVersion` on the version's own row; `DocumentAccessSqlTest` checks this for every caller and fixture version.
  The alias is checked to be a plain lower-case identifier not starting with `ap_` (the condition's own aliases);
  nothing else in the condition comes from the caller.
- **Support staff (Q-12).** A caller whose key has the `vcellSupport` claim in `vc_specialusers`
  (`AccessPolicy.isVCellSupport`, cached like `isAdmin`; never a claim on the `User` object) may also **read** a version
  whose group includes the support account, the `vc_userinfo` row whose `userid` is `VCellSupport` (bound by name;
  `userid` is unique): `privacy` neither 0 nor 1 and `EXISTS (… vc_group g WHERE g.groupid = d.privacy AND g.userRef IN
  (SELECT id FROM vc_userinfo WHERE userid = ?))`. **Extended to reach (decided 2026-12-09):** such a version counts
  as readable for support staff wherever a readable version counts, so every `canRead…` method applies it
  (`canReadVersion`, `canReadBioModel`, `canReadMathModel`, `canReadGeometry`, `canReadImage`, `canReadSimulation`,
  `canReadResults`), along the same links an ordinary reader follows: the simulations a shared BioModel or MathModel
  links and their results, its geometries and their images, and the image of a shared geometry. The support-staff
  caller's `SHARED_WITH_ME` lists such versions by their own row (lists have no reach). The SQL is the ordinary
  readable clause with one more bind: the group-member test becomes `(g.userRef = ? OR g.userRef IN (SELECT id FROM
  vc_userinfo WHERE userid = ?))`, still inside `privacy <> 1`, so a `vc_group` row for group 1 (private) grants
  nothing. It runs only after the ordinary decision said no and `isVCellSupport` said yes, so an ordinary caller's
  queries are unchanged; its decisions are separate cache entries and `accessChanged` forgets them like any other.
  Every one is a read: `isOwner` never includes it, so support staff never save, delete, share, curate, start or stop
  through it (those check the row's owner, or the owner or an admin). `canReadFieldData` never includes it (field
  data has no sharing). The legacy equivalent is `DatabasePolicySQL.getVTableDirectSelectClause`.

The list condition is one `OR` over `ownerRef` and `privacy`, so a full list reads the whole version table. The
declared schema has no index on `ownerRef` or `privacy` of the four version tables (documents design §12, finding 5);
the `SHARED_WITH_ME` probe uses `grp_grpid`, and the support account's lookup the unique index on `userid`. Whether a
list needs an index is decided with step 1's measurement of prod's indexes and step 5's keyset query; no DDL here.
Tests: `DocumentAccessSqlTest` (Oracle_IT, Oracle and PostgreSQL: the four types, owner, public, shared through a
group, not shared, admin, support staff and anonymous, each list scope), `DocumentAccessPolicyTest` (vcell-rest,
`init.sql`: a BioModel saved and shared with the support account through `DatabaseServerImpl`).

### Curation Status (VersionFlag)

Indicates model maturity, **not** access control:
- `VersionFlag.Current` (0) — normal working copy
- `VersionFlag.Archived` (1) — frozen, not deletable
- `VersionFlag.Published` (3) — published, not deletable, publicly accessible

**Operational tables like `vc_optjob` do not use privacy or curation status.** Access control is enforced at the REST layer by checking the `ownerRef` field.

### Administrative operations

An operation limited to administrators decides that on the server, from the database: the `admins` entries of the
special-users table (`DbDriver.getSpecialUsers`), matched by user key. The claims on a `User`/`SpecialUser` object that
arrived with a request are the caller's own statement and are never trusted for this. `DBTopLevel.mayRunTestSuiteOP` is
the pattern: test-suite operations (other than the geometry lookup any user may run) are allowed for the VCell test
account, which the desktop's testing framework uses, and for listed administrators.
The RPC method `getSimulationXML`, which the testing framework and admin tools call, is limited the same way
(`DatabaseServerImpl.requireSimulationXmlAccess`, admin from `AccessPolicy.isAdmin`), and returns only a simulation the
caller can read (`AccessPolicy.canReadSimulation`: its owner, or a reader of a BioModel or MathModel version that links
it). In-process services load a simulation without that check (`DatabaseServerImpl.loadSimulationXML`).

For `/api/v2`, the check is `AccessPolicy.isAdmin` (`org.vcell.access.AccessPolicy`, vcell-server): all `/api/v2` admin
checks go through it. Admin status is cached for 60 s, so granting or revoking admin takes effect within a minute
(accepted by the lead architect 2026-11-30). Sched's per-scan exemption (`RunRequestProcessor.isAdmin`) and v1's usage
summary (`AdminRestService`) keep their own checks until changed under the sched review gate or retired with v1
(style guide §10.7).

**Reading the claims for display.** `AccessPolicy.rolesOf` returns every claim a caller holds (for
`GET /api/v2/users/me`); it shares `isAdmin`'s and `isVCellSupport`'s cache entries (one per caller and claim, read
with one query on a cold cache) and authorizes nothing. `AccessPolicy.rolesChanged` forgets one user's cached claims in
this process.

**Who may read the table.** Over RPC (`getSpecialUsers`), a caller gets only their own entries: the api pod's handler
(`RpcRestlet` → `RestDatabaseService.getSpecialUsers`) filters the table by the caller's key with
`DbDriver.onlyEntriesOf`. In-process readers (sched's dispatch rules, vcell-admin) still read the whole table through
`DatabaseServerImpl.getSpecialUsers`, unchanged.

## Images Shared by Geometries (`vc_image`)

One `vc_image` row can be referenced by many `vc_geometry` rows, both within one BioModel version
(every application has its own geometry) and across versions and models. An image is therefore shared
data: deleting one is guarded by `failOnExternalRefs`, which refuses while any geometry still points at it.

`ServerDocumentManager.saveBioModel` writes one row per *image*, not per application. VCML inlines a full copy
of the geometry, image included, into every application, so a never-saved image arrives as N distinct but equal
`VCImage` objects. Within a single save, a never-saved image is matched to one inserted earlier in the same save
when all of these hold:

- the name as submitted is equal (a missing name and an empty name are the same; the match is made before
  `fixNullImageName` or the unique-name rename, so unnamed copies also match);
- the description is equal;
- the content is equal: extent, size (x, y, z) and pixel bytes (`VCImage.compareEqual(other, 3, true)`);
- the pixel classes are equal one for one **in order**, by name and pixel value. `VCImage.compareEqual` ignores
  pixel class names and matches classes as an unordered set, but `GeometrySpec.setImage` rebinds subvolumes to
  pixel classes by position, so merging copies that differ in either would corrupt the geometry. This extra
  check lives in `isCopyOf`, not in `VCImage.compareEqual`.

Anything else keeps its own row. The match only spans one save; an image that already has a key is unchanged.

The roughly 944 duplicate rows already in production stay until the geometry plan's cleanup
(`docs/geometry-memory.md`). The change adds no DDL; it only stops new duplicates.

## Summary: Creating a New Operational Table

To add a new table following VCell conventions (e.g., `vc_optjob`):

1. **Create `OptJobTable extends Table`** in `cbit.vcell.messaging.db` or `cbit.vcell.modeldb`
   - Declare all fields as `public final Field`
   - Implement `getSQLValueList()`, `getSQLUpdateList()`, `getOptJobStatus(ResultSet)`
   - Add a `public static final OptJobTable table` singleton

2. **Create or extend a DbDriver** with INSERT/UPDATE/DELETE/SELECT methods
   - Use `Table.getSQLColumnList()` and `getSQLValueList()` for INSERT
   - Use `getSQLUpdateList()` for UPDATE
   - Use `getOptJobStatus(ResultSet)` for SELECT
   - Use `keyFactory.getNewKey(con)` for key generation

3. **Add methods to AdminDBTopLevel** (or create a new TopLevel) with connection + retry pattern

4. **Add public methods to DatabaseServerImpl** wrapping the TopLevel calls

5. **Register in `SQLCreateAllTables.getVCellTables()`** — add the table singleton to the array (see below)

6. **Regenerate `init.sql`** using `AdminCli db-create-script` (see below)

7. **Create Oracle DDL** for production deployment (manual migration)

## Authoritative Table Registry

`SQLCreateAllTables.getVCellTables()` in `vcell-server` returns the authoritative list of all active tables in the database. Every table must be registered here — this array drives:

- DDL script generation (`db-create-script`)
- Schema comparison (`db-compare-schema`)
- Full database creation/destruction (`destroyAndRecreateTables`)

Tables are ordered by dependency (referenced tables before referencing tables) so that `CREATE TABLE` and `DROP TABLE` (in reverse) respect foreign key constraints.

**When adding a new table**, insert it at the appropriate position in the array, after any tables it references via foreign keys.

**Indexes.** `Table.getCreateSQL()` emits no indexes, and Oracle and PostgreSQL don't index a foreign key by
themselves. A table that needs indexes (every new table with a foreign key does, see "Shared database" rule 3)
declares them as `CREATE INDEX` statements, as `SimRunRequestTable.getCreateIndexSQL()` does, and
`SQLCreateAllTables` writes them into the creation script and runs them in `destroyAndRecreateTables`.

## Database Utilities (AdminCli)

The `vcell-admin` module provides CLI commands (PicoCLI) for database management. These are in `org.vcell.admin.cli.db`.

### `db-create-script` — Generate DDL from Table definitions

Generates a SQL creation script from the Java `Table` definitions registered in `SQLCreateAllTables.getVCellTables()`. This is the canonical way to produce `init.sql` for test/dev PostgreSQL databases.

```bash
AdminCli db-create-script \
  --database-type=postgres \
  --bootstrap-data=false \
  --create-script=vcell-rest/src/main/resources/scripts/init.sql
```

**Options:**
| Option | Description |
|--------|-------------|
| `--database-type` | `oracle` or `postgres` (required) |
| `--create-script` | Output file path (required) |
| `--bootstrap-data` | `true` to include INSERT statements for seed users, groups, API client (required) |
| `-d, --debug` | Enable debug logging |

**What it generates:**
1. `CREATE TABLE` statements for every table in `getVCellTables()` (in dependency order)
2. `CREATE VIEW public.dual` (PostgreSQL ORACLE compatibility)
3. `CREATE SEQUENCE newSeq`
4. `CREATE INDEX` statements for performance-critical lookups
5. (If `--bootstrap-data=true`) INSERT statements for void/admin/test/support users, private/public groups, available status, and default API client

**Important:** The `init.sql` file used by Quarkus testcontainers (`vcell-rest/src/main/resources/scripts/init.sql`) has two sections:

1. **Generated DDL** (tables, view, sequence, indexes) — produced by `db-create-script --bootstrap-data=false`. The Java `Table` classes are the source of truth for this section. Do not hand-edit it.
2. **Hand-maintained seed data** (INSERT statements) — test fixtures for users, groups, identities, special users, API client, and publications required by Quarkus tests. This section is maintained manually and is not generated by `db-create-script`.

When updating `init.sql`, regenerate only the DDL portion and preserve the seed data INSERTs.

### `db-compare-schema` — Compare live database against Table definitions

Compares the schema of a running database against the Java `Table` definitions. Useful for verifying that a deployed database matches the expected schema, or for identifying drift after manual DDL changes.

```bash
AdminCli db-compare-schema
```

Requires database connection properties to be configured (via environment variables or `PropertyLoader`). Uses `CompareDatabaseSchema.runCompareSchemas()` to introspect the live database and diff against `getVCellTables()`.

**Options:**
| Option | Description |
|--------|-------------|
| `-d, --debug` | Enable debug logging |

### `db-destroy-recreate` — Drop and recreate all tables (interactive)

**DESTRUCTIVE.** Drops all tables, sequences, and views, then recreates them. Prompts via Swing dialog for confirmation. Only for development use.

## Schema Change Workflow

When modifying the database schema (adding tables, columns, or indexes):

1. **Edit the Java `Table` class** — add/modify `Field` declarations
2. **Register new tables** in `SQLCreateAllTables.getVCellTables()` if not already present
3. **Regenerate `init.sql`:**
   ```bash
   AdminCli db-create-script --database-type=postgres --bootstrap-data=false \
     --create-script=vcell-rest/src/main/resources/scripts/init.sql
   ```
4. **Verify** with `db-compare-schema`. It compares the software's tables and columns with the live
   database. It reports tables missing from the database, but **not extra tables, and not indexes**.
   Check an index directly (`ALL_INDEXES` on Oracle), read-only, with a non-service account.
5. **Create the Oracle DDL** (`CREATE TABLE`, `ALTER TABLE`, `CREATE INDEX`) for the shared database, and
   follow "Shared database" below before running it. Record it in the "Shared-database DDL log" at the end of
   this document, marked not applied until it has been.

## Shared database

_Rule agreed with the lead architect, 2026-11-30._

**Dev, stage and prod use one database.** Services in all three namespaces connect to the same `VCELL`
schema on the production Oracle (vcell-fluxcd `kustomize/config/{dev,stage,prod}/shared.env`); there is no
separate dev or stage schema. So prod never sees dev's or stage's APIs, but it reads everything they write,
and these rules apply to a release on stage as much as to one on dev. Sites keep their rows apart by `serverID` where a table has one (`vc_simulationjob`); most
tables, simulations and models included, are shared outright.

1. **Schema changes to existing tables are additive only.** New tables, or new nullable columns that prod's
   release ignores. No renames, no dropped or retyped columns, no new `NOT NULL` or `CHECK` constraints on
   existing tables.
2. **Write only values prod's release can read.** No new `schedulerStatus` codes, no new `statusMsg`
   formats, no new meanings for existing columns.
3. **New tables never block prod's writes.** Their foreign keys into existing tables either cascade or
   don't exist, and every foreign key is indexed, because Oracle locks the child table on a parent delete
   when the key isn't indexed.
4. **Every DDL statement is a change to prod's database.** It needs the lead architect's explicit OK
   before it runs. That includes `CREATE INDEX` on an existing table (a plain build on prod's SE2, which blocks DML on
   that table while it runs, so pick a quiet time). It runs as
   the `vcell` schema owner, because the service accounts have no `ALTER`. It is recorded in this document,
   and applied before any image that depends on it.

   **Before asking for the OK, rehearse the exact script on the Oracle test container.** The `Oracle_IT`
   tests create tables from the Java `Table` definitions, not from the hand-written statements that will run
   on prod, so those statements are otherwise never executed until the real run. Rehearse on the same image
   the tests use (`gvenzl/oracle-free:23-slim-faststart`):

   1. Start a throwaway container, for example
      `docker run -d --name ddl-rehearsal -e ORACLE_PASSWORD=x -e APP_USER=vcell -e APP_USER_PASSWORD=x gvenzl/oracle-free:23-slim-faststart`.
      Wait for `DATABASE IS READY TO USE` in `docker logs`.
   2. As `system`, create `vcell_role`. As `vcell`, create minimal stand-ins for every parent table the
      script references, with just their primary keys (for example `CREATE TABLE vc_simulation(id integer PRIMARY KEY)`).
   3. Run the **exact** apply script as `vcell` in `sqlplus` inside the container, with
      `WHENEVER SQLERROR EXIT FAILURE`. Its pre-checks and read-only post-checks must show the expected
      results.
   4. Create a `vcell_service` stand-in that has only `vcell_role`. As that user, insert rows, then delete their
      parent rows. This proves the role grants work and that cascades never block a delete prod makes
      (rule 3).
   5. Run the undo statement and check the object is gone. Then remove the container.

   Report the rehearsal's output with the request for the OK. The container runs Oracle 23 Free. If a script
   uses anything newer than long-standing syntax, check it against prod's Oracle version too.
   Prod is Oracle 19c SE2: no Enterprise-only features (e.g. `ONLINE` index builds); the Free 23 rehearsal
   image won't catch them, so check the edition explicitly.
   First done for `vc_simrunrequest` (2026-11-30).

   **How to run it on the shared database: as SYSDBA, with OS authentication, inside the container.** The
   database runs in the `oracle-database` container on the host `vcell-oracle` (`docker/README_Oracle.md`).
   `sqlplus / as sysdba` inside that container needs no password, so there is no risk of locking out the
   `vcell` owner with a mistyped one.
   - Write the script for that route:
     - take the PDB as an argument (`ALTER SESSION SET CONTAINER = &1;`, run with `ORCLPDB1`), so the
       rehearsal can pass `FREEPDB1` and run identical text;
     - qualify every name with `VCELL.` (objects created that way are owned by `VCELL`, in its tablespace);
     - check with `DBA_*` views filtered on `owner = 'VCELL'`;
     - stop at the first error (`WHENEVER SQLERROR EXIT FAILURE ROLLBACK`).
   - Rehearse it as `sysdba` on the test container (steps 1–5 above). Include the service-account check with
     the README's logon trigger, because the services use unqualified names.
   - Run it:
     - copy the script to the host;
     - `sudo docker cp <script> oracle-database:/tmp/`;
     - `sudo docker exec -it oracle-database sqlplus / as sysdba @/tmp/<script> ORCLPDB1`.
   - Clean up with `sudo docker exec -u root oracle-database rm /tmp/<script>`. `docker cp` leaves the
     file owned by root, and `/tmp` is sticky.
   - Mark the entry below as applied, with the date.
5. **Inserts that reference shared rows can lose a race with prod's cleanup.** Prod's sweep may delete a
   simulation between a lookup and an insert that references it, the ORA-02291 pattern. Map that
   foreign-key failure to "not found", never to an internal error.
6. **Retired features keep their tables and rows** (dictionary, testing framework; lead architect 2026-12-01);
   retiring code never drops data.

### Character set

_Checked 2026-12-11 (`nls_database_parameters`, Oracle 19c SE2)._

The shared database has `NLS_CHARACTERSET = WE8MSWIN1252` and `NLS_NCHAR_CHARACTERSET = AL16UTF16`. **VARCHAR2 and
CLOB columns hold only the characters of Windows-1252** (ASCII plus 123 others, such as `µ ² ³ é – ™ €`). Oracle
replaces any other character on write, silently: with `¿` (byte 191), or with a "best-fit" lookalike (a superscript
`⁶` becomes `6`, Greek `μ` U+03BC becomes the micro sign `µ` U+00B5). The original text is gone, and a lookalike is
not even visibly damaged. Only `NCHAR`/`NVARCHAR2`/`NCLOB` columns hold all of Unicode; VCell has none.

**Text written to an Oracle text column must be Windows-1252, with everything else escaped** in a form that the
reader decodes:

- **XML** (VCML and other documents): `org.vcell.util.xml.Cp1252CharRefs.escape` writes each character outside
  Windows-1252 as a decimal numeric character reference (`&#8315;`). Any XML parser turns it back into the character,
  so nothing changes on the read side. ASCII and Windows-1252 text is returned unchanged (the same instance), so it
  is stored byte for byte as before. Apply it on the Oracle branch only: PostgreSQL is UTF-8.
  Written this way: the cached VCML (`DbDriver.insertVersionableXML`) and the VCMetaData
  (`VCMetaDataTable.insertVCMetaData`). Test: `VcmlCp1252SaveSqlTest` (`Oracle_IT`).
  Not yet: the smaller XML fragments in relational columns (application components, analysis tasks, output
  functions, diagrams, rule-based model XML). They hold mostly identifiers, but a save re-reads them into the cached
  VCML, and a cache rebuild reads them, so free text in them is still lost.
- **JSON** (`cbit.vcell.modeldb.AsciiStoredText.json`, the lead architect's ruling, 2026-12-11): every character
  above U+007F escaped as `\uXXXX`, one escape per UTF-16 unit, so a surrogate pair is two. The stored text is pure
  ASCII, and a JSON parser reads back the original strings exactly. A hash of such a value is taken over the stored
  form. Written this way: `vc_exportjob.request`; `vc_eventlog.payload` (`EventLogDbDriver`, on both databases; the
  readers parse it with Jackson, so nothing changes on the read side; round 11, 2026-12-11).
- **Plain text in a new column** (`AsciiStoredText.encodeText`/`decodeText`): the same `\uXXXX` escape, also for
  control characters other than tab and line breaks (PostgreSQL refuses U+0000), with a backslash doubled. A cap
  applies to the stored form (`truncateEncoded`), never inside an escape or between the halves of a surrogate pair;
  since the form is ASCII, its length in characters is its length in bytes. Written this way:
  `vc_exportjob.problem`; `vc_announcement.message` (`AnnouncementDbDriver`, on both databases, decoded on read;
  round 11, 2026-12-11). Tests: `ExportJobSqlTest` and `EventLogSqlTest` assert, on both databases, that the stored
  text is pure ASCII; `AsciiStoredColumnsTest` (Fast) checks what the event-log and announcement drivers bind.
- **Plain text in existing columns** (names, version annotations, publication fields, …): no escaping yet. These columns lose characters
  outside Windows-1252 today, and a save re-reads several of them (the version annotation, i.e. the description,
  among others) into the cached VCML it writes. Escaping them needs a decode on every read path and room for the
  longer text in `VARCHAR2(4000)` columns; it is an open item, not a pattern to copy. _Deferred to after Jan 5
  (lead architect, 2026-12-11; #2568)._
- A new column that must hold arbitrary Unicode can instead be `NVARCHAR2`/`NCLOB` (a schema change: rule 4).

Byte-length checks against Oracle are in Windows-1252 bytes (one per character). The `Oracle_IT` image
(`gvenzl/oracle-free`) is AL32UTF8 and cannot be created with another character set, so a round trip on it proves
nothing about this: a test must assert that what was sent to the column is all Windows-1252.

Columns written before this rule count bytes of UTF-8 (`vc_simrunrequest.detail`). Their byte bounds hold on prod,
since Windows-1252 uses at most as many bytes as UTF-8, but characters outside Windows-1252 in them are lost there.
Whether a writer can put such characters into them has not been checked; a writer that may carry user text follows
the rules above. `vc_eventlog.payload` and `vc_announcement.message` were in this list until round 11 (2026-12-11),
when they moved to the escaped forms above: escaping makes a character outside ASCII 6 bytes (an emoji 12), so their
4,000-byte bounds are now measured on the stored form. Rows written raw before that read back as they were, except
that a `\\` or `\uXXXX` sequence in an old announcement is decoded.

### Cached VCML (vc_biomodelxml, vc_mathmodelxml)

_Decided by the lead architect, 2026-11-30._

`vc_biomodelxml` and `vc_mathmodelxml` (`BioModelXMLTable`, `MathModelXMLTable`) keep the full VCML of each saved
document version. `ServerDocumentManager` writes the row when the version is saved, or on its first read if it is
missing (`insertVersionableXML`). `DBTopLevel.getBioModelXML` / `getMathModelXML` serve it after a permission check
against the version tables (`getVersionableInfos`).

- **The cached VCML is not authoritative for permissions or curation.** The VCML holds a `<Version>` element with
  the document's GroupAccess and version flag, as they were when it was saved. Access (owner, `privacy`, `vc_group`)
  and curation status come only from the relational rows. Sharing changes (`DbDriver.groupSetPublic`,
  `groupSetPrivate`, `groupAddUser`, `groupRemoveUser`) do not clear the cache, and that is acceptable. Every
  reader is then served the access of the save until something deletes the row (`SharingCharacterizationTest`,
  vcell-rest). `/api/v2`'s sharing write (`DbDriver.groupReplace`) does delete the version's row, after its
  conditional `UPDATE … SET privacy` and in the same transaction, so the cached VCML shows a v2 change at once
  (except that a reader whose cache refill read the old rows before the change committed can still write the old
  VCML back after it: the stale-refill window of a concurrent cache writer); a replace that changes nothing leaves
  it. Who may read the version is decided by `AccessPolicy`, whose decisions are cached per pod for 60 s: the pod
  that made the change forgets its decisions about the version at once (`AccessPolicy.accessChanged`, round 8), but
  **other vcell-rest pods can serve the old decision for up to 60 s**, so a revoked share can still be read there
  for up to a minute. `/api/v2` never decides or reports access or curation status from cached VCML.
- **Saved document versions are immutable.** A saved version's model content is not edited in place; a change is a
  new version. An exception needs a very good reason and the lead architect's agreement first, and the edit must
  clear or rewrite the matching XML row in the same transaction. Precedent: `DbDriver.curate` deletes the XML row
  after changing the version flag, inside `DBTopLevel.curate`'s transaction.
- **An in-place edit is a compare-and-set on the value it read.** Between reading a row and updating it, another
  writer can change it (a curator publishing while the owner archives). The `UPDATE` must carry the value read as a
  condition and check the row count; 0 rows means a concurrent change, and the edit is refused (thrown, so the
  transaction, including the XML delete, rolls back), never applied over the other writer's value. `DbDriver.curate`
  does this with `updateVersionFlagIfUnchanged` (`AND versionFlag = <the flag read>`; the retired value 2 counts as
  current), added in #2351; RPC `curate` and v2's `PUT …/curation-status` share it, and v2 answers a lost race by the
  state now stored (`archived`: 200; `published`: 409 `curation-transition`). Tests: `DocumentCurationRowSqlTest`
  (`Oracle_IT`, Oracle and PostgreSQL) and the race tests of `CurationStatusResourceTest` (PostgreSQL).
- **The curator's publish follows both rules** (`DbDriver.publishDirectly`, v1 `PUT /api/v1/publications/{id}/publish`
  and the legacy v0 publication resource; API v2 step 4b). Its precondition, not a single value read, is the
  condition: per version, `UPDATE … SET versionFlag = Published WHERE id = ? AND privacy = 0 AND versionFlag IN
  (Archived, Published)`, one row expected, then the version's XML row is deleted; a version made private or
  un-archived after the check matches no row, and the whole publish (every version's update and delete) rolls back
  in `DBTopLevel.publishDirectly`'s transaction. It writes `versionFlag` only, never `privacy`. Tests:
  `PublishDirectlySqlTest` (`Oracle_IT`, Oracle and PostgreSQL) and `PublishModelsTest` (PostgreSQL, with the race).
- **A check done at read time is repeated in the `UPDATE`.** The RPC sharing calls (`DbDriver.groupSetPrivate`,
  `groupSetPublic`, `groupAddUser`, `groupRemoveUser`) refuse a published version in `permissionInit`; their final
  `UPDATE … SET privacy` also carries `AND versionFlag <> Published` (`updatePrivacyUnlessPublished`, bind
  parameters) and checks the row count, so an owner's sharing change that loses the race to a curator's publish is
  refused ("Cannot change permission of PUBLISHED documents") instead of leaving the version published and not
  public. Tests: `SharingPublishRaceTest` (PostgreSQL) and `PublishDirectlySqlTest` (`Oracle_IT`). v2's
  `groupReplace` carries the same condition and also `AND privacy = <the value read>`, a compare-and-set: a lost race
  to a publish is `409 document-published`, to another sharing change `412` (with `If-Match`) or a re-read and retry
  (without); nothing of the lost attempt is kept (`DocumentAccessResourceTest`, `GroupReplaceSqlTest`).
- **`privacy` is a group id from the key sequence**: read it as a long (or `BigDecimal`), never an int, which can
  wrap a group id to 0 (public).

### Event log (vc_eventlog)

_Proposal #2300 (`docs/sched-event-log-proposal.md`), defaults approved by the lead architect 2026-12-01. Store built in
step 3a (#2334); the cleanup job in step 3c; nothing writes it until 3b (sched)._

`vc_eventlog` (`EventLogTable`, `EventLogDbDriver`, `AdminDBTopLevel`) holds the notifications v2 clients poll
(`docs/api-v2-run-control-design.md` §3). Events are notifications; the resources are the truth.

- **Written with the status, never instead of it.** `AdminDBTopLevel.insertSimulationJobStatus` /
  `updateSimulationJobStatus` with a `JobEvent` write the job row and its event in one transaction. The event insert
  is the last statement, behind a savepoint: if it fails, it is rolled back to the savepoint, logged at `ERROR` at
  most once a minute (`EventLossLog`), and the status commits without it. The savepoint is what makes this work on
  PostgreSQL, where a failed statement aborts the transaction (without it the commit silently rolls the status back).
  A refused (done-row) update writes no event.
- **A slow event insert fails too.** The job-event insert, and no other statement of the status write, has a query
  timeout (`vcell.eventlog.insertTimeoutSeconds`, default 2 s; proposal §3.7, approved 2026-12-01), so a lock wait on
  `vc_eventlog` or on the owner's `vc_userinfo` row (DDL, a cascading user delete) cannot hold the job row's lock and
  sched's per-job monitor. A timeout is a lost event like any other. It surfaces as `ORA-01013`
  (`SQLTimeoutException`) on Oracle, which undoes the statement alone, and as SQLState `57014` on PostgreSQL, which
  aborts the transaction until the rollback to the savepoint (`SchedEventLogSqlTest` shows both). **On Oracle a
  cancel interrupts a lock wait only as an out-of-band break**: with `DISABLE_OOB=ON` (server `sqlnet.ora`), the
  client's `oracle.net.disableOob`, or a network path that drops TCP urgent data, the timeout never fires and the
  insert waits as before (proposal §3.7). A late or stray cancel never fails the status write: with breaks off and
  in 300-write races around the timeout on both databases, every status committed (proposal §3.7, R1 and R2).
- **The owner comes from the database.** The job-event insert is one `INSERT ... SELECT` from `vc_simulation`, so the
  event reaches `vc_simulation.ownerRef` whatever user the status names, and a simulation deleted meanwhile inserts
  nothing (no foreign key to `vc_simulation`, so never ORA-02291). Other writers pass an explicit owner, or `NULL`
  for every user.
- **The payload is `VARCHAR2(4000)`, bounded by the writer** (the lead architect's decision, 2026-12-01: CLOBs are
  expensive when not needed). `EventLogDbDriver` stores the payload as ASCII JSON ("Character set"), and refuses one
  whose stored form is over 4,000 bytes before any SQL runs (`EventPayloadTooLargeException`); in a status write that
  is a lost event like any other. The stored form is ASCII, so its bytes are its characters on both databases (before
  round 11 the check counted bytes of UTF-8, since Oracle's `VARCHAR2(4000)` counts bytes and PostgreSQL's
  `varchar(4000)` characters). The writers measure the same stored length: sched's `JobEventWriter` truncates the
  event's message, and `EventLogPayloads.exportJob` shortens or drops the location, so the serialized event fits.
- **Sites stay apart.** The poll filters on `serverID`, and the cleanup deletes only its own site's rows
  (`eventlog_site_insertdate`), so dev's retention never deletes prod's events.
- **The cleanup (3c)** is vcell-rest's `EventLogCleanup`: every 15 minutes (`vcell.eventlog.cleanup.every`, `off`
  disables it) it deletes this site's (`vcell.server.id`) events older than `vcell.eventlog.cleanup.retention` (24 h),
  `vcell.eventlog.cleanup.batchSize` (10,000) rows per transaction, until none remain. **A batch limit on Oracle is
  `ROWNUM`, not `id IN (SELECT ... FETCH FIRST n ROWS ONLY)`:** the `ROWNUM` form finds its rows in
  `eventlog_site_insertdate` alone; the `IN` form, whenever a batch is full, hash-joins against a full scan of the whole
  table on every batch (measured in 3c; plans in the 3c PR). PostgreSQL has no `ROWNUM` and keeps the `IN` form.
  `EventLogSqlTest` checks the Oracle plan as Oracle runs it with production's binds (`V$SQL_PLAN`, not `EXPLAIN PLAN`,
  which cannot see the batch size that decides the plan).
- **One time zone for every writer and the cleaner: America/New_York.** `insertDate` is the database's
  `current_timestamp` in the writer's session time zone, stored as a zone-less wall-clock time; the cleanup cutoff is
  bound as a wall-clock time in the cleaner's JVM zone; both JDBC drivers take the session zone from the JVM's default.
  So all writers (sched, and later the export pod and vcell-rest) and the cleaner (vcell-rest) must run with the JVM
  time zone America/New_York, or retention is off by the offset (`EventLogSqlTest` shows it). Met since #2335
  (8.3.7.02): the vcell-rest image sets `-Duser.timezone=America/New_York` and `TZ`; before it, dev's `rest` pod ran
  UTC while `sched` ran America/New_York.
- **The poll (step 7) is two index ranges.** `EventLogDbDriver.getEventsAfter` reads `ownerRef = ? AND id > ?` and
  `ownerRef IS NULL AND id > ?` as two `ORDER BY id FETCH FIRST n` branches of a `UNION ALL`, so each is a range of
  `eventlog_owner_id` that stops after `n` rows. The 3a form, `(ownerRef = ? OR ownerRef IS NULL)`, got a primary-key
  range with owner and site as filters (or, with other statistics, an OR-expansion without a per-branch stop: 10,201
  rows read for a page of 101 when one user owns 40% of the events). Bind the owner as a `long`: PostgreSQL compares a
  `bigint` column with a `numeric` parameter by casting the column, which uses no index.
- **The reader and the cleaner use one clock** (step 7, review of #2340): the reader's settle window and cursor age and
  the cleanup's cutoff (`EventLogCleanup`) are all measured on the database clock (`AdminDBTopLevel.databaseNow()`),
  read in the JVM's zone as `insertDate` is. The reader's retention (`vcell.eventlog.retention`, 23 h 59 min) must stay
  at least a minute under the cleanup's (`vcell.eventlog.cleanup.retention`, 24 h); vcell-rest refuses to start
  otherwise (`EventLogSettingsCheck`).
- **Other writers** (step 7): the export pod writes `export-job` events with an explicit owner (the requester) through
  `AdminDBTopLevel.insertEvent(..., logFailure = false)`, each in its own transaction, on one writer thread outside the
  export controller's lock; the announcement endpoints write `announcement` events
  (owner `NULL`) in the same transaction as their `vc_announcement` change, strictly (both or neither).

### Announcement (vc_announcement)

_Step 7 of the run-control design (§3.2, §3.8)._ `vc_announcement` (`AnnouncementTable`, `AnnouncementDbDriver`,
`AdminDBTopLevel.replaceAnnouncement` / `deleteAnnouncement`) keeps each site's current announcement to all users, at
most one row per site (`announcement_site`, unique on `serverID`), so a client that starts later than the event log
reaches back still reads it. No foreign key. The message is limited by the writer to 1,000 characters without control
characters (other than tab and line breaks). It is stored escaped as ASCII (`AsciiStoredText.encodeText`, decoded on
read: "Character set"), so `AnnouncementMapper` also refuses (`too-long`) a message whose stored form, or its event's
payload, is over 4,000 bytes; a message of 1,000 ASCII characters always fits, one of mostly non-ASCII characters
may not (700 arrows are 4,200 bytes as stored). `AnnouncementDbDriver` checks the stored length again before any SQL.
A replace is an `UPDATE` of the site's row, or an `INSERT` when there is none; two concurrent first inserts for one site
are refused by the unique index, which fails the second request.

### Export jobs (vc_exportjob)

_Exports design EX-3, EX-4, EX-5, EX-9 (`docs/api-v2-exports-postprocessing-design.md` §4.4); applied to the shared
database 2026-12-11 (DDL log below); written by `ExportJobsService` (rest-data, X1) since build step 5._ `vc_exportjob` (`ExportJobTable`, `ExportJobDbDriver`,
`ExportJobDBTopLevel`) holds one row per `/api/v2` export: rest-data inserts it when it accepts an export, the export pod
moves it through `started`/`progress` to `completed` or `failed`, and the status read and the download read it.

- **Ids are not from `newSeq`.** They are 63-bit positive `SecureRandom` values (`JobRequest.newExportJobId`, EX-4): the
  id names the output file, so it must not be guessable, and it must not collide across sites. `create` draws again
  when an id is taken by any site's row.
- **The idempotency key is never NULL.** The unique index is `exportjob_owner_key (ownerRef, serverID,
  idempotencyKey)`. **Oracle treats two rows with the same non-null members of a composite unique key and a NULL in the
  rest as duplicates** (PostgreSQL does not: its NULLs are distinct), so a nullable key would refuse a user's second
  export sent without one, on Oracle only. A row without a client key stores `ExportJobTable.noKey(id)` (`"none <id>"`):
  unique per row, and never equal to a client key, which is 1 to 200 visible ASCII characters with no space.
  `ExportJobSqlTest` shows the difference between the databases as a negative control.
- **The key window is 24 h on the database clock.** A key used within it answers the same job (the caller compares
  `requestHash`); after it, `create` releases the old row's key (rewritten to `noKey`, the job is kept) in the same
  transaction as the new insert. A concurrent create with the same key that commits first makes the second a replay
  of it (the unique index decides).
- **The active limit** (CD-93: 4 per user) counts this user's `assembling`/`started`/`progress` rows of this site
  changed within a stale time (5 h: the 4 h export timeout plus an hour), so a job whose export pod went away cannot
  hold a slot for ever. It is read without a lock before the insert: exact for one request at a time, a bound on a
  user's concurrent requests.
- **Final is final.** `completed` and `failed` are guarded in the `UPDATE`'s WHERE clause ("Conditional UPDATE"), so a
  late progress never moves a finished job back. An unknown stored state reads as `UNKNOWN`.
- **The export pod claims a job before running it.** `claim` moves a row from `assembling` to `started` only if it is
  still `assembling` (a conditional update; one row or none), and the pod runs the export only when its claim moved
  the row. So of two deliveries of one request only one runs, and a job that rest-data failed meanwhile (its request
  could not be queued in time, but the broker delivered it later) is never run.
- **rest-data fails a job only while it is unclaimed.** When its publish does not confirm, `failIfUnclaimed` fails
  the row only if it is still `assembling`; if the pod has claimed it meanwhile (the broker delivered), the job is the
  pod's and X1 answers `202`.
- **Stuck jobs are failed, never deleted.** The export pod's sweep (`failStale`, every 10 minutes) fails this site's
  `assembling`/`started`/`progress` rows unchanged for the export timeout plus an hour (on the database clock): a
  pod restarted mid-export, a lost or expired message, a lost final update. Another site's rows are never touched.
- **Inserts lose races with prod's cleanup as "not found".** A foreign-key failure on insert (the user or a simulation
  deleted meanwhile, ORA-02291 / `23503`) is `ReferenceGone`, never an internal error (rule 5).
- **`request` is a CLOB** (`text` on PostgreSQL), written with `setCharacterStream`. It holds the request body (at most
  the 256 KB body cap), which the download reads back to re-check access on every simulation the export read (EX-7).
- **`request` and `problem` are stored as pure ASCII** ("Character set": prod is WE8MSWIN1252; ruling 2026-12-11):
  - `NewJob` stores the request as `AsciiStoredText.json`, and the driver refuses a non-ASCII request.
  - `requestHash` is the SHA-256 of that stored form, and an idempotent replay compares it.
  - `problem` (`VARCHAR2(1024)`) is `AsciiStoredText.encodeText`, cut to 1,024 characters of the encoding, never
    inside an escape or a surrogate pair. Reads decode it.
  - `fileName` is generated by the export pod (`<id>.<ext>`, or an N5 container's random hex key) and must be ASCII;
    `complete` refuses any other.
- **Dates** are the database's `current_timestamp` (`createDate`, `updateDate`) or bound as `LocalDateTime`
  (`expireDate` = completion + 30 days; the cleanup's cutoff), read as `LocalDateTime`, the event log's time-zone rule.
- **Sites stay apart** (`serverID`): reads, the active count, the key and the row cleanup are per site. The row cleanup
  (`deleteCreatedBefore`, 90 days, EX-9) uses `exportjob_site_created` and `ROWNUM` on Oracle, as the event log's.
- **Every foreign key cascades and is indexed** (rule 3): `ownerRef` by the unique index's leading column, `simRef`
  and `dataSimRef` by their own.
- **The retention sweep is driven by this site's rows** (`ExportV2RetentionSweeper` in the export pod, design §4.5;
  off by default, when it only reports; never on without the lead architect's OK). The v2 export directory is one
  volume for every site, so the rows, not the directory, say what may go. `getExpired` lists this site's completed
  rows past `expireDate` that still have a `fileName`, except one format (N5's, whose container is elsewhere), oldest
  expiry first, at most `limit` rows (`FETCH FIRST ? ROWS ONLY`, a bind on both databases, as the event-log poll's);
  every value is a bind. After removing `<v2-dir>/<id>/` the sweep calls `markFileRemoved`, which clears the name
  (keeping `expireDate`, so the download answers `410`), guarded on `state = 'completed'` and the file name, so the
  next call reaches the following rows. The query filters on `serverID` (the leading column of
  `exportjob_site_created`) and needs no new index: rows are kept 90 days. A row deleted before its file (a cascade,
  or the 90-day cleanup) is not listed, and **its directory is left**: the sweep never walks the directory, since a
  directory without a row may be another site's. `ExportJobSqlTest` covers both databases; `ExportV2RunnerTest` the
  sweep, with the site filter dropped as a negative control.
- **Windows are wall-clock arithmetic** in America/New_York (the zone-less `DATE` rule above): across a daylight-saving
  change the 24 h key window lasts 23 or 25 real hours, and the 5 h stale time 4 or 6. Accepted.
- **Progress is not forced forward.** Only final states are guarded; the export pod sends each job's updates from one
  writer thread, in order.
- **The export pod reads a geometry's sub-volume names** for an image or animation export of results without a
  `.subdomains` file (exports design §4.2, display masks; `ExportV2Runner.geometryNames`): one read-only join,
  `vc_simulation.mathRef` → `vc_math.geometryRef` → `vc_subvolume` (`handle`, `name`), on the simulation the request
  names, bound by key. No write, no DDL; it reads what the desktop reads from the open document.

### Access tokens (vc_apiaccesstoken)

`vc_apiaccesstoken` (`ApiAccessTokenTable`, `UserDbDriver`) holds the legacy API's tokens (`/api/v0`). vcell-rest
writes a row per call of `POST /api/v1/users/bearerToken` (a signed-in user). How v0 (`vcell-api` `UserService`,
`VCellApiApplication.getApiAccessToken`) checks a token:

- It must find the token's row (`UserDbDriver.getApiAccessToken`). A token sent as a **bearer** token must also have a
  valid JWT (signature, issuer, audience, its own `exp` claim). A token sent in the **cookie** (`org.vcell.auth`, the
  v0 web pages) is only looked up: its JWT is not verified.
- It refuses the token once the row's `expireDate` has passed or its `status` is `invalidated`, **as the row was when
  that v0 process first read it**: `UserService` keeps every row it has read in memory (`accessTokenMap`), with no
  expiry, for the life of the process. Only its own logout removes an entry. So an invalidation made elsewhere (another
  v0 pod, or a direct database change) is not seen by a v0 process that has already read the token, until it restarts;
  expiry is still enforced, from the cached `expireDate`.

- **The guest account shares one token.** `POST /api/v1/users/guestBearerToken` (every "Login as Guest" desktop) no
  longer writes a row per call. vcell-rest's `GuestTokenService` keeps the current guest token in memory and hands it
  out while it has more than 3 days left. On a miss (start, renewal) it reads the newest stored guest tokens that are
  not invalidated and expire between 3 days and 7 days (plus an hour) from now (`UserDbDriver.getReusableApiAccessTokens`,
  a `SELECT` with bound values, newest `expireDate` first, at most 10 rows) and reuses the first whose JWT verifies
  with this site's key, so rows another site sharing the database signed with its own key (prod's, on dev) are skipped
  rather than replaced. Only if none fits does it write a new 7-day row, at most one a minute per process. So pods and
  restarts share a token, and the table gets about one guest row every 4 days per site. Misses are limited to 60 a
  minute per process; calls served from memory are not limited. Tests: `GuestTokenReuseSqlTest` (`Oracle_IT`, Oracle
  and PostgreSQL), `GuestTokenServiceTest`, `UsersApiTest`.
- **No DDL, nothing deleted.** Existing guest rows (30-day tokens from earlier releases, and those prod's release
  still writes) stay; a 30-day row becomes reusable only in its last 7 days. There is no index on `userRef`, so the
  lookup reads the table, once per process per renewal or restart, not per call.
- **The shared guest token is never invalidated by a logout.** The v0 cookie logout
  (`VCellCookieAuthenticator.logout`) invalidates the session's token except the guest's, which other desktops hold.

## Shared-database DDL log

Every DDL statement for the shared Oracle database, in the order it is to be applied (rule 4 above). Each entry
says whether it has been applied. The statements create objects owned by the `VCELL` schema, either run as `VCELL` or
as SYSDBA with `VCELL.`-qualified names (rule 4). The grant gives the service accounts (through `vcell_role`) the same
access they have to every other table.

### `vc_simrunrequest` (API v2 Phase 5 step 2a): **APPLIED 2026-11-30**

Applied by the lead architect on 2026-11-30, as SYSDBA via OS authentication inside the `oracle-database`
container, with the `VCELL.`-qualified variant of the statements below (rule 4). It was rehearsed beforehand on
`gvenzl/oracle-free`: objects owned by `VCELL`, grants to `vcell_role`, service-account access through the logon
trigger, cascades on prod-style deletes, a second run refused (ORA-00955), and the undo.

Start and stop requests that vcell-rest records and sched carries out
(`docs/sched-run-request-proposal.md` §3.1, §3.4, §3.5). Java definition: `cbit.vcell.messaging.db.SimRunRequestTable`;
SQL: `SimRunRequestDbDriver`; tests: `SimRunRequestSqlTest` (Oracle_IT, Oracle and PostgreSQL).
Reader (step 2b): sched's `cbit.vcell.message.server.dispatcher.RunRequestProcessor`, at the start of every dispatch
pass: one poll on `simrunreq_poll` for this site's `PENDING` rows (at most 50, in id order), then one conditional
update per decided row. Its tests: `RunRequestProcessorTest` (Fast) and `RunRequestProcessorPostgresTest` (Oracle_IT
group, PostgreSQL only: two scheds deciding one request against the real table and `vc_simulationjob`).
`SimRunRequestTable` reads a `kind` or `state` value this software does not know as `UNKNOWN` instead of failing, so
a row written by a newer writer cannot stop a site's poll; sched rejects such a PENDING row as `internal-error`.

Who uses it: vcell-rest's v1 start and stop (step 2c) insert requests, read one simulation's PENDING requests
(`getPendingSimRunRequestsOfSimulation`, on the `simrunreq_simref` index) to refuse a second start, to cancel a
pending start (the conditional complete, as `REJECTED cancelled`) and to report a pending request as the v1 status,
read the newest request of a simulation in any state (`getNewestSimRunRequestOfSimulation`, on the same index) so
the v1 status reports a START that sched rejected instead of the previous run's status,
read the ACCEPTED START that made a given run (`getAcceptedStartOfRun`, on the same index) so a v2 stop tells a run
made by a start it could not cancel from one made by an RPC start (#2321),
and delete decided rows older than 24 h (`SimRunRequestCleanup`, `@Scheduled`, `vcell.simrunrequest.cleanup.*`;
never a PENDING row). Sched (step 2b) polls by site and records its decisions.

A new table, so additive (rule 1). Prod's release never reads or writes it, and `db-compare-schema` on prod's
release does not report extra tables. All three foreign keys cascade and are indexed (rule 3): prod deleting a
simulation or a user removes its requests and is never refused or blocked by them. It must be applied before any
image that reads or writes the table reaches a site (steps 2b and 2c).

```sql
-- as the VCELL schema owner, on the shared database
CREATE TABLE vc_simrunrequest(
    id           integer       PRIMARY KEY,
    simRef       integer       NOT NULL REFERENCES vc_simulation(id) ON DELETE CASCADE,
    serverID     varchar2(20)  NOT NULL,
    kind         varchar2(10)  NOT NULL,
    ownerRef     integer       NOT NULL REFERENCES vc_userinfo(id) ON DELETE CASCADE,
    requesterRef integer       NOT NULL REFERENCES vc_userinfo(id) ON DELETE CASCADE,
    baseTaskID   integer,
    runID        integer,
    state        varchar2(10)  NOT NULL,
    problem      varchar2(64),
    detail       varchar2(1024),
    createDate   date          NOT NULL,
    processDate  date
);
CREATE INDEX simrunreq_poll         ON vc_simrunrequest(serverID, state, id);
CREATE INDEX simrunreq_simref       ON vc_simrunrequest(simRef);
CREATE INDEX simrunreq_ownerref     ON vc_simrunrequest(ownerRef);
CREATE INDEX simrunreq_requesterref ON vc_simrunrequest(requesterRef);
GRANT SELECT, INSERT, UPDATE, DELETE ON vc_simrunrequest TO vcell_role;
```

The indexes are created on an empty table, so they need no `ONLINE`. Verify afterwards, read-only, with a
non-service account: `db-compare-schema` from a build that has the table, and `ALL_INDEXES` /
`ALL_IND_COLUMNS` for the four indexes. To undo (before 2b/2c reach a site): `DROP TABLE vc_simrunrequest;`

### AccessPolicy indexes (`bmsim_simref`, `mmsim_simref`, `sim_parentsimref`): **APPLIED 2026-12-01 — nothing created**

Run by the lead architect on 2026-12-01 (~05:25 UTC), as SYSDBA inside the `oracle-database` container, on prod
(Oracle 19c SE2, `ORCLPDB1`), with the script below unchanged. **It created nothing:** prod already had equivalent
indexes on all three columns, so the script skipped all three:

| Proposed name | Prod's existing index (`VCELL`) | Column |
|---|---|---|
| `BMSIM_SIMREF` | `VC_BIOMODELSIM_SIMREF` | `vc_biomodelsim(simRef)` |
| `MMSIM_SIMREF` | `VC_MATHMODELSIM_SIMREF` | `vc_mathmodelsim(simRef)` |
| `SIM_PARENTSIMREF` | `VC_SIMULATION_PRNTSIMREF` | `vc_simulation(parentSimRef)` |

**The undo must not be run:** none of the three names exists, and the indexes the policy uses belong to prod.
`SQLCreateAllTables` now declares the indexes under prod's names, so new and test databases (`init.sql`) match prod.
The link tables' `biomodelRef` / `mathmodelRef` are also indexed on prod (`VC_BIOMODELSIM_BIOMODELREF`,
`VC_MATHMODELSIM_MATHMODELREF`), which the step-5b document views (`DocumentSimulationsDbDriver`) use; they are
declared too. Table sizes at the run: `vc_biomodelsim` 686,234 rows (25 MB), `vc_mathmodelsim` 172,175 (5 MB),
`vc_simulation` 745,913 (824 MB). The record of the proposal follows unchanged.

Three indexes on existing shared tables for `org.vcell.access.AccessPolicy` (results reachability, style guide
§10.4 and dataset-metadata DM-3; plan "AccessPolicy (results reachability), ahead of Phase 3"). Java definition:
`SQLCreateAllTables` (`createIndex` / `writeScript`); `init.sql` regenerated. Every access check starts from a
simulation key: the link rows that name it (`vc_biomodelsim.simRef`, `vc_mathmodelsim.simRef`) and its children
(`vc_simulation.parentSimRef`). None of the three columns is indexed in the Java definitions. Whether the shared
Oracle schema already has an index on them is not known from the repository (`db-compare-schema` does not compare
indexes), so the script first lists any `VCELL` index leading with one of the columns or with one of the three names.
Each index is then created only if `VCELL` has no index with its name and none leading with its column; otherwise it
is skipped. So a run that stopped part-way can simply be run again, and an equivalent index already on prod is
reused, not duplicated. The undo drops only these three names, and only those present.

Additive (rule 1): indexes only, and prod's release ignores them. They also index the two link tables' foreign keys
into `vc_simulation`, which are unindexed today, so a delete from `vc_simulation` no longer scans (or locks) the link
tables. Apply before any image whose `/api/v2` endpoints call `AccessPolicy` reaches a site (Phase 5 step 5, Phase 3);
without them the policy is correct but scans.

**Plain builds, not `ONLINE`.** Prod is Oracle 19c Standard Edition 2 (`docker/README_Oracle.md`), where `ONLINE`
index builds are not available. A plain `CREATE INDEX` holds a table lock that blocks inserts, updates and deletes on
that table (`vc_biomodelsim`, `vc_mathmodelsim`, `vc_simulation`, one after the other) until its build finishes;
reads continue. Saves of models and simulations wait during that time. The tables' sizes are **not known here**
(order of magnitude to be checked before choosing a time, read-only, for example
`SELECT table_name, num_rows, last_analyzed FROM dba_tables WHERE owner = 'VCELL' AND table_name IN ('VC_BIOMODELSIM',
'VC_MATHMODELSIM', 'VC_SIMULATION')`, or `COUNT(*)`), so the lead architect picks a quiet time from them. The script
prints `v$version` first.

Rehearsed 2026-11-30 on `gvenzl/oracle-free:23-slim-faststart` as SYSDBA with `FREEPDB1` (stand-in tables owned by
`vcell` with 20,000 rows; `vcell_role`; a `vcell_service` with only that role and the README's logon trigger). The
rehearsal image is Free 23, which has Enterprise features, so it can't show an SE2-only failure; the script uses only
plain `CREATE INDEX` / `DROP INDEX` (in PL/SQL `EXECUTE IMMEDIATE`), valid on 19c SE2. Steps and results:
(A) with `vc_mathmodelsim` renamed away, the run created `BMSIM_SIMREF` and stopped at the second index (`ORA-00942`,
exit 1); (B) after renaming it back, the same script skipped `BMSIM_SIMREF` and created the other two, all owned by
`VCELL`, `VALID`, exit 0; (C) as `vcell_service`, the plans of the policy's lookups use them (`INDEX RANGE SCAN` on
each), and prod-style deletes of a simulation, its child and their link rows succeed; (D) a third run skipped all
three, exit 0; (E) the undo dropped all three; (F) after another partial apply (first index only) the undo dropped
it and reported the other two not present; (G) the undo with nothing present reported all three not present, exit 0.

Run as SYSDBA inside the `oracle-database` container (rule 4):
`sudo docker exec -it oracle-database sqlplus / as sysdba @/tmp/access_policy_indexes.sql ORCLPDB1`

```sql
-- AccessPolicy (results reachability) indexes on the shared VCELL schema.
-- Run as SYSDBA inside the oracle-database container:  sqlplus / as sysdba @/tmp/access_policy_indexes.sql ORCLPDB1
-- (rehearsal: FREEPDB1). docs/database-design-patterns.md, "Shared database", rule 4.
-- Each index is created only if VCELL has no index with its name and none leading with its column, so a run that
-- stopped part-way can be run again: it skips what exists and creates the rest. Plain builds (prod is 19c SE2).
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET LINESIZE 200
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
-- Edition and version (prod: 19c Standard Edition 2, so no ONLINE builds; read-only)
COLUMN banner FORMAT A80
SELECT banner FROM v$version;

COLUMN index_name FORMAT A18
COLUMN table_name FORMAT A16
COLUMN column_name FORMAT A13
COLUMN owner FORMAT A6
COLUMN tablespace_name FORMAT A16
-- Before: any VCELL index with one of the three names or leading with one of the three columns (read-only)
SELECT c.index_name, c.table_name, c.column_name
  FROM dba_ind_columns c
 WHERE c.index_owner = 'VCELL' AND c.table_owner = 'VCELL'
   AND ((c.column_position = 1
         AND ((c.table_name = 'VC_BIOMODELSIM'  AND c.column_name = 'SIMREF')
           OR (c.table_name = 'VC_MATHMODELSIM' AND c.column_name = 'SIMREF')
           OR (c.table_name = 'VC_SIMULATION'   AND c.column_name = 'PARENTSIMREF')))
     OR c.index_name IN ('BMSIM_SIMREF', 'MMSIM_SIMREF', 'SIM_PARENTSIMREF'));

DECLARE
  PROCEDURE ensure_index(p_name VARCHAR2, p_table VARCHAR2, p_column VARCHAR2) IS
    n INTEGER;
  BEGIN
    SELECT COUNT(*) INTO n
      FROM dba_ind_columns c
     WHERE c.index_owner = 'VCELL' AND c.table_owner = 'VCELL'
       AND (c.index_name = p_name
            OR (c.table_name = p_table AND c.column_name = p_column AND c.column_position = 1));
    IF n > 0 THEN
      DBMS_OUTPUT.PUT_LINE('skipped ' || p_name || ': VCELL already has that index or one leading with '
                           || p_table || '.' || p_column);
    ELSE
      EXECUTE IMMEDIATE 'CREATE INDEX VCELL.' || p_name || ' ON VCELL.' || p_table || '(' || p_column || ')';
      DBMS_OUTPUT.PUT_LINE('created ' || p_name);
    END IF;
  END;
BEGIN
  ensure_index('BMSIM_SIMREF',     'VC_BIOMODELSIM',  'SIMREF');
  ensure_index('MMSIM_SIMREF',     'VC_MATHMODELSIM', 'SIMREF');
  ensure_index('SIM_PARENTSIMREF', 'VC_SIMULATION',   'PARENTSIMREF');
END;
/

-- After (read-only).
SELECT i.owner, i.index_name, i.table_name, c.column_name, i.status, i.tablespace_name
  FROM dba_indexes i JOIN dba_ind_columns c ON c.index_owner = i.owner AND c.index_name = i.index_name
 WHERE i.owner = 'VCELL' AND i.index_name IN ('BMSIM_SIMREF', 'MMSIM_SIMREF', 'SIM_PARENTSIMREF')
 ORDER BY i.index_name;
EXIT
```

Run the undo only for indexes the apply printed as **created**. An index of the same name that already existed
(printed **skipped**) is not this change's to drop.

Undo (`access_policy_indexes_undo.sql`, same route):

```sql
-- undo, as SYSDBA:  sqlplus / as sysdba @/tmp/access_policy_indexes_undo.sql ORCLPDB1
-- Drops only these three names, and only those that exist (a partial apply can be undone).
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
DECLARE
  PROCEDURE drop_if_present(p_name VARCHAR2) IS
    n INTEGER;
  BEGIN
    SELECT COUNT(*) INTO n FROM dba_indexes WHERE owner = 'VCELL' AND index_name = p_name;
    IF n > 0 THEN
      EXECUTE IMMEDIATE 'DROP INDEX VCELL.' || p_name;
      DBMS_OUTPUT.PUT_LINE('dropped ' || p_name);
    ELSE
      DBMS_OUTPUT.PUT_LINE('not present ' || p_name);
    END IF;
  END;
BEGIN
  drop_if_present('BMSIM_SIMREF');
  drop_if_present('MMSIM_SIMREF');
  drop_if_present('SIM_PARENTSIMREF');
END;
/
SELECT COUNT(*) AS remaining FROM dba_indexes
 WHERE owner = 'VCELL' AND index_name IN ('BMSIM_SIMREF', 'MMSIM_SIMREF', 'SIM_PARENTSIMREF');
EXIT
```

### Job-query indexes (`simjob_submit_id`, `sim_ownerref`; API v2 Phase 5 step 6): **APPLIED 2026-12-01 — created `SIMJOB_SUBMIT_ID`**

Run by the lead architect on 2026-12-01 (~05:25 UTC), as SYSDBA inside the `oracle-database` container, on prod
(Oracle 19c SE2, `ORCLPDB1`), with the script below unchanged, after the AccessPolicy indexes above:
- **Created `SIMJOB_SUBMIT_ID`** on `vc_simulationjob(submitDate, id)`: owned by `VCELL`, `VALID`, tablespace
  `USERS`. The build was brief (`vc_simulationjob`: 1,318,651 rows, 240 MB).
- **Skipped `SIM_OWNERREF`:** prod already has `VC_SIMULATION_OWNERREF` on `vc_simulation(ownerRef)`
  (`vc_simulation`: 745,913 rows, 824 MB).

The undo drops only `SIMJOB_SUBMIT_ID` (it reports `SIM_OWNERREF` not present and never touches
`VC_SIMULATION_OWNERREF`). `SQLCreateAllTables` declares both, `simjob_submit_id` and `vc_simulation_ownerref`
(prod's name), and `init.sql` is regenerated. Prod's other `vc_simulationjob` indexes, for reference: `SIMJOB_SCHDST
(schedulerStatus)`, `SIMJOB_SRVID (serverID)`, the unique `(simRef, jobIndex, taskID)` and the primary key. The
record of the proposal follows unchanged.

Two indexes on existing shared tables for the v2 job queries (`GET /api/v2/users/me/simulation-jobs`,
`GET /api/v2/admin/simulation-jobs`; `SimulationJobQueryDbDriver`). Nothing depends on them: the endpoints return the
same answers without them, and each page then costs what the RPC's `getSimpleJobStatus` costs today for the desktop's
"Simulation jobs" dialog and v0's `/admin/jobs` (a scan of `vc_simulationjob` and a top-N sort). The per-page document
lookup uses `bmsim_simref` and `mmsim_simref`, which the AccessPolicy entry (#2315) proposes; they are not repeated here.

- `simjob_submit_id (submitDate, id)`: the administrators' query, and any filter on state, site, host or date, walks
  the newest-first order and stops after `limit + 1` rows. The keyset predicate binds dates as `CAST(? AS DATE)` on
  Oracle, so the column is not converted; the values are bound as `LocalDateTime` ("Cross-database SQL patterns").
- `sim_ownerref (ownerRef)`: the own-jobs query reads the caller's simulations, then their jobs through the existing
  `sim_job_task_unique (simRef, jobIndex, taskID)`, and sorts only that user's jobs. It also indexes
  `vc_simulation`'s foreign key to `vc_userinfo` (rule 3).

Neither column is indexed in the Java definitions; the shared schema may have an equivalent index that they don't
declare (`db-compare-schema` does not compare indexes). So the script checks each index separately: it creates an
index only if neither that name nor a `VCELL` index on the same table with the same leading column(s) exists, and says
which it skipped. A run that stopped part-way can be run again. Additive (rule 1); prod's release ignores them.

**Plain builds, not `ONLINE`** (prod is Oracle 19c SE2; rule 4). Each `CREATE INDEX` blocks inserts, updates and
deletes on its table until it finishes; reads continue. `vc_simulationjob` is written by sched on every status change,
so while `simjob_submit_id` builds, job-status updates on every site wait. Check the sizes first (read-only:
`SELECT table_name, num_rows, last_analyzed FROM dba_tables WHERE owner = 'VCELL' AND table_name IN
('VC_SIMULATIONJOB', 'VC_SIMULATION')`) and pick a quiet time.

Rehearsed 2026-11-30 on `gvenzl/oracle-free:23-slim-faststart`, as SYSDBA with `FREEPDB1`: stand-in tables owned by
`VCELL` (5,000 users, 200,000 simulations, 1,000,000 jobs, statistics gathered), `vcell_role`, and a `vcell_service`
with only that role and the README's logon trigger. Free 23 has Enterprise features, so it cannot show an SE2-only
failure; the script uses only plain `CREATE INDEX` / `DROP INDEX` and PL/SQL valid on 19c.
- Before: as `vcell_service`, the administrators' page was full scans and hash joins under `SORT ORDER BY STOPKEY`;
  the own-jobs page full-scanned `vc_simulation`, then used `sim_job_task_unique`, then sorted.
- Run 1 created both (`VALID`, owned by `VCELL`). As `vcell_service`, the administrators' keyset page became
  `INDEX FULL SCAN DESCENDING` on `SIMJOB_SUBMIT_ID` under `COUNT STOPKEY`, with no sort; the own-jobs page,
  `INDEX RANGE SCAN` on `SIM_OWNERREF` then `SIM_JOB_TASK_UNIQUE`. A prod-style delete of a simulation cascaded to
  its jobs.
- Run 2 skipped both, exit 0. With only `simjob_submit_id` present (a part-way run), the script skipped it and created
  `sim_ownerref`. With an equivalent index under another name on `vc_simulation(ownerRef)`, it skipped `sim_ownerref`.
- The undo dropped what existed and left the equivalent index alone; run again, it reported both absent, exit 0.

Run as SYSDBA inside the `oracle-database` container (rule 4):
`sudo docker exec -it oracle-database sqlplus / as sysdba @/tmp/job_query_indexes.sql ORCLPDB1`

```sql
-- Job-query indexes (API v2 Phase 5 step 6) on the shared VCELL schema.
-- Run as SYSDBA inside the oracle-database container:  sqlplus / as sysdba @/tmp/job_query_indexes.sql ORCLPDB1
-- (rehearsal: FREEPDB1). docs/database-design-patterns.md, "Shared database", rule 4.
-- Each index is created only if neither it nor an equivalent VCELL index (same table, same leading columns) exists,
-- so a partial apply can be run again. Plain builds (prod is 19c SE2: no ONLINE).
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET LINESIZE 200
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
COLUMN banner FORMAT A80
SELECT banner FROM v$version;

-- Pre-check (read-only): existing VCELL indexes leading with the columns, or with the names.
COLUMN index_name FORMAT A20
COLUMN table_name FORMAT A18
COLUMN column_name FORMAT A12
SELECT c.index_name, c.table_name, c.column_name, c.column_position
  FROM dba_ind_columns c
 WHERE c.index_owner = 'VCELL' AND c.table_owner = 'VCELL'
   AND ((c.table_name = 'VC_SIMULATIONJOB' AND c.column_position = 1 AND c.column_name = 'SUBMITDATE')
     OR (c.table_name = 'VC_SIMULATION'    AND c.column_position = 1 AND c.column_name = 'OWNERREF')
     OR c.index_name IN ('SIMJOB_SUBMIT_ID', 'SIM_OWNERREF'))
 ORDER BY c.index_name, c.column_position;

DECLARE
  PROCEDURE create_if_absent(p_name VARCHAR2, p_table VARCHAR2, p_col1 VARCHAR2, p_col2 VARCHAR2, p_ddl VARCHAR2) IS
    n INTEGER;
  BEGIN
    -- the same name, or an index on the same table whose leading column(s) are p_col1[, p_col2]
    SELECT COUNT(*) INTO n
      FROM dba_indexes i
     WHERE i.owner = 'VCELL' AND i.table_owner = 'VCELL'
       AND (i.index_name = p_name
         OR (i.table_name = p_table
             AND EXISTS (SELECT 1 FROM dba_ind_columns c1 WHERE c1.index_owner = i.owner AND c1.index_name = i.index_name
                            AND c1.column_position = 1 AND c1.column_name = p_col1)
             AND (p_col2 IS NULL
               OR EXISTS (SELECT 1 FROM dba_ind_columns c2 WHERE c2.index_owner = i.owner AND c2.index_name = i.index_name
                            AND c2.column_position = 2 AND c2.column_name = p_col2))));
    IF n > 0 THEN
      DBMS_OUTPUT.PUT_LINE('skipped ' || p_name || ': it or an equivalent index already exists');
    ELSE
      EXECUTE IMMEDIATE p_ddl;
      DBMS_OUTPUT.PUT_LINE('created ' || p_name);
    END IF;
  END;
BEGIN
  create_if_absent('SIMJOB_SUBMIT_ID', 'VC_SIMULATIONJOB', 'SUBMITDATE', 'ID',
                   'CREATE INDEX VCELL.simjob_submit_id ON VCELL.vc_simulationjob(submitDate, id)');
  create_if_absent('SIM_OWNERREF', 'VC_SIMULATION', 'OWNERREF', NULL,
                   'CREATE INDEX VCELL.sim_ownerref ON VCELL.vc_simulation(ownerRef)');
END;
/

-- Post-check (read-only).
COLUMN owner FORMAT A6
COLUMN status FORMAT A8
COLUMN tablespace_name FORMAT A16
SELECT i.owner, i.index_name, i.table_name, c.column_name, c.column_position, i.status, i.tablespace_name
  FROM dba_indexes i JOIN dba_ind_columns c ON c.index_owner = i.owner AND c.index_name = i.index_name
 WHERE i.owner = 'VCELL' AND i.index_name IN ('SIMJOB_SUBMIT_ID', 'SIM_OWNERREF')
 ORDER BY i.index_name, c.column_position;
EXIT
```

Run the undo only for indexes the apply printed as **created**. An index of the same name that already existed
(printed **skipped**) is not this change's to drop.

Undo (`job_query_indexes_undo.sql`, same route):

```sql
-- undo, as SYSDBA:  sqlplus / as sysdba @/tmp/job_query_indexes_undo.sql ORCLPDB1
-- Drops only the indexes this change created (by name) that exist; never an equivalent index found by the apply.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
DECLARE
  PROCEDURE drop_if_present(p_name VARCHAR2) IS
    n INTEGER;
  BEGIN
    SELECT COUNT(*) INTO n FROM dba_indexes WHERE owner = 'VCELL' AND index_name = p_name;
    IF n > 0 THEN
      EXECUTE IMMEDIATE 'DROP INDEX VCELL.' || p_name;
      DBMS_OUTPUT.PUT_LINE('dropped ' || p_name);
    ELSE
      DBMS_OUTPUT.PUT_LINE('absent ' || p_name);
    END IF;
  END;
BEGIN
  drop_if_present('SIMJOB_SUBMIT_ID');
  drop_if_present('SIM_OWNERREF');
END;
/
SELECT COUNT(*) AS remaining FROM dba_indexes
 WHERE owner = 'VCELL' AND index_name IN ('SIMJOB_SUBMIT_ID', 'SIM_OWNERREF');
EXIT
```

Applied 2026-12-01: both are declared in `SQLCreateAllTables` (`simjob_submit_id`, and `sim_ownerref` under prod's
name `vc_simulation_ownerref`) and `init.sql` is regenerated.

### `vc_eventlog` (API v2 Phase 5 step 3a, #2334): **APPLIED 2026-12-01**

Applied by the lead architect on 2026-12-01 (~06:23 UTC) through the SYSDBA route (`ORCLPDB1`, Oracle 19c SE2):
created `VC_EVENTLOG` (`PAYLOAD VARCHAR2(4000) NOT NULL`, `INSERTDATE DATE NOT NULL`), its primary key, the foreign key
to `VC_USERINFO` with `ON DELETE CASCADE`, `EVENTLOG_OWNER_ID (OWNERREF, ID)` and `EVENTLOG_SITE_INSERTDATE
(SERVERID, INSERTDATE)`, all `VALID` in `USERS`; `SELECT, INSERT, UPDATE, DELETE` granted to `VCELL_ROLE`. The output
matched the rehearsal. To undo (only before an image with 3b reaches a site): the undo script below.

The event log's table, its two indexes and the grant (`docs/sched-event-log-proposal.md` §3.1, Q5; defaults approved
2026-12-01). Java definition: `cbit.vcell.modeldb.EventLogTable`, registered in `SQLCreateAllTables` after
`UserTable`; SQL: `EventLogDbDriver`; row-and-event writes: `AdminDBTopLevel`; tests: `EventLogSqlTest` (Oracle_IT,
Oracle and PostgreSQL) and `EventLossLogTest` (Fast). `init.sql` is regenerated.

- **`payload` is `VARCHAR2(4000)`, not `CLOB`, by the lead architect's decision (2026-12-01):** CLOBs are expensive
  when not needed, and events are bounded by their writer. The driver refuses a payload over 4,000 bytes of UTF-8
  before it reaches the database ("Event log" above).
- `eventlog_owner_id (ownerRef, id)`: indexes the foreign key (rule 3), and is meant for the poll by owner. The
  rehearsal's plan for the 3a poll did not use it (below). Step 7 rewrote the poll as two ranges of it, one per owner
  value, and its plans use it on Oracle and PostgreSQL ("Event log" above; design §3.8).
- `eventlog_site_insertdate (serverID, insertDate)`: the cleanup, which deletes only its own site's rows. This
  replaces design §3.1's `insertDate` index (proposal §3.1, first departure).

A new table, so additive (rule 1); prod's release never reads or writes it, and `db-compare-schema` does not report
extra tables. The one foreign key cascades and is indexed (rule 3), so deleting a user removes their events and is
never refused or blocked by them. There is no foreign key to `vc_simulation`. The indexes are built on an empty
table, so plain builds (prod is 19c SE2: no `ONLINE`). **Apply before any image with step 3b (sched writes events) or
3c (the cleanup job) reaches a site.** An image with 3b that arrives first does no harm: every event insert fails,
is rolled back to its savepoint and logged, and the status writes commit (proposal §3.7). **Before 3b and 3c reach a
site, every writer and the cleaner must run in America/New_York** ("Event log" above); vcell-rest does since #2335.

Rehearsed 2026-12-01 (again, after the change to `VARCHAR2(4000)`) on `gvenzl/oracle-free:23-slim-faststart`
(banner: Oracle AI Database 26ai Free Release 23.26.4.0.0) as SYSDBA with `FREEPDB1`: stand-ins owned by `VCELL`
(`vc_userinfo`; `vc_simulation` with prod's non-cascading `ownerRef` key; `newSeq`), `vcell_role`, and a
`vcell_service` holding only that role, with the README's logon trigger. Free 23 has Enterprise features, so it
cannot show an SE2-only failure; the script uses only plain `CREATE TABLE` / `CREATE INDEX` / `GRANT` / `DROP TABLE`
and PL/SQL valid on 19c.
- **Apply**, exit 0: created `VC_EVENTLOG` (owned by `VCELL`, tablespace `USERS`, `PAYLOAD VARCHAR2(4000) NOT NULL`),
  `EVENTLOG_OWNER_ID (OWNERREF, ID)` and `EVENTLOG_SITE_INSERTDATE (SERVERID, INSERTDATE)`, all `VALID`; the foreign
  key to `VC_USERINFO` with `DELETE_RULE CASCADE`; `SELECT`, `INSERT`, `UPDATE`, `DELETE` to `VCELL_ROLE`.
- **Re-apply**, exit 0: skipped all three, grant repeated.
- **As `vcell_service`** (session user `VCELL_SERVICE`, current schema `VCELL`): the job-event `INSERT ... SELECT` with
  `newSeq.NEXTVAL` took the owner from `vc_simulation` (1 row each), and 0 rows, no error, for a missing simulation;
  explicit-owner and `NULL`-owner inserts; the poll returned user 1's two events and the announcement, in id order;
  the cleanup `DELETE` ran. A prod-style delete of user 1 (its simulations first, then the user) succeeded and
  removed its events; user 2's event and the announcement stayed.
- **Plans**, 50,500 rows with statistics: the poll is an `INDEX RANGE SCAN` of the primary key on `id > :afterId`
  under `COUNT STOPKEY`, with owner and site as filters, not `eventlog_owner_id` (cheap for a cursor near the head,
  costly far back; step 7 rewrote the poll onto `eventlog_owner_id`, design §3.8). The cleanup batch (`DELETE ... WHERE id IN (SELECT ... FETCH FIRST
  n)`) is two full scans of the table with a hash semi-join (with the CLOB column it had used
  `EVENTLOG_SITE_INSERTDATE` for the inner query). 3c replaced it on Oracle with `DELETE ... AND ROWNUM <= n`, which
  reads only `EVENTLOG_SITE_INSERTDATE` to find the rows ("Event log" above); no index change.
- **Undo**, exit 0: dropped `VC_EVENTLOG`, remaining 0. Run again: `absent`, exit 0.
- **Apply after the undo** (the dropped table in the recycle bin) created all three again. After dropping
  `EVENTLOG_SITE_INSERTDATE` by hand (a run that stopped part-way), the apply skipped the table and the first index and
  created the second. `vcell_service` inserted, read and deleted through the re-granted role. The undo dropped it.
- A run with a PDB that doesn't exist stopped at the first statement (ORA-65011), exit 1.

Run as SYSDBA inside the `oracle-database` container (rule 4):
`sudo docker exec -it oracle-database sqlplus / as sysdba @/tmp/vc_eventlog_apply_sysdba.sql ORCLPDB1`

```sql
-- vc_eventlog (API v2 Phase 5 step 3a) on the shared VCELL schema.
-- Run as SYSDBA inside the oracle-database container:  sqlplus / as sysdba @/tmp/vc_eventlog_apply_sysdba.sql ORCLPDB1
-- (rehearsal: FREEPDB1). docs/database-design-patterns.md, "Shared database", rule 4; docs/sched-event-log-proposal.md §3.1.
-- Re-runnable: the table and each index are created only if absent (by name, owner VCELL); the grant is idempotent.
-- Plain CREATE INDEX on a new, empty table (prod is 19c SE2: no ONLINE).
-- payload is VARCHAR2(4000), not CLOB, by the lead architect's decision (2026-12-01): writers bound events to 4,000 bytes.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET LINESIZE 200
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
-- Edition and version (read-only)
COLUMN banner FORMAT A100
SELECT banner FROM v$version;

-- Pre-check (read-only): the parent table exists; vc_eventlog and its indexes, if a run already created them
COLUMN owner FORMAT A6
COLUMN table_name FORMAT A16
COLUMN index_name FORMAT A26
SELECT owner, table_name FROM dba_tables
 WHERE owner = 'VCELL' AND table_name IN ('VC_USERINFO', 'VC_EVENTLOG') AND dropped = 'NO' ORDER BY table_name;
SELECT index_name, table_name FROM dba_indexes
 WHERE owner = 'VCELL' AND index_name IN ('EVENTLOG_OWNER_ID', 'EVENTLOG_SITE_INSERTDATE') AND dropped = 'NO';

DECLARE
  PROCEDURE create_if_absent(p_kind VARCHAR2, p_name VARCHAR2, p_ddl VARCHAR2) IS
    n INTEGER;
  BEGIN
    IF p_kind = 'TABLE' THEN
      SELECT COUNT(*) INTO n FROM dba_tables WHERE owner = 'VCELL' AND table_name = p_name AND dropped = 'NO';
    ELSE
      SELECT COUNT(*) INTO n FROM dba_indexes WHERE owner = 'VCELL' AND index_name = p_name AND dropped = 'NO';
    END IF;
    IF n > 0 THEN
      DBMS_OUTPUT.PUT_LINE('skipped ' || p_name || ': it already exists');
    ELSE
      EXECUTE IMMEDIATE p_ddl;
      DBMS_OUTPUT.PUT_LINE('created ' || p_name);
    END IF;
  END;
BEGIN
  create_if_absent('TABLE', 'VC_EVENTLOG',
    'CREATE TABLE VCELL.vc_eventlog('
    || ' id integer PRIMARY KEY,'
    || ' ownerRef integer REFERENCES VCELL.vc_userinfo(id) ON DELETE CASCADE,'
    || ' serverID varchar2(20) NOT NULL,'
    || ' eventType varchar2(64) NOT NULL,'
    || ' subject varchar2(255) NOT NULL,'
    || ' payload VARCHAR2(4000) NOT NULL,'
    || ' insertDate date NOT NULL)');
  create_if_absent('INDEX', 'EVENTLOG_OWNER_ID',
    'CREATE INDEX VCELL.eventlog_owner_id ON VCELL.vc_eventlog(ownerRef, id)');
  create_if_absent('INDEX', 'EVENTLOG_SITE_INSERTDATE',
    'CREATE INDEX VCELL.eventlog_site_insertdate ON VCELL.vc_eventlog(serverID, insertDate)');
END;
/
GRANT SELECT, INSERT, UPDATE, DELETE ON VCELL.vc_eventlog TO vcell_role;

-- Post-check (read-only): owner, tablespace, columns, the cascading foreign key, the indexes, the grant
COLUMN tablespace_name FORMAT A16
COLUMN column_name FORMAT A12
COLUMN data_type FORMAT A10
COLUMN nullable FORMAT A8
COLUMN constraint_name FORMAT A20
COLUMN r_table FORMAT A12
COLUMN delete_rule FORMAT A11
COLUMN status FORMAT A8
COLUMN grantee FORMAT A10
COLUMN privilege FORMAT A10
SELECT owner, table_name, tablespace_name FROM dba_tables
 WHERE owner = 'VCELL' AND table_name = 'VC_EVENTLOG' AND dropped = 'NO';
SELECT column_name, data_type, data_length, nullable FROM dba_tab_columns
 WHERE owner = 'VCELL' AND table_name = 'VC_EVENTLOG' ORDER BY column_id;
SELECT c.constraint_name, c.constraint_type, p.table_name AS r_table, c.delete_rule, c.status
  FROM dba_constraints c LEFT JOIN dba_constraints p ON p.owner = c.r_owner AND p.constraint_name = c.r_constraint_name
 WHERE c.owner = 'VCELL' AND c.table_name = 'VC_EVENTLOG' AND c.constraint_type IN ('P', 'R')
 ORDER BY c.constraint_type;
SELECT i.index_name, c.column_name, c.column_position, i.status, i.tablespace_name
  FROM dba_indexes i JOIN dba_ind_columns c ON c.index_owner = i.owner AND c.index_name = i.index_name
 WHERE i.owner = 'VCELL' AND i.table_name = 'VC_EVENTLOG'
 ORDER BY i.index_name, c.column_position;
SELECT grantee, privilege FROM dba_tab_privs
 WHERE owner = 'VCELL' AND table_name = 'VC_EVENTLOG' ORDER BY grantee, privilege;
EXIT
```

Undo (`vc_eventlog_undo_sysdba.sql`, same route), only before any image with 3b or 3c reaches a site:

```sql
-- Undo of vc_eventlog_apply_sysdba.sql, as SYSDBA:  sqlplus / as sysdba @/tmp/vc_eventlog_undo_sysdba.sql ORCLPDB1
-- (rehearsal: FREEPDB1). Only before any image that writes or reads vc_eventlog reaches a site (step 3b, 3c, 7).
-- Drops the table (its indexes, foreign key and grants go with it), only if it exists; run again, it reports it absent.
-- DROP TABLE without PURGE: the table goes to the recycle bin. Restoring it with FLASHBACK TABLE ... TO BEFORE DROP
-- loses the foreign key to vc_userinfo and the index names (they keep their BIN$ names); re-run the apply instead.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
DECLARE
  n INTEGER;
BEGIN
  SELECT COUNT(*) INTO n FROM dba_tables WHERE owner = 'VCELL' AND table_name = 'VC_EVENTLOG' AND dropped = 'NO';
  IF n > 0 THEN
    EXECUTE IMMEDIATE 'DROP TABLE VCELL.vc_eventlog';
    DBMS_OUTPUT.PUT_LINE('dropped VC_EVENTLOG');
  ELSE
    DBMS_OUTPUT.PUT_LINE('absent VC_EVENTLOG');
  END IF;
END;
/
-- Post-check (read-only): nothing of it is left outside the recycle bin
SELECT (SELECT COUNT(*) FROM dba_tables  WHERE owner = 'VCELL' AND table_name = 'VC_EVENTLOG' AND dropped = 'NO')
     + (SELECT COUNT(*) FROM dba_indexes WHERE owner = 'VCELL' AND index_name IN ('EVENTLOG_OWNER_ID', 'EVENTLOG_SITE_INSERTDATE')
                                           AND dropped = 'NO') AS remaining
  FROM dual;
EXIT
```

### `vc_announcement` (API v2 Phase 5 step 7): **APPLIED 2026-12-01**

Applied by the lead architect on 2026-12-01 (13:33 EST) through the SYSDBA route (`ORCLPDB1`, Oracle 19c SE2):
created `VC_ANNOUNCEMENT` (`ID NUMBER NOT NULL`, `SERVERID VARCHAR2(20) NOT NULL`, `MESSAGE VARCHAR2(4000) NOT NULL`,
`UPDATEDATE DATE NOT NULL`), its primary key `SYS_C0020102` and the unique index `ANNOUNCEMENT_SITE (SERVERID)`, all
`VALID` in `USERS`; `SELECT, INSERT, UPDATE, DELETE` granted to `VCELL_ROLE`. The output matched the rehearsal. With
`vc_eventlog` also applied, an image with step 7 may reach dev (run-control design §3.8). To undo (only before an image
with step 7 reaches a site): the undo script below.

The announcement's table, its unique index and the grant (design §3.2's `announcement` row, §3.8). Java definition:
`cbit.vcell.modeldb.AnnouncementTable`, registered in `SQLCreateAllTables` after `EventLogTable`; SQL:
`AnnouncementDbDriver`; writes with their event: `AdminDBTopLevel.replaceAnnouncement` / `deleteAnnouncement`; tests:
`EventLogSqlTest.announcementWithItsEventInOneTransaction` (Oracle_IT, Oracle and PostgreSQL) and
`AnnouncementResourceTest` (`@QuarkusTest`). `init.sql` is regenerated.

- `id`, `serverID varchar2(20) NOT NULL`, `message VARCHAR2(4000) NOT NULL`, `updateDate date NOT NULL`. No CLOB: the
  writer bounds the message to 1,000 characters, at most 3,000 bytes. No author column: the request log records who.
- `announcement_site (serverID)`, unique: one announcement per site, so dev's never shows on prod.

A new table, so additive (rule 1); prod's release never reads or writes it, and `db-compare-schema` does not report
extra tables. It has no foreign key, so it can neither block nor be blocked by a delete prod makes (rule 3). The index
is built on an empty table, so a plain build (prod is 19c SE2: no `ONLINE`). **Apply before any image with step 7 serves #9–#11
on a site** (`vc_eventlog` above is already applied); without it `GET /api/v2/announcement` and the admin
endpoints answer `500`. (Applied 2026-12-01, above.)

Rehearsed 2026-12-01 on `gvenzl/oracle-free:23-slim-faststart` (banner: Oracle AI Database 26ai Free Release
23.26.4.0.0) as SYSDBA with `FREEPDB1`: `vcell_role` and a `vcell_service` holding only that role, with the README's
logon trigger. Free 23 has Enterprise features, so it cannot show an SE2-only failure; the script uses only plain
`CREATE TABLE` / `CREATE UNIQUE INDEX` / `GRANT` / `DROP TABLE` and PL/SQL valid on 19c.
- **Apply**, exit 0: created `VC_ANNOUNCEMENT` (owned by `VCELL`, tablespace `USERS`; `ID NUMBER`, `SERVERID
  VARCHAR2(20)`, `MESSAGE VARCHAR2(4000)`, `UPDATEDATE DATE`, all `NOT NULL`), the primary key, `ANNOUNCEMENT_SITE`
  (`UNIQUE` on `SERVERID`, `VALID`); `SELECT`, `INSERT`, `UPDATE`, `DELETE` to `VCELL_ROLE`.
- **Re-apply**, exit 0: skipped both, grant repeated.
- **As `vcell_service`** (session user `VCELL_SERVICE`, current schema `VCELL`): `AnnouncementDbDriver`'s statements
  with unqualified names: an `UPDATE` of a site with no row (0 rows), `INSERT`s for two sites (one with multi-byte
  text), an `UPDATE`, a second `INSERT` for the same site refused with ORA-00001 on `ANNOUNCEMENT_SITE`, a read, a
  `DELETE`.
- **Undo**, exit 0: dropped `VC_ANNOUNCEMENT`, remaining 0. Run again: `absent`, exit 0.
- **Apply after the undo** created both again; `vcell_service` passed the same checks through the re-granted role; the
  undo dropped it.
- A run with a PDB that doesn't exist stopped at the first statement (ORA-65011), exit 1.

Re-rehearsed 2026-12-01 after review of #2340 (finding 6), on a fresh `gvenzl/oracle-free:23-slim-faststart`, with the
script above: its index check now matches `ANNOUNCEMENT_SITE` by name **and** table (`VC_ANNOUNCEMENT`), as the
undo's post-check does. Negative case first: with an index of that name on another `VCELL` table, the apply created the
table and then stopped at the index with ORA-00955, exit 1, instead of reporting the index skipped; the undo dropped the
table and reported 0 remaining. Then the full sequence above again: apply (created both, exit 0), re-apply (skipped
both), `vcell_service` checks (ORA-00001 on a second row for one site), undo (0 remaining), undo again (`absent`),
apply after undo, `vcell_service` again, undo, and an unknown PDB (ORA-65011, exit 1); every step as before.

Run as SYSDBA inside the `oracle-database` container (rule 4):
`sudo docker exec -it oracle-database sqlplus / as sysdba @/tmp/vc_announcement_apply_sysdba.sql ORCLPDB1`

```sql
-- vc_announcement (API v2 Phase 5 step 7) on the shared VCELL schema.
-- Run as SYSDBA inside the oracle-database container:  sqlplus / as sysdba @/tmp/vc_announcement_apply_sysdba.sql ORCLPDB1
-- (rehearsal: FREEPDB1). docs/database-design-patterns.md, "Shared database", rule 4; docs/api-v2-run-control-design.md §3.2.
-- Re-runnable: the table and the index are created only if absent (by name and owner VCELL; the index also by its
-- table, VC_ANNOUNCEMENT); the grant is idempotent.
-- Plain CREATE UNIQUE INDEX on a new, empty table (prod is 19c SE2: no ONLINE). No foreign key; no CLOB.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET LINESIZE 200
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
-- Edition and version (read-only)
COLUMN banner FORMAT A100
SELECT banner FROM v$version;

-- Pre-check (read-only): vc_announcement and its index, if a run already created them
COLUMN owner FORMAT A6
COLUMN table_name FORMAT A16
COLUMN index_name FORMAT A20
SELECT owner, table_name FROM dba_tables
 WHERE owner = 'VCELL' AND table_name = 'VC_ANNOUNCEMENT' AND dropped = 'NO';
SELECT index_name, table_name FROM dba_indexes
 WHERE owner = 'VCELL' AND index_name = 'ANNOUNCEMENT_SITE' AND table_name = 'VC_ANNOUNCEMENT' AND dropped = 'NO';

DECLARE
  PROCEDURE create_if_absent(p_kind VARCHAR2, p_name VARCHAR2, p_ddl VARCHAR2) IS
    n INTEGER;
  BEGIN
    IF p_kind = 'TABLE' THEN
      SELECT COUNT(*) INTO n FROM dba_tables WHERE owner = 'VCELL' AND table_name = p_name AND dropped = 'NO';
    ELSE
      -- by name AND table: an index of that name on another table is not taken for ours (the CREATE then stops at
      -- ORA-00955 instead of reporting it skipped)
      SELECT COUNT(*) INTO n FROM dba_indexes
       WHERE owner = 'VCELL' AND index_name = p_name AND table_name = 'VC_ANNOUNCEMENT' AND dropped = 'NO';
    END IF;
    IF n > 0 THEN
      DBMS_OUTPUT.PUT_LINE('skipped ' || p_name || ': it already exists');
    ELSE
      EXECUTE IMMEDIATE p_ddl;
      DBMS_OUTPUT.PUT_LINE('created ' || p_name);
    END IF;
  END;
BEGIN
  create_if_absent('TABLE', 'VC_ANNOUNCEMENT',
    'CREATE TABLE VCELL.vc_announcement('
    || ' id integer PRIMARY KEY,'
    || ' serverID varchar2(20) NOT NULL,'
    || ' message VARCHAR2(4000) NOT NULL,'
    || ' updateDate date NOT NULL)');
  create_if_absent('INDEX', 'ANNOUNCEMENT_SITE',
    'CREATE UNIQUE INDEX VCELL.announcement_site ON VCELL.vc_announcement(serverID)');
END;
/
GRANT SELECT, INSERT, UPDATE, DELETE ON VCELL.vc_announcement TO vcell_role;

-- Post-check (read-only): owner, tablespace, columns, the primary key, the index, the grant
COLUMN tablespace_name FORMAT A16
COLUMN column_name FORMAT A12
COLUMN data_type FORMAT A10
COLUMN nullable FORMAT A8
COLUMN constraint_name FORMAT A20
COLUMN status FORMAT A8
COLUMN uniqueness FORMAT A10
COLUMN grantee FORMAT A10
COLUMN privilege FORMAT A10
SELECT owner, table_name, tablespace_name FROM dba_tables
 WHERE owner = 'VCELL' AND table_name = 'VC_ANNOUNCEMENT' AND dropped = 'NO';
SELECT column_name, data_type, data_length, nullable FROM dba_tab_columns
 WHERE owner = 'VCELL' AND table_name = 'VC_ANNOUNCEMENT' ORDER BY column_id;
SELECT constraint_name, constraint_type, status FROM dba_constraints
 WHERE owner = 'VCELL' AND table_name = 'VC_ANNOUNCEMENT' AND constraint_type IN ('P', 'R', 'U')
 ORDER BY constraint_type;
SELECT i.index_name, i.uniqueness, c.column_name, c.column_position, i.status, i.tablespace_name
  FROM dba_indexes i JOIN dba_ind_columns c ON c.index_owner = i.owner AND c.index_name = i.index_name
 WHERE i.owner = 'VCELL' AND i.table_name = 'VC_ANNOUNCEMENT'
 ORDER BY i.index_name, c.column_position;
SELECT grantee, privilege FROM dba_tab_privs
 WHERE owner = 'VCELL' AND table_name = 'VC_ANNOUNCEMENT' ORDER BY grantee, privilege;
EXIT
```

Undo (`vc_announcement_undo_sysdba.sql`, same route), only before any image with step 7 reaches a site:

```sql
-- Undo of vc_announcement_apply_sysdba.sql, as SYSDBA:  sqlplus / as sysdba @/tmp/vc_announcement_undo_sysdba.sql ORCLPDB1
-- (rehearsal: FREEPDB1). Only before any image that reads or writes vc_announcement reaches a site (step 7).
-- Drops the table (its index, primary key and grants go with it), only if it exists; run again, it reports it absent.
-- DROP TABLE without PURGE: the table goes to the recycle bin; re-run the apply rather than FLASHBACK it.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
DECLARE
  n INTEGER;
BEGIN
  SELECT COUNT(*) INTO n FROM dba_tables WHERE owner = 'VCELL' AND table_name = 'VC_ANNOUNCEMENT' AND dropped = 'NO';
  IF n > 0 THEN
    EXECUTE IMMEDIATE 'DROP TABLE VCELL.vc_announcement';
    DBMS_OUTPUT.PUT_LINE('dropped VC_ANNOUNCEMENT');
  ELSE
    DBMS_OUTPUT.PUT_LINE('absent VC_ANNOUNCEMENT');
  END IF;
END;
/
-- Post-check (read-only): nothing of it is left outside the recycle bin
SELECT (SELECT COUNT(*) FROM dba_tables  WHERE owner = 'VCELL' AND table_name = 'VC_ANNOUNCEMENT' AND dropped = 'NO')
     + (SELECT COUNT(*) FROM dba_indexes WHERE owner = 'VCELL' AND index_name = 'ANNOUNCEMENT_SITE'
                                           AND table_name = 'VC_ANNOUNCEMENT' AND dropped = 'NO') AS remaining
  FROM dual;
EXIT
```

### `vc_exportjob` (API v2 exports, design EX-3): **APPLIED 2026-12-11**

Applied by the lead architect on 2026-12-11 (04:14 EST) through the SYSDBA route (`ORCLPDB1`, Oracle 19c SE2), with the
script below unchanged (sha256 `a56d8922…4ca4c9`). The pre-check found no `VC_EXPORTJOB`, and the script printed five
"created" lines and the grant. It created:
- `VC_EXPORTJOB`, owned by `VCELL` in `USERS`, with 18 columns (`REQUEST CLOB NOT NULL`);
- the primary key `SYS_C0020183`;
- the foreign keys `SYS_C0020184` (`VC_USERINFO`) and `SYS_C0020185`/`SYS_C0020186` (`VC_SIMULATION`), all `CASCADE`
  and `ENABLED`;
- `EXPORTJOB_OWNER_KEY` (unique: `OWNERREF, SERVERID, IDEMPOTENCYKEY`), `EXPORTJOB_SIMREF`, `EXPORTJOB_DATASIMREF` and
  `EXPORTJOB_SITE_CREATED`, all `VALID`;
- the grant of `SELECT, INSERT, UPDATE, DELETE` to `VCELL_ROLE`.

The output matched the rehearsal. The same day's check of the character set gave WE8MSWIN1252 / AL16UTF16 ("Character
set"). Before writing, `request` and `problem` are therefore made ASCII ("Export jobs"), with no change to this DDL.
To undo, use the undo script below, and only before an image that reads or writes the table reaches a site.

The export job table ("Export jobs" above; the additive table was approved in principle on 2026-12-09, EX-3; each
application needs the lead architect's OK at the time). Java definition: `cbit.vcell.modeldb.ExportJobTable`, registered
in `SQLCreateAllTables` after `SimRunRequestTable`; SQL: `ExportJobDbDriver`; transactions: `ExportJobDBTopLevel`;
tests: `ExportJobSqlTest` (Oracle_IT, Oracle and PostgreSQL). `init.sql` has the generated table and indexes.

Column names follow this schema's convention (`ownerRef`, `serverID`, `createDate`), not the design's snake case:
`site` → `serverID`, `owner_ref` → `ownerRef`, `simulation_ref` → `simRef`, `data_simulation_ref` → `dataSimRef`,
`created_at`/`updated_at`/`expires_at` → `createDate`/`updateDate`/`expireDate`. For an N5 export `fileName` holds the
container's name.

A new table, so additive (rule 1); prod's release never reads or writes it, and `db-compare-schema` does not report
extra tables. All three foreign keys cascade and are indexed (rule 3), so prod deleting a user or a simulation removes
their export rows and is never refused or blocked by them. The indexes are built on an empty table (plain builds; prod
is 19c SE2: no `ONLINE`). **Apply before any image that reads or writes the table reaches a site.** Until then the
endpoints stay off on deployed sites (`vcell.api.data.exports.enabled`, default `false`).

Rehearsed 2026-12-10 on `gvenzl/oracle-free:23-slim-faststart` (banner: Oracle AI Database 26ai Free Release
23.26.4.0.0) as SYSDBA with `FREEPDB1`: stand-ins owned by `VCELL` (`vc_userinfo`; `vc_simulation` with prod's
non-cascading `ownerRef` key; `newSeq`), `vcell_role`, and a `vcell_service` holding only that role, with the README's
logon trigger. The script uses only plain `CREATE TABLE` / `CREATE INDEX` / `GRANT` / `DROP TABLE` and PL/SQL valid on
19c, and no Enterprise feature.
- **Apply**, exit 0: created `VC_EXPORTJOB` (owned by `VCELL`, tablespace `USERS`, 18 columns, `REQUEST CLOB NOT
  NULL`), `EXPORTJOB_OWNER_KEY` (unique: `OWNERREF, SERVERID, IDEMPOTENCYKEY`), `EXPORTJOB_SIMREF`,
  `EXPORTJOB_DATASIMREF`, `EXPORTJOB_SITE_CREATED (SERVERID, CREATEDATE)`, all `VALID`; three foreign keys
  (`VC_USERINFO`, `VC_SIMULATION` twice), all `DELETE_RULE CASCADE`; `SELECT`, `INSERT`, `UPDATE`, `DELETE` to
  `VCELL_ROLE`.
- **Re-apply**, exit 0: skipped the table and all four indexes, grant repeated.
- **As `vcell_service`** (session user `VCELL_SERVICE`, current schema `VCELL`, unqualified names): inserted three rows
  (one with an 8,000-character CLOB) and updated one to `completed` with `fileBytes` 5,000,000,000; a second row with
  the same owner, site and key was refused (ORA-00001 on `EXPORTJOB_OWNER_KEY`); a prod-style delete of simulation 11
  removed the row naming it, then deleting user 1's simulations and user 1 removed user 1's remaining rows; user 2's
  row stayed.
- **Undo**, exit 0: dropped `VC_EXPORTJOB`, remaining 0. Run again: `absent`, exit 0. **Apply after the undo** created
  all five again.
- A run with a PDB that doesn't exist stopped at the first statement (ORA-65011), exit 1.

Run as SYSDBA inside the `oracle-database` container (rule 4):
`sudo docker exec -it oracle-database sqlplus / as sysdba @/tmp/vc_exportjob_apply_sysdba.sql ORCLPDB1`

```sql
-- vc_exportjob (API v2 exports, design EX-3) on the shared VCELL schema.
-- Run as SYSDBA inside the oracle-database container:  sqlplus / as sysdba @/tmp/vc_exportjob_apply_sysdba.sql ORCLPDB1
-- (rehearsal: FREEPDB1). docs/database-design-patterns.md, "Shared database", rule 4; docs/api-v2-exports-postprocessing-design.md §4.4.
-- Re-runnable: the table and each index are created only if absent (by name, owner VCELL); the grant is idempotent.
-- Plain CREATE INDEX on a new, empty table (prod is 19c SE2: no ONLINE).
-- request is a CLOB: it holds the request body (at most the 256 KB body cap), read back to re-check access at download.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET LINESIZE 200
SET PAGESIZE 100
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
-- Edition and version (read-only)
COLUMN banner FORMAT A100
SELECT banner FROM v$version;

-- Pre-check (read-only): the parent tables exist; vc_exportjob and its indexes, if a run already created them
COLUMN owner FORMAT A6
COLUMN table_name FORMAT A16
COLUMN index_name FORMAT A24
SELECT owner, table_name FROM dba_tables
 WHERE owner = 'VCELL' AND table_name IN ('VC_USERINFO', 'VC_SIMULATION', 'VC_EXPORTJOB') AND dropped = 'NO' ORDER BY table_name;
SELECT index_name, table_name FROM dba_indexes
 WHERE owner = 'VCELL' AND index_name IN ('EXPORTJOB_OWNER_KEY', 'EXPORTJOB_SIMREF', 'EXPORTJOB_DATASIMREF', 'EXPORTJOB_SITE_CREATED')
   AND dropped = 'NO';

DECLARE
  PROCEDURE create_if_absent(p_kind VARCHAR2, p_name VARCHAR2, p_ddl VARCHAR2) IS
    n INTEGER;
  BEGIN
    IF p_kind = 'TABLE' THEN
      SELECT COUNT(*) INTO n FROM dba_tables WHERE owner = 'VCELL' AND table_name = p_name AND dropped = 'NO';
    ELSE
      SELECT COUNT(*) INTO n FROM dba_indexes WHERE owner = 'VCELL' AND index_name = p_name AND dropped = 'NO';
    END IF;
    IF n > 0 THEN
      DBMS_OUTPUT.PUT_LINE('skipped ' || p_name || ': it already exists');
    ELSE
      EXECUTE IMMEDIATE p_ddl;
      DBMS_OUTPUT.PUT_LINE('created ' || p_name);
    END IF;
  END;
BEGIN
  create_if_absent('TABLE', 'VC_EXPORTJOB',
    'CREATE TABLE VCELL.vc_exportjob('
    || ' id integer PRIMARY KEY,'
    || ' serverID varchar2(20) NOT NULL,'
    || ' ownerRef integer NOT NULL REFERENCES VCELL.vc_userinfo(id) ON DELETE CASCADE,'
    || ' simRef integer NOT NULL REFERENCES VCELL.vc_simulation(id) ON DELETE CASCADE,'
    || ' dataSimRef integer NOT NULL REFERENCES VCELL.vc_simulation(id) ON DELETE CASCADE,'
    || ' jobIndex integer NOT NULL,'
    || ' format varchar2(20) NOT NULL,'
    || ' state varchar2(20) NOT NULL,'
    || ' progress number,'
    || ' fileName varchar2(255),'
    || ' fileBytes integer,'
    || ' problem varchar2(1024),'
    || ' request clob NOT NULL,'
    || ' requestHash varchar2(64) NOT NULL,'
    || ' idempotencyKey varchar2(255) NOT NULL,'
    || ' createDate date NOT NULL,'
    || ' updateDate date NOT NULL,'
    || ' expireDate date)');
  create_if_absent('INDEX', 'EXPORTJOB_OWNER_KEY',
    'CREATE UNIQUE INDEX VCELL.exportjob_owner_key ON VCELL.vc_exportjob(ownerRef, serverID, idempotencyKey)');
  create_if_absent('INDEX', 'EXPORTJOB_SIMREF',
    'CREATE INDEX VCELL.exportjob_simref ON VCELL.vc_exportjob(simRef)');
  create_if_absent('INDEX', 'EXPORTJOB_DATASIMREF',
    'CREATE INDEX VCELL.exportjob_datasimref ON VCELL.vc_exportjob(dataSimRef)');
  create_if_absent('INDEX', 'EXPORTJOB_SITE_CREATED',
    'CREATE INDEX VCELL.exportjob_site_created ON VCELL.vc_exportjob(serverID, createDate)');
END;
/
GRANT SELECT, INSERT, UPDATE, DELETE ON VCELL.vc_exportjob TO vcell_role;

-- Post-check (read-only): owner, tablespace, columns, the cascading foreign keys, the indexes, the grant
COLUMN tablespace_name FORMAT A16
COLUMN column_name FORMAT A16
COLUMN data_type FORMAT A10
COLUMN nullable FORMAT A8
COLUMN constraint_name FORMAT A20
COLUMN r_table FORMAT A14
COLUMN delete_rule FORMAT A11
COLUMN status FORMAT A8
COLUMN uniqueness FORMAT A10
COLUMN grantee FORMAT A10
COLUMN privilege FORMAT A10
SELECT owner, table_name, tablespace_name FROM dba_tables
 WHERE owner = 'VCELL' AND table_name = 'VC_EXPORTJOB' AND dropped = 'NO';
SELECT column_name, data_type, data_length, nullable FROM dba_tab_columns
 WHERE owner = 'VCELL' AND table_name = 'VC_EXPORTJOB' ORDER BY column_id;
SELECT c.constraint_name, c.constraint_type, p.table_name AS r_table, c.delete_rule, c.status
  FROM dba_constraints c LEFT JOIN dba_constraints p ON p.owner = c.r_owner AND p.constraint_name = c.r_constraint_name
 WHERE c.owner = 'VCELL' AND c.table_name = 'VC_EXPORTJOB' AND c.constraint_type IN ('P', 'R')
 ORDER BY c.constraint_type, r_table;
SELECT i.index_name, i.uniqueness, c.column_name, c.column_position, i.status, i.tablespace_name
  FROM dba_indexes i JOIN dba_ind_columns c ON c.index_owner = i.owner AND c.index_name = i.index_name
 WHERE i.owner = 'VCELL' AND i.table_name = 'VC_EXPORTJOB' AND i.index_type <> 'LOB'
 ORDER BY i.index_name, c.column_position;
SELECT grantee, privilege FROM dba_tab_privs
 WHERE owner = 'VCELL' AND table_name = 'VC_EXPORTJOB' ORDER BY grantee, privilege;
EXIT
```

Undo (`vc_exportjob_undo_sysdba.sql`, same route), only before any image that reads or writes the table reaches a
site:

```sql
-- Undo of vc_exportjob_apply_sysdba.sql, as SYSDBA:  sqlplus / as sysdba @/tmp/vc_exportjob_undo_sysdba.sql ORCLPDB1
-- (rehearsal: FREEPDB1). Only before any image that writes or reads vc_exportjob reaches a site.
-- Drops the table (its indexes, LOB segment, foreign keys and grants go with it), only if it exists; run again, it
-- reports it absent. DROP TABLE without PURGE: the table goes to the recycle bin; re-run the apply rather than
-- FLASHBACK TABLE, which loses the foreign keys and the index names.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
DECLARE
  n INTEGER;
BEGIN
  SELECT COUNT(*) INTO n FROM dba_tables WHERE owner = 'VCELL' AND table_name = 'VC_EXPORTJOB' AND dropped = 'NO';
  IF n > 0 THEN
    EXECUTE IMMEDIATE 'DROP TABLE VCELL.vc_exportjob';
    DBMS_OUTPUT.PUT_LINE('dropped VC_EXPORTJOB');
  ELSE
    DBMS_OUTPUT.PUT_LINE('absent VC_EXPORTJOB');
  END IF;
END;
/
-- Post-check (read-only): nothing of it is left outside the recycle bin
SELECT (SELECT COUNT(*) FROM dba_tables  WHERE owner = 'VCELL' AND table_name = 'VC_EXPORTJOB' AND dropped = 'NO')
     + (SELECT COUNT(*) FROM dba_indexes WHERE owner = 'VCELL' AND index_name IN ('EXPORTJOB_OWNER_KEY', 'EXPORTJOB_SIMREF',
                                           'EXPORTJOB_DATASIMREF', 'EXPORTJOB_SITE_CREATED') AND dropped = 'NO') AS remaining
  FROM dual;
EXIT
```

### AccessPolicy geometry and image lookups: **CHECKED 2026-12-01: prod has all five; no DDL**

Run by the lead architect on 2026-12-01 (13:32 EST), as SYSDBA inside the `oracle-database` container, on prod
(Oracle 19c SE2, `ORCLPDB1`), with the read-only script below unchanged. Prod has one `VALID`, `VISIBLE`, nonunique
index leading with each of the five lookup columns, so every lookup counted `1`:

| Prod's index (`VCELL`) | Table (column) |
|---|---|
| `VC_BMSIMCONT_SIMCONTEXTREF` | `VC_BIOMODELSIMCONTEXT(SIMCONTEXTREF)` |
| `GEOM_IMAGEREF` | `VC_GEOMETRY(IMAGEREF)` |
| `MATHDESC_GEOMREF` | `VC_MATH(GEOMETRYREF)` |
| `VC_MATHMODEL_MATHREF` | `VC_MATHMODEL(MATHREF)` |
| `VC_SIMCONTEXT_GEOMETRYREF` | `VC_SIMCONTEXT(GEOMETRYREF)` |

**No DDL is needed**, and none is proposed. Table sizes at the check (rows / MB): `VC_BIOMODELSIMCONTEXT` 203,775 / 6;
`VC_GEOMETRY` 103,738 / 26; `VC_IMAGE` 21,978 / 5; `VC_MATH` 186,579 / 248; `VC_MATHMODEL` 24,097 / 29;
`VC_SIMCONTEXT` 175,994 / 167.

**The hard precondition for Phase 4 steps 3 and 5 is met:** endpoints #5–#8 and #13 may use `canReadGeometry` and
`canReadImage`. `SQLCreateAllTables` now declares the three indexes it lacked, under prod's names
(`vc_bmsimcont_simcontextref`, `vc_simcontext_geometryref`, `vc_mathmodel_mathref`), so new and test databases
(`init.sql`) match prod; `geom_imageref` and `mathdesc_geomref` were already declared. `AccessPolicySqlTest`'s
PostgreSQL plans now use the declared indexes (no test-only ones), with a control that drops the three. The record of
the check follows unchanged; where it says three lookups have no declared index, that was before this entry.

`AccessPolicy.canReadGeometry` / `canReadImage` (Phase 4 design Q-1, step 2b) decide in two steps:
1. **The object's own row.** One primary-key lookup on `vc_geometry` or `vc_image`, readable by its own owner, privacy
   or group.
2. **The reach query.** Runs only if step 1 says no. It is a `UNION ALL` over the documents that link the geometry
   (for an image: the geometries with `imageRef` = the image, then their documents).

The common case (the caller's own objects, public objects) never runs step 2. Three of step 2's lookups have no
index in `SQLCreateAllTables`:

| Lookup | Branch |
|---|---|
| `vc_simcontext(geometryRef)` | the BioModel applications that use a geometry |
| `vc_biomodelsimcontext(simContextRef)` | the BioModel versions that link those applications |
| `vc_mathmodel(mathRef)` | the MathModel versions that use a math description |

The other two lookups, `vc_geometry(imageRef)` and `vc_math(geometryRef)`, are declared (`geom_imageref`,
`mathdesc_geomref`), but prod's copies have never been checked. The legacy server runs the same joins
(`getParentsPermissionSQL`, and "find models using this geometry"), so prod may already have equivalents. Without
them the policy is correct, but step 2 scans:
- **PostgreSQL** (`AccessPolicySqlTest`: 20,000 unrelated rows per table, analyzed, sequential scans off). The
  declared indexes alone leave exactly those three tables read without an index condition. With the three added,
  every table is read through one. Step 1 is a primary-key lookup.
- **Oracle** (the rehearsal below, run through JDBC exactly as `AccessPolicy.exists` runs it, `DISPLAY_CURSOR
  ALLSTATS LAST`):
  - Step 1 is an `INDEX UNIQUE SCAN` on the primary key, 3 buffers.
  - In step 2, with the three lookups unindexed, each is a `TABLE ACCESS FULL`. At the rehearsal sizes that was
    `VC_SIMCONTEXT` 400,000 rows (878 buffers), `VC_BIOMODELSIMCONTEXT` 600,000 rows (1,703 buffers) and
    `VC_MATHMODEL` 50,000 rows (190 buffers): about 2,700 buffers and roughly 0.1 s per check on the container.
    Prod's tables are larger.
  - **Oracle runs every branch of the `UNION ALL` even when the first branch has a row.** `setMaxRows(1)` limits
    what the driver returns, not what the server executes: the server fills the driver's first fetch, so in a run
    where the BioModel branch found the row, the MathModel branch still started (`Starts` 1, statement `A-Rows` 2).
    Step 1 keeps this off the common path; a no-row check runs every branch to the end in any case.

**Hard precondition: no endpoint may use `canReadGeometry` or `canReadImage` (Phase 4 steps 3 and 5, endpoints
#5–#8 and #13) before this check has run on prod.** Every lookup it reports as `0` then needs an index, applied
with the lead architect's OK (rule 4).

The check is the read-only script below. For each of the five columns it lists every `VCELL` index leading with that
column, under any name, with its status and visibility. It counts only usable indexes (`VALID` and `VISIBLE`) per
lookup, and prints the table sizes. It creates nothing. A lookup that shows `0` gets an index proposed as its own
entry here, with a rehearsed create-if-absent script like the ones above.

Rehearsed 2026-12-01 on `gvenzl/oracle-free:23-slim-faststart`, as SYSDBA with `FREEPDB1`.
- **Stand-ins** owned by `VCELL`, with gathered statistics: `vc_simcontext` 400,000 rows, `vc_biomodelsimcontext`
  600,000, `vc_math` 500,000, `vc_geometry` 300,000, `vc_biomodel` 150,000, `vc_mathmodel` 50,000, `vc_image`
  30,000, `vc_group` 20,000.
- **Indexes:** `geom_imageref`, `mathdesc_geomref`, and an equivalent `vc_mathmodel(mathRef, id)` under another
  name, all `VALID` and `VISIBLE`. Also an **`UNUSABLE`** index on `vc_simcontext(geometryRef)` and an
  **`INVISIBLE`** one on `vc_biomodelsimcontext(simContextRef)`.
- **Result:** the check listed all five indexes with their status and visibility. It counted `0` for
  `VC_SIMCONTEXT.GEOMETRYREF` and `VC_BIOMODELSIMCONTEXT.SIMCONTEXTREF`, so the `UNUSABLE` and `INVISIBLE` indexes
  were not counted, and `1` for the other three. It printed the table sizes and exited 0.
- **Wrong PDB name:** it stopped at `ORA-65011` and exited 1.
- **Plans:** the Oracle plans above came from the same container. The `vc_mathmodel` plan was taken after making
  its equivalent index `INVISIBLE`.

Run as SYSDBA inside the `oracle-database` container (rule 4):
`sudo docker exec -it oracle-database sqlplus / as sysdba @/tmp/geometry_reach_indexes_check.sql ORCLPDB1`

```sql
-- AccessPolicy geometry/image reachability: which VCELL indexes serve its lookups (READ-ONLY; creates nothing).
-- Run as SYSDBA inside the oracle-database container:
--   sqlplus / as sysdba @/tmp/geometry_reach_indexes_check.sql ORCLPDB1     (rehearsal: FREEPDB1)
-- docs/database-design-patterns.md, "Shared database", rule 4; Phase 4 design Q-1.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET LINESIZE 200
SET PAGESIZE 100
ALTER SESSION SET CONTAINER = &1;
COLUMN banner FORMAT A80
SELECT banner FROM v$version;

-- Every VCELL index whose LEADING column is one the policy looks up by. The first three are not declared in
-- SQLCreateAllTables; the last two are (geom_imageref, mathdesc_geomref) but prod's copies were never checked.
COLUMN index_name FORMAT A30
COLUMN table_name FORMAT A22
COLUMN column_name FORMAT A14
COLUMN status FORMAT A8
COLUMN visibility FORMAT A10
SELECT c.table_name, c.column_name, c.index_name, i.status, i.visibility, i.uniqueness
  FROM dba_ind_columns c JOIN dba_indexes i ON i.owner = c.index_owner AND i.index_name = c.index_name
 WHERE c.index_owner = 'VCELL' AND c.table_owner = 'VCELL' AND c.column_position = 1
   AND ((c.table_name = 'VC_SIMCONTEXT'         AND c.column_name = 'GEOMETRYREF')
     OR (c.table_name = 'VC_BIOMODELSIMCONTEXT' AND c.column_name = 'SIMCONTEXTREF')
     OR (c.table_name = 'VC_MATHMODEL'          AND c.column_name = 'MATHREF')
     OR (c.table_name = 'VC_GEOMETRY'           AND c.column_name = 'IMAGEREF')
     OR (c.table_name = 'VC_MATH'               AND c.column_name = 'GEOMETRYREF'))
 ORDER BY c.table_name, c.index_name;

-- The same five lookups, one row each, with the number of USABLE indexes: status VALID and visibility VISIBLE.
-- 0 = the lookup scans that table. An UNUSABLE or INVISIBLE index is listed above but not counted here, and neither
-- is a partitioned index (status N/A; check DBA_IND_PARTITIONS by hand if one is listed above).
SELECT t.table_name, t.column_name,
       (SELECT COUNT(*) FROM dba_ind_columns c
          JOIN dba_indexes i ON i.owner = c.index_owner AND i.index_name = c.index_name
         WHERE c.index_owner = 'VCELL' AND c.table_owner = 'VCELL' AND c.column_position = 1
           AND c.table_name = t.table_name AND c.column_name = t.column_name
           AND i.status = 'VALID' AND i.visibility = 'VISIBLE') AS usable_leading_indexes
  FROM (SELECT 'VC_SIMCONTEXT' table_name, 'GEOMETRYREF' column_name FROM dual
        UNION ALL SELECT 'VC_BIOMODELSIMCONTEXT', 'SIMCONTEXTREF' FROM dual
        UNION ALL SELECT 'VC_MATHMODEL', 'MATHREF' FROM dual
        UNION ALL SELECT 'VC_GEOMETRY', 'IMAGEREF' FROM dual
        UNION ALL SELECT 'VC_MATH', 'GEOMETRYREF' FROM dual) t
 ORDER BY t.table_name;

-- Table sizes (statistics; read-only), to judge the cost of a scan and of a plain index build.
COLUMN num_rows FORMAT 999,999,999
COLUMN mb FORMAT 999,999
SELECT t.table_name, t.num_rows, t.last_analyzed,
       (SELECT ROUND(SUM(s.bytes) / 1024 / 1024) FROM dba_segments s
         WHERE s.owner = 'VCELL' AND s.segment_name = t.table_name) AS mb
  FROM dba_tables t
 WHERE t.owner = 'VCELL'
   AND t.table_name IN ('VC_SIMCONTEXT', 'VC_BIOMODELSIMCONTEXT', 'VC_MATHMODEL', 'VC_GEOMETRY', 'VC_MATH', 'VC_IMAGE')
 ORDER BY t.table_name;
EXIT
```

### `vc_softwareversion.givenName`, Official and Backup versions (#2541): **APPLIED 2026-12-18, as `nvarchar2(255)`**

One nullable column on the row every save already writes for its new version, for the desktop's Official and Backup
versions ([#2541](https://github.com/virtualcell/vcell/issues/2541)). **A version is named when `givenName` is set;
when it is null, it is a Backup version, or one saved before versions could have names (before VCell 8.4), which counts
as Official** (`softwareVersion` in the same row tells which); there is no separate kind. The name can change after the save: a version can be
named, renamed, or have its name removed (making it a Backup version, unless it is from before names). Java definition:
`cbit.vcell.modeldb.SoftwareVersionTable` (`givenName`, `getSQLValueList`, `getSQLGivenNameUpdate`, `bindGivenName`;
`cbit.sql.Field.SQLDataType.nvarchar2_255`); written by `DbDriver.insertSoftwareVersion`, a prepared statement that
binds the name (null until a save sends one); read with every version's info through the
existing `LEFT OUTER JOIN` on `vc_softwareversion`. `init.sql` updated.

- `givenName nvarchar2(255)`: the name a user gave the version. **Unicode:** the shared database's character set is
  WE8MSWIN1252, so a `varchar2` silently loses any character outside Windows-1252, and a version name is free text.
  `nvarchar2` uses the national character set (AL16UTF16: 255 UTF-16 units, 510 bytes); PostgreSQL keeps
  `varchar(255)`, already Unicode (255 characters). The name is always **bound**, never put into the SQL
  (`SoftwareVersionTable.bindGivenName`): on Oracle with `setNString`, because `setString` converts through the
  database character set and loses the same characters; PostgreSQL's driver has no `setNString`. Not escaped with
  `TokenMangler` as other names are: stored as typed. Null for a version without one,
  for every version saved before this, and for versionables other than BioModels and MathModels. A blank name is
  written as null, so it has no name on both databases (Oracle stores `''` as null; PostgreSQL does not).

Decided with the lead architect (2026-12-17), after his question on #2542 about this table's purpose and mutability:
- **This table may be repurposed** to hold per-version facts beyond the software version, `givenName` among them,
  though it was made to record only the VCell software version. Its rows become **mutable** in `givenName` only;
  `softwareVersion` stays as written at the save.
- **Only the server's version is recorded.** `softwareVersion` is the server's (`vcell.softwareVersion` on the pod),
  and that is the version that matters to the database: no client-version column. (An earlier draft of this entry had
  one, and a `versionKind` column; both are gone.)
- **Official versus Backup is whether there is a name** (for versions saved since names), so naming, renaming and removing a name are one `UPDATE`.
- **Versions saved before names are kept at read time, not filled** (decided 2026-12-18). Under the rule before names
  a plain Save deleted the previous version, so every version still stored was kept on purpose or is its model's
  latest. Rather than write a generated name onto every one (a bulk update of a live table, plus a second run after
  the cutover, and names nobody chose), readers treat a version whose key is below the first key the release with
  names issues as kept: never pruned, and shown without a name. Keys only rise (one `newSeq` sequence), so one number,
  recorded at that release, marks the boundary. The desktop, which cannot know that number before the release, tells
  such a version by `softwareVersion` (older than 8.4, or unreadable). Cleanup must skip a version that **either**
  test calls from before names, so nothing shown as Official is ever pruned.

Why this table: the row is one per version (`versionableRef` is `UNIQUE`), written in the save's transaction, already
joined by every info read, and deleted with its version by every release's delete
(`DbDriver.deleteVersionableInit`), prod's included. `vcell_role` already has `UPDATE` on it, so renaming needs no
grant. A version saved before 2005 has no row here: renaming it changes nothing (`getSQLGivenNameUpdate` updates no
row), and the caller decides what that means.

Additive (rule 1): a new nullable column, no default, no constraint. Prod's release names its columns in its `INSERT`
and `SELECT`s, so it never reads or writes it (rule 2), and never `UPDATE`s this table; its rows get null, and those saved before the release with names are kept by the key rule above. `db-compare-schema` run with prod's release lists it as "found database column not in VCell
Software", informational only. No index: nothing filters on it in SQL yet (a model's versions are found by branch,
and the name is read with them). `CompareDatabaseSchema` compares only `VARCHAR…` types to each other, so
`NVARCHAR2` on both sides passes. On 19c, adding a nullable column with no default is a metadata-only change: no
rewrite and no rows touched, so it takes no long lock. **Apply before any image that writes it reaches a site:** from
this change on, `INSERT INTO vc_softwareversion` names the column, so a server image with it fails every save on a
database without it.

Test: `SoftwareVersionGivenNameSqlTest` (Oracle_IT, Oracle and PostgreSQL): the table as `SoftwareVersionTable`
creates it, a release-without-the-column insert beside it, named, record and blank-named rows, every name bound with
`bindGivenName`; 255 letters, 128 two-byte letters, and a name outside Windows-1252 read back unchanged; naming a Backup version (one prod's release saved
included), renaming, removing a name (null or blank), renaming a version with no row (no row changed), and the delete.

**Applied** by the lead architect on 2026-12-18, 18:40 UTC, as SYSDBA in the `oracle-database` container on
ORCLPDB1, as `nvarchar2(255)` (the script below, with that type on its `EXECUTE IMMEDIATE` line); post-check `GIVENNAME
NVARCHAR2 510 Y`, the table `VALID`, its four grants to `VCELL_ROLE` unchanged. The fill once proposed here was not
run, and is dropped (above).

The rehearsal below ran the script with `varchar2(255)`; the type is the only difference. `SoftwareVersionGivenNameSqlTest`
covers `nvarchar2` on Oracle (a name outside Windows-1252, and 128 two-byte letters, read back unchanged), but its
container's database is AL32UTF8, so it can't show what `setString` would lose on WE8MSWIN1252: after merge, a named
save on dev should read such a name back unchanged.

Rehearsed 2026-12-17 on `gvenzl/oracle-free:23-slim-faststart` (banner: Oracle AI Database 26ai Free Release
23.26.4.0.0) as SYSDBA with `FREEPDB1`, running the two scripts below copied verbatim from this entry: a stand-in
`VCELL.vc_softwareversion` in prod's shape (`id`, `versionableRef UNIQUE NOT NULL`, `softwareVersion varchar2(64) NOT
NULL`) holding two rows, `SELECT, INSERT, UPDATE, DELETE` to `vcell_role`, and a `vcell_service` holding only that role,
with the README's logon trigger. Free 23 has Enterprise features, so it cannot show an SE2-only failure; the script uses
only `ALTER TABLE ... ADD` / `SET UNUSED` and PL/SQL valid on 19c.
- **Apply**, exit 0: added `GIVENNAME VARCHAR2(255)`, nullable, after the three existing columns; the table `VALID`;
  its four grants to `VCELL_ROLE` unchanged.
- **Re-apply**, exit 0: skipped it.
- **As `vcell_service`** (session user `VCELL_SERVICE`, current schema `VCELL`), unqualified names: prod's three-column
  insert (`givenName` null); four-column inserts for an Official version (name with an escaped apostrophe) and a Backup
  version; naming a row prod's release wrote, renaming the Official version, removing a name, naming the Backup version;
  a 256-byte name refused (ORA-12899, actual 512); the rows read back; deletes by `versionableRef`, as
  `DbDriver.deleteVersionableInit` makes them, removed the rows with their names.
- **Undo**, exit 0: set it unused, 0 remaining; the table back to its three columns with every row kept, and prod's
  three-column insert and delete still worked. **Undo again**, exit 0: `absent`.
- **Apply after the undo**, exit 0: added it again (the unused column doesn't block its name); `vcell_service` passed
  the same checks; the final undo set it unused.
- A run with a PDB that doesn't exist stopped at the first statement (ORA-65011), exit 1.

Run as SYSDBA inside the `oracle-database` container (rule 4):
`sudo docker exec -it oracle-database sqlplus / as sysdba @/tmp/vc_softwareversion_givenname_apply_sysdba.sql ORCLPDB1`

```sql
-- vc_softwareversion.givenName: named and record versions (#2541) on the shared VCELL schema.
-- Run as SYSDBA inside the oracle-database container:  sqlplus / as sysdba @/tmp/vc_softwareversion_givenname_apply_sysdba.sql ORCLPDB1
-- (rehearsal: FREEPDB1). docs/database-design-patterns.md, "Shared database", rule 4.
-- Adds one nullable column, no default: on 19c a metadata-only change, no table rewrite, no rows touched.
-- Re-runnable: the column is added only if absent (by owner VCELL, table and column name). The table's existing
-- grants to vcell_role (SELECT, INSERT, UPDATE, DELETE) cover it, so there is no GRANT.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET LINESIZE 200
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
-- Edition and version (read-only)
COLUMN banner FORMAT A100
SELECT banner FROM v$version;

-- Pre-check (read-only): the table's columns before
COLUMN column_name FORMAT A24
COLUMN data_type FORMAT A10
COLUMN nullable FORMAT A8
SELECT column_name, data_type, data_length, nullable FROM dba_tab_columns
 WHERE owner = 'VCELL' AND table_name = 'VC_SOFTWAREVERSION' ORDER BY column_id;

DECLARE
  n INTEGER;
BEGIN
  SELECT COUNT(*) INTO n FROM dba_tab_columns
   WHERE owner = 'VCELL' AND table_name = 'VC_SOFTWAREVERSION' AND column_name = 'GIVENNAME';
  IF n > 0 THEN
    DBMS_OUTPUT.PUT_LINE('skipped GIVENNAME: it already exists');
  ELSE
    EXECUTE IMMEDIATE 'ALTER TABLE VCELL.vc_softwareversion ADD (givenName nvarchar2(255))';
    DBMS_OUTPUT.PUT_LINE('added GIVENNAME');
  END IF;
END;
/

-- Post-check (read-only): the columns after, and the table still VALID with its grants
SELECT column_name, data_type, data_length, nullable FROM dba_tab_columns
 WHERE owner = 'VCELL' AND table_name = 'VC_SOFTWAREVERSION' ORDER BY column_id;
COLUMN object_name FORMAT A20
COLUMN status FORMAT A8
SELECT object_name, status FROM dba_objects
 WHERE owner = 'VCELL' AND object_name = 'VC_SOFTWAREVERSION' AND object_type = 'TABLE';
COLUMN grantee FORMAT A12
COLUMN privilege FORMAT A10
SELECT grantee, privilege FROM dba_tab_privs
 WHERE owner = 'VCELL' AND table_name = 'VC_SOFTWAREVERSION' ORDER BY grantee, privilege;
EXIT
```

Undo (`vc_softwareversion_givenname_undo_sysdba.sql`, same route), only before any image that writes the column
reaches a site.

```sql
-- Undo of vc_softwareversion_givenname_apply_sysdba.sql, as SYSDBA:
--   sqlplus / as sysdba @/tmp/vc_softwareversion_givenname_undo_sysdba.sql ORCLPDB1   (rehearsal: FREEPDB1)
-- Only before any image that writes the column reaches a site.
-- SET UNUSED, not DROP COLUMN: a metadata-only change, where DROP COLUMN would rewrite every row of a table with one
-- row per saved version. The column becomes invisible and its name free; its space is reclaimed only by a later
-- ALTER TABLE ... DROP UNUSED COLUMNS at a quiet time, which nothing here needs.
-- Only if present; run again, it reports it absent.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CONTAINER = &1;
SET SERVEROUTPUT ON
DECLARE
  n INTEGER;
BEGIN
  SELECT COUNT(*) INTO n FROM dba_tab_columns
   WHERE owner = 'VCELL' AND table_name = 'VC_SOFTWAREVERSION' AND column_name = 'GIVENNAME';
  IF n > 0 THEN
    EXECUTE IMMEDIATE 'ALTER TABLE VCELL.vc_softwareversion SET UNUSED (givenName)';
    DBMS_OUTPUT.PUT_LINE('set unused GIVENNAME');
  ELSE
    DBMS_OUTPUT.PUT_LINE('absent GIVENNAME');
  END IF;
END;
/
-- Post-check (read-only): the column is gone
SELECT COUNT(*) AS remaining FROM dba_tab_columns
 WHERE owner = 'VCELL' AND table_name = 'VC_SOFTWAREVERSION' AND column_name = 'GIVENNAME';
EXIT
```

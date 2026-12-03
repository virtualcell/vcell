package org.vcell.restq.v2.simulations;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Date;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.server.SimulationExecutionStatusPersistent;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.server.SimulationQueueEntryStatusPersistent;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessagePersistent;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

/**
 * Test data for the job queries: three users' simulations and their job rows, written the way sched writes them
 * ({@code AdminDBTopLevel.insertSimulationJobStatus}).
 *
 * <p><b>Submit dates are midnights of different days.</b> These rows were written when PostgreSQL lost the time of day
 * of every date sched writes ({@code TO_DATE} through {@code VersionTable.formatDateToOracle}); {@code vc_simulationjob}
 * keeps it since #2409 (the other five tables still lose it, #2310). Jobs submitted on the same day have the same
 * submit date on both databases, and their order is decided by the job row's key, which grows in insert order:
 * exactly the tie the keyset order breaks.
 *
 * <pre>
 *   owner            simulation                  jobs (insert order; newest-first order is the reverse within a day)
 *   vcellNagios (3)  {@link #nagiosSim} (BioModel)  DAY1 run 1 job 0 completed, data
 *                                                 DAY2 run 2 job 0 completed, data
 *                                                 DAY3 run 3 jobs 0, 1, 2: running (nodeB), queued, waiting
 *   Administrator(2) {@link #adminSim} (BioModel)   DAY2 run 1 job 0 completed, data (site ALPHA, nodeA)
 *   randomUser (5)   {@link #randomSim} (MathModel) DAY3 run 1 job 0 failed
 * </pre>
 */
public final class SimulationJobRows {

    public static final LocalDate DAY1 = LocalDate.of(2026, 11, 26);
    public static final LocalDate DAY2 = LocalDate.of(2026, 11, 27);
    public static final LocalDate DAY3 = LocalDate.of(2026, 11, 28);
    public static final LocalDate DAY4 = LocalDate.of(2026, 11, 29);
    public static final String SITE = "REL";

    public KeyValue nagiosSim;
    public KeyValue adminSim;
    public KeyValue randomSim;
    public String nagiosBioModelName;
    public String randomMathModelName;

    private final AgroalConnectionFactory connectionFactory;
    private final AdminDBTopLevel adminDb;

    public SimulationJobRows(AgroalConnectionFactory connectionFactory) throws SQLException {
        this.connectionFactory = connectionFactory;
        this.adminDb = new AdminDBTopLevel(connectionFactory);
    }

    /** Saves the three documents and inserts the seven jobs. */
    public SimulationJobRows create() throws Exception {
        DatabaseServerImpl db = new DatabaseServerImpl(connectionFactory, connectionFactory.getKeyFactory());
        BioModel nagiosModel = XmlHelper.XMLToBioModel(new XMLSource(db.saveBioModel(TestEndpointUtils.vcellNagiosUser,
                new BigString(XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel())), null).toString()));
        nagiosSim = nagiosModel.getSimulations()[0].getVersion().getVersionKey();
        nagiosBioModelName = nagiosModel.getName();
        BioModel adminModel = XmlHelper.XMLToBioModel(new XMLSource(db.saveBioModel(TestEndpointUtils.administratorUser,
                new BigString(XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel())), null).toString()));
        adminSim = adminModel.getSimulations()[0].getVersion().getVersionKey();
        MathModel randomModel = XmlHelper.XMLToMathModel(new XMLSource(db.saveMathModel(TestEndpointUtils.randomUser,
                new BigString(XmlHelper.mathModelToXML(TestEndpointUtils.getTestMathModel())), null).toString()));
        randomSim = randomModel.getSimulations()[0].getVersion().getVersionKey();
        randomMathModelName = randomModel.getName();

        User nagios = TestEndpointUtils.vcellNagiosUser;
        insert(nagios, nagiosSim, 0, 16, DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        insert(nagios, nagiosSim, 0, 32, DAY2, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        insert(nagios, nagiosSim, 0, 48, DAY3, SchedulerStatus.RUNNING, SITE, "nodeB", false);
        insert(nagios, nagiosSim, 1, 48, DAY3, SchedulerStatus.QUEUED, SITE, null, false);
        insert(nagios, nagiosSim, 2, 48, DAY3, SchedulerStatus.WAITING, SITE, null, false);
        insert(TestEndpointUtils.administratorUser, adminSim, 0, 16, DAY2, SchedulerStatus.COMPLETED, "ALPHA", "nodeA", true);
        insert(TestEndpointUtils.randomUser, randomSim, 0, 16, DAY3, SchedulerStatus.FAILED, SITE, "nodeC", false);
        return this;
    }

    /** One job row, as sched inserts it. */
    public void insert(User owner, KeyValue simKey, int jobIndex, int taskId, LocalDate submitted, SchedulerStatus status,
                String site, String computeHost, boolean hasData) throws Exception {
        Date submitDate = date(submitted);
        SimulationExecutionStatusPersistent exe = status == SchedulerStatus.WAITING || status == SchedulerStatus.QUEUED
                ? null
                : new SimulationExecutionStatusPersistent(submitDate, computeHost, submitDate, status.isDone() ? submitDate : null, hasData, null);
        SimulationJobStatusPersistent.SchedulerStatus stored = SimulationJobStatusPersistent.SchedulerStatus.valueOf(status.name());
        adminDb.insertSimulationJobStatus(new SimulationJobStatusPersistent(VCellServerID.getServerID(site),
                new VCSimulationIdentifier(simKey, owner), jobIndex, submitDate, stored, taskId,
                SimulationMessagePersistent.fromSerialized(stored, null),
                new SimulationQueueEntryStatusPersistent(submitDate, 0, SimulationJobStatusPersistent.SimulationQueueID.QUEUE_ID_NULL),
                exe), true);
    }

    /** Changes a job's state in place, as sched's updates do (the submit date and key never change). */
    public void setState(KeyValue simKey, int jobIndex, int taskId, SchedulerStatus status) throws Exception {
        Connection con = connectionFactory.getConnection(new Object());
        try (PreparedStatement ps = con.prepareStatement(
                "UPDATE vc_simulationjob SET schedulerStatus = ? WHERE simRef = ? AND jobIndex = ? AND taskID = ?")) {
            ps.setInt(1, status.getDatabaseNumber());
            ps.setLong(2, Long.parseLong(simKey.toString()));
            ps.setInt(3, jobIndex);
            ps.setInt(4, taskId);
            if (ps.executeUpdate() != 1) {
                throw new IllegalStateException("no such job");
            }
            con.commit();
        } finally {
            con.close();
        }
    }

    /**
     * Makes a job row unreadable for this software with a raw update ({@code SET schedulerStatus = 99}, or
     * {@code SET queueID = NULL}, as on old data).
     */
    public void corrupt(KeyValue simKey, int jobIndex, int taskId, String assignment) throws Exception {
        Connection con = connectionFactory.getConnection(new Object());
        try (PreparedStatement ps = con.prepareStatement(
                "UPDATE vc_simulationjob SET " + assignment + " WHERE simRef = ? AND jobIndex = ? AND taskID = ?")) {
            ps.setLong(1, Long.parseLong(simKey.toString()));
            ps.setInt(2, jobIndex);
            ps.setInt(3, taskId);
            if (ps.executeUpdate() != 1) {
                throw new IllegalStateException("no such job");
            }
            con.commit();
        } finally {
            con.close();
        }
    }

    /** Deletes every document, simulation and job row (jobs cascade from their simulations). */
    public static void clear(AgroalConnectionFactory connectionFactory) throws Exception {
        TestEndpointUtils.clearAllBioModelEntries(connectionFactory);
    }

    public static Date date(LocalDate day) {
        return Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    /** A day's midnight as the API writes it: RFC 3339 with this JVM's offset. */
    public static String rfc3339(LocalDate day) {
        return OffsetDateTime.of(LocalDateTime.of(day, java.time.LocalTime.MIDNIGHT),
                ZoneId.systemDefault().getRules().getOffset(day.atStartOfDay())).toString();
    }
}

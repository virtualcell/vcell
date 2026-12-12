/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.modeldb;

import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.messaging.db.SimRunRequestDbDriver;
import cbit.vcell.messaging.db.SimulationJobDbDriver;
import cbit.vcell.messaging.db.SimulationJobQueryDbDriver;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.messaging.db.SimulationJobTable;
import cbit.vcell.messaging.db.SimulationRequirements;
import cbit.vcell.modeldb.ApiAccessToken.AccessTokenStatus;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.server.*;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.UseridIDExistsException;
import org.vcell.util.document.*;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.*;

/**
 * This type was created in VisualAge.
 */
public class AdminDBTopLevel extends AbstractDBTopLevel {

    private UserDbDriver userDB = null;
    private SimulationJobDbDriver jobDB = null;
    private SimulationJobQueryDbDriver jobQueryDB = null;
    private final SimRunRequestDbDriver runRequestDB = new SimRunRequestDbDriver();
    private final EventLogDbDriver eventLogDB;
    /** the job-event insert's query timeout, {@code vcell.eventlog.insertTimeoutSeconds} (default 2; proposal §3.7) */
    private final int jobEventInsertTimeoutSeconds;
    private final AnnouncementDbDriver announcementDB = new AnnouncementDbDriver();
    /** lost events, logged at ERROR at most once a minute per process (docs/sched-event-log-proposal.md §3.7) */
    static final EventLossLog EVENT_LOSS_LOG = new EventLossLog(lg, 60_000L, System::currentTimeMillis);

    /**
     * Reports an event lost before it reached the store (its payload could not be built), in the same rate-limited
     * ERROR log as a failed event insert (docs/sched-event-log-proposal.md §3.7). Never throws.
     */
    public static void reportLostEvent(String subject, Throwable cause) {
        EVENT_LOSS_LOG.lost(subject, cause);
    }
    private static final int SQL_ERROR_CODE_BADCONNECTION = 1010; //??????????????????????????????????????

    /**
     * DBTopLevel constructor comment.
     */
    public AdminDBTopLevel(ConnectionFactory aConFactory) throws SQLException{
        super(aConFactory);
        userDB = new UserDbDriver();
        jobDB = new SimulationJobDbDriver(aConFactory.getDatabaseSyntax());
        jobQueryDB = new SimulationJobQueryDbDriver(aConFactory.getDatabaseSyntax());
        eventLogDB = new EventLogDbDriver(aConFactory.getDatabaseSyntax());
        jobEventInsertTimeoutSeconds = EventLogDbDriver.insertTimeoutSecondsFromProperties();
    }


    public ExternalDataIdentifier[] getExternalDataIdentifiers(User fieldDataOwner, boolean bEnableRetry) throws SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return DbDriver.getFieldDataEDIs(
                    con, conFactory.getKeyFactory(), fieldDataOwner).ids;
        } catch(Throwable e){
            lg.error("failure in getExternalDataIdentifiers()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getExternalDataIdentifiers(fieldDataOwner, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    public VCInfoContainer getPublicOracleVCInfoContainer(boolean bEnableRetry) throws SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            User user = new User("empty", new KeyValue("223553217"));//temp user with no models so only public are returned
            return DbDriver.getVCInfoContainer(user, con, DatabaseSyntax.ORACLE, false);
        } catch(Throwable e){
            lg.error("failure in getVCInfoContainer()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getPublicOracleVCInfoContainer(false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Insert the method's description here.
     * Creation date: (10/6/2005 3:14:40 PM)
     */
    SimulationJobStatusPersistent[] getActiveJobs(Connection con, VCellServerID serverID) throws SQLException{
        SimulationJobStatusPersistent[] jobStatusArray = jobDB.getActiveJobs(con, serverID);
        return jobStatusArray;
    }

    public SimulationJobStatusPersistent[] getActiveJobs(VCellServerID serverID, boolean bEnableRetry) throws java.sql.SQLException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return jobDB.getActiveJobs(con, serverID);
        } catch(Throwable e){
            lg.error("failure in getActiveJobs()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getActiveJobs(serverID, false);
            } else {
                handle_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    public Map<KeyValue, SimulationRequirements> getSimulationRequirements(Collection<KeyValue> simKeys, boolean bEnableRetry) throws java.sql.SQLException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return jobDB.getSimulationRequirements(con, simKeys);
        } catch(Throwable e){
            lg.error("failure in getSimulationRequirements()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationRequirements(simKeys, false);
            } else {
                handle_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public Set<KeyValue> getUnreferencedSimulations(boolean bEnableRetry) throws java.sql.SQLException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            Set<KeyValue> unreferencedSimulations = DBBackupAndClean.getUnreferencedSimulations(con, conFactory.getDatabaseSyntax());
            return unreferencedSimulations;
        } catch(Throwable e){
            lg.error("failure in getUnreferencedSimulations()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getUnreferencedSimulations(false);
            } else {
                handle_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public SimulationJobStatusPersistent getSimulationJobStatus(KeyValue simKey, int jobIndex, int taskID, boolean bEnableRetry) throws java.sql.SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            SimulationJobStatusPersistent jobStatus = getSimulationJobStatus(con, simKey, jobIndex, taskID);
            return jobStatus;
        } catch(Throwable e){
            lg.error("failure in getSimulationJobStatus()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationJobStatus(simKey, jobIndex, taskID, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public SimulationJobStatusPersistent[] getSimulationJobStatusArray(KeyValue simKey, boolean bEnableRetry) throws java.sql.SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            SimulationJobStatusPersistent[] jobStatus = getSimulationJobStatusArray(con, simKey);
            return jobStatus;
        } catch(Throwable e){
            lg.error("failure in getSimulationJobStatusArray()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationJobStatusArray(simKey, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public SimulationJobStatusPersistent[] getSimulationJobStatusArray(KeyValue simKey, int jobIndex, boolean bEnableRetry) throws java.sql.SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            SimulationJobStatusPersistent[] jobStatus = getSimulationJobStatusArray(con, simKey, jobIndex);
            return jobStatus;
        } catch(Throwable e){
            lg.error("failure in getSimulationJobStatusArray()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationJobStatusArray(simKey, jobIndex, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    private static final String QUERY_VALUE = "QUERY_VALUE";

    private static int htmlWithBreak(String descr, StringBuffer sb, Statement stmt, String query) throws SQLException{
        sb.append("<br>" + descr);
        lg.info(query);
        ResultSet rset = stmt.executeQuery(query);
        int val = 0;
        if(rset.next()){
            val = rset.getInt(QUERY_VALUE);
            sb.append(val + "");
        }
        sb.append("</br>\n");
        rset.close();
        return val;
    }

    private static int executeCountQuery(Statement stmt, String query) throws SQLException{
        lg.info(query);
        ResultSet rset = stmt.executeQuery(query);
        int val = 0;
        if(rset.next()){
            val = rset.getInt(QUERY_VALUE);
        }
        rset.close();
        return val;
    }

    public enum NotifyValue {
        on, off, bounce, unknown
    }


    public record DbUsageSummary(
            DbUserSimCount[] simCounts_7Days,
            DbUserSimCount[] simCounts_30Days,
            DbUserSimCount[] simCounts_90Days,
            DbUserSimCount[] simCounts_180Days,
            DbUserSimCount[] simCounts_365Days,
            DbUsersRegisteredStats usersRegisteredStats,
            int totalUsers,
            int usersWithSims,
            int biomodelCount,
            int mathmodelCount,
            int publicBiomodelCount,
            int publicMathmodelCount,
            int simCount,
            int publicBiomodelSimCount,
            int publicMathmodelSimCount) {}
    public record DbUserSimCount(String userid, KeyValue userkey, String firstname, String lastname, String email, NotifyValue notify_value, int simCount) {}
    public record DbUsersRegisteredStats(int last1Week, int last1Month, int last3Months, int last6Months, int last12Months) {}

    public synchronized DbUsageSummary getUsageSummary(SpecialUser user) throws SQLException, DataAccessException{
        if (!user.isAdmin()){
            throw new PermissionException("not authorized");
        }
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        Statement stmt = null;
        try {
            stmt = con.createStatement();
            int regUsers_7days = executeCountQuery(stmt, "select count(*) " + QUERY_VALUE + " from vc_userinfo where insertdate >= (current_date - 7)");
            int regUsers_30days = executeCountQuery(stmt, "select count(*) " + QUERY_VALUE + " from vc_userinfo where insertdate >= (current_date - 30)");
            int regUsers_90days = executeCountQuery(stmt, "select count(*) " + QUERY_VALUE + " from vc_userinfo where insertdate >= (current_date - 90)");
            int regUsers_180days = executeCountQuery(stmt, "select count(*) " + QUERY_VALUE + " from vc_userinfo where insertdate >= (current_date - 180)");
            int regUsers_365days = executeCountQuery(stmt, "select count(*) " + QUERY_VALUE + " from vc_userinfo where insertdate >= (current_date - 365)");

            DbUsersRegisteredStats usersRegisteredStats = new DbUsersRegisteredStats(
                    regUsers_7days, regUsers_30days, regUsers_90days, regUsers_180days, regUsers_365days);

            String totalUsersQuery = "select count(*) " + QUERY_VALUE + " from vc_userinfo";
            int totalUsers = executeCountQuery(stmt, totalUsersQuery);

            String usersWithSimsQuery = "select count(distinct ownerref) " + QUERY_VALUE + " from vc_simulation";
            int usersWithSims = executeCountQuery(stmt, usersWithSimsQuery);

            String bmQuery = "select count(*) " + QUERY_VALUE + " from vc_biomodel";
            int biomodelCount = executeCountQuery(stmt, bmQuery);

            String mmQuery = "select count(*) " + QUERY_VALUE + " from vc_mathmodel";
            int mathmodelCount = executeCountQuery(stmt, mmQuery);

            String pubbmQuery = "select count(*) " + QUERY_VALUE + " from vc_biomodel where PRIVACY=0";
            int publicBiomodelCount = executeCountQuery(stmt, pubbmQuery);

            String pubmmQuery = "select count(*) " + QUERY_VALUE + " from vc_mathmodel where PRIVACY=0";
            int publicMathmodelCount = executeCountQuery(stmt, pubmmQuery);

            String allsims = "select count(*) " + QUERY_VALUE + " from vc_simulation";
            int simCount = executeCountQuery(stmt, allsims);

            String pubbmsimsQuery = "SELECT COUNT (*) " + QUERY_VALUE + " FROM VC_SIMULATION WHERE VC_SIMULATION.ID IN ("
                    + "SELECT DISTINCT VC_SIMULATION.ID FROM VC_BIOMODEL, VC_SIMULATION, VC_BIOMODELSIM "
                    + "WHERE VC_SIMULATION.ID = VC_BIOMODELSIM.simref "
                    + "AND VC_BIOMODEL.ID = VC_BIOMODELSIM.biomodelref "
                    + "AND vc_biomodel.privacy = 0)";
            int publicBiomodelSimCount = executeCountQuery(stmt, pubbmsimsQuery);

            String pubmmsimsQuery = "SELECT COUNT (*) " + QUERY_VALUE + " FROM VC_SIMULATION WHERE VC_SIMULATION.ID IN ("
                    + "SELECT DISTINCT VC_SIMULATION.ID FROM VC_MATHMODEL, VC_SIMULATION, VC_MATHMODELSIM "
                    + "WHERE VC_SIMULATION.ID = VC_MATHMODELSIM.simref "
                    + "AND VC_MATHMODEL.ID = VC_MATHMODELSIM.mathmodelref "
                    + "AND VC_MATHMODEL.privacy = 0)";
            int publicMathmodelSimCount = executeCountQuery(stmt, pubmmsimsQuery);

            DbUserSimCount[] userSimCounts_7Days = getUserSimCounts(stmt, 7);
            DbUserSimCount[] userSimCounts_30Days = getUserSimCounts(stmt, 30);
            DbUserSimCount[] userSimCounts_90Days = getUserSimCounts(stmt, 90);
            DbUserSimCount[] userSimCounts_180Days = getUserSimCounts(stmt, 180);
            DbUserSimCount[] userSimCounts_365Days = getUserSimCounts(stmt, 365);

            return new DbUsageSummary(
                    userSimCounts_7Days,
                    userSimCounts_30Days,
                    userSimCounts_90Days,
                    userSimCounts_180Days,
                    userSimCounts_365Days,
                    usersRegisteredStats,
                    totalUsers,
                    usersWithSims,
                    biomodelCount,
                    mathmodelCount,
                    publicBiomodelCount,
                    publicMathmodelCount,
                    simCount,
                    publicBiomodelSimCount,
                    publicMathmodelSimCount);
        } catch(Throwable e){
            lg.error("failure in getSimulationJobStatusArray()", e);
            handle_DataAccessException_SQLException(e);
            return null; // never gets here;
        } finally {
            try {
                if(stmt != null){
                    stmt.close();
                }
            } catch(Exception e){
                lg.error(e.getMessage(), e);
            }
            conFactory.release(con, lock);
        }
    }

    public DbUserSimCount[] getUserSimCounts(int pastTime_days) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        Statement stmt = null;
        try {
            stmt = con.createStatement();
            return getUserSimCounts(stmt, pastTime_days);
        } catch(Throwable e){
            lg.error("failure in getSimulationJobStatusArray()", e);
            handle_DataAccessException_SQLException(e);
            return null; // never gets here;
        } finally {
            try {
                if(stmt != null){
                    stmt.close();
                }
            } catch(Exception e){
                lg.error(e.getMessage(), e);
            }
            conFactory.release(con, lock);
        }
    }

    private DbUserSimCount[] getUserSimCounts(Statement stmt, int pastTime_days) throws SQLException {
        ResultSet rset = stmt.executeQuery(
                "SELECT userid, vc_userinfo.id, email, firstname, lastname, notify, COUNT(vc_simulationjob.id) simcount FROM vc_userinfo,  vc_simulation,  vc_simulationjob"
                        + " WHERE vc_userinfo.id = vc_simulation.ownerref AND "
                        + "vc_simulationjob.simref = vc_simulation.id AND "
                        + "vc_simulationjob.submitdate >= (CURRENT_DATE -" + pastTime_days + ")" + " GROUP BY userid, vc_userinfo.id, email, firstname, lastname, notify ORDER BY simcount desc");
        ArrayList<DbUserSimCount> userSimCounts = new ArrayList<>();
        HashSet<NotifyValue> notify_values = new HashSet<>();
        while (rset.next()) {
            String userid = rset.getString(1);
            KeyValue userkey = new KeyValue(rset.getBigDecimal(2));
            String email = rset.getString(3);
            String firstname = rset.getString(4);
            String lastname = rset.getString(5);
            String notify_str = rset.getString(6);
            NotifyValue notify_value = null;
            try {
                notify_value = NotifyValue.valueOf(notify_str);
            }catch (Exception e){
                lg.error("failed to parse boolean value: " + notify_str, e);
            }
            notify_values.add(notify_value);
            int userSimCount = rset.getInt(7);
            userSimCounts.add(new DbUserSimCount(userid, userkey, firstname, lastname, email, notify_value, userSimCount));
        }
        System.out.println("notify string values is " + notify_values);
        rset.close();
        return userSimCounts.toArray(new DbUserSimCount[0]);
    }


    public synchronized String getBasicStatistics() throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        Statement stmt = null;
        try {
            StringBuffer sb = new StringBuffer(
                    "<html>" +
                            "<head>\n" +
                            "</head>\n" +
                            "<body>");
            stmt = con.createStatement();
            final int[] pastTime = new int[]{7, 30, 90, 180, 365};
            final String[] pastTimeDescr = new String[]{"last week", "last month", "last 3 month", "last 6 month", "last year"};
            for(int i = 0; i < pastTimeDescr.length; i++){
                htmlWithBreak("Users registered (" + pastTimeDescr[i] + ")=", sb, stmt, "select count(*) " + QUERY_VALUE + " from vc_userinfo where insertdate >= (current_date - " + pastTime[i] + ")");
            }

            String totalUsersQuery = "select count(*) " + QUERY_VALUE + " from vc_userinfo";
            htmlWithBreak("Number users=", sb, stmt, totalUsersQuery);

            String usersWithSimsQuery = "select count(distinct ownerref) " + QUERY_VALUE + " from vc_simulation";
            htmlWithBreak("Users with simulations=", sb, stmt, usersWithSimsQuery);

            String bmQuery = "select count(*) " + QUERY_VALUE + " from vc_biomodel";
            htmlWithBreak("Biomodels=", sb, stmt, bmQuery);

            String mmQuery = "select count(*) " + QUERY_VALUE + " from vc_mathmodel";
            htmlWithBreak("Mathmodels=", sb, stmt, mmQuery);

            String allModelsQuery = "select count(*) " + QUERY_VALUE + " from (select vc_biomodel.id from vc_biomodel union select vc_mathmodel.id from vc_mathmodel) t";
            htmlWithBreak("Total models=", sb, stmt, allModelsQuery);

            String pubbmQuery = "select count(*) " + QUERY_VALUE + " from vc_biomodel where PRIVACY=0";
            htmlWithBreak("Public biomodels=", sb, stmt, pubbmQuery);

            String pubmmQuery = "select count(*) " + QUERY_VALUE + " from vc_mathmodel where PRIVACY=0";
            htmlWithBreak("Public math models=", sb, stmt, pubmmQuery);

            String puballModelsQuery = "select count(*) " + QUERY_VALUE + " from (select vc_biomodel.id from vc_biomodel where PRIVACY=0 union select vc_mathmodel.id from vc_mathmodel where PRIVACY=0) t";
            htmlWithBreak("Total public models=", sb, stmt, puballModelsQuery);

            String allsims = "select count(*) " + QUERY_VALUE + " from vc_simulation";
            htmlWithBreak("Number simulations=", sb, stmt, allsims);

            String pubbmsimsQuery = "SELECT COUNT (*) " + QUERY_VALUE + " FROM VC_SIMULATION WHERE VC_SIMULATION.ID IN ("
                    + "SELECT DISTINCT VC_SIMULATION.ID FROM VC_BIOMODEL, VC_SIMULATION, VC_BIOMODELSIM "
                    + "WHERE VC_SIMULATION.ID = VC_BIOMODELSIM.simref "
                    + "AND VC_BIOMODEL.ID = VC_BIOMODELSIM.biomodelref "
                    + "AND vc_biomodel.privacy = 0)";
            int pubbmsimsval = htmlWithBreak("Public biomodel simulations=", sb, stmt, pubbmsimsQuery);

            String pubmmsimsQuery = "SELECT COUNT (*) " + QUERY_VALUE + " FROM VC_SIMULATION WHERE VC_SIMULATION.ID IN ("
                    + "SELECT DISTINCT VC_SIMULATION.ID FROM VC_MATHMODEL, VC_SIMULATION, VC_MATHMODELSIM "
                    + "WHERE VC_SIMULATION.ID = VC_MATHMODELSIM.simref "
                    + "AND VC_MATHMODEL.ID = VC_MATHMODELSIM.mathmodelref "
                    + "AND VC_MATHMODEL.privacy = 0)";
            int pubmmsimsval = htmlWithBreak("Public math model simulations=", sb, stmt, pubmmsimsQuery);

            String puballsimssQuery = "select sum(t." + QUERY_VALUE + ") " + QUERY_VALUE + " from (" +
                    pubbmsimsQuery +
                    " union " +
                    pubmmsimsQuery +
                    ") t";
            htmlWithBreak("Total public simulations=", sb, stmt, puballsimssQuery);

            sb.append("<br></br>");
            sb.append("<h2>Users running sims over various time periods:</h2>");
            sb.append("<table>");
            sb.append("<tr>");
            for(int j = 0; j < pastTimeDescr.length; j++){
                sb.append("<th>" + pastTimeDescr[j] + "</th><th>Total</th>");
            }
            sb.append("</tr>");
            TreeMap<String, ArrayList<String>> pastMapRows = new TreeMap<>();
            int maxRows = 0;
            for(int i = 0; i < pastTimeDescr.length; i++){
                ResultSet rset = stmt.executeQuery(
                        "SELECT userid,  COUNT(vc_simulationjob.id) simcount FROM vc_userinfo,  vc_simulation,  vc_simulationjob"
                                + " WHERE vc_userinfo.id = vc_simulation.ownerref AND "
                                + "vc_simulationjob.simref = vc_simulation.id AND "
                                + "vc_simulationjob.submitdate >= (CURRENT_DATE -" + pastTime[i] + ")" + " GROUP BY userid ORDER BY simcount desc");
                ArrayList<String> rows = new ArrayList<>();
                pastMapRows.put(pastTimeDescr[i], rows);
                while (rset.next()) {
                    rows.add("<td>" + rset.getString(1) + "</td><td>" + rset.getInt(2) + "</td>");
                }
                rset.close();
                maxRows = Math.max(maxRows, rows.size());
            }
            for(int i = 0; i < maxRows; i++){
                sb.append("<tr>");
                for(int j = 0; j < pastMapRows.size(); j++){
                    ArrayList<String> rows = pastMapRows.get(pastTimeDescr[j]);
                    if(i < rows.size()){
                        sb.append(rows.get(i));
                    } else {
                        sb.append("<td></td><td></td>");
                    }
                }
                sb.append("</tr>");
            }
            sb.append("</table>");
            sb.append("</body></html>");
            return sb.toString();
        } catch(Throwable e){
            lg.error("failure in getSimulationJobStatusArray()", e);
            handle_DataAccessException_SQLException(e);
            return null; // never gets here;
        } finally {
            try {
                if(stmt != null){
                    stmt.close();
                }
            } catch(Exception e){
                lg.error(e.getMessage(), e);
            }
            conFactory.release(con, lock);
        }
        //select vcuserid,count(vc_simulationjob.id) simcount
        //from vc_userinfo,vc_simulation,vc_simulationjob
        //where vc_userinfo.id = vc_simulation.ownerref
        //and vc_simulationjob.simref = vc_simulation.id
        //and vc_simulationjob.submitdate >= to_date('04-SEP-2016','DD-MM-YY')
        //and vc_simulationjob.submitdate <= to_date('05-SEP-2016','DD-MM-YY')
        //group by userid
        //order by simcount desc
    }

    /**
     * Insert the method's description here.
     * Creation date: (9/3/2003 8:59:46 AM)
     *
     * @param conditions java.lang.String
     * @return java.util.List
     */
    public java.util.List<SimpleJobStatusPersistent> getSimpleJobStatus(String conditions, int startRow, int maxNumRows, boolean bEnableRetry) throws java.sql.SQLException, org.vcell.util.DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return jobDB.getSimpleJobStatus(con, conditions, startRow, maxNumRows);
        } catch(Throwable e){
            lg.error("failure in getSimpleJobStatus()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimpleJobStatus(conditions, startRow, maxNumRows, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public java.util.List<SimulationJobStatusPersistent> getSimulationJobStatus(SimpleJobStatusQuerySpec simStatusQuerySpec, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return jobDB.getSimulationJobStatus(con, simStatusQuerySpec);
        } catch(Throwable e){
            lg.error("failure in getSimpleJobStatus()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationJobStatus(simStatusQuerySpec, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    /**
     * One page of simulation jobs, newest first, after the query's position (keyset paging; the v2 job queries,
     * docs/api-v2-run-control-design.md §2.6). Read-only.
     */
    public SimulationJobQuery.Page querySimulationJobs(SimulationJobQuery query, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return jobQueryDB.query(con, query);
        } catch(Throwable e){
            lg.error("failure in querySimulationJobs()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return querySimulationJobs(query, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public java.util.List<SimpleJobStatusPersistent> getSimpleJobStatus(SimpleJobStatusQuerySpec simStatusQuerySpec, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return jobDB.getSimpleJobStatus(con, simStatusQuerySpec);
        } catch(Throwable e){
            lg.error("failure in getSimpleJobStatus()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimpleJobStatus(simStatusQuerySpec, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    /**
     * Insert the method's description here.
     * Creation date: (10/6/2005 3:08:22 PM)
     */
    SimulationJobStatusPersistent getSimulationJobStatus(Connection con, KeyValue simKey, int jobIndex, int taskID) throws SQLException{
        SimulationJobStatusPersistent jobStatus = jobDB.getSimulationJobStatus(con, simKey, jobIndex, taskID, false);
        return jobStatus;
    }


    /**
     * Insert the method's description here.
     * Creation date: (10/6/2005 3:08:22 PM)
     */
    SimulationJobStatusPersistent[] getSimulationJobStatusArray(Connection con, KeyValue simKey) throws SQLException{
        SimulationJobStatusPersistent[] jobStatus = jobDB.getSimulationJobStatusArray(con, simKey, false);
        return jobStatus;
    }

    /**
     * Insert the method's description here.
     * Creation date: (10/6/2005 3:08:22 PM)
     */
    SimulationJobStatusPersistent[] getSimulationJobStatusArray(Connection con, KeyValue simKey, int jobIndex) throws SQLException{
        SimulationJobStatusPersistent[] jobStatus = jobDB.getSimulationJobStatusArray(con, simKey, jobIndex, false);
        return jobStatus;
    }


    /**
     * Insert the method's description here.
     * Creation date: (1/31/2003 2:35:44 PM)
     *
     * @param bActiveOnly boolean
     * @param owner       cbit.vcell.server.User
     * @return cbit.vcell.solvers.SimulationJobStatus[]
     */
    SimulationJobStatusPersistent[] getSimulationJobStatus(Connection con, boolean bActiveOnly, User owner) throws java.sql.SQLException, DataAccessException{
        return jobDB.getSimulationJobStatus(con, bActiveOnly, owner);
    }


    /**
     * Insert the method's description here.
     * Creation date: (1/31/2003 2:35:44 PM)
     *
     * @param bActiveOnly boolean
     * @param owner       cbit.vcell.server.User
     * @return cbit.vcell.solvers.SimulationJobStatus[]
     */
    SimulationJobStatusPersistent[] getSimulationJobStatus(boolean bActiveOnly, User owner, boolean bEnableRetry) throws java.sql.SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return jobDB.getSimulationJobStatus(con, bActiveOnly, owner);
        } catch(Throwable e){
            lg.error("failure in getSimulationJobStatus()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationJobStatus(bActiveOnly, owner, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    SimulationStatusPersistent[] getSimulationStatus(KeyValue simulationKeys[], boolean bEnableRetry) throws java.sql.SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            SimulationJobStatusPersistent[] jobStatuses = jobDB.getSimulationJobStatus(con, simulationKeys);
            SimulationStatusPersistent[] simStatuses = new SimulationStatusPersistent[simulationKeys.length];
            for(int i = 0; i < simulationKeys.length; i++){
                Vector<SimulationJobStatusPersistent> v = new Vector<SimulationJobStatusPersistent>();
                for(SimulationJobStatusPersistent jobStatus : jobStatuses){
                    if(jobStatus.getVCSimulationIdentifier().getSimulationKey().equals(simulationKeys[i])){
                        v.add(jobStatus);
                    }
                }
                if(v.isEmpty()){
                    simStatuses[i] = null;
                } else {
                    simStatuses[i] = new SimulationStatusPersistent(v.toArray(SimulationJobStatusPersistent[]::new));
                }
            }
            return simStatuses;
        } catch(Throwable e){
            lg.error("failure in getSimulationStatus()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationStatus(simulationKeys, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    SimulationStatusPersistent getSimulationStatus(KeyValue simKey, boolean bEnableRetry) throws java.sql.SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            SimulationJobStatusPersistent[] jobStatuses = jobDB.getSimulationJobStatus(con, simKey);
            if(jobStatuses.length > 0){
                return new SimulationStatusPersistent(jobStatuses);
            } else {
                return null;
            }
        } catch(Throwable e){
            lg.error("failure in getSimulationStatus()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationStatus(simKey, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    /**
     * @param userid           username
     * @param digestedPassword
     * @param bEnableRetry     try again if first attempt fails
     * @param isLocal          TODO
     * @return User object
     * @throws DataAccessException
     * @throws java.sql.SQLException
     * @throws ObjectNotFoundException
     */
    public User getUser(String userid, UserLoginInfo.DigestedPassword digestedPassword, boolean bEnableRetry, boolean isLocal)
            throws DataAccessException, java.sql.SQLException, ObjectNotFoundException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getUserFromUseridAndPassword(con, userid, digestedPassword, isLocal);
        } catch(Throwable e){
            lg.error("failure in getUser()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getUser(userid, digestedPassword, false, isLocal);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    public void setUserIdentityFromIdentityProvider(User user, String authSubject, String authIssuer, boolean bEnableRetry) throws SQLException, DataAccessException {
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            userDB.mapUserIdentity(con, user, authSubject, authIssuer, conFactory.getKeyFactory());
        } catch(Throwable e){
            lg.error("failure in getUserIdentityFromAuth0()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                setUserIdentityFromIdentityProvider(user, authSubject, authIssuer, false);
            } else {
                handle_DataAccessException_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    public boolean deleteUserIdentity(User user, String authSubject, String authIssuer, boolean bEnableRetry) throws SQLException, DataAccessException {
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.removeUserIdentity(con, user, authSubject, authIssuer);
        } catch(Throwable e){
            lg.error("failure in getUserIdentityFromAuth0()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return deleteUserIdentity(user, authSubject, authIssuer, false);
            } else {
                handle_DataAccessException_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }
        return false; // should never get here
    }

    public List<UserIdentity> getUserIdentitiesFromSubjectAndIssuer(String subject, String issuer, boolean bEnableRetry)
            throws DataAccessException, java.sql.SQLException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getUserIdentitiesFromSubjectAndIssuer(con, subject, issuer);
        } catch(Throwable e){
            lg.error("failure in getUserIdentityFromAuth0()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getUserIdentitiesFromSubjectAndIssuer(subject, issuer, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public ApiAccessToken generateApiAccessToken(KeyValue apiClientKey, User user, Date expirationDate, boolean bEnableRetry)
            throws DataAccessException, java.sql.SQLException, ObjectNotFoundException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            ApiAccessToken apiAccessToken = userDB.generateApiAccessToken(con, conFactory.getKeyFactory(), apiClientKey, user, expirationDate);
            con.commit();
            return apiAccessToken;
        } catch(Throwable e){
            lg.error("failure in generateApiAccessToken()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("failure in rollback in generateApiAccessToken(), bEnableRetry=" + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return generateApiAccessToken(apiClientKey, user, expirationDate, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public void setApiAccessTokenStatus(ApiAccessToken accessToken, AccessTokenStatus newAccessTokenStatus, boolean bEnableRetry) throws SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            userDB.setApiAccessTokenStatus(con, accessToken.getKey(), newAccessTokenStatus);
            con.commit();
        } catch(Throwable e){
            lg.error("failure in setApiAccessTokenStatus()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                setApiAccessTokenStatus(accessToken, newAccessTokenStatus, false);
            } else {
                handle_DataAccessException_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    /**
     * The newest (at most {@code maxRows}) tokens of {@code user} for {@code apiClientKey}, not invalidated, expiring in
     * ({@code expiresAfter}, {@code expiresNoLaterThan}] ({@link UserDbDriver#getReusableApiAccessTokens}).
     */
    public java.util.List<ApiAccessToken> getReusableApiAccessTokens(KeyValue apiClientKey, User user, Date expiresAfter, Date expiresNoLaterThan,
                                                    int maxRows, boolean bEnableRetry) throws SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getReusableApiAccessTokens(con, conFactory.getDatabaseSyntax(), apiClientKey, user, expiresAfter, expiresNoLaterThan, maxRows);
        } catch(Throwable e){
            lg.error("failure in getReusableApiAccessTokens()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getReusableApiAccessTokens(apiClientKey, user, expiresAfter, expiresNoLaterThan, maxRows, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public ApiAccessToken getApiAccessToken(String accessToken, boolean bEnableRetry) throws SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getApiAccessToken(con, conFactory.getDatabaseSyntax(), accessToken);
        } catch(Throwable e){
            lg.error("failure in getApiAccessToken()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getApiAccessToken(accessToken, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public ApiClient getApiClient(String clientId, boolean bEnableRetry) throws SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getApiClient(con, clientId);
        } catch(Throwable e){
            lg.error("failure in getApiClient()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getApiClient(clientId, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public SpecialUser getUser(String userid, boolean bEnableRetry) throws DataAccessException, java.sql.SQLException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getUserFromUserid(con, userid);
        } catch(Throwable e){
            lg.error("failure in getUser()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getUser(userid, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    public User getVCellSupportUser(boolean bEnableRetry) throws DataAccessException, java.sql.SQLException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getVCellSupportUser(con);
        } catch(Throwable e){
            lg.error("failure in getUser()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getVCellSupportUser(false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public User getUserFromSimulationKey(KeyValue simKey, boolean bEnableRetry) throws DataAccessException, java.sql.SQLException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return jobDB.getUserFromSimulationKey(con, simKey);
        } catch(Throwable e){
            lg.error("failure in getUserFromSimulationKey()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getUserFromSimulationKey(simKey, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public UserInfo getUserInfo(KeyValue key, boolean bEnableRetry)
            throws DataAccessException, java.sql.SQLException, ObjectNotFoundException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getUserInfo(con, key);
        } catch(Throwable e){
            lg.error("failure in getUserInfo()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getUserInfo(key, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    public void sendLostPassword(String userid, boolean bEnableRetry) throws DataAccessException, java.sql.SQLException, ObjectNotFoundException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            userDB.sendLostPassword(con, userid);
        } catch(Throwable e){
            lg.error("failure in sendLostPassword()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                sendLostPassword(userid, false);
            } else {
                handle_DataAccessException_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }

    }


    public UserInfo[] getUserInfos(boolean bEnableRetry)
            throws DataAccessException, java.sql.SQLException, ObjectNotFoundException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return userDB.getUserInfos(con);
        } catch(Throwable e){
            lg.error("failure in getUserInfos()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getUserInfos(false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public void insertSimulationJobStatus(SimulationJobStatusPersistent simulationJobStatus, boolean bEnableRetry) throws SQLException, DataAccessException, UpdateSynchronizationException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            insertSimulationJobStatus(con, simulationJobStatus);
            con.commit();
        } catch(Throwable e){
            lg.error("failure in insertSimulationJobStatus()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                insertSimulationJobStatus(simulationJobStatus, false);
            } else {
                handle_DataAccessException_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    /**
     * Insert the method's description here.
     * Creation date: (10/3/2005 3:33:09 PM)
     */
    void insertSimulationJobStatus(Connection con, SimulationJobStatusPersistent simulationJobStatus) throws SQLException, UpdateSynchronizationException{
        jobDB.insertSimulationJobStatus(con, simulationJobStatus, conFactory.getKeyFactory().getNewKey(con));
        VCMongoMessage.sendSimJobStatusInsert(simulationJobStatus);
    }


    /**
     * This method was created in VisualAge.
     *
     * @param newUserInfo cbit.sql.UserInfo
     * @return cbit.sql.UserInfo
     */
    public KeyValue insertUserInfo(UserInfo newUserInfo, boolean bEnableRetry) throws SQLException, UseridIDExistsException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            if(userDB.getUserFromUserid(con, newUserInfo.userid) != null){
                throw new UseridIDExistsException("Insert new user failed: username '" + newUserInfo.userid + "' already exists");
            }
            KeyValue key = userDB.insertUserInfo(con, conFactory.getKeyFactory(), newUserInfo);
            con.commit();
            return key;
        } catch(Throwable e){
            lg.error("failure in insertUserInfo()", e);
            if(e instanceof UseridIDExistsException){
                throw (UseridIDExistsException) e;
            }
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return insertUserInfo(newUserInfo, false);
            } else {
                handle_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    public void updateSimulationJobStatus(SimulationJobStatusPersistent newSimulationJobStatus, boolean bEnableRetry) throws SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            updateSimulationJobStatus(con, newSimulationJobStatus);
            con.commit();
        } catch(UpdateSynchronizationException e){
            // the row is already done; nothing was written. Expected when a writer's copy is stale, not a failure.
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            throw e;
        } catch(Throwable e){
            lg.error("failure in updateSimulationJobStatus()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                updateSimulationJobStatus(newSimulationJobStatus, false);
            } else {
                handle_DataAccessException_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }
    }


    /**
     * Insert the method's description here.
     * Creation date: (10/6/2005 3:20:41 PM)
     */
    void updateSimulationJobStatus(Connection con, SimulationJobStatusPersistent newSimulationJobStatus) throws SQLException, UpdateSynchronizationException{
        int rowsChanged = jobDB.updateSimulationJobStatus(con, newSimulationJobStatus);
        if (rowsChanged == 0){
            throw new UpdateSynchronizationException("job status not updated, the job is already done (or missing) in the database: simKey="
                    + newSimulationJobStatus.getVCSimulationIdentifier().getSimulationKey()
                    + ", jobIndex=" + newSimulationJobStatus.getJobIndex() + ", taskID=" + newSimulationJobStatus.getTaskID()
                    + ", attempted status=" + newSimulationJobStatus.getSchedulerStatus().getDescription());
        }
        VCMongoMessage.sendSimJobStatusUpdate(newSimulationJobStatus);
    }


    /**
     * This method was created in VisualAge.
     *
     * @param newUserInfo cbit.sql.UserInfo
     * @return cbit.sql.UserInfo
     */
    KeyValue updateUserInfo(UserInfo newUserInfo, boolean bEnableRetry) throws SQLException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            userDB.updateUserInfo(con, newUserInfo);
            con.commit();
            return newUserInfo.id;
        } catch(Throwable e){
            lg.error("failure in updateUserInfo()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return updateUserInfo(newUserInfo, false);
            } else {
                handle_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    void updateUserStat(UserLoginInfo userLoginInfo, boolean bEnableRetry) throws SQLException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            userDB.updateUserStat(con, conFactory.getKeyFactory(), userLoginInfo);
            con.commit();
        } catch(Throwable e){
            lg.error("failure in updateUserStat()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                updateUserStat(userLoginInfo, false);
            } else {
                handle_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    public KeyValue[] getSimulationKeysFromBiomodel(KeyValue biomodelKey, boolean bEnableRetry) throws SQLException, DataAccessException{
        BioModelDbDriver bioModelDbDriver = new BioModelDbDriver(conFactory.getDatabaseSyntax(), conFactory.getKeyFactory());
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return bioModelDbDriver.getSimulationEntriesFromBioModel(con, biomodelKey);
        } catch(Throwable e){
            lg.error("failure in getSimulationKeysFromBiomodel()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimulationKeysFromBiomodel(biomodelKey, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here;
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    // ========================================================================
    // Period-bounded usage report primitives.
    //
    // These are used by the admincli `report` toolkit to produce NIH RPPR-style
    // metrics. Unlike getBasicStatistics() above, these queries take explicit
    // [start, end] / asof dates as PreparedStatement parameters and reference
    // columns through Table-class Field objects rather than embedded literals.
    //
    // See .claude/commands/admin-report.md for the toolkit overview and the
    // recipe for assembling an RPPR report.
    // ========================================================================

    /**
     * Cumulative metrics evaluated as of a given date (inclusive).
     * Naming maps to the corresponding picocli enum value via case-insensitive
     * conversion (e.g. {@code --metric total-users} -> {@link #TOTAL_USERS}).
     */
    public enum AsOfMetric {
        TOTAL_USERS,
        USERS_WITH_SIMS,
        BIOMODELS,
        MATHMODELS,
        TOTAL_MODELS,
        SIMULATIONS,
        PUBLIC_BIOMODELS,
        PUBLIC_MATHMODELS,
        PUBLIC_MODELS,
        PUBLIC_BIOMODEL_SIMS,
        PUBLIC_MATHMODEL_SIMS,
        PUBLIC_SIMS
    }

    /** One row per active user; a {@code null} field means the user record had no value for it. */
    public record ActiveUser(String userid, String email, String company, String country) {}

    /** Count of {@code vc_userinfo} rows whose insertDate falls in {@code [start, end]} inclusive. */
    public int countNewUsers(LocalDate start, LocalDate end) throws SQLException, DataAccessException {
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            String sql = "select count(*) from " + UserTable.table.getTableName()
                    + " where " + UserTable.table.insertDate.getQualifiedColName() + " >= ?"
                    + " and " + UserTable.table.insertDate.getQualifiedColName() + " <= ?";
            return executeCountPrepared(con, sql,
                    java.sql.Date.valueOf(start), java.sql.Date.valueOf(end));
        } catch (Throwable e) {
            lg.error("failure in countNewUsers()", e);
            handle_DataAccessException_SQLException(e);
            return 0;
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Count of {@code vc_simulationjob} rows whose submitDate falls in {@code [start, end]} inclusive.
     * <p>
     * NOTE: this number undercounts the true historical number of jobs that ran. {@code vc_simulationjob}
     * has ON DELETE CASCADE on its parent simulation, so jobs whose parent simulation was later
     * deleted/replaced are gone from the table. For total jobs ever submitted to the compute cluster,
     * use SLURM accounting (see {@code .claude/commands/admin-report.md}).
     */
    public int countSimJobsInDb(LocalDate start, LocalDate end) throws SQLException, DataAccessException {
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            String sql = "select count(*) from " + SimulationJobTable.table.getTableName()
                    + " where " + SimulationJobTable.table.submitDate.getQualifiedColName() + " >= ?"
                    + " and " + SimulationJobTable.table.submitDate.getQualifiedColName() + " <= ?";
            return executeCountPrepared(con, sql,
                    java.sql.Date.valueOf(start), java.sql.Date.valueOf(end));
        } catch (Throwable e) {
            lg.error("failure in countSimJobsInDb()", e);
            handle_DataAccessException_SQLException(e);
            return 0;
        } finally {
            conFactory.release(con, lock);
        }
    }

    /** Count for the chosen as-of metric, evaluated at {@code asOf} (inclusive). */
    public int countAsOf(AsOfMetric metric, LocalDate asOf) throws SQLException, DataAccessException {
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return countAsOfImpl(con, metric, java.sql.Date.valueOf(asOf));
        } catch (Throwable e) {
            lg.error("failure in countAsOf(" + metric + ")", e);
            handle_DataAccessException_SQLException(e);
            return 0;
        } finally {
            conFactory.release(con, lock);
        }
    }

    private int countAsOfImpl(Connection con, AsOfMetric metric, java.sql.Date asOf) throws SQLException {
        return switch (metric) {
            case TOTAL_USERS -> executeCountPrepared(con,
                    "select count(*) from " + UserTable.table.getTableName()
                            + " where " + UserTable.table.insertDate.getQualifiedColName() + " <= ?",
                    asOf);
            case USERS_WITH_SIMS -> executeCountPrepared(con,
                    "select count(distinct " + SimulationTable.table.ownerRef.getQualifiedColName() + ")"
                            + " from " + SimulationTable.table.getTableName()
                            + " where " + SimulationTable.table.versionDate.getQualifiedColName() + " <= ?",
                    asOf);
            case BIOMODELS -> executeCountPrepared(con, countVersionLeqSql(BioModelTable.table), asOf);
            case MATHMODELS -> executeCountPrepared(con, countVersionLeqSql(MathModelTable.table), asOf);
            case SIMULATIONS -> executeCountPrepared(con, countVersionLeqSql(SimulationTable.table), asOf);
            case TOTAL_MODELS -> countAsOfImpl(con, AsOfMetric.BIOMODELS, asOf)
                    + countAsOfImpl(con, AsOfMetric.MATHMODELS, asOf);
            case PUBLIC_BIOMODELS -> executeCountPrepared(con, countPublicVersionLeqSql(BioModelTable.table), asOf);
            case PUBLIC_MATHMODELS -> executeCountPrepared(con, countPublicVersionLeqSql(MathModelTable.table), asOf);
            case PUBLIC_MODELS -> countAsOfImpl(con, AsOfMetric.PUBLIC_BIOMODELS, asOf)
                    + countAsOfImpl(con, AsOfMetric.PUBLIC_MATHMODELS, asOf);
            case PUBLIC_BIOMODEL_SIMS -> executeCountPrepared(con, publicBmSimsSql(), asOf);
            case PUBLIC_MATHMODEL_SIMS -> executeCountPrepared(con, publicMmSimsSql(), asOf);
            case PUBLIC_SIMS -> countAsOfImpl(con, AsOfMetric.PUBLIC_BIOMODEL_SIMS, asOf)
                    + countAsOfImpl(con, AsOfMetric.PUBLIC_MATHMODEL_SIMS, asOf);
        };
    }

    /**
     * One row per distinct user who has at least one {@code vc_simulationjob} row whose submitDate
     * falls in {@code [start, end]} inclusive. Userid, email, company, and country are read directly
     * from {@code vc_userinfo}; TLD extraction (if needed) is the caller's concern.
     * <p>
     * Same cascade-delete caveat as {@link #countSimJobsInDb}: a user who only ran jobs whose
     * parent simulation has since been removed will not appear here.
     */
    public List<ActiveUser> listActiveUsersInPeriod(LocalDate start, LocalDate end)
            throws SQLException, DataAccessException {
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            String sql = "select distinct "
                    + UserTable.table.userid.getQualifiedColName() + ", "
                    + UserTable.table.email.getQualifiedColName() + ", "
                    + UserTable.table.companyName.getQualifiedColName() + ", "
                    + UserTable.table.country.getQualifiedColName()
                    + " from " + UserTable.table.getTableName()
                    + ", " + SimulationTable.table.getTableName()
                    + ", " + SimulationJobTable.table.getTableName()
                    + " where " + UserTable.table.id.getQualifiedColName() + " = " + SimulationTable.table.ownerRef.getQualifiedColName()
                    + " and " + SimulationJobTable.table.simRef.getQualifiedColName() + " = " + SimulationTable.table.id.getQualifiedColName()
                    + " and " + SimulationJobTable.table.submitDate.getQualifiedColName() + " >= ?"
                    + " and " + SimulationJobTable.table.submitDate.getQualifiedColName() + " <= ?"
                    + " order by " + UserTable.table.userid.getQualifiedColName();
            try (PreparedStatement pstmt = con.prepareStatement(sql)) {
                pstmt.setDate(1, java.sql.Date.valueOf(start));
                pstmt.setDate(2, java.sql.Date.valueOf(end));
                try (ResultSet rs = pstmt.executeQuery()) {
                    List<ActiveUser> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new ActiveUser(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
                    }
                    return out;
                }
            }
        } catch (Throwable e) {
            lg.error("failure in listActiveUsersInPeriod()", e);
            handle_DataAccessException_SQLException(e);
            return null;
        } finally {
            conFactory.release(con, lock);
        }
    }

    private static String countVersionLeqSql(VersionTable t) {
        return "select count(*) from " + t.getTableName()
                + " where " + t.versionDate.getQualifiedColName() + " <= ?";
    }

    private static String countPublicVersionLeqSql(VersionTable t) {
        return "select count(*) from " + t.getTableName()
                + " where " + t.privacy.getQualifiedColName() + " = 0"
                + " and " + t.versionDate.getQualifiedColName() + " <= ?";
    }

    private static String publicBmSimsSql() {
        return "select count(*) from " + SimulationTable.table.getTableName()
                + " where " + SimulationTable.table.id.getQualifiedColName() + " in ("
                + "select distinct " + SimulationTable.table.id.getQualifiedColName()
                + " from " + BioModelTable.table.getTableName()
                + ", " + SimulationTable.table.getTableName()
                + ", " + BioModelSimulationLinkTable.table.getTableName()
                + " where " + SimulationTable.table.id.getQualifiedColName() + " = " + BioModelSimulationLinkTable.table.simRef.getQualifiedColName()
                + " and " + BioModelTable.table.id.getQualifiedColName() + " = " + BioModelSimulationLinkTable.table.bioModelRef.getQualifiedColName()
                + " and " + BioModelTable.table.privacy.getQualifiedColName() + " = 0)"
                + " and " + SimulationTable.table.versionDate.getQualifiedColName() + " <= ?";
    }

    // ---- vc_simrunrequest: start and stop requests carried out by sched (docs/sched-run-request-proposal.md §4) ----

    /**
     * Records a PENDING start or stop request for site {@code serverID}. In one transaction it reads the
     * simulation's owner and, for a START, job 0's latest task id ({@code baseTaskID}, proposal §3.4), then inserts.
     * Not retried on a bad connection: an insert whose commit failed may still have been written.
     *
     * @param runID for STOP, the run to stop; for START, null
     * @throws ObjectNotFoundException if the simulation does not exist or is deleted during the insert
     */
    public SimRunRequest insertSimRunRequest(KeyValue simKey, VCellServerID serverID, SimRunRequest.Kind kind,
                                             KeyValue requesterKey, Integer runID) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            KeyValue key = conFactory.getKeyFactory().getNewKey(con);
            SimRunRequest request = runRequestDB.insertSimRunRequest(con, key, simKey, serverID, kind, requesterKey, runID);
            con.commit();
            return request;
        } catch(Throwable e){
            if(!(e instanceof ObjectNotFoundException)){
                lg.error("failure in insertSimRunRequest()", e);
            }
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            if(isBadConnection(con)){
                conFactory.failed(con, lock);
            }
            handle_DataAccessException_SQLException(e);
            return null; // never gets here
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Up to {@code limit} PENDING requests of site {@code serverID}, in id order. This is sched's poll, made every
     * few seconds, so a failure is logged only at DEBUG and is not retried: the caller logs it (rate-limited) and
     * polls again on its next pass. A missing table or grant therefore throws once per poll and floods no log.
     */
    public List<SimRunRequest> getPendingSimRunRequests(VCellServerID serverID, int limit) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return runRequestDB.getPendingSimRunRequests(con, serverID, limit);
        } catch(Throwable e){
            if(lg.isDebugEnabled()){
                lg.debug("failure in getPendingSimRunRequests()", e);
            }
            try {
                con.rollback(); // on PostgreSQL a failed statement aborts the transaction
            } catch(Throwable rbe){
                if(lg.isDebugEnabled()){
                    lg.debug("exception during rollback", rbe);
                }
            }
            handle_DataAccessException_SQLException(e);
            return null; // never gets here
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * The request with id {@code requestKey}, or null if there is none.
     */
    public SimRunRequest getSimRunRequest(KeyValue requestKey, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return runRequestDB.getSimRunRequest(con, requestKey);
        } catch(Throwable e){
            lg.error("failure in getSimRunRequest()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getSimRunRequest(requestKey, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * The PENDING requests of simulation {@code simKey}, on any site, in id order. vcell-rest's v1 start, stop and
     * status read them (docs/sched-run-request-proposal.md §3.8).
     */
    public List<SimRunRequest> getPendingSimRunRequestsOfSimulation(KeyValue simKey, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return runRequestDB.getPendingSimRunRequestsOfSimulation(con, simKey);
        } catch(Throwable e){
            lg.error("failure in getPendingSimRunRequestsOfSimulation()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getPendingSimRunRequestsOfSimulation(simKey, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * The newest request of simulation {@code simKey} (any site, any state), or null. vcell-rest's v1 status reads it
     * to report a START that sched rejected (docs/sched-run-request-proposal.md, "As built in 2b").
     */
    public SimRunRequest getNewestSimRunRequestOfSimulation(KeyValue simKey, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return runRequestDB.getNewestSimRunRequestOfSimulation(con, simKey);
        } catch(Throwable e){
            lg.error("failure in getNewestSimRunRequestOfSimulation()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getNewestSimRunRequestOfSimulation(simKey, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * The ACCEPTED START request of simulation {@code simKey} that made run {@code runID} (any site), or null.
     * vcell-rest's v2 stop reads it to tell a run made by a start it could not cancel (#2321).
     */
    public SimRunRequest getAcceptedStartOfRun(KeyValue simKey, int runID, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return runRequestDB.getAcceptedStartOfRun(con, simKey, runID);
        } catch(Throwable e){
            lg.error("failure in getAcceptedStartOfRun()", e);
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getAcceptedStartOfRun(simKey, runID, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Records sched's decision with a conditional update on {@code state = 'PENDING'}. Safe to retry: a second
     * attempt changes nothing, and it reports true when the first one did write this decision (a lost commit reply).
     *
     * @return true if the request is now decided as requested (by this call, or already by an identical decision);
     *         false if it is missing or was decided differently (see {@code SimRunRequestDbDriver.completeSimRunRequest})
     */
    public boolean completeSimRunRequest(KeyValue requestKey, SimRunRequest.State state, Integer runID, String problem, String detail,
                                         boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            boolean changed = runRequestDB.completeSimRunRequest(con, requestKey, state, runID, problem, detail);
            con.commit();
            return changed;
        } catch(Throwable e){
            lg.error("failure in completeSimRunRequest()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return completeSimRunRequest(requestKey, state, runID, problem, detail, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return false; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Deletes ACCEPTED and REJECTED requests decided before {@code processedBefore}; never a PENDING one.
     *
     * @return the number of rows deleted
     */
    public int deleteFinishedSimRunRequests(java.time.Instant processedBefore, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            int deleted = runRequestDB.deleteFinishedSimRunRequests(con, processedBefore);
            con.commit();
            return deleted;
        } catch(Throwable e){
            lg.error("failure in deleteFinishedSimRunRequests()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return deleteFinishedSimRunRequests(processedBefore, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return 0; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    // ---- vc_eventlog: events written with job-status changes, polled by v2 clients (docs/sched-event-log-proposal.md) ----

    /**
     * Inserts a job row and its {@code simulation-job} event in one transaction (proposal §3.2). The event insert is
     * the last statement before the commit, behind a savepoint: if it fails, it is rolled back to the savepoint,
     * counted in the rate-limited {@code ERROR} log, and the job row still commits (§3.7). An event never fails a
     * status write. {@code event} null writes the row alone, exactly as {@link #insertSimulationJobStatus(SimulationJobStatusPersistent, boolean)}.
     *
     * <p>On a bad connection this behaves exactly as the event-less insert: the connection is reported failed and the
     * whole unit, row and event, is tried once more on a new connection, as every sibling method does (#2442). A
     * failure of that retry is thrown. When the first commit's outcome is unknown (the connection broke during it) and
     * it did commit, the retry's insert is refused by the unique (simref, jobindex, taskid) constraint and that
     * failure is thrown, although the row was written.
     */
    public void insertSimulationJobStatus(SimulationJobStatusPersistent simulationJobStatus, JobEvent event, boolean bEnableRetry) throws SQLException, DataAccessException, UpdateSynchronizationException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            insertSimulationJobStatus(con, simulationJobStatus);
            insertJobEventAtSavepoint(con, simulationJobStatus, event);
            con.commit();
        } catch(Throwable e){
            lg.error("failure in insertSimulationJobStatus()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                // The same as insertSimulationJobStatus(status, bEnableRetry): report the connection failed and retry
                // once, as every sibling method does. Until #2442 both inserts returned here without retrying or
                // rethrowing, so a failed insert was silently lost; the lead architect ruled to add the retry (#2442).
                conFactory.failed(con, lock);
                insertSimulationJobStatus(simulationJobStatus, event, false);
            } else {
                handle_DataAccessException_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Updates a job row (the guarded update) and inserts its {@code simulation-job} event in one transaction
     * (proposal §3.2). A refused update (the row is already done) throws {@link UpdateSynchronizationException} and
     * writes no event. The event insert is behind a savepoint, as in
     * {@link #insertSimulationJobStatus(SimulationJobStatusPersistent, JobEvent, boolean)}: its failure never fails the
     * status write (§3.7). The retry on a bad connection repeats the whole unit, row and event, on a new connection.
     * When the first attempt was rolled back, the retry writes one row change and one event. When the first commit's
     * outcome is unknown (the connection broke during it) and it did commit, the retry can write a second, duplicate
     * event (harmless: events are notifications), or, for a done status, throw {@link UpdateSynchronizationException}
     * although the status was written, as the event-less method does. {@code event} null writes the row alone,
     * exactly as {@link #updateSimulationJobStatus(SimulationJobStatusPersistent, boolean)}.
     */
    public void updateSimulationJobStatus(SimulationJobStatusPersistent newSimulationJobStatus, JobEvent event, boolean bEnableRetry) throws SQLException, DataAccessException{

        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            updateSimulationJobStatus(con, newSimulationJobStatus);
            insertJobEventAtSavepoint(con, newSimulationJobStatus, event);
            con.commit();
        } catch(UpdateSynchronizationException e){
            // the row is already done; nothing was written, and no event. Expected when a writer's copy is stale.
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            throw e;
        } catch(Throwable e){
            lg.error("failure in updateSimulationJobStatus()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                updateSimulationJobStatus(newSimulationJobStatus, event, false);
            } else {
                handle_DataAccessException_SQLException(e);
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * The event half of a status write: sets a savepoint, inserts the event with the owner read from
     * {@code vc_simulation}, and on failure rolls back to the savepoint and logs (rate-limited). On PostgreSQL a failed
     * statement aborts the whole transaction, so the savepoint is what lets the status commit; Oracle undoes a failed
     * statement by itself, and the same code runs on both. {@code releaseSavepoint} is not called (Oracle's driver does
     * not support it); the commit releases it. No event, no savepoint.
     *
     * <p>The insert has a query timeout ({@code vcell.eventlog.insertTimeoutSeconds}, default 2 s): a slow insert (a
     * lock wait on {@code vc_eventlog} or on the owner's {@code vc_userinfo} row, DDL on the table, a slow tablespace)
     * would otherwise hold the job row's lock, and sched's per-job monitor, for as long as it takes. A timeout is a
     * failure like any other: rolled back to the savepoint, counted, and the status commits. On Oracle it is
     * {@code ORA-01013} ({@code SQLTimeoutException}) and undoes the statement; on PostgreSQL it is SQLState
     * {@code 57014} and aborts the transaction until the rollback to the savepoint.
     *
     * <p>Only a failure of the rollback to the savepoint itself (a broken connection) propagates, and then the caller
     * rolls back the whole transaction as for any other failure.
     */
    void insertJobEventAtSavepoint(Connection con, SimulationJobStatusPersistent status, JobEvent event) throws SQLException{
        if(event == null){
            return;
        }
        KeyValue simKey = status.getVCSimulationIdentifier().getSimulationKey();
        Savepoint savepoint = con.setSavepoint();
        try {
            int rows = eventLogDB.insertJobEvent(con, conFactory.getKeyFactory(), simKey, status.getServerID(), event,
                    jobEventInsertTimeoutSeconds);
            if(rows == 0 && lg.isDebugEnabled()){
                lg.debug("no event for " + event.subject() + ": simulation " + simKey + " no longer exists");
            }
        } catch(SQLException | RuntimeException e){
            con.rollback(savepoint);
            EVENT_LOSS_LOG.lost(event.subject(), e);
        }
    }

    /**
     * Inserts an event with an explicit owner ({@code null}: every user), for writers whose receiver is not the
     * simulation's owner (exports, announcements; step 7). Not retried on a bad connection: an insert whose commit
     * failed may still have been written.
     *
     * @return the new event's id
     */
    public KeyValue insertEvent(KeyValue ownerKey, VCellServerID serverID, String eventType, String subject, String payload) throws SQLException, DataAccessException{
        return insertEvent(ownerKey, serverID, eventType, subject, payload, true);
    }

    /**
     * As {@link #insertEvent(KeyValue, VCellServerID, String, String, String)}; with {@code logFailure} false the failure
     * is only thrown, not also logged here, for a caller that logs lost events itself, rate-limited (the export writer).
     */
    public KeyValue insertEvent(KeyValue ownerKey, VCellServerID serverID, String eventType, String subject, String payload,
                                boolean logFailure) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            KeyValue key = conFactory.getKeyFactory().getNewKey(con);
            eventLogDB.insertEvent(con, key, ownerKey, serverID, eventType, subject, payload);
            con.commit();
            return key;
        } catch(Throwable e){
            if(logFailure){
                lg.error("failure in insertEvent()", e);
            }
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            if(isBadConnection(con)){
                conFactory.failed(con, lock);
            }
            handle_DataAccessException_SQLException(e);
            return null; // never gets here
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Up to {@code limit} events of site {@code serverID} after id {@code afterId} that user {@code ownerKey} receives
     * (their own and every user's), in id order. See {@link EventLogDbDriver#getEventsAfter}.
     */
    public List<EventLogEntry> getEventsAfter(KeyValue ownerKey, VCellServerID serverID, long afterId, int limit, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return eventLogDB.getEventsAfter(con, ownerKey, serverID, afterId, limit);
        } catch(Throwable e){
            lg.error("failure in getEventsAfter()", e);
            try {
                con.rollback(); // on PostgreSQL a failed statement aborts the transaction
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getEventsAfter(ownerKey, serverID, afterId, limit, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Cleanup: deletes site {@code serverID}'s events inserted before {@code insertedBefore}, in batches of
     * {@code batchSize} rows, each batch its own transaction, until none remain (proposal §3.6). Never another site's
     * rows. Safe to run from several replicas at once, and safe to retry: the deletes are idempotent.
     *
     * @return the number of rows deleted
     */
    public int deleteEventsBefore(VCellServerID serverID, java.time.Instant insertedBefore, int batchSize, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        int deleted = 0;
        try {
            int batch;
            do {
                batch = eventLogDB.deleteEventsBefore(con, serverID, insertedBefore, batchSize);
                con.commit();
                deleted += batch;
            } while(batch >= batchSize);
            return deleted;
        } catch(Throwable e){
            lg.error("failure in deleteEventsBefore()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback, bEnableRetry = " + bEnableRetry, rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return deleted + deleteEventsBefore(serverID, insertedBefore, batchSize, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return 0; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * The event poll of {@code GET /api/v2/users/me/events} (docs/api-v2-run-control-design.md §3.3), on one connection:
     * the database clock, then either the log's settled head (no cursor: {@code afterId} null) or up to {@code limit}
     * settled events of site {@code serverID} after {@code afterId} that user {@code ownerKey} receives.
     *
     * <p>"Settled" means inserted at least {@code settle} before the database clock now. The rows are cut at the first
     * one that is not settled ({@link EventLogDbDriver#settledPrefix}), so the position returned never passes an event
     * whose transaction may still be open: ids are allocated at insert, transactions commit in their own order, and the
     * event insert is the last statement before a commit.
     *
     * <p>{@code insertDate} is the writer's session wall-clock time, read back in this JVM's zone, and the clock is read
     * in this JVM's zone too: so writer and reader must run in one time zone (America/New_York,
     * docs/database-design-patterns.md "Event log"); {@code EventLogSqlTest} shows what happens otherwise.
     */
    public EventLogPoll pollEvents(KeyValue ownerKey, VCellServerID serverID, Long afterId, int limit, java.time.Duration settle,
                                   boolean bEnableRetry) throws SQLException, DataAccessException{
        Objects.requireNonNull(ownerKey, "ownerKey");
        Objects.requireNonNull(settle, "settle");
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            java.time.Instant now = eventLogDB.databaseNow(con);
            java.time.Instant settledBefore = now.minus(settle);
            if(afterId == null){
                return new EventLogPoll(now, List.of(), false, eventLogDB.getSettledHeadId(con, settledBefore));
            }
            List<EventLogEntry> settled = EventLogDbDriver.settledPrefix(
                    eventLogDB.getEventsAfter(con, ownerKey, serverID, afterId, limit + 1), settledBefore);
            boolean hasMore = settled.size() > limit;
            List<EventLogEntry> events = hasMore ? List.copyOf(settled.subList(0, limit)) : List.copyOf(settled);
            long lastId = events.isEmpty() ? afterId : Long.parseLong(events.get(events.size() - 1).id().toString());
            return new EventLogPoll(now, events, hasMore, lastId);
        } catch(Throwable e){
            lg.error("failure in pollEvents()", e);
            try {
                con.rollback(); // on PostgreSQL a failed statement aborts the transaction
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return pollEvents(ownerKey, serverID, afterId, limit, settle, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * The database clock ({@code current_timestamp}), the clock {@code vc_eventlog.insertDate} is written with, read in
     * this JVM's zone. The event log's reader and its cleanup both measure on it, so their windows agree whatever the
     * pods' own clocks say (review of #2340, finding 1).
     */
    public java.time.Instant databaseNow(boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return eventLogDB.databaseNow(con);
        } catch(Throwable e){
            lg.error("failure in databaseNow()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return databaseNow(false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    // ---- vc_announcement: the current announcement of a site (docs/api-v2-run-control-design.md §3.2, #10, #11) ----

    /** The site's announcement, or null if it has none. */
    public AnnouncementDbDriver.AnnouncementEntry getAnnouncement(VCellServerID serverID, boolean bEnableRetry) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            return announcementDB.getAnnouncement(con, serverID);
        } catch(Throwable e){
            lg.error("failure in getAnnouncement()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            if(bEnableRetry && isBadConnection(con)){
                conFactory.failed(con, lock);
                return getAnnouncement(serverID, false);
            } else {
                handle_DataAccessException_SQLException(e);
                return null; // never gets here
            }
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Replaces the site's announcement and writes its {@code announcement} event (every user's: {@code ownerRef} NULL),
     * in one transaction, and returns what is now stored. Unlike a job status, an announcement is not written without its
     * event: either both commit or neither does, and the caller gets the failure (an administrator retries). Not retried
     * on a bad connection: a commit whose outcome is unknown may have been written.
     *
     * @param eventPayload the event body as JSON, at most 4,000 bytes as stored (ASCII; {@code EventLogDbDriver})
     */
    public AnnouncementDbDriver.AnnouncementEntry replaceAnnouncement(VCellServerID serverID, String message, String eventPayload) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            announcementDB.replaceAnnouncement(con, conFactory.getKeyFactory(), serverID, message);
            eventLogDB.insertEvent(con, conFactory.getKeyFactory().getNewKey(con), null, serverID,
                    AnnouncementDbDriver.EVENT_TYPE, AnnouncementDbDriver.EVENT_SUBJECT, eventPayload);
            AnnouncementDbDriver.AnnouncementEntry stored = announcementDB.getAnnouncement(con, serverID);
            con.commit();
            return stored;
        } catch(Throwable e){
            lg.error("failure in replaceAnnouncement()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            if(isBadConnection(con)){
                conFactory.failed(con, lock);
            }
            handle_DataAccessException_SQLException(e);
            return null; // never gets here
        } finally {
            conFactory.release(con, lock);
        }
    }

    /**
     * Deletes the site's announcement and, if there was one, writes the {@code announcement} event that clears it, in one
     * transaction (as {@link #replaceAnnouncement}). Deleting when there is none changes nothing and writes no event.
     *
     * @return true if there was an announcement
     */
    public boolean deleteAnnouncement(VCellServerID serverID, String eventPayload) throws SQLException, DataAccessException{
        Object lock = new Object();
        Connection con = conFactory.getConnection(lock);
        try {
            boolean deleted = announcementDB.deleteAnnouncement(con, serverID);
            if(deleted){
                eventLogDB.insertEvent(con, conFactory.getKeyFactory().getNewKey(con), null, serverID,
                        AnnouncementDbDriver.EVENT_TYPE, AnnouncementDbDriver.EVENT_SUBJECT, eventPayload);
            }
            con.commit();
            return deleted;
        } catch(Throwable e){
            lg.error("failure in deleteAnnouncement()", e);
            try {
                con.rollback();
            } catch(Throwable rbe){
                lg.error("exception during rollback", rbe);
            }
            if(isBadConnection(con)){
                conFactory.failed(con, lock);
            }
            handle_DataAccessException_SQLException(e);
            return false; // never gets here
        } finally {
            conFactory.release(con, lock);
        }
    }

    private static String publicMmSimsSql() {
        return "select count(*) from " + SimulationTable.table.getTableName()
                + " where " + SimulationTable.table.id.getQualifiedColName() + " in ("
                + "select distinct " + SimulationTable.table.id.getQualifiedColName()
                + " from " + MathModelTable.table.getTableName()
                + ", " + SimulationTable.table.getTableName()
                + ", " + MathModelSimulationLinkTable.table.getTableName()
                + " where " + SimulationTable.table.id.getQualifiedColName() + " = " + MathModelSimulationLinkTable.table.simRef.getQualifiedColName()
                + " and " + MathModelTable.table.id.getQualifiedColName() + " = " + MathModelSimulationLinkTable.table.mathModelRef.getQualifiedColName()
                + " and " + MathModelTable.table.privacy.getQualifiedColName() + " = 0)"
                + " and " + SimulationTable.table.versionDate.getQualifiedColName() + " <= ?";
    }

    private static int executeCountPrepared(Connection con, String sql, java.sql.Date... dates) throws SQLException {
        lg.info(sql);
        try (PreparedStatement pstmt = con.prepareStatement(sql)) {
            for (int i = 0; i < dates.length; i++) {
                pstmt.setDate(i + 1, dates[i]);
            }
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

}

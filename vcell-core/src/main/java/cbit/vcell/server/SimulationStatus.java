/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.server;

import java.util.ArrayList;
import java.util.HashMap;

import org.vcell.util.ArrayUtils;

import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import org.vcell.util.document.KeyValue;

/**
 * Insert the type's description here.
 * Creation date: (6/19/2001 3:00:45 PM)
 *
 * @author: Ion Moraru
 */
public class SimulationStatus implements java.io.Serializable {
    // value before estimatedTimeHash was added; keeps old/new builds compatible (e.g. a new server and an old client)
    private static final long serialVersionUID = -4164092702545438142L;
    // possible status values
    private static final int UNKNOWN = 0;
    private static final int NEVER_RAN = 1;
    private static final int START_REQUESTED = 2;
    private static final int DISPATCHED = 3;
    private static final int WAITING = 4;
    private static final int QUEUED = 5;
    private static final int RUNNING = 6;
    private static final int COMPLETED = 7;
    private static final int FAILED = 8;
    private static final int STOP_REQUESTED = 9;
    private static final int STOPPED = 10;
    private static final int NOT_SAVED = 11;
    private static final String STATUS_NAMES[] = {
            "unknown", "never ran", "submitted...", "dispatched...", "waiting: too many jobs",
            "queued", "running...", "completed", "failed", "stopping...", "stopped", "not saved"
    };
    // actual info
    private int status = UNKNOWN;
    private HashMap<Integer, Double> progressHash = new HashMap<Integer, Double>();
    // per jobIndex: estimated total duration of the job in seconds, not remaining time!
    // only langevin sends it: the watchdog for a batch of runs, the solver itself (MySystem, solver 1.4.18+)
    // for a single run; older langevin solvers and all the other solvers send progress events without ETA
    // only known values are stored (> 0); a missing entry means unknown
    private HashMap<Integer, Integer> estimatedTimeHash = new HashMap<Integer, Integer>();
    private String details = null;
    private boolean hasData = false;
    private SimulationJobStatus[] jobStatuses = null;
    private SimulationJobStatus[] oldJobStatuses = null;        // historical entries ... for debugging and administrative use (currently unused).
    // the status could not be read from the server ({@link #newStatusUnavailable}); shown as such, never as "running"
    private boolean unavailable = false;
    // the simulation an unavailable status is about (it has no job statuses to carry it)
    private KeyValue unavailableKey = null;
    // why it is unavailable (for the details)
    private String unavailableReason = null;
    // bitmapped counter so that allows 3 retries for each request (but preserves ordinal nature)
    // bits 0-3: retry count
    // bits 4-31: submit
    // max retries must be less than 15.

    /**
     * used by database and SimulationStateMachine.
     */
    public static final int TASKID_USERCOUNTER_MASK = 0xFFFFFFF0;
    public static final int TASKID_RETRYCOUNTER_MASK = 0x0000000F;
    public static final int TASKID_USERINCREMENT = 0x00000010;


    public SimulationStatus(SimulationJobStatus[] jobStatuses0){
        //
        // list of jobStatus passed in contain status
        //
        HashMap<Integer, SimulationJobStatus> currentJobStatusMap = new HashMap<Integer, SimulationJobStatus>();
        ArrayList<SimulationJobStatus> oldJobStatusList = new ArrayList<SimulationJobStatus>();
        for(SimulationJobStatus status : jobStatuses0){
            SimulationJobStatus currentJobStatus = currentJobStatusMap.get(status.getJobIndex());
            if(currentJobStatus == null || status.getTaskID() > currentJobStatus.getTaskID()){
                SimulationJobStatus oldStatus = currentJobStatusMap.put(status.getJobIndex(), status);
                if(oldStatus != null){
                    oldJobStatusList.add(oldStatus);
                }
            }
        }
        this.jobStatuses = currentJobStatusMap.values().toArray(new SimulationJobStatus[0]);
        this.oldJobStatuses = oldJobStatusList.toArray(new SimulationJobStatus[0]);
        initStatus();
    }


    private SimulationStatus(int status, boolean hasData, int jobCount){
        this.status = status;
        this.hasData = hasData;
        jobStatuses = new SimulationJobStatus[jobCount];
    }


    /**
     * Insert the method's description here.
     * Creation date: (10/18/2005 4:46:03 PM)
     *
     * @param oldStatus cbit.vcell.solver.ode.gui.SimulationStatus
     */
    private SimulationStatus(SimulationStatus oldStatus){
        this.details = oldStatus.details;
        this.hasData = oldStatus.hasData;
        this.jobStatuses = oldStatus.jobStatuses;
        this.progressHash = oldStatus.progressHash;
        this.estimatedTimeHash = oldStatus.estimatedTimeHash;
        this.status = oldStatus.status;
        this.unavailable = oldStatus.unavailable;
        this.unavailableKey = oldStatus.unavailableKey;
        this.unavailableReason = oldStatus.unavailableReason;
    }


    // Deserialization skips field initializers: an object serialized by a build without estimatedTimeHash
    // (an older server, in practice only on a developer machine) would leave it null
    // not called directly, it is a hook that Java serialization looks for by name
    private void readObject(java.io.ObjectInputStream in) throws java.io.IOException, ClassNotFoundException {
        in.defaultReadObject();
        if(estimatedTimeHash == null){
            estimatedTimeHash = new HashMap<Integer, Integer>();
        }
    }


    /**
     * Insert the method's description here.
     * Creation date: (6/22/2001 1:32:37 PM)
     *
     * @return java.lang.String
     */
    public java.lang.String getDetails(){
        return details != null ? details : getStatusString();
    }


    /**
     * Insert the method's description here.
     * Creation date: (6/28/2001 1:33:56 PM)
     *
     * @return boolean
     */
    public boolean getHasData(){
        return hasData;
    }


    /**
     * Insert the method's description here.
     * Creation date: (6/25/2001 1:22:22 PM)
     *
     * @return java.lang.String
     */
    public SimulationMessage getJob0SimulationMessage(){
        return getJobStatuses()[0].getSimulationMessage();
    }


    /**
     * Insert the method's description here.
     * Creation date: (8/21/2006 10:00:40 AM)
     *
     * @param index int
     * @return cbit.vcell.messaging.db.SimulationJobStatus
     */
    public SimulationJobStatus getJobStatus(int index){
        if(index >= jobStatuses.length){
            return null;
        }
        return jobStatuses[index];
    }

    public String getFailedMessage(){
        if(jobStatuses.length == 1){
            return getStatusString();
        }
        int failCount = 0;
        for(SimulationJobStatus jobStatus : jobStatuses){
            if(jobStatus.getSchedulerStatus().isFailed()){
                failCount++;
            }
        }
        return failCount + " of " + jobStatuses.length + " failed";
    }

    /**
     * Insert the method's description here.
     * Creation date: (9/29/2005 12:25:24 PM)
     *
     * @return cbit.vcell.messaging.db.SimulationJobStatus[]
     */
    private SimulationJobStatus[] getJobStatuses(){
        return jobStatuses;
    }


    /**
     * Insert the method's description here.
     * Creation date: (6/22/2001 1:32:37 PM)
     *
     * @return double
     */
    public Double getProgress(){
        if(jobStatuses == null) return null;
        boolean bAllNullProgress = true;
        double progress = 0;
        for(int i = 0; i < jobStatuses.length; i++){
            if(jobStatuses[i] != null){
                if(jobStatuses[i].getSchedulerStatus().isDone()){
                    progress += 1;
                    bAllNullProgress = false;
                } else {
                    Double jobProgress = progressHash.get(jobStatuses[i].getJobIndex());
                    if(jobProgress != null){
                        bAllNullProgress = false;
                        progress += jobProgress;
                    }
                }
            }
        }
        if(bAllNullProgress){
            return null;
        }
        return progress;
    }


    /**
     * Insert the method's description here.
     * Creation date: (8/21/2006 10:13:56 AM)
     *
     * @param index int
     * @return java.lang.Double
     */
    public Double getProgressAt(int index){
        return progressHash.get(index);
    }


    /**
     * Estimated total duration in seconds of job <index> (langevin only: from the watchdog for a batch, from the
     * solver itself for a single run), not remaining time.
     * null = unknown (no ETA yet, an older langevin solver, or not a langevin simulation).
     */
    public Integer getEstimatedTimeAt(int index){
        return estimatedTimeHash.get(index);
    }


    /**
     * For a simulation of one job that is running and whose solver names the phase it is in: that phase
     * as a user sees it ("meshing", "solving 37%"); null otherwise (the caller shows the bare progress).
     */
    public String runningPhaseDisplay(){
        if(jobStatuses == null || jobStatuses.length != 1 || jobStatuses[0] == null || !isRunning()){
            return null;
        }
        SimulationJobStatus jobStatus = jobStatuses[0];
        if(!jobStatus.getSchedulerStatus().isRunning() || jobStatus.getSimulationMessage() == null){
            return null;
        }
        String phase = jobStatus.getSimulationMessage().progressPhase();
        if(phase == null){
            return null;
        }
        return SimulationMessage.describeProgressPhase(phase, progressHash.get(jobStatus.getJobIndex()));
    }


    /**
     * Insert the method's description here.
     * Creation date: (6/25/2001 1:22:22 PM)
     *
     * @return java.lang.String
     */
    public String getStatusString(){
        return unavailable ? STATUS_UNAVAILABLE : STATUS_NAMES[status];
    }

    /** What an unavailable status shows instead of a state (see {@link #newStatusUnavailable}). */
    public static final String STATUS_UNAVAILABLE = "status unavailable";


    /**
     * Insert the method's description here.
     * Creation date: (10/5/2005 12:50:07 PM)
     *
     * @return cbit.vcell.solver.VCSimulationIdentifier
     */
    public VCSimulationIdentifier getVCSimulationIdentifier(){
        if(jobStatuses != null && jobStatuses.length > 0 && jobStatuses[0] != null){
            return jobStatuses[0].getVCSimulationIdentifier();
        } else if(unavailableKey != null){
            return new VCSimulationIdentifier(unavailableKey, null);
        } else {
            return null;
        }
    }

    private void initStatus(){

        boolean allNull = true;
        for(SimulationJobStatus jobStatus : jobStatuses){
            if(jobStatus != null){
                allNull = false;
                break;
            }
        }
        if(allNull){
            status = UNKNOWN;
            return;
        } else {
            int highStatusIndex = -1;
            boolean bRunning = false;

            for(int i = 0; i < jobStatuses.length; i++){

                hasData = hasData || jobStatuses[i].hasData();

                int currentStatus = status;
                if(jobStatuses[i].getSchedulerStatus().isWaiting()){
                    status = Math.max(status, WAITING);
                    bRunning = true;
                } else if(jobStatuses[i].getSchedulerStatus().isQueued()){
                    status = Math.max(status, QUEUED);
                    bRunning = true;
                } else if(jobStatuses[i].getSchedulerStatus().isDispatched()){
                    status = Math.max(status, DISPATCHED);
                    bRunning = true;
                } else if(jobStatuses[i].getSchedulerStatus().isRunning()){
                    status = Math.max(status, RUNNING);
                    bRunning = true;
                } else if(jobStatuses[i].getSchedulerStatus().isCompleted()){
                    status = Math.max(status, COMPLETED);
                } else if(jobStatuses[i].getSchedulerStatus().isStopped()){
                    status = Math.max(status, STOPPED);
                } else if(jobStatuses[i].getSchedulerStatus().isFailed()){
                    status = Math.max(status, FAILED);
                }
                if(status > currentStatus) highStatusIndex = i;
            }

            details = jobStatuses[highStatusIndex].getSimulationMessage().getDisplayMessage();

            if((status == COMPLETED || status == STOPPED || status == FAILED) && bRunning) status = RUNNING;

        }
    }


    public boolean isActive(){
        return status == START_REQUESTED || status == DISPATCHED || status == WAITING || status == QUEUED || status == RUNNING;
    }

    public boolean isWaiting(){
        return status == WAITING;
    }

    public boolean isQueued(){
        return status == QUEUED;
    }

    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isDispatched(){
        return status == DISPATCHED;
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isFailed(){
        return status == FAILED;
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isJob0Completed(){
        //
        // Convenience method used in TestingFrameworkWindowManager :
        // In method 'updateSimRunningStatus', there is a need to check if simulation is completed. Since for the testing framework
        // only one simulation is considered, the jobindex is 0; hence we are checking the first jobStatus in the list of
        // SimulationJobStatuses corresponding to this simulationstatus.
        //
        // a status without job statuses (unavailable, start requested ...) has no job 0
        return getJobStatuses().length > 0 && getJobStatuses()[0] != null && getJobStatuses()[0].getSchedulerStatus().isCompleted();
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isNeverRan(){
        return status == NEVER_RAN;
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isRunnable(){
        return status == NOT_SAVED || status == NEVER_RAN || status == COMPLETED || status == FAILED
                || status == STOPPED || status == UNKNOWN;
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isRunning(){
        return status == RUNNING;
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isStartRequested(){
        return status == START_REQUESTED;
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isStoppable(){
        // an unavailable status may hide an active run: Stop asks the server, which knows
        return status == DISPATCHED || status == RUNNING || status == WAITING || status == QUEUED || unavailable;
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isStopRequested(){
        return status == STOP_REQUESTED;
    }

    public boolean isStopped(){
        return status == STOPPED;
    }

    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public boolean isUnknown(){
        return status == UNKNOWN;
    }


    public static SimulationStatus newNeverRan(int jobCount){
        //	System.out.println("##  ##  ##  ##  ##  ##  ##  ##  >>>> NEW NEVER RAN <<<<< ######################   newstatus=" + newStatus);
        return new SimulationStatus(NEVER_RAN, false, jobCount);
    }

    public static SimulationStatus newNotSaved(int jobCount){
        //	System.out.println("##  ##  ##  ##  ##  ##  ##  ##  >>>> NEW NOT SAVED <<<<< ######################   newstatus=" + newStatus);
        return new SimulationStatus(NOT_SAVED, false, jobCount);
    }


    public static SimulationStatus newStartRequest(int jobCount){
        //	System.out.println("##  ##  ##  ##  ##  ##  ##  ##  >>>> NEW START REQUEST <<<<< ######################   newstatus=" + newStatus);
        return new SimulationStatus(START_REQUESTED, false, jobCount);
    }


    public static SimulationStatus newStartRequestFailure(String failMsg, int jobCount){
        SimulationStatus newStatus = new SimulationStatus(FAILED, false, jobCount);
        newStatus.details = failMsg;
//	System.out.println("##  ##  ##  ##  ##  ##  ##  ##  >>>> NEW START REQUEST FAILURE <<<<< ######################   newstatus=" + newStatus);
        return newStatus;
    }

    public static SimulationStatus newStopRequest(SimulationStatus currentStatus){
        SimulationStatus newStatus = new SimulationStatus(currentStatus);
        newStatus.status = STOP_REQUESTED;
        newStatus.details = null;
//	System.out.println("##  ##  ##  ##  ##  ##  ##  ##  >>>> NEW STOP REQUEST <<<< ###########   oldstatus=" + currentStatus + "\n###########  newstatus=" + newStatus + "\n###########");
        return newStatus;
    }


    public static SimulationStatus newUnknown(int jobCount){
        SimulationStatus newStatus = new SimulationStatus(UNKNOWN, false, jobCount);
        return newStatus;
    }

    /**
     * The status of a simulation the desktop could not read from the server (no answer, a server error, a refused
     * sign-in ...): shown as {@value #STATUS_UNAVAILABLE}, never as "never ran" nor as the last state seen, which may
     * be stale. The last known status, if any, is kept in the details (marked as such) and for its data, so results
     * already there can still be opened. It has no job statuses, so a later status or job event replaces it whole.
     * {@link #isUnknown()} is true, so the windows read it again, and {@link #isStoppable()} is true, so Stop asks the
     * server.
     *
     * @param simulationKey the simulation it is about (its {@link #getVCSimulationIdentifier()})
     * @param lastKnown     the status shown before, or null
     * @param reason        what went wrong, for the details
     */
    public static SimulationStatus newStatusUnavailable(KeyValue simulationKey, SimulationStatus lastKnown, String reason){
        SimulationStatus newStatus = new SimulationStatus(UNKNOWN, lastKnown != null && lastKnown.getHasData(), 0);
        newStatus.unavailable = true;
        newStatus.unavailableKey = simulationKey;
        newStatus.unavailableReason = reason;
        SimulationStatus last = lastKnown != null && lastKnown.unavailable ? null : lastKnown;
        newStatus.details = "Status unavailable: it could not be read from the server"
                + (reason == null || reason.isBlank() ? "" : " (" + reason.trim() + ")")
                + (last == null ? "" : "; last known (may be out of date): " + last.getStatusString())
                + (lastKnown != null && lastKnown.unavailable ? lastKnown.lastKnownSuffix() : "");
        return newStatus;
    }

    /** The "last known" part of an unavailable status's details, kept when it is marked unavailable again. */
    private String lastKnownSuffix(){
        int i = details == null ? -1 : details.indexOf("; last known");
        return i < 0 ? "" : details.substring(i);
    }

    /**
     * This unavailable status with {@code lastKnown} as its last known status (the status the window showed before),
     * when this one has none: the same simulation and reason.
     */
    public SimulationStatus withLastKnown(SimulationStatus lastKnown){
        if(!unavailable || lastKnown == null || lastKnown.unavailable || details == null || details.contains("; last known")){
            return this;
        }
        return newStatusUnavailable(unavailableKey, lastKnown, unavailableReason);
    }

    /** True if this status could not be read from the server ({@link #newStatusUnavailable}). */
    public boolean isStatusUnavailable(){
        return unavailable;
    }


    /**
     * Insert the method's description here.
     * Creation date: (7/3/2003 10:28:24 AM)
     *
     * @return boolean
     */
    public int numberOfJobsDone(){
        int done = 0;
        for(int i = 0; i < getJobStatuses().length; i++){
            if(getJobStatuses()[i] != null && getJobStatuses()[i].getSchedulerStatus().isDone()){
                done++;
            }
        }
        return done;
    }

    public boolean isCompleted(){
        for(int i = 0; i < getJobStatuses().length; i++){
            if(getJobStatuses()[i] == null || !getJobStatuses()[i].getSchedulerStatus().isCompleted()){
                return false;
            }
        }
        return true;
    }

    public String toString(){
        // estimatedDuration: estimatedTimeHash as is, jobIndex=seconds (total duration, not remaining); {} = no estimate yet
        return "SimulationStatus[" + getStatusString() + ", hasData=" + getHasData() + ", progress=" + getProgress()
                + ", estimatedDuration=" + estimatedTimeHash + ", details=" + getDetails() + "]";
    }


    public static SimulationStatus updateFromJobEvent(SimulationStatus oldStatus, SimulationJobStatusEvent simJobStatusEvent){
        SimulationStatus newstatus = updateFromJobEvent0(oldStatus, simJobStatusEvent);
//	System.out.println("##  ##  ##  ##  ##  ##  ##  ##    >>>> NEW SIMULATION STATUS <<<< ###########   oldstatus=" + oldStatus + "\n###########  newstatus=" + newstatus + "\n###########  jobstatusevent=" + simJobStatusEvent.getJobStatus());
        return newstatus;
    }

    /**
     * Insert the method's description here.
     * Creation date: (10/6/2005 8:10:46 PM)
     *
     * @param oldStatus         cbit.vcell.solver.ode.gui.SimulationStatus
     * @param simJobStatusEvent cbit.rmi.event.SimulationJobStatusEvent
     * @return cbit.vcell.solver.ode.gui.SimulationStatus
     */
    private static SimulationStatus updateFromJobEvent0(SimulationStatus oldStatus, SimulationJobStatusEvent simJobStatusEvent){
        // ignore empty messages
        if(simJobStatusEvent.getJobStatus() == null){
            return oldStatus;
        }

        SimulationJobStatus newJobStatus = simJobStatusEvent.getJobStatus();
        Double newProgress = simJobStatusEvent.getProgress();
        Integer newEstimatedTime = simJobStatusEvent.getEstimatedTime();
        // only a known ETA is stored (null or 0 = unknown); an event without one (e.g. COMPLETED from the
        // dispatcher, an older langevin solver, or any other solver) keeps the last known value
        boolean bKnownEstimatedTime = newEstimatedTime != null && newEstimatedTime > 0;

        SimulationStatus newSimStatus = null;
        // update when no existing status

        if(oldStatus == null || oldStatus.getJobStatuses().length == 0){
            newSimStatus = new SimulationStatus(new SimulationJobStatus[]{newJobStatus});
            newSimStatus.progressHash.put(newJobStatus.getJobIndex(), newProgress);
            if(bKnownEstimatedTime){
                newSimStatus.estimatedTimeHash.put(newJobStatus.getJobIndex(), newEstimatedTime);
            }
            return newSimStatus;
        }

        /* there's a status in message, as well as some existing status(es), check which is more recent */

        // figure out task ID ordinality...
        int someOldID = oldStatus.getJobStatuses()[0].getTaskID(); // doesn't matter which one, should all be on same block
        int newID = newJobStatus.getTaskID();
        if(newID - newID % SimulationStatus.TASKID_USERINCREMENT > someOldID){
            // upper block; event comes from a new submission; discard all old stuff
            newSimStatus = new SimulationStatus(new SimulationJobStatus[]{newJobStatus});
            newSimStatus.progressHash.put(newJobStatus.getJobIndex(), newProgress);
            if(bKnownEstimatedTime){
                newSimStatus.estimatedTimeHash.put(newJobStatus.getJobIndex(), newEstimatedTime);
            }
            return newSimStatus;
        } else if(someOldID - someOldID % SimulationStatus.TASKID_USERINCREMENT > newID){
            // lower block; event comes from an old submission; ignore
            return oldStatus;
        }

        /* same block, so compare individual job statuses */

        // do we already have a status for this job?
        SimulationJobStatus oldJobStatus = null;
        int oldJobStatusIndex = -1;
        for(int i = 0; i < oldStatus.getJobStatuses().length; i++){
            SimulationJobStatus sjs = oldStatus.getJobStatuses()[i];
            if(sjs.getJobIndex() == newJobStatus.getJobIndex()){
                oldJobStatus = sjs;
                oldJobStatusIndex = i;
            }
        }
        if(oldJobStatus == null){
            // we have nothing for this job, update
            SimulationJobStatus[] newJobStatuses = ArrayUtils.addElement(oldStatus.getJobStatuses(), newJobStatus);
            newSimStatus = new SimulationStatus(newJobStatuses);
            newSimStatus.progressHash.putAll(oldStatus.progressHash);
            newSimStatus.progressHash.put(newJobStatus.getJobIndex(), newProgress);
            newSimStatus.estimatedTimeHash.putAll(oldStatus.estimatedTimeHash);
            if(bKnownEstimatedTime){
                newSimStatus.estimatedTimeHash.put(newJobStatus.getJobIndex(), newEstimatedTime);
            }
            return newSimStatus;
        }

        /* we have already a status for this job, check which is more recent */

        if(newID < oldJobStatus.getTaskID()){
            // ignore, we know about a newer retry running
            return oldStatus;
        } else if(newID > oldJobStatus.getTaskID()){
            // update with new instance status
            SimulationJobStatus[] newJobStatuses = oldStatus.getJobStatuses().clone();
            newJobStatuses[oldJobStatusIndex] = newJobStatus;
            newSimStatus = new SimulationStatus(newJobStatuses);
            newSimStatus.progressHash.putAll(oldStatus.progressHash);
            newSimStatus.progressHash.put(newJobStatus.getJobIndex(), newProgress);
            newSimStatus.estimatedTimeHash.putAll(oldStatus.estimatedTimeHash);
            if(bKnownEstimatedTime){
                newSimStatus.estimatedTimeHash.put(newJobStatus.getJobIndex(), newEstimatedTime);
            }
            return newSimStatus;
        }

        /* same instance, so compare event details */

        // ignore out of order events
        if(!oldJobStatus.isSupercededBy(newJobStatus, oldStatus.progressHash.get(newJobStatus.getJobIndex()), newProgress)){
            // ... unless the event brings a new ETA: for the langevin watchdog an event is newer when progress went up
            // OR the ETA changed (it may go up or down). The ETA is refreshed while progress stays the same,
            // e.g. the first 1% of a 2 week run takes ~3 hours, and a decent ETA exists after seconds.
            // The job statuses stay the old ones; only the ETA is updated (oldStatus is never modified)
            if(bKnownEstimatedTime && !newEstimatedTime.equals(oldStatus.estimatedTimeHash.get(newJobStatus.getJobIndex()))){
                newSimStatus = new SimulationStatus(oldStatus.getJobStatuses());
                newSimStatus.progressHash.putAll(oldStatus.progressHash);
                newSimStatus.estimatedTimeHash.putAll(oldStatus.estimatedTimeHash);
                newSimStatus.estimatedTimeHash.put(newJobStatus.getJobIndex(), newEstimatedTime);
                return newSimStatus;
            }
            return oldStatus;
        }

        // update with new status
        SimulationJobStatus[] newJobStatuses = oldStatus.getJobStatuses().clone();
        newJobStatuses[oldJobStatusIndex] = newJobStatus;
        newSimStatus = new SimulationStatus(newJobStatuses);
        newSimStatus.progressHash.putAll(oldStatus.progressHash);
        newSimStatus.progressHash.put(newJobStatus.getJobIndex(), newProgress);
        newSimStatus.estimatedTimeHash.putAll(oldStatus.estimatedTimeHash);
        if(bKnownEstimatedTime){
            newSimStatus.estimatedTimeHash.put(newJobStatus.getJobIndex(), newEstimatedTime);
        }
        return newSimStatus;
    }
}

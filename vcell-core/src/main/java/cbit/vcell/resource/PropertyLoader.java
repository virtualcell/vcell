/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.resource;

import org.apache.commons.io.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.ConfigurationException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class PropertyLoader {

	public interface VCellConfigProvider {
		String getConfigValue(String propertyName);
		Set<String> getConfigNames();
		void setConfigValue(String propertyName, String value);
	}

	@Deprecated
	private static class SystemPropertyConfigProvider implements VCellConfigProvider {
		@Override
		public Set<String> getConfigNames() {
			return System.getProperties().stringPropertyNames();
		}
		@Override
		public String getConfigValue(String propertyName) {
			return System.getProperty(propertyName);
		}
		@Override
		public void setConfigValue(String propertyName, String value) {
			System.setProperty(propertyName, value);
		}
	}

	// Deliberately system properties only. Reading the environment is correct for a service in a
	// container VCell defines, and wrong for the desktop client, the CLI and the admin tools,
	// which run on machines whose environment VCell does not control -- a stray "keystore" or
	// "workingDir" there would feed a VCell property. So each standalone service installs
	// EnvironmentConfigProvider itself, and vcell-rest installs CDIVCellConfigProvider.
	private static VCellConfigProvider configProvider = new SystemPropertyConfigProvider();

	public static void setConfigProvider(VCellConfigProvider configProvider) {
		PropertyLoader.configProvider = configProvider;
	}

	public static VCellConfigProvider getConfigProvider() {
		return configProvider;
	}

	/** Every property name declared via {@link #record}. */
	static Set<String> declaredPropertyNames() {
		return java.util.Collections.unmodifiableSet(propMap.keySet());
	}

	//must come before uses of #record method
	private static final HashMap<String, MetaProp> propMap = new HashMap<>( );
	public static final String ADMINISTRATOR_USERID = "Administrator";
	public static final String ADMINISTRATOR_ID = "2";
	public static final String TESTACCOUNT_USERID = "vcellNagios";
	public static final String VCELL_SUPPORT_USERID = "VCellSupport";

	public static final String vcellServerIDProperty        = record("vcell.server.id",ValueType.GEN);

	public static final String n5DataDir = record("vcell.n5DataDir.internal", ValueType.DIR);
	public static final String primarySimDataDirInternalProperty	= record("vcell.primarySimdatadir.internal",ValueType.DIR);
	public static final String secondarySimDataDirInternalProperty	= record("vcell.secondarySimdatadir.internal",ValueType.DIR);
	public static final String primarySimDataDirExternalProperty	= record("vcell.primarySimdatadir.external",ValueType.GEN);
	public static final String secondarySimDataDirExternalProperty	= record("vcell.secondarySimdatadir.external",ValueType.GEN);
	public static final String simDataDirArchiveInternal			= record("vcell.simdatadir.archive.internal",ValueType.GEN);
	public static final String simDataDirArchiveExternal			= record("vcell.simdatadir.archive.external",ValueType.GEN);
	//public static final String PARALLEL_DATA_DIR_INTERNAL		= record("vcell.parallelDatadir.internal",ValueType.DIR);
	public static final String PARALLEL_DATA_DIR_EXTERNAL		= record("vcell.parallelDatadir.external",ValueType.GEN);

	public static final String jobMemoryOverheadMB			= record("vcell.htc.jobMemoryOverheadMB",ValueType.GEN);
	public static final String htcBatchSystemQueue			= record("vcell.htc.queue",ValueType.GEN);
	public static final String htcLogDirExternal				= record("vcell.htc.logdir.external",ValueType.GEN);
	public static final String htcLogDirInternal				= record("vcell.htc.logdir.internal",ValueType.GEN);
	public static final String htcUser						= record("vcell.htc.user",ValueType.GEN);
	public static final String htcUserKeyFile				= record("vcell.htc.userkeyfile",ValueType.FILE);
	public static final String htcHosts						= record("vcell.htc.hosts",ValueType.GEN);
	public static final String htcPbsHome		 			= record("vcell.htc.pbs.home",ValueType.GEN);
	public static final String htcSgeHome		 			= record("vcell.htc.sge.home",ValueType.GEN);
	public static final String htcNodeList                   = record("vcell.htc.nodelist",ValueType.GEN);
	public static final String htcMinMemoryMB				= record("vcell.htc.memory.min.mb", ValueType.INT); // minimum memory request in MB, currently 4g
	public static final String htcMaxMemoryMB				= record("vcell.htc.memory.max.mb", ValueType.INT); // maximum memory request in MB
	public static final String htcPowerUserMemoryFloorMB	= record("vcell.htc.memory.pu.floor.mb", ValueType.INT); // MIN memory allowed if declared to be a power user, currently 50g (Previously Existing Value)
	public static final String htcPowerUserMemoryMaxMB	    = record("vcell.htc.memory.pu.max.mb", ValueType.INT); // MAX memory allowed if declared to be a power user

	public static final String htc_vcellfvsolver_apptainer_image = 	record("vcell.htc.vcellfvsolver.apptainer.image",ValueType.GEN);
	public static final String htc_vcellfvsolver_solver_list =	record("vcell.htc.vcellfvsolver.solver.list",ValueType.GEN);
	public static final String htc_vcellsolvers_apptainer_image = 	record("vcell.htc.vcellsolvers.apptainer.image",ValueType.GEN);
	public static final String htc_vcellsolvers_solver_list = 	record("vcell.htc.vcellsolvers.solver.list",ValueType.GEN);
	public static final String htc_vcellbatch_apptainer_image = 	record("vcell.htc.vcellbatch.apptainer.image",ValueType.GEN);
	public static final String htc_vcellbatch_solver_list = 	record("vcell.htc.vcellbatch.solver.list",ValueType.GEN);
	public static final String htc_vcellopt_apptainer_image = 	record("vcell.htc.vcellopt.apptainer.image",ValueType.GEN);
	/** FEniCSx solver image (docs/plan-fenics.md): oras://ghcr.io/virtualcell/vcell-fenics_singularity:<tag>; optional, like its solver list */
	public static final String htc_vcellfenics_apptainer_image = 	record("vcell.htc.vcellfenics.apptainer.image",ValueType.GEN);
	public static final String htc_vcellfenics_solver_list = 	record("vcell.htc.vcellfenics.solver.list",ValueType.GEN);
	/*
	 * Per-repo solver images (docs/plan-solver-repos.md, PR B1), each optional like fenics: a family whose image
	 * is unset or whose list is empty is skipped. SlurmProxy searches them in the order of SolverImageFamily.FAMILIES.
	 */
	public static final String htc_vcellode_apptainer_image = 	record("vcell.htc.vcellode.apptainer.image",ValueType.GEN);
	public static final String htc_vcellode_solver_list = 	record("vcell.htc.vcellode.solver.list",ValueType.GEN);
	public static final String htc_vcellstochastic_apptainer_image = 	record("vcell.htc.vcellstochastic.apptainer.image",ValueType.GEN);
	public static final String htc_vcellstochastic_solver_list = 	record("vcell.htc.vcellstochastic.solver.list",ValueType.GEN);
	public static final String htc_vcellnfsim_apptainer_image = 	record("vcell.htc.vcellnfsim.apptainer.image",ValueType.GEN);
	public static final String htc_vcellnfsim_solver_list = 	record("vcell.htc.vcellnfsim.solver.list",ValueType.GEN);
	public static final String htc_vcellmbsolver_apptainer_image = 	record("vcell.htc.vcellmbsolver.apptainer.image",ValueType.GEN);
	public static final String htc_vcellmbsolver_solver_list = 	record("vcell.htc.vcellmbsolver.solver.list",ValueType.GEN);
	public static final String htc_vcellhy3s_apptainer_image = 	record("vcell.htc.vcellhy3s.apptainer.image",ValueType.GEN);
	public static final String htc_vcellhy3s_solver_list = 	record("vcell.htc.vcellhy3s.solver.list",ValueType.GEN);
	public static final String htc_vcellchombo_apptainer_image = 	record("vcell.htc.vcellchombo.apptainer.image",ValueType.GEN);
	public static final String htc_vcellchombo_solver_list = 	record("vcell.htc.vcellchombo.solver.list",ValueType.GEN);
	public static final String htc_singularity_imagedir = 		record("vcell.htc.singularity.imagedir",ValueType.GEN);

	public static final String slurm_cmd_sbatch				= record("vcell.slurm.cmd.sbatch",ValueType.GEN);
	public static final String slurm_cmd_scancel				= record("vcell.slurm.cmd.scancel",ValueType.GEN);
	public static final String slurm_cmd_sacct				= record("vcell.slurm.cmd.sacct",ValueType.GEN);
	public static final String slurm_cmd_squeue				= record("vcell.slurm.cmd.squeue",ValueType.GEN);
	public static final String slurm_cmd_scontrol			= record("vcell.slurm.cmd.scontrol",ValueType.GEN);
	public static final String slurm_cmd_sinfo				= record("vcell.slurm.cmd.sinfo",ValueType.GEN);
	public static final String slurm_partition				= record("vcell.slurm.partition",ValueType.GEN);
	public static final String slurm_reservation			= record("vcell.slurm.reservation",ValueType.GEN);
	public static final String slurm_qos					= record("vcell.slurm.qos",ValueType.GEN);
	public static final String slurm_partition_pu			= record("vcell.slurm.partitionpu",ValueType.GEN);
	public static final String slurm_reservation_pu			= record("vcell.slurm.reservationpu",ValueType.GEN);
	public static final String slurm_qos_pu					= record("vcell.slurm.qospu",ValueType.GEN);
	public static final String slurm_tmpdir					= record("vcell.slurm.tmpdir",ValueType.GEN);
	public static final String slurm_singularity_cachedir	= record("vcell.slurm.singularity.cachedir",ValueType.GEN);
	public static final String slurm_singularity_pullfolder= record("vcell.slurm.singularity.pullfolder",ValueType.GEN);
	public static final String slurm_singularity_module_name= record("vcell.slurm.singularity.module.name",ValueType.GEN);
	/**
	 * The environment-modules init script a SLURM job sources before {@link #slurm_singularity_module_name} is loaded
	 * (env {@code VCELL_SLURM_MODULES_INIT}), e.g. {@code /usr/share/Modules/init/bash}. Required, like the module name;
	 * empty: the job sources nothing.
	 */
	public static final String slurm_modules_init			= record("vcell.slurm.modules.init",ValueType.GEN);
	/**
	 * The {@code MODULEPATH} a SLURM job exports before sourcing {@link #slurm_modules_init} (env
	 * {@code VCELL_SLURM_MODULEPATH}), e.g. {@code /isg/shared/modulefiles:/tgcapps/modulefiles}. Required, like the init
	 * script; empty: the job exports none and keeps the path the cluster's init gives it.
	 */
	public static final String slurm_modulepath			= record("vcell.slurm.modulepath",ValueType.GEN);
	public static final String sgeModulePath				= record("vcell.htc.sge.module",ValueType.GEN);
	public static final String pbsModulePath				= record("vcell.htc.pbs.module",ValueType.GEN);
	public static final String MPI_HOME_INTERNAL		        = record("vcell.htc.mpi.home",ValueType.DIR);
	public static final String MPI_HOME_EXTERNAL		        = record("vcell.htc.mpi.home",ValueType.GEN);
	public static final String nativeSolverDir_External      = record("vcell.nativesolverdir.external",ValueType.GEN);

	// specific to langevin solver when running in batch mode
	public static final String slurm_langevin_timeoutPerTaskSeconds = record("vcell.slurm.langevin.timeoutPerTaskSeconds",ValueType.GEN);
	public static final String slurm_langevin_batchMemoryLimitPerTaskMB = record("vcell.slurm.langevin.batchMemoryLimitPerTaskMB",ValueType.GEN);
	public static final String slurm_langevin_memoryBlockSizeMB = record("vcell.slurm.langevin.memoryBlockSizeMB",ValueType.GEN);
	public static final String slurm_langevin_maxNumConcurrentTasks = record("vcell.slurm.langevin.maxNumConcurrentTasks",ValueType.GEN);
	public static final String slurm_langevin_watchdogTimeoutSeconds = record("vcell.slurm.langevin.watchdogTimeoutSeconds",ValueType.GEN);
	public static final String slurm_langevin_watchdogTickSeconds = record("vcell.slurm.langevin.watchdogTickSeconds",ValueType.GEN);

//	public static final String finiteVolumeExecutableProperty = record("vcell.finitevolume.executable",ValueType.EXE);
//
//	//
//	public static final String sundialsSolverExecutableProperty		= record("vcell.sundialsSolver.executable",ValueType.EXE);
//
//	// Smoldyn
//	public static final String smoldynExecutableProperty		= record("vcell.smoldyn.executable",ValueType.EXE);
//
//	// NFSim
//	public static final String nfsimExecutableProperty		= record("vcell.nfsim.executable",ValueType.EXE);
//
//	public static final String MOVING_BOUNDARY_EXE		= record("vcell.mb.executable",ValueType.EXE);
	
	//Comsol properties
	public static final String comsolRootDir				= record("vcell.comsol.rootdir",ValueType.DIR);
	public static final String comsolJarDir					= record("vcell.comsol.jardir",ValueType.DIR);

	public static final String vcellServerHost				= record("vcell.serverHost",ValueType.GEN);
	public static final String vcellServerPrefixV0			= record("vcell.serverPrefix.v0",ValueType.GEN);
	public static final String sslIgnoreHostMismatch		= record("vcell.ssl.ignoreHostMismatch",ValueType.BOOL);
	public static final String sslIgnoreCertProblems		= record("vcell.ssl.ignoreCertProblems",ValueType.BOOL);
	public static final String isHTTP						= record("vcell.ssl.isHTTP",ValueType.BOOL);

	//Python properties
	public static final String pythonExe					= record("vcell.python.executable",ValueType.EXE);
	public static final String vcellapiPublicKey		= record("vcellapi.publicKey.file",ValueType.FILE);
	public static final String vcellapiPrivateKey		= record("vcellapi.privateKey.file",ValueType.FILE);
	/**
	 * vcell-api (v0): when set and not blank, the message a legacy (8.1-line) desktop is shown instead of logging in
	 * (org.vcell.rest.rpc.LegacyClientRefusal); unset or blank, nothing is refused. VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE.
	 */
	public static final String legacyClientRefusalMessage = record("vcell.legacy.client.refusal.message",ValueType.GEN);



	//Stoch properties
//	public static final String stochExecutableProperty		= record("vcell.stoch.executable",ValueType.EXE);
//	public static final String hybridEMExecutableProperty	= record("vcell.hybridEM.executable",ValueType.EXE);
//	public static final String hybridMilExecutableProperty	= record("vcell.hybridMil.executable",ValueType.EXE);
//	public static final String hybridMilAdaptiveExecutableProperty = record("vcell.hybridMilAdaptive.executable",ValueType.EXE);

	// VCell special URLs which are loaded from web server at path DYNAMIC_PROPERTIES_URL_PATH (default /vcell_dynamic_properties.csv)
	public static final String DYNAMIC_PROPERTIES_URL_PATH	= record("vcell.dynamicPropertiesUrlPath",ValueType.GEN);
	public static final String COPASI_WEB_URL				= record("vcell.COPASI_WEB_URL",ValueType.URL);
	public static final String SMOLDYN_WEB_URL				= record("vcell.SMOLDYN_WEB_URL",ValueType.URL);
	public static final String BIONETGEN_WEB_URL			= record("vcell.BIONETGEN_WEB_URL",ValueType.URL);
	public static final String NFSIM_WEB_URL				= record("vcell.NFSIM_WEB_URL",ValueType.URL);
	public static final String ACKNOWLEGE_PUB__WEB_URL		= record("vcell.ACKNOWLEGE_PUB__WEB_URL",ValueType.URL);
	public static final String VCELL_URL					= record("vcell.VCELL_URL",ValueType.URL);
	public static final String VC_BNG_INDEX_URL				= record("vcell.VC_BNG_INDEX_URL",ValueType.URL);
	public static final String VC_BNG_FAQ_URL				= record("vcell.VC_BNG_FAQ_URL",ValueType.URL);
	public static final String VC_BNG_TUTORIAL_URL			= record("vcell.VC_BNG_TUTORIAL_URL",ValueType.URL);
	public static final String VC_BNG_SAMPLES_URL			= record("vcell.VC_BNG_SAMPLES_URL",ValueType.URL);
	public static final String VC_SUPPORT_URL				= record("vcell.VC_SUPPORT_URL",ValueType.URL);
	public static final String VC_GOOGLE_DISCUSS_URL		= record("vcell.VC_GOOGLE_DISCUSS_URL",ValueType.URL);
	public static final String VC_TUT_PERMISSION_URL		= record("vcell.VC_TUT_PERMISSION_URL",ValueType.URL);
	public static final String BMDB_URL						= record("vcell.BMDB_URL",ValueType.URL);
	public static final String CONTINUUM_URL				= record("vcell.CONTINUUM_URL",ValueType.URL);
	public static final String DOI_URL						= record("vcell.DOI_URL",ValueType.URL);
	public static final String BMDB_DOWNLOAD_URL			= record("vcell.BMDB_DOWNLOAD_URL",ValueType.URL);
	public static final String PATHWAY_QUERY_URL			= record("vcell.PATHWAY_QUERY_URL",ValueType.URL);
	public static final String PATHWAY_WEB_DO_URL			= record("vcell.PATHWAY_WEB_DO_URL",ValueType.URL);
	public static final String SABIO_SRCH_KINETIC_URL		= record("vcell.SABIO_SRCH_KINETIC_URL",ValueType.URL);
	public static final String SABIO_DIRECT_IFRAME_URL		= record("vcell.SABIO_DIRECT_IFRAME_URL",ValueType.URL);
	public static final String COPASI_TIKI_URL				= record("vcell.COPASI_TIKI_URL",ValueType.URL);
	public static final String BIONUMBERS_SRCH1_URL			= record("vcell.BIONUMBERS_SRCH1_URL",ValueType.URL);
	public static final String BIONUMBERS_SRCH2_URL			= record("vcell.BIONUMBERS_SRCH2_URL",ValueType.URL);
	public static final String SIGNALLING_QUERY_URL			= record("vcell.SIGNALLING_QUERY_URL",ValueType.URL);
	public static final String BIOPAX_RSABIO12_URL			= record("vcell.BIOPAX_RSABIO12_URL",ValueType.URL);
	public static final String BIOPAX_RSABIO11452_URL		= record("vcell.BIOPAX_RSABIO11452_URL",ValueType.URL);
	public static final String BIOPAX_RSABIO65_URL			= record("vcell.BIOPAX_RSABIO65_URL",ValueType.URL);
	public static final String BIOPAX_RKEGGR01026_URL		= record("vcell.BIOPAX_RKEGGR01026_URL",ValueType.URL);
	public static final String COMSOL_URL					= record("vcell.COMSOL_URL",ValueType.URL);

	//
	public static final String databaseThreadsProperty		= record("vcell.databaseThreads",ValueType.GEN);
	public static final String exportdataThreadsProperty	= record("vcell.exportdataThreads",ValueType.GEN);
	public static final String simdataThreadsProperty		= record("vcell.simdataThreads",ValueType.GEN);
	public static final String htcworkerThreadsProperty		= record("vcell.htcworkerThreads",ValueType.GEN);

	public static final String databaseCacheSizeProperty	= record("vcell.databaseCacheSize",ValueType.GEN);
	public static final String simdataCacheSizeProperty		= record("vcell.simdataCacheSize",ValueType.GEN);

	public static final String exportBaseURLProperty		= record("vcell.export.baseURL",ValueType.GEN);
	public static final String s3ExportBaseURLProperty 		= record("vcell.s3.export.baseURL", ValueType.GEN);
	public static final String exportBaseDirInternalProperty		= record("vcell.export.baseDir.internal",ValueType.DIR);
	//public static final String exportBaseDirExternalProperty		= record("vcell.export.baseDir.external",ValueType.GEN);
	public static final String exportMaxInMemoryLimit		= record("vcell.export.maxInMemoryLimit",ValueType.INT);

	/**
	 * Retention of the files in the legacy export directory ({@link #exportBaseDirInternalProperty}): whether the
	 * data service ({@code SimDataServer}) runs a daily sweep that removes legacy export files older than
	 * {@link #exportLegacyRetentionDays}. Off unless exactly {@code true}.
	 * <p>
	 * <b>At most one site sharing an export volume may set this.</b> The sweep is not site-scoped: every file in the
	 * directory is judged by age alone. See {@code LegacyExportRetention}.
	 */
	public static final String exportLegacyRetentionEnabled	= record("vcell.export.legacy.retention.enabled",ValueType.GEN);
	/** Age, in whole days by file modification time, past which a legacy export file is removed. Default 30. */
	public static final String exportLegacyRetentionDays	= record("vcell.export.legacy.retention.days",ValueType.GEN);
	/**
	 * Whether the sweep only reports what it would remove. Dry run unless exactly {@code false}, so a sweep that is
	 * switched on for the first time deletes nothing.
	 */
	public static final String exportLegacyRetentionDryRun	= record("vcell.export.legacy.retention.dryRun",ValueType.GEN);

	public static final String dbDriverName					= record("vcell.server.dbDriverName",ValueType.GEN);
	public static final String dbConnectURL					= record("vcell.server.dbConnectURL",ValueType.GEN);
	public static final String dbUserid						= record("vcell.server.dbUserid",ValueType.GEN);
	public static final String dbPasswordValue				= record("vcell.server.dbPassword",ValueType.GEN);
	public static final String dbPasswordFile				= record("vcell.db.pswdfile",ValueType.FILE);

	/**
	 * Whether this deployment runs the periodic database cleanup.
	 * <p>
	 * <b>Exactly one site per database should set this to true, and it should be prod.</b> The
	 * cleanup removes globally unreferenced simulations, math descriptions, geometries, simulation
	 * contexts and models — none of that work is site-scoped, so a second site running it cleans
	 * nothing extra and only adds contention. dev, stage and prod all point at
	 * {@code vcell-oracle...ORCLPDB1}, so before this flag existed all three ran it every 15
	 * minutes against the same tables.
	 * <p>
	 * Opt-in rather than opt-out: the safe default for a housekeeping task on a shared database is
	 * not to run it. {@code DatabaseServer} logs which choice it made at startup, so a site that
	 * silently cleans nothing is visible rather than merely quiet.
	 */
	public static final String dbCleanupEnabled				= record("vcell.db.cleanup.enabled",ValueType.GEN);

	// e.g. user.timezone="-05:00" for EST - needed for oracle
	public static final String userTimezone					= record("user.timezone",ValueType.GEN);

	public static final String jmsIntHostInternal			= record("vcell.jms.int.host.internal",ValueType.GEN);
	public static final String jmsIntPortInternal			= record("vcell.jms.int.port.internal",ValueType.GEN);
	public static final String jmsSimHostInternal			= record("vcell.jms.sim.host.internal",ValueType.GEN);
	public static final String jmsSimPortInternal			= record("vcell.jms.sim.port.internal",ValueType.GEN);
	public static final String jmsSimHostExternal			= record("vcell.jms.sim.host.external",ValueType.GEN);
	public static final String jmsSimPortExternal			= record("vcell.jms.sim.port.external",ValueType.GEN);
	public static final String jmsSimRestPortExternal		= record("vcell.jms.sim.restport.external",ValueType.GEN);
	public static final String jmsArtemisHostInternal		= record("vcell.jms.artemis.host.internal",ValueType.GEN);
	public static final String jmsArtemisPortInternal		= record("vcell.jms.artemis.port.internal",ValueType.GEN);
	public static final String jmsUser						= record("vcell.jms.user",ValueType.GEN);
	public static final String jmsPasswordValue				= record("vcell.jms.password",ValueType.GEN);
	public static final String jmsPasswordFile				= record("vcell.jms.pswdfile",ValueType.FILE);
	public static final String jmsSimReqQueue			= record("vcell.jms.queue.simReq",ValueType.GEN);
	public static final String jmsDataRequestQueue		= record("vcell.jms.queue.dataReq",ValueType.GEN);
	public static final String jmsDbRequestQueue		= record("vcell.jms.queue.dbReq",ValueType.GEN);
	public static final String jmsSimJobQueue			= record("vcell.jms.queue.simJob",ValueType.GEN);
	public static final String jmsWorkerEventQueue		= record("vcell.jms.queue.workerEvent",ValueType.GEN);
	public static final String jmsServiceControlTopic	= record("vcell.jms.topic.serviceControl",ValueType.GEN);
	public static final String jmsDaemonControlTopic	= record("vcell.jms.topic.daemonControl",ValueType.GEN);
	public static final String jmsClientStatusTopic		= record("vcell.jms.topic.clientStatus",ValueType.GEN);

	public static final String jmsBlobMessageMinSize	= record("vcell.jms.blobMessageMinSize",ValueType.GEN);
	public static final String jmsBlobMessageTempDir	= record("vcell.jms.blobMessageTempDir",ValueType.GEN);
	public static final String jmsBlobMessageUseMongo	= record("vcell.jms.blobMessageUseMongo",ValueType.GEN);
	public static final String vcellClientTimeoutMS 	= record("vcell.client.timeoutMS",ValueType.GEN);

	public static final String maxOdeJobsPerUser	= record("vcell.server.maxOdeJobsPerUser",ValueType.GEN);
	public static final String maxPdeJobsPerUser	= record("vcell.server.maxPdeJobsPerUser",ValueType.GEN);
	public static final String maxJobsPerScan		= record("vcell.server.maxJobsPerScan",ValueType.GEN);
	// sched's simulation-job events (docs/sched-event-log-proposal.md §3.5, §3.7, §3.8): the kill switch (default true),
	// the progress coalescing interval (default 30) and the event insert's query timeout in seconds (default 2);
	// VCELL_EVENTLOG_ENABLED, VCELL_EVENTLOG_PROGRESSINTERVALSECONDS, VCELL_EVENTLOG_INSERTTIMEOUTSECONDS
	public static final String eventLogEnabled		= record("vcell.eventlog.enabled",ValueType.GEN);
	public static final String eventLogProgressIntervalSeconds = record("vcell.eventlog.progressIntervalSeconds",ValueType.GEN);
	public static final String eventLogInsertTimeoutSeconds = record("vcell.eventlog.insertTimeoutSeconds",ValueType.GEN);
	//public static final String maxJobsPerSite		= record("vcell.server.maxJobsPerSite",ValueType.GEN);
//	public static final String limitJobMemoryMB		= record("vcell.limit.jobMemoryMB",ValueType.GEN);

	public static final String vcellSoftwareVersion = record("vcell.softwareVersion",ValueType.GEN);
	public static final String vcellThirdPartyLicense = record("vcell.thirdPartyLicense",ValueType.GEN);

	public static final String vcellSMTPHostName = record("vcell.smtp.hostName",ValueType.GEN);
	public static final String vcellSMTPPort = record("vcell.smtp.port",ValueType.GEN);
	public static final String vcellSMTPEmailAddress = record("vcell.smtp.emailAddress",ValueType.GEN);

	public static final String javaSimulationExecutable = record("vcell.javaSimulation.executable",ValueType.GEN);
	public static final String simulationPreprocessor = record("vcell.simulation.preprocessor",ValueType.GEN);
	public static final String simulationPostprocessor = record("vcell.simulation.postprocessor",ValueType.GEN);

	public final static String mongodbHostInternal				= record("vcell.mongodb.host.internal",ValueType.GEN);
	public final static String mongodbPortInternal				= record("vcell.mongodb.port.internal",ValueType.GEN);   // default 27017
	public final static String mongodbHostExternal				= record("vcell.mongodb.host.external",ValueType.GEN);
	public final static String mongodbPortExternal				= record("vcell.mongodb.port.external",ValueType.GEN);   // default 27017
	public final static String mongodbDatabase					= record("vcell.mongodb.database",ValueType.GEN);
	public final static String mongodbLoggingCollection			= record("vcell.mongodb.loggingCollection",ValueType.GEN);
	public final static String mongodbThreadSleepMS				= record("vcell.mongodb.threadSleepMS",ValueType.GEN);

//	public static final String VCellChomboExecutable2D = record("vcell.chombo.executable.2d",ValueType.EXE);
//	public static final String VCellChomboExecutable3D = record("vcell.chombo.executable.3d",ValueType.EXE);

	public static final String installationRoot = record("vcell.installDir",ValueType.DIR);
	public static final String vcellDownloadDir = record("vcell.downloadDir",ValueType.URL);
	public static final String autoflushStandardOutAndErr = record("vcell.autoflushlog",ValueType.GEN);
	public static final String suppressQStatStandardOutLogging = record("vcell.htc.logQStatOutput", ValueType.BOOL);
	
	public static final String nagiosMonitorPort = record("test.monitor.port", ValueType.GEN);
	
	public static final String imageJVcellPluginURL = record("vcell.imagej.plugin.url", ValueType.GEN);
	public static final String cmdSrvcSshCmdTimeoutMS = record("vcell.ssh.cmd.cmdtimeout", ValueType.GEN);
	public static final String cmdSrvcSshCmdRestoreTimeoutFactor = record("vcell.ssh.cmd.restoretimeout", ValueType.GEN);
	public static final String cmdSrvcSshCmdOptionsCSV = record("vcell.ssh.cmd.options.csv", ValueType.GEN);
	public static final String cmdSrvcSshCmdOptionsCSV_default =
			"StrictHostKeyChecking=No,ControlMaster=auto,ControlPath=~/.ssh/%r@%h:%p,ControlPersist=1m";
	
	public static final String cliWorkingDir = record("cli.workingDir", ValueType.DIR);
	public static final String vtkPythonDir = record("vcell.vtk.pythonDir", ValueType.DIR);

	public static final String imageJ = record("vcell.imageJ", ValueType.EXE);
	public static final String enableSpringSaLaD = record("vcell.enableSpringSaLaD", ValueType.BOOL);
	public static final boolean enableSpringSaLaD_default_value = true;

	/**
	 * FEniCSx finite-element solver (docs/plan-fenics.md). On by default; -Dvcell.fenics.enabled=false
	 * (an installed client's vmoptions.txt, or VCELL_FENICS_ENABLED for a service) hides it.
	 */
	public static final String fenicsEnabled = record("vcell.fenics.enabled", ValueType.BOOL);
	public static final boolean fenicsEnabled_default_value = true;
	/** The FEniCSx solver image a desktop quick run uses (default: FenicsDocker.DEFAULT_IMAGE). */
	public static final String fenicsImage = record("vcell.fenics.image", ValueType.GEN);

	/**
	 * Browser-based 3D field viewer (the loopback field server + the "View in 3D" button on the
	 * PDE results panel). On by default; -Dvcell.fieldViewer.enabled=false (an installed client's
	 * vmoptions.txt) turns it off.
	 */
	public static final String fieldViewerEnabled = record("vcell.fieldViewer.enabled", ValueType.BOOL);
	public static final boolean fieldViewerEnabled_default_value = true;
	/** Port for the loopback field server; any free port is used if this one is taken. */
	public static final String fieldViewerPort = record("vcell.fieldViewer.port", ValueType.GEN);
	/** Where the browser-based viewer page is served from. */
	public static final String fieldViewerUrl = record("vcell.fieldViewer.url", ValueType.GEN);
	/**
	 * Directory of built viewer web content. When present the field server serves the page
	 * itself, so page and data share one origin; otherwise the browser is sent to
	 * {@link #fieldViewerUrl}.
	 */
	public static final String fieldViewerStaticDir = record("vcell.fieldViewer.staticDir", ValueType.DIR);

	private static final String headlessGUI = record("headless", ValueType.GEN);

	/**
	 * native library directory, server side
	 */
	public static final String NATIVE_LIB_DIR = record("vcell.lib", ValueType.DIR);

    private static File systemTemporaryDirectory = null;
	private static Logger lg = LogManager.getLogger(PropertyLoader.class);

	private enum ValueType {
		/**
		 * general string
		 */
		GEN,
		/**
		 * a directory
		 */
		DIR,
		/**
		 * a executable
		 */
		EXE,
		/**
		 * a file that must exist and be readable.
		 *
Applying this is a judgement about the deployment, not just about the property: it
		 * makes startup fail wherever that path is absent, so a property should only be typed
		 * FILE once something in a REQUIRED list actually needs the file to be there.

		 *
		 * Distinct from GEN because a path is not merely a string: the whole value of naming a
		 * file in configuration is that something will later open it. Checking at startup turns
		 * "unreadable secret, discovered when the database is first contacted" into "this
		 * property points at a file that is not there", which names the property and the path.
		 */
		FILE,
		/**
		 * integer number (not necessary Integer class, could be Long, e.g.)
		 */
		INT,
		/**
		 * url
		 */
		 URL,
		/**
		 * boolean (true or false)
		 */
		 BOOL
	}

	/**
	 * properties of properties
	 */
	private static class MetaProp{
		/**
		 * specific value type, if any
		 */
		final ValueType valueType;
		/**
		 * is property in property file?
		 */
		boolean  fileSet = false;
		/**
		 * is property set
		 */
		boolean set = false;
		/**
		 * is property required?
		 */
		boolean required = false;

		MetaProp(ValueType valueType) {
			this.valueType = valueType;
		}

	}
	private static boolean checkRequired = false;

	/**
	 * * record static String in {@link #propMap}
	 * @param in
	 * @param vt
	 * @return in
	 */
	private static String record(String in, ValueType vt) {
		if (vt == null) {
			throw new Error("PropertyLoader not set correctly");
		}
		propMap.put(in, new MetaProp(vt));
		return in;
	}

	public static final String USE_CURRENT_WORKING_DIRECTORY = "cwd";

	/**
	 * get Java's system temporary directory. This will be either a JVM default, or
	 * a directory specified by the "java.io.tmpdir" system property
	 * @return
	 * @throws IOException
	 */
	public static File getSystemTemporaryDirectory( ) throws IOException {
		if (systemTemporaryDirectory != null) {
			return systemTemporaryDirectory;
		}
		File query = File.createTempFile("PropertyLoaderQuery",null);
		systemTemporaryDirectory = query.getParentFile();
		query.delete();
		return systemTemporaryDirectory;
	}

	public final static boolean getBooleanProperty(String propertyName, boolean defaultValue){
		try {
			String propertyValue = configProvider.getConfigValue(propertyName);
			if (propertyValue==null){
				return defaultValue;
			}else{
				return Boolean.parseBoolean(propertyValue);
			}
		}catch (Exception e){
			return defaultValue;
		}
	}

	public final static int getIntProperty(String propertyName, int defaultValue) {
		try {
			String propertyValue = configProvider.getConfigValue(propertyName);
			if (propertyValue==null){
				return defaultValue;
			}else{
				return Integer.parseInt(propertyValue);
			}
		}catch (Exception e){
			return defaultValue;
		}
	}

	public final static long getLongProperty(String propertyName, long defaultValue) {
		try {
			String propertyValue = configProvider.getConfigValue(propertyName);
			if (propertyValue==null){
				return defaultValue;
			}else{
				return Long.parseLong(propertyValue);
			}
		}catch (Exception e){
			return defaultValue;
		}
	}


	/**
	 * This method was created in VisualAge.
	 * @return java.lang.String
	 * @param propertyName java.lang.String
	 * @param defaultValue may not null
	 */
	public final static String getProperty(String propertyName, String defaultValue) {
		try {
			String propertyValue = configProvider.getConfigValue(propertyName);
			if (propertyValue==null){
				return defaultValue;
			}else{
				return propertyValue.trim();
			}
		}catch (Exception e){
			return defaultValue;
		}
	}

	public static void setProperty(String propertyName, String value) {
		configProvider.setConfigValue(propertyName, value);
	}

	/**
	 * return file from property. If property value is {@value #USE_CURRENT_WORKING_DIRECTORY}, return current working directory
	 * @param propertyName
	 * @return File object
	 * @throws ConfigurationException
	 */
	public final static File getRequiredDirectory(String propertyName) throws ConfigurationException {
		String directoryString = getRequiredProperty(propertyName);
		if (!directoryString.toLowerCase().equals(USE_CURRENT_WORKING_DIRECTORY) ) {
			return new File(directoryString);
		}
		File cwd = Paths.get("").toAbsolutePath().toFile();
		if (!cwd.isDirectory()) {
			throw new ConfigurationException("PropertyLoader::getRequiredDirectory failed to read directory from current working directory " + cwd);
		}
		return cwd;
	}
	
	public final static File getOptionalDirectory(String propertyName) throws ConfigurationException {
		String directoryString = getProperty(propertyName,null);
		if (directoryString==null){
			return null;
		}
		if (!directoryString.toLowerCase().equals(USE_CURRENT_WORKING_DIRECTORY) ) {
			return new File(directoryString);
		}
		File cwd = Paths.get("").toAbsolutePath().toFile();
		if (!cwd.isDirectory()) {
			throw new ConfigurationException("PropertyLoader::getOptionalDirectory failed to read directory from current working directory " + cwd);
		}
		return cwd;
	}
	/**
	 * This method was created in VisualAge.
	 * @return java.lang.String
	 * @param propertyName java.lang.String
	 */
	public final static synchronized String getRequiredProperty(String propertyName) throws ConfigurationException {
		if (checkRequired) {
			MetaProp mp = propMap.get(propertyName);
			if (mp != null) {
				if (!mp.required) {
					lg.error("PROPERTY: " + propertyName + " not marked required");
				}
			}
			else {
				mp = new MetaProp(ValueType.GEN);
				propMap.put(propertyName,mp);
				lg.error("PROPERTY: required property " + propertyName + " not mapped");
			}
		}
		try {
			String propertyValue = configProvider.getConfigValue(propertyName);
			if (propertyValue==null){
				throw new ConfigurationException("required System property \""+propertyName+"\" not defined");
			}else{
				return propertyValue.trim();
			}
		}catch (Exception e){
			throw new ConfigurationException("required System property \""+propertyName+"\" not defined");
		}
	}
	public final static void loadProperties(String[] required) throws java.io.IOException {
		validateSystemProperties(required);
	}


	/***
	 * check system properties against expected
	 * @param required array of required properties
	 */
	private static void validateSystemProperties(String[] required) {
		checkRequired = true;

		// Ask the provider to resolve each declared property rather than enumerating the names it
		// knows about. An environment variable cannot be reversed into a property name --
		// VCELL_SERVER_ID could be vcell.server.id or vcell.server_id -- so a name-based check
		// reports a property supplied by the environment as missing, and the startup validation
		// would fail on configuration that is in fact present.
		for (Map.Entry<String, MetaProp> entry : propMap.entrySet()) {
			try {
				if (configProvider.getConfigValue(entry.getKey()) != null) {
					entry.getValue().set = true;
				}
			} catch (Exception e) {
				// A provider is allowed to signal "absent" by throwing rather than returning null.
				// Treat that as absent, exactly as getProperty() does -- the validation report
				// below is what tells the operator which properties are missing, and it should
				// not be pre-empted by an exception from the lookup of an unrelated one.
				lg.debug("could not resolve " + entry.getKey() + " while validating properties", e);
			}
		}

		// A misspelled VCELL_* variable resolves nothing and the property silently takes its
		// default, so the service would run on configuration nobody intended. Moving config into
		// the environment makes the environment the interface; this stops it accepting typos in
		// silence. Only the environment-reading provider can do this -- system properties are not
		// namespaced the same way.
		if (configProvider instanceof EnvironmentConfigProvider) {
			((EnvironmentConfigProvider) configProvider).reportUnrecognisedEnvironmentNames(propMap.keySet());
		}

		StringBuffer validationReport = new StringBuffer();
		for (String propName: required) {
			MetaProp meta = propMap.get(propName);
			if (meta != null) {
				if (meta.set) {
					verifyEntry(propName,meta,validationReport);
				}
				else {
					validationReport.append("Process required property " + propName + " not set\n");
				}
				meta.required = true;
			}
			else {
				validationReport.append("Process required property " + propName + " not mapped\n");
			}
		}
		if (validationReport.length( ) > 0) {
			throw new IllegalStateException(validationReport.toString());
		}
	}

	/**
	 * helper method for pretty print
	 * @param b if true, add "set from file" blah blah
	 */
	private static String fromFile(boolean b) {
		if (b) {
			return " set from property file";
		}
		return "";
	}
	
	public static String getSecretValue(String secretValueProperty, String secretFileProperty) {
        String secretValue = PropertyLoader.getProperty(secretValueProperty, null);
        String secretFile = PropertyLoader.getProperty(secretFileProperty, null);
        final String secret;
        if (secretValue!=null) {
        		secret = secretValue;
        }else if (secretFile!=null && new File(secretFile).exists()) {
        		try {
				secret = FileUtils.readFileToString(new File(secretFile)).trim();
			} catch (IOException e) {
				throw new IllegalArgumentException("failed to parse "+secretFileProperty+" in "+new File(secretFile).getAbsolutePath());
			}
        }else {
        		throw new IllegalArgumentException("expecting either "+secretValueProperty+" or "+secretFileProperty+" properties set");
        }
        return secret;
	}

	/**
	 * verify entry based on properties
	 */
	//private static void verifyEntry( Map.Entry<String,MetaProp> entry, StringBuffer report, boolean fileSet)  {
	private static void verifyEntry(String name, MetaProp meta, StringBuffer report)  {
		ValueType vt = meta.valueType;
		if (vt == ValueType.GEN) {
			return;
		}
	    final boolean fileSet = meta.fileSet;
		String value = configProvider.getConfigValue(name);
		switch (vt) {
		case GEN:
			assert false : "don't go here";
		return;
		case DIR:
		{
			File f = new File(value);
			if (!f.isDirectory() && !value.toLowerCase( ).equals(USE_CURRENT_WORKING_DIRECTORY)) {
				report.append(name + " value " + value + fromFile(fileSet) + " is not a directory\n");
			}
			return;
		}
		case EXE:
		{
			File f = new File(value);
			if (!f.canExecute()) {
				report.append(name + " value " + value + fromFile(fileSet) + " is not executable\n");
			}
			return;
		}
		case FILE:
		{
			File f = new File(value);
			if (!f.isFile()) {
				report.append(name + " value " + value + fromFile(fileSet) + " is not an existing file\n");
			}
			else if (!f.canRead()) {
				report.append(name + " value " + value + fromFile(fileSet) + " is not readable\n");
			}
			return;
		}
		case INT:
			try {
				Long.parseLong(value);
			} catch (NumberFormatException e) {
				report.append(name + " value " + value + fromFile(fileSet) + " not  convertible to long integer\n");
			}
		case URL:
			//not going to make trip web to verify at this point
		case BOOL:
			break;
		default:
			break;
		}
	}
}

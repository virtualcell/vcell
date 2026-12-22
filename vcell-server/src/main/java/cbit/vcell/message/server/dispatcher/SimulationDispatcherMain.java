/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.message.server.dispatcher;

import org.vcell.util.OperatingSystemInfo;
import cbit.vcell.message.jms.InternalBroker;
import cbit.vcell.resource.EnvironmentConfigProvider;
import cbit.vcell.resource.PropertyLoader;
import com.google.inject.Guice;
import com.google.inject.Injector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.dependency.server.VCellServerModule;

/**
 * Insert the type's description here.
 * Creation date: (10/18/2001 4:31:11 PM)
 * @author: Jim Schaff
 */
public class SimulationDispatcherMain {
	public static Logger lg = LogManager.getLogger(SimulationDispatcher.class);
	/**
	 * Starts the application.
	 * @param args an array of command-line arguments
	 */
	public static void main(String[] args) {

		if (args.length != 0) {
			System.out.println("No arguments expected: " + SimulationDispatcherMain.class.getName());
			System.exit(1);
		}

		try {
			OperatingSystemInfo.getInstance();
			// A standalone service takes its configuration from the container environment. The desktop
			// client, the CLI and the admin tools deliberately do not -- they run on machines whose
			// environment VCell does not control -- so this is installed per service rather than being
			// the default in PropertyLoader. vcell-rest installs CDIVCellConfigProvider for the same reason.
			PropertyLoader.setConfigProvider(new EnvironmentConfigProvider());
			PropertyLoader.loadProperties(InternalBroker.withRequiredProperties(REQUIRED_SERVICE_PROPERTIES));

			Injector injector = Guice.createInjector(new VCellServerModule());

			SimulationDispatcher simulationDispatcher = SimulationDispatcher.simulationDispatcherCreator();
			injector.injectMembers(simulationDispatcher);
		} catch (Throwable e) {
			lg.error("uncaught exception initializing SimulationDispatcher: "+e.getLocalizedMessage(), e);
			System.exit(1);
		}
	}


	private static final String REQUIRED_SERVICE_PROPERTIES[] = {

			PropertyLoader.vcellServerIDProperty,
			PropertyLoader.installationRoot,
			PropertyLoader.dbConnectURL,
			PropertyLoader.dbDriverName,
			PropertyLoader.dbUserid,
			PropertyLoader.dbPasswordFile,
			PropertyLoader.userTimezone,
			PropertyLoader.mongodbHostInternal,
			PropertyLoader.mongodbPortInternal,
			PropertyLoader.mongodbDatabase,
			// the int broker's host and port are added by InternalBroker.withRequiredProperties()
			PropertyLoader.jmsSimHostInternal,
			PropertyLoader.jmsSimPortInternal,
			PropertyLoader.jmsUser,
			PropertyLoader.jmsPasswordFile,
			PropertyLoader.htcUser,
			PropertyLoader.jmsBlobMessageUseMongo,
			PropertyLoader.maxJobsPerScan,
			PropertyLoader.maxOdeJobsPerUser,
			PropertyLoader.maxPdeJobsPerUser,
			PropertyLoader.slurm_partition,
			PropertyLoader.htcPowerUserMemoryMaxMB,
			PropertyLoader.htcMaxMemoryMB,

		// Fetched with getRequiredProperty() but previously absent from this list, so
		// PropertyLoader logged "not marked required" on every fetch. Declaring them
		// silences that honestly and makes a missing value fail at startup, where it
		// can be read, rather than at first use.
		PropertyLoader.htcMinMemoryMB,
		PropertyLoader.htcUserKeyFile,
		PropertyLoader.htcHosts
		};

}

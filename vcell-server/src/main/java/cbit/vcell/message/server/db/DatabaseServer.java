/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.message.server.db;

import cbit.vcell.modeldb.DatabaseServerImpl;
import org.vcell.util.OperatingSystemInfo;
import cbit.vcell.resource.EnvironmentConfigProvider;
import cbit.vcell.resource.PropertyLoader;
import com.google.inject.Guice;
import com.google.inject.Injector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseService;
import org.vcell.db.KeyFactory;
import org.vcell.dependency.server.VCellServerModule;
import org.vcell.util.DataAccessException;

import java.sql.SQLException;
import java.util.concurrent.CountDownLatch;

/**
 * The {@code db} service. It answered the database RPCs on {@code dbReq} until RPC was removed (plan §5.1.2 item 3,
 * D-26); what is left is the periodic database cleanup, which one site per database runs
 * ({@link PropertyLoader#dbCleanupEnabled}, prod).
 * Creation date: (10/18/2001 4:31:11 PM)
 * @author: Jim Schaff
 */
public class DatabaseServer {
	public static final Logger lg = LogManager.getLogger(DatabaseServer.class);

	private final DatabaseServerImpl databaseServerImpl;
	
	private DatabaseCleanupThread databaseCleanupThread = null;


	public class DatabaseCleanupThread extends Thread {

		Object notifyObject = new Object();
		DatabaseServerImpl databaseServerImpl = null;

		public DatabaseCleanupThread(DatabaseServerImpl databaseServerImpl) {
			super();
			this.databaseServerImpl = databaseServerImpl;
			setDaemon(true);
			setName("Database Cleanup Thread");
		}

		public void run() {

			while (true) {

				try {
					if (lg.isDebugEnabled()) lg.debug("starting database cleanup");

					databaseServerImpl.cleanupDatabase();

					if (lg.isDebugEnabled()) lg.debug("done with database cleanup");
				} catch (Exception ex) {
					lg.error(ex.getMessage(), ex);
				}

				try { 
					// run every 15 minutes
					Thread.sleep(15*60*1000);
				}catch (InterruptedException e) {
				}

			}
		}
	}
	
	
public DatabaseServer() throws SQLException, DataAccessException {
	ConnectionFactory conFactory = DatabaseService.getInstance().createConnectionFactory();
	KeyFactory keyFactory = conFactory.getKeyFactory();
	this.databaseServerImpl = new DatabaseServerImpl(conFactory, keyFactory);
}

public void init() throws Exception {
	//
	// Only one site per database should run the cleanup, and it should be prod.
	//
	// The work is not site-scoped: it removes simulations, math descriptions, geometries,
	// simulation contexts and models that no document anywhere references. dev, stage and prod
	// all point at the same Oracle instance, so before this flag every one of them ran this every
	// 15 minutes over the same rows -- a second site cleans nothing extra and only adds snapshot
	// windows and lock contention to a delete that is already sensitive to concurrent saves.
	//
	// Opt-in: a housekeeping task on a shared database should not run just because a service
	// started. Both outcomes are logged, so a site that cleans nothing says so.
	//
	boolean bCleanupEnabled = Boolean.parseBoolean(
			PropertyLoader.getProperty(PropertyLoader.dbCleanupEnabled, "false"));
	if (bCleanupEnabled) {
		lg.info("database cleanup ENABLED on this site (" + PropertyLoader.dbCleanupEnabled + "=true); "
				+ "exactly one site per database should be doing this");
		this.databaseCleanupThread = new DatabaseCleanupThread(databaseServerImpl);
		this.databaseCleanupThread.start();
	} else {
		lg.info("database cleanup DISABLED on this site (" + PropertyLoader.dbCleanupEnabled + "!=true); "
				+ "another site sharing this database is expected to run it");
	}
}


/**
 * Starts the application.
 * @param args an array of command-line arguments
 */
public static void main(java.lang.String[] args) {
	OperatingSystemInfo.getInstance();

	if (args.length != 0) {
		System.out.println("Unexpected arguments: " + DatabaseServer.class.getName());
		System.exit(1);
	}
	
	try {
		// A standalone service takes its configuration from the container environment. The desktop
		// client, the CLI and the admin tools deliberately do not -- they run on machines whose
		// environment VCell does not control -- so this is installed per service rather than being
		// the default in PropertyLoader. vcell-rest installs CDIVCellConfigProvider for the same reason.
		PropertyLoader.setConfigProvider(new EnvironmentConfigProvider());
		PropertyLoader.loadProperties(REQUIRED_SERVICE_PROPERTIES);

		Injector injector = Guice.createInjector(new VCellServerModule());

		DatabaseServer databaseServer = injector.getInstance(DatabaseServer.class);
        databaseServer.init();

		// The RPC consumer's threads used to keep the JVM alive; the cleanup thread is a daemon, and a site that does
		// not clean still runs the service. It runs until the container is stopped.
		new CountDownLatch(1).await();
    } catch (Throwable e) {
	    lg.error("DatabaseService failed", e);
		System.exit(1);
    }
}


private static final String REQUIRED_SERVICE_PROPERTIES[] = {
		PropertyLoader.vcellServerIDProperty,
		PropertyLoader.vcellSoftwareVersion,
		PropertyLoader.installationRoot,
		PropertyLoader.dbConnectURL,
		PropertyLoader.dbDriverName,
		PropertyLoader.userTimezone,
		PropertyLoader.dbUserid,
		PropertyLoader.dbPasswordFile,
		PropertyLoader.mongodbHostInternal,
		PropertyLoader.mongodbPortInternal,
		PropertyLoader.mongodbDatabase,
	};


}

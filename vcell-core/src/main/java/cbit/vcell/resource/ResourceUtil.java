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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.FileUtils;
import org.vcell.util.OperatingSystemInfo;
import org.vcell.util.UserCancelException;
import org.vcell.util.document.VCellSoftwareVersion;
import org.vcell.util.logging.NoLogging;

import cbit.vcell.simdata.SimDataConstants;

import java.io.*;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.prefs.BackingStoreException;

public class ResourceUtil {
	private static final Logger logger = LogManager.getLogger(ResourceUtil.class);

	public static final String LOCAL_SOLVER_LIB_LINK_SUFFIX = "_link";
	private static final String LOCALSOLVERS_DIR = "localsolvers";

	public enum JavaVersion  {
		SEVENTEEN("17");
		final String versionIdentifier;

		private JavaVersion(String versionIdentifier) {
			this.versionIdentifier = versionIdentifier;
		}

		};

	// temporary : until a more permanent, robust solution is thought out for running vcell locally.
	private static String lastUserLocalDir = null;


	//public final static String EXE_SUFFIX = bMacPpc ? "_ppc" : (b64bit ? "_x64" : "") + (bWindows ? ".exe" : "");
	//public final static String NATIVELIB_SUFFIX = b64bit ? "_x64" : (bMacPpc ? "_ppc" : "");

	private static File userHome = null;
	private static File vcellHome = null;
	private static File localSimDir = null;
	private static File localVisDataDir = null;
	private static File localRootDir = null;
	private static File localBatchDir = null;
	private static File logDir = null;
	private static File optimizationRootDir = null;

	/**
	 * normally set once; protected to allow test fixtures to access
	 */
	protected static File solversDirectory = null;
	/**
	 * directory to cache licensed files download from vcell.org
	 */
	private static File downloadDirectory = null;

	/**
	 * uniquely identify version and variant (OperatingSystemInfo)
	 */
	private static String ourManifest = null;

    /**
     * ensure class loaded so static initialization executes
     */
     public static void init( ) { }

    /**
	 * class which can help find executable via some means
	 */
	public interface ExecutableFinder {
		File find(String executableName) throws UserCancelException;
	}

	public static String getExecutableName(String baseName, boolean useBitSuffix, OperatingSystemInfo osi){
		if (useBitSuffix) {
			return baseName + osi.getExeBitSuffix();
		}else {
			return baseName + osi.getExeSuffix();
		}
	}
	
	public static File getPerlExe() throws IOException {
		try {
			File perlExe = null;
			
			perlExe = ResourceUtil.getExecutable("perl", false);
			if (perlExe == null || !perlExe.exists()){
				throw new RuntimeException("failed to find installed perl - please install perl (see https://www.perl.org/)");
			}
			return perlExe;
		} catch (InterruptedException | FileNotFoundException e) {
			throw new IOException("failed to find perl executable: "+e.getMessage()+"\n\n please install perl (see https://www.perl.org/)", e);
		}
	}
	/**
	 * Looks for an executable in VCell's configuration and then on the system path only. Unlike
	 * {@link #getExecutable} it never searches the Program Files trees, which can take tens of seconds
	 * on Windows, so it is cheap enough for the Swing event thread.
	 * @param executableName file name, including any extension (see {@link #getExecutableName})
	 * @return the executable, or null if it is in neither place
	 * @throws FileNotFoundException if the system path has an entry that is not a directory
	 */
	public static File findConfiguredOrOnPath(String executableName) throws FileNotFoundException {
		File executable = VCellConfiguration.getFileProperty(executableName);
		if (executable!=null){
			return executable;
		}
		Collection<File> exes = FileUtils.findFileByName(executableName, getSystemPath());
		if (exes != null && !exes.isEmpty()) {
			return VCellConfiguration.setFileProperty(executableName, exes.iterator().next());
		}
		return null;
	}

	/**
	 * get executable based on name; will try stored values, common program names and optional finder.
	 * On Windows this may search all of Program Files: do not call it on the Swing event thread.
	 * @param name
	 * @param useBitSuffix whether to use VCell rules for naming executable
	 * @return executable file if it can be found
	 * @throws FileNotFoundException if it can't
	 * @throws BackingStoreException
	 * @throws InterruptedException
	 */
	public static File getExecutable(String name, boolean useBitSuffix/*, ExecutableFinder efinder*/) throws FileNotFoundException, InterruptedException
	{
		String executableName = null;
//		try{
		OperatingSystemInfo osi = OperatingSystemInfo.getInstance( );
		executableName = getExecutableName(name, useBitSuffix, osi);
		//
		// check the configuration and the system path first
		//
		File executable = findConfiguredOrOnPath(executableName);
		if (executable!=null){
			return executable;
		}
		//
		// not in path, look in common places
		//
		if (osi.isWindows()){
			//use set to eliminate duplicates
			Set<String> searchDirs = new HashSet<String>( );
			String envs[] = {"ProgramFiles", "ProgramFiles(x86)", "ProgramW6432"};
			for (String e : envs) {
				String d = System.getenv(e);
				if (d != null) {
					searchDirs.add(d);
				}
			}
			for (String pf :searchDirs) {
				File programFiles = new File(pf);
				if (programFiles.isDirectory()){
					Collection<File> exes = FileUtils.findFileByName(executableName,FileUtils.getAllDirectoriesCollection(programFiles));
					if (!exes.isEmpty()) {
						return VCellConfiguration.setFileProperty(executableName, exes.iterator().next());
					}
				}
			}
		}
		throw new FileNotFoundException("cannot find " + name + " executable file " + executableName);
	}

	/**
	 * @return system path directories
	 * @throws RuntimeException if PATH environmental not set
	 */
	public static Collection<File>  getSystemPath( ) {
		final String PATH = System.getenv("PATH");
		if (PATH==null || PATH.length() == 0){
			throw new RuntimeException("PATH environment variable not set");
		}
		return FileUtils.toFiles(FileUtils.splitPathString(PATH), true);
	}

	/**
	 * add system specific environment settings
	 * @param env
	 */
	public static void setEnvForOperatingSystem(Map<String,String> env) {
		OperatingSystemInfo osi = OperatingSystemInfo.getInstance( );
		switch (osi.getOsType()) {
		case LINUX:
			final String LIBPATH="LD_LIBRARY_PATH";
			String existing = env.get(LIBPATH);
			if (existing == null) {
				env.put(LIBPATH,getLocalSolversDirectory().getAbsolutePath());
			}
			break;

		case WINDOWS:
			break;
		case MAC:
			break;
		}
	}

	/**
	 * The library directory for a solver run: the executable's own directory when it lies inside the
	 * local solvers directory (its solver repo's subdirectory, holding the libraries that repo bundles),
	 * otherwise the local solvers directory itself (e.g. a solver launched through docker).
	 */
	public static File getSolverLibraryDirectory(String executablePath) throws IOException {
		return getSolverLibraryDirectory(executablePath, getLocalSolversDirectory());
	}

	/** As {@link #getSolverLibraryDirectory(String)}, for a given local solvers directory. */
	static File getSolverLibraryDirectory(String executablePath, File localSolversDirectory) throws IOException {
		localSolversDirectory = localSolversDirectory.getCanonicalFile();
		File executableDirectory = new File(executablePath).getCanonicalFile().getParentFile();
		for (File dir = executableDirectory; dir != null; dir = dir.getParentFile()) {
			if (dir.equals(localSolversDirectory)) {
				return executableDirectory;
			}
		}
		return localSolversDirectory;
	}

	/**
	 * Each solver repo unpacks into its own subdirectory of the local solvers directory
	 * ({@code localsolvers/<os>/<repo>/}), next to the libraries it bundles, so solvers never share
	 * or overwrite each other's libraries. Look for the executable in those subdirectories; if
	 * none has it, return the flat path (an older flat install, or a server building a command
	 * whose path SlurmProxy strips to the bare name anyway).
	 * @throws IOException if more than one subdirectory has the executable
	 */
	public static File findSolverExecutable(String basename) throws IOException {
		return findSolverExecutable(basename, getLocalSolversDirectory());
	}

	/** As {@link #findSolverExecutable(String)}, in a given local solvers directory. */
	static File findSolverExecutable(String basename, File localSolversDirectory) throws IOException {
		OperatingSystemInfo osi = OperatingSystemInfo.getInstance( );
		String name = basename + osi.getExeBitSuffix();
		File[] subdirectories = localSolversDirectory.listFiles(File::isDirectory);
		File found = null;
		if (subdirectories != null) {
			for (File subdirectory : subdirectories) {
				File candidate = new File(subdirectory, name);
				if (candidate.isFile()) {
					if (found != null) {
						throw new IOException("solver executable " + name + " found in both " + found.getParent() + " and " + subdirectory);
					}
					found = candidate;
				}
			}
		}
		return (found != null) ? found : new File(localSolversDirectory, name);
	}
	/**
	 * determine java version from system property
	 * @return current version, or default to first enum value
	 */
	public static JavaVersion getJavaVersion() {
		final String vers = System.getProperty("java.version");
		for (JavaVersion jv: JavaVersion.values()) {
			if (vers.contains(jv.versionIdentifier) ) {
				return jv;
			}
		}
		String errorStr = "";
		JavaVersion dflt = JavaVersion.values( )[0];
		errorStr += "Whoa... VCell only runs on JVM versions: ";
		for (JavaVersion jv: JavaVersion.values()) {
			errorStr += jv.versionIdentifier + " ";
		}

		errorStr += "and can't determine that its running on one of these. We found version: " + vers + " in the system. "; 
		errorStr += "Assuming " + dflt.versionIdentifier + " as a default for safety\n";
		logger.error(errorStr);
		return dflt;
	}

	// getter and setter for lastUserLocalDir - temporary : until a more permanent, robust solution is thought out for running vcell locally.
	public static String getLastUserLocalDir() {
		return lastUserLocalDir;
	}

	public static void setLastUserLocalDir(String lastUserLocalDir) {
		ResourceUtil.lastUserLocalDir = lastUserLocalDir;
	}

	@NoLogging
	public static File getUserHomeDir()
	{
		if(userHome == null)
		{
			userHome = new File(System.getProperty("user.home"));
			if (!userHome.exists()) {
				userHome = new File(".");
			}
		}

		return userHome;
	}

	public static File getLocalRootDir()
	{
		if(localRootDir == null)
		{
			localRootDir = new File(getVcellHome(), "simdata");
			if (!localRootDir.exists()) {
				localRootDir.mkdirs();
			}
		}
		return localRootDir;
	}
	
	private static void deleteRecursively(File f) throws IOException {
		if (f.isDirectory()) {
			for (File c : f.listFiles()) {
				deleteRecursively(c);
			}
		}
		String fName = f.getName();
		if(batchResultsDirName.contentEquals(fName)) {
			return;			// don't delete the batch results directory
		}
		if (!f.delete()) {
			throw new FileNotFoundException("Failed to delete file: " + f);
		}
	}
	public static final String batchResultsDirName = "batchResults";
	public static File getLocalBatchDir()
	{
		File adir = new File(getVcellHome(), batchResultsDirName);
		if(adir.exists()) {
			try {
				deleteRecursively(adir);	// delete the output directory and all its content recursively
			} catch (IOException e) {
				throw new RuntimeException("Failed to empty the output batch directory '" + batchResultsDirName + "'");
			}
		}
		boolean ret = false;
		if(!adir.exists()) {
			ret = adir.mkdirs();
		}
		localBatchDir = adir;
		if(localBatchDir == null || !localBatchDir.isDirectory() || (localBatchDir.list().length != 0) || !localBatchDir.toString().endsWith(batchResultsDirName)) {
			throw new RuntimeException("Error initializing the output batch directory '" + batchResultsDirName + "'");
		}
		return localBatchDir;
	}
	
	public static File getLocalVisDataDir(){
		if(localVisDataDir == null)
		{
			localVisDataDir = new File(getVcellHome(), "visdata");
			if (!localVisDataDir.exists()) {
				localVisDataDir.mkdirs();
			}
		}
		return localVisDataDir;
	}

	@NoLogging
	public static File getLogDir()
	{
		if(logDir == null)
		{
			logDir = new File(getVcellHome(), "logs");
			if (!logDir.exists()) {
				logDir.mkdirs();
			}
		}

		return logDir;
	}

	public static File getLocalSimDir(String userSubDirName)
	{
		if(localSimDir == null)
		{
			localSimDir = new File(getLocalRootDir(), userSubDirName);
			if (localSimDir.exists()) {
				for (File file : localSimDir.listFiles()) {
					if(file.isDirectory() && file.getName().endsWith(LOCAL_SOLVER_LIB_LINK_SUFFIX)) {
						File[] links = file.listFiles();
						for (int i = 0; i < links.length; i++) {
							links[i].delete();
						}
					}
					if(file.isDirectory() && file.getName().endsWith(SimDataConstants.FENICS_BUNDLE_EXTENSION)) {
						// a FEniCSx results bundle is a directory tree (VTU meshes + zarr chunks)
						try {
							FileUtils.deleteDirectoryContents(file, true, null);
						} catch (IOException e) {
							logger.warn("could not delete FEniCSx results bundle " + file + ": " + e.getMessage());
						}
					}
					file.delete();
				}
			} else {
				localSimDir.mkdirs();
			}
		}

		return localSimDir;
	}

	public static void writeResourceToFile(String resname, File file) throws IOException{
		java.net.URL url = ResourceUtil.class.getResource(resname);
		if (url == null) {
			throw new RuntimeException("ResourceUtil::writeFileFromResource() : Can't get resource for " + resname);
		}
		try (BufferedInputStream bis = new BufferedInputStream(url.openConnection().getInputStream());
			BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(file));) {
			byte byteArray[] = new byte[10000];
			while (true) {
				int numRead = bis.read(byteArray, 0, byteArray.length);
				if (numRead == -1) {
					break;
				}

				bos.write(byteArray, 0, numRead);
			}
		}
	}

	/**
	 * convert embedded resource (e.g. file) to String
	 * @param resname
	 * @return String or error
	 * @throws IOException
	 */
	public static String resourceToString(String resname) {
		java.net.URL url = ResourceUtil.class.getResource(resname);
		if (url == null) {
			throw new RuntimeException("ResourceUtil::resourceToString() : Can't get resource for " + resname);
		}
		try (BufferedInputStream bis = new BufferedInputStream(url.openConnection().getInputStream()) ) {
		if (bis != null) {
			try (Reader r = new InputStreamReader(bis,"UTF-8")) {
				StringBuilder sb = new StringBuilder();
				final int BSIZE = 1024;
				char buffer[] = new char[BSIZE];
				int bytes = r.read(buffer,0,buffer.length);
				while (bytes > 0) {
					sb.append(buffer,0,bytes);
					bytes = r.read(buffer,0,buffer.length);
				}
				return sb.toString();
			} catch (IOException e) {
				logger.warn("Can't extract " + resname, e);
			}
		}
		} catch (IOException e1) {
			logger.warn("Can't get " + resname, e1);
		}
		return "not found";
	}

	public static final String VCELL_HOME_DIR_NAME = ".vcell";
	public static final String VCELL_PROXY_VMOPTIONS = "proxy.vmoptions";
	@NoLogging
	public static File getVcellHome()
	{
		if(vcellHome == null)
		{
			vcellHome = new File(getUserHomeDir(), VCELL_HOME_DIR_NAME);
			if (!vcellHome.exists()) {
				vcellHome.mkdirs();
			}
		}
		return vcellHome;
	}

	/**
	 * directory to cache licensed files download from vcell.org
	 */
	public static File getDownloadDirectory()
	{
		if(downloadDirectory == null)
		{
			downloadDirectory = new File(getVcellHome(), "download");
			if (!downloadDirectory.exists()) {
				downloadDirectory.mkdirs();
			}
		}
		return downloadDirectory;
	}

	/**
	 * create Solvers Directory, if necessary
	 * check last version of software which used directory, delete contents of directory if different
	 * @return directory of locally run solvers
	 */
	public static File getLocalSolversDirectory()
	{
		OperatingSystemInfo osi = OperatingSystemInfo.getInstance( );
		final File localSolversRootDir = new File(getVCellInstall(),LOCALSOLVERS_DIR);
		final File localSolversOSDir = new File(localSolversRootDir,osi.getNativeLibDirectory());
		return localSolversOSDir;
	}

	private static File getBNGRoot(){
		return new File(getVCellInstall(),"bionetgen");
	}
	
	public static String getBNG2_perl_file(){
		File bng2_file = new File(getBNGRoot(),"BNG2.pl");
		String bng2_path = bng2_file.getAbsolutePath();
//		if (bng2_path.contains(":")){
//			bng2_path = "/" + bng2_path.replace(":","").replace('\\','/');
//		}
		return bng2_path;
	}

	public static String getBNG2StandaloneWin(boolean b64bit){
		if(b64bit){
			return new File(getBNGRoot(),"win64Standalone/BNG2.exe").getAbsolutePath();
		}
		return new File(getBNGRoot(),"win32Standalone/BNG2_32bit.exe").getAbsolutePath();
	}
	
	public static File getVCellInstall()
	{
		return PropertyLoader.getRequiredDirectory(PropertyLoader.installationRoot);
	}
	
	public static String getVCellJava() {
		final String defaultJavaCmd = "java";
		String javaCmd = defaultJavaCmd;
		OperatingSystemInfo osi = OperatingSystemInfo.getInstance();
		if(osi.isMac()) {
			File searchThis = getVCellInstall();
			while(!(searchThis.getName().startsWith("VCell") && searchThis.getName().endsWith(".app"))) {
				searchThis = searchThis.getParentFile();
				if(searchThis == null) {
					break;
				}
			}
			if(searchThis != null) {
				File vcellJava = new File(searchThis,"Contents/PlugIns/jre.bundle/Contents/Home/jre/bin/java"+osi.getExeSuffix());
				if(vcellJava.exists()) {
					javaCmd = vcellJava.getAbsolutePath();
				}
			}
			// /Applications/VCell_Rel.app/Contents/PlugIns/jre.bundle/Contents/Home/jre/bin/java
		}else if(osi.isWindows() || osi.isLinux()) {
			File vcellJava = new File(ResourceUtil.getVCellInstall(),"jre/bin/java"+osi.getExeSuffix());
			if(vcellJava.exists()) {
				javaCmd = vcellJava.getAbsolutePath();
			}
		}
		if(javaCmd.equals(defaultJavaCmd)) {
			Exception e = new Exception("Failed to find java executable in installation dir '"+ResourceUtil.getVCellInstall()+"'");
			logger.error(e.getMessage(), e);
		}
		return javaCmd;
	}

	public static String getSiteName() {
		return VCellSoftwareVersion.fromSystemProperty().getSite().name().toLowerCase();
	}

	/**
	 * convert arbitrary path string to unix style
	 * @param filePath not null
	 * @return unix / linux style path
	 */
	public static String forceUnixPath(String filePath){
		return filePath.replace("C:","").replace("D:","").replace("\\","/");
	}
}
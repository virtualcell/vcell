package cbit.vcell.resource;

import java.io.File;
import java.io.IOException;
import java.util.Iterator;

import org.apache.commons.configuration2.Configuration;
import org.apache.commons.configuration2.PropertiesConfiguration;
import org.apache.commons.configuration2.builder.FileBasedConfigurationBuilder;
import org.apache.commons.configuration2.builder.fluent.FileBasedBuilderParameters;
import org.apache.commons.configuration2.builder.fluent.Parameters;
import org.apache.commons.configuration2.sync.ReadWriteSynchronizer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.ConfigurationException;

public class VCellConfiguration {
	private final static Logger lg = LogManager.getLogger(VCellConfiguration.class);

	private static FileBasedConfigurationBuilder<PropertiesConfiguration> configurationBuilder = null;
	private static PropertiesConfiguration propertiesConfiguration = null;

	private static synchronized Configuration getConfiguration() throws ConfigurationException {
		if (propertiesConfiguration==null){
			propertiesConfiguration = createConfiguration(new File(ResourceUtil.getVcellHome(),"vcellconfig.properties"));
		}
		return propertiesConfiguration;
	}

	/**
	 * The configuration kept in {@code propertiesFile}, saved on every change. If that file can't be created or read
	 * (a server running as a user with no writable home directory), an in-memory configuration instead: the
	 * properties it records, such as where an executable was found, then last as long as the process. Never null.
	 */
	static PropertiesConfiguration createConfiguration(File propertiesFile) {
		if (!propertiesFile.exists()){
			try {
				File dir = propertiesFile.getParentFile();
				if (dir != null) dir.mkdirs();
				propertiesFile.createNewFile();
			} catch (IOException e) {
				lg.debug("cannot create {}: {}", propertiesFile, e.getMessage());
			}
		}
		if (propertiesFile.canRead() && propertiesFile.canWrite()){
			Parameters params = new Parameters();
			// by URL, so Commons Configuration finds the file at once: given a File, it first tries its folder's bare path
			// as a URL, which throws (and catches) a MalformedURLException that debuggers stop on at every start
			FileBasedBuilderParameters thing;
			try {
				thing = params.fileBased().setURL(propertiesFile.toURI().toURL());
			} catch (java.net.MalformedURLException e) {
				thing = params.fileBased().setFile(propertiesFile); // a file's own URI is always a URL; kept as before if not
			}
			FileBasedConfigurationBuilder<PropertiesConfiguration> builder =
					new FileBasedConfigurationBuilder<PropertiesConfiguration>(PropertiesConfiguration.class).configure(thing);
			builder.setAutoSave(true);
			try {
				PropertiesConfiguration configuration = builder.getConfiguration();
				configuration.setSynchronizer(new ReadWriteSynchronizer());
				configurationBuilder = builder;
				return configuration;
			}catch (org.apache.commons.configuration2.ex.ConfigurationException e){
				lg.warn("cannot load {} ({}); keeping VCell's configuration in memory", propertiesFile, e.getMessage());
			}
		} else {
			lg.warn("cannot write {}; keeping VCell's configuration in memory", propertiesFile);
		}
		PropertiesConfiguration inMemory = new PropertiesConfiguration();
		inMemory.setSynchronizer(new ReadWriteSynchronizer());
		return inMemory;
	}
	
	public static void showProperties(){
		Iterator<String> keys = getConfiguration().getKeys();
		while (keys.hasNext()) {
			String key = keys.next();
			System.out.println(key + " = " + getConfiguration().getProperty(key));
		}
	}

	public static File getFileProperty(String filePropertyKey) {
		String filename = getConfiguration().getString(filePropertyKey);
		if (filename == null){
			return null;
		}else{
			return new File(filename.replaceAll("\"", ""));
		}
	}

	public static File setFileProperty(String filePropertyKey, File file) {
		getConfiguration().setProperty(filePropertyKey, "\""+file.getAbsolutePath()+"\"");
		return getFileProperty(filePropertyKey);
	}
	public static File resetFileProperty(String filePropertyKey) {
		getConfiguration().setProperty(filePropertyKey, null);	// property will go away
		return getFileProperty(filePropertyKey);
	}

	public static String getValue(String stringPropertyKey, String stringPropertyDefault) {
		String value = getConfiguration().getString(stringPropertyKey);
		if (value!=null){
			return value;
		}else{
			return stringPropertyDefault;
		}
	}

	public static void putValue(String stringPropertyKey, String value) {
		getConfiguration().setProperty(stringPropertyKey, value);
	}	
	

}

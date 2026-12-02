package org.vcell.api.messaging;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.Preference;

import cbit.vcell.resource.ResourceUtil;

/**
 * The preferences of a session that is not signed in (a guest), kept on this computer and never sent to a server
 * (anonymous-access design #2387, AA-10: "local, in the VCell home directory; not merged into the account on
 * sign-in"). A properties file in the VCell home directory ({@value #FILE_NAME}); none yet means the defaults (no
 * saved preferences). A file that cannot be read is logged and read as the defaults; a failed write is reported.
 */
public final class LocalPreferencesStore {

    private static final Logger lg = LogManager.getLogger(LocalPreferencesStore.class);

    /** The file's name in the VCell home directory. */
    public static final String FILE_NAME = "local-preferences.properties";

    private final Supplier<File> file;

    /** A store in this file (tests). */
    public LocalPreferencesStore(File file) {
        this.file = () -> file;
    }

    private LocalPreferencesStore(Supplier<File> file) {
        this.file = file;
    }

    /** The desktop's store, in the VCell home directory (looked up at the first read or write). */
    public static LocalPreferencesStore inVCellHome() {
        return new LocalPreferencesStore(() -> new File(ResourceUtil.getVcellHome(), FILE_NAME));
    }

    /** The saved preferences; none (the defaults) if nothing was saved here, or the file cannot be read. */
    public synchronized Preference[] read() {
        File f = file.get();
        if (!f.isFile()) {
            return new Preference[0];
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(f.toPath())) {
            properties.load(in);
        } catch (IOException | IllegalArgumentException e) {
            lg.warn("local preferences: " + f + " could not be read; using the defaults", e);
            return new Preference[0];
        }
        List<Preference> preferences = new ArrayList<>();
        for (String key : new TreeSet<>(properties.stringPropertyNames())) {
            try {
                preferences.add(new Preference(key, properties.getProperty(key)));
            } catch (IllegalArgumentException e) {
                // an entry no preference can hold (too long, say): left out, its default stays
                lg.warn("local preferences: ignoring an entry of " + f + " (" + e.getMessage() + ")");
            }
        }
        return preferences.toArray(new Preference[0]);
    }

    /** Replaces the saved preferences with these (written to a temporary file first, then moved into place). */
    public synchronized void write(Preference[] preferences) throws IOException {
        File f = file.get();
        Properties properties = new Properties();
        for (Preference preference : preferences == null ? new Preference[0] : preferences) {
            if (preference != null && preference.getKey() != null && preference.getValue() != null) {
                properties.setProperty(preference.getKey(), preference.getValue());
            }
        }
        File dir = f.getAbsoluteFile().getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        File tmp = new File(dir, f.getName() + ".tmp");
        try (OutputStream out = Files.newOutputStream(tmp.toPath())) {
            properties.store(out, "VCell preferences of sessions that are not signed in; never sent to a server");
        }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}

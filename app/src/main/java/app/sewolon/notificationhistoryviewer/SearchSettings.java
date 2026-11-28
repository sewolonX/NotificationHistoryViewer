package app.sewolon.notificationhistoryviewer;

import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;

/** Search preferences stored with the app's files on shared internal storage. */
public final class SearchSettings {
    public static final class Values {
        public final String query;
        public final int scopes;
        public final boolean regex, separators;
        public Values(String query, int scopes, boolean regex, boolean separators) {
            this.query = query;
            this.scopes = scopes;
            this.regex = regex;
            this.separators = separators;
        }
    }

    public static Values load(File file) {
        if (!file.isFile()) return null;
        try (var input = new AtomicFile(file).openRead()) {
            Properties properties = new Properties();
            properties.load(input);
            return new Values(properties.getProperty("query", ""),
                    Integer.parseInt(properties.getProperty("scopes", "1023")),
                    Boolean.parseBoolean(properties.getProperty("regex", "false")),
                    Boolean.parseBoolean(properties.getProperty("separators", "false")));
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    public static boolean save(File file, Values values) {
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream stream = null;
        try {
            Properties properties = new Properties();
            properties.setProperty("query", values.query);
            properties.setProperty("scopes", Integer.toString(values.scopes));
            properties.setProperty("regex", Boolean.toString(values.regex));
            properties.setProperty("separators", Boolean.toString(values.separators));
            stream = atomic.startWrite();
            properties.store(stream, null);
            atomic.finishWrite(stream);
            return true;
        } catch (IOException | RuntimeException ignored) {
            if (stream != null) atomic.failWrite(stream);
            return false;
        }
    }
}

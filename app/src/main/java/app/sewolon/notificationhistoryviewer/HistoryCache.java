package app.sewolon.notificationhistoryviewer;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Rebuildable parsed-history cache in the app-specific external cache directory. */
public final class HistoryCache {
    private static final int INDEX_MAGIC = 0x4e485632;
    private static final int MAX_FILES = 20_000;
    private static final int MAX_ENTRIES = 100_000;
    private static final int MAX_STRING = 4 * 1024 * 1024;
    private static final int MAX_ICON = 8 * 1024 * 1024;
    private final File directory;
    public static final class CachedFile {
        public final long size, modified;
        public final List<HistoryReader.Entry> entries;
        public CachedFile(long size, long modified, List<HistoryReader.Entry> entries) {
            this.size = size; this.modified = modified; this.entries = entries;
        }
    }

    public HistoryCache(File cacheDirectory) {
        directory = new File(cacheDirectory, "parsed_history");
    }

    public Map<String, CachedFile> loadAll() {
        File file = new File(directory, "history.bin");
        if (!file.isFile() || file.length() > 128L * 1024 * 1024) return null;
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(new AtomicFile(file).openRead(), 65536))) {
            if (input.readInt() != INDEX_MAGIC) return null;
            int count = input.readInt();
            if (count < 0 || count > MAX_FILES) return null;
            Map<String, CachedFile> result = new HashMap<>(count);
            for (int i = 0; i < count; i++) {
                String name = readString(input);
                if (!name.matches("[0-9]{10,20}") || result.containsKey(name)) return null;
                long size = input.readLong(), modified = input.readLong();
                result.put(name, new CachedFile(size, modified, readEntries(input)));
            }
            return input.read() == -1 ? result : null;
        } catch (IOException | RuntimeException ignored) { return null; }
    }

    public boolean saveAll(Map<String, CachedFile> files) {
        if (files.size() > MAX_FILES || (!directory.isDirectory() && !directory.mkdirs())) return false;
        AtomicFile cache = new AtomicFile(new File(directory, "history.bin"));
        FileOutputStream stream = null;
        try {
            stream = cache.startWrite();
            DataOutputStream output = new DataOutputStream(new BufferedOutputStream(stream, 65536));
            output.writeInt(INDEX_MAGIC);
            output.writeInt(files.size());
            for (Map.Entry<String, CachedFile> file : files.entrySet()) {
                if (!file.getKey().matches("[0-9]{10,20}")) throw new IOException("Invalid cache name");
                writeString(output, file.getKey());
                output.writeLong(file.getValue().size);
                output.writeLong(file.getValue().modified);
                writeEntries(output, file.getValue().entries);
            }
            output.flush();
            cache.finishWrite(stream);
            return true;
        } catch (IOException | RuntimeException ignored) {
            if (stream != null) cache.failWrite(stream);
            return false;
        }
    }

    private static List<HistoryReader.Entry> readEntries(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > MAX_ENTRIES) throw new IOException("Invalid entry count");
        List<HistoryReader.Entry> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            HistoryReader.Entry entry = new HistoryReader.Entry();
            entry.time = input.readLong();
            entry.userId = input.readLong();
            entry.iconType = input.readInt();
            entry.iconResourceId = input.readInt();
            entry.pkg = readString(input);
            entry.title = readString(input);
            entry.text = readString(input);
            entry.channelName = readString(input);
            entry.channelId = readString(input);
            entry.conversationId = readString(input);
            entry.iconPackage = readString(input);
            entry.iconUri = readString(input);
            int iconLength = input.readInt();
            if (iconLength < -1 || iconLength > MAX_ICON) throw new IOException("Invalid icon length");
            if (iconLength >= 0) {
                entry.iconData = new byte[iconLength];
                input.readFully(entry.iconData);
            }
            result.add(entry);
        }
        return result;
    }

    private static void writeEntries(DataOutputStream output, List<HistoryReader.Entry> entries) throws IOException {
        if (entries.size() > MAX_ENTRIES) throw new IOException("Too many entries");
        output.writeInt(entries.size());
        for (HistoryReader.Entry entry : entries) {
            output.writeLong(entry.time);
            output.writeLong(entry.userId);
            output.writeInt(entry.iconType);
            output.writeInt(entry.iconResourceId);
            writeString(output, entry.pkg);
            writeString(output, entry.title);
            writeString(output, entry.text);
            writeString(output, entry.channelName);
            writeString(output, entry.channelId);
            writeString(output, entry.conversationId);
            writeString(output, entry.iconPackage);
            writeString(output, entry.iconUri);
            output.writeInt(entry.iconData == null ? -1 : entry.iconData.length);
            if (entry.iconData != null) output.write(entry.iconData);
        }
    }

    private static String readString(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > MAX_STRING) throw new IOException("Invalid string length");
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void writeString(DataOutputStream output, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_STRING) throw new IOException("String too large for cache");
        output.writeInt(bytes.length);
        output.write(bytes);
    }
}

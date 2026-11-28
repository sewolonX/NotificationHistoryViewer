package app.sewolon.notificationhistoryviewer;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class HistoryReader {
    private static final Map<Thread, Process> runningProcesses = new ConcurrentHashMap<>();
    private static void track(Process process) throws InterruptedException {
        runningProcesses.put(Thread.currentThread(), process);
        if (Thread.currentThread().isInterrupted()) {
            process.destroyForcibly();
            runningProcesses.remove(Thread.currentThread(), process);
            throw new InterruptedException();
        }
    }
    private static void untrack(Process process) { runningProcesses.remove(Thread.currentThread(), process); }
    public static void cancel(Thread thread) {
        thread.interrupt();
        Process process = runningProcesses.get(thread);
        if (process != null) process.destroyForcibly();
    }
    public static final String DIR = "/data/system_ce/0/notification_history/history/";
    private static final class HistoryBuffer extends ByteArrayOutputStream {
        byte[] data() { return buf; }
    }
    public static byte[] rootRead(String command) throws Exception {
        Process p = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        track(p);
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
        try (InputStream in = p.getInputStream()) {
            while ((n = in.read(buf)) != -1) { if (out.size() + n > 8 * 1024 * 1024) { p.destroyForcibly(); throw new IOException("单个文件超过 8 MB，已跳过"); } out.write(buf, 0, n); }
            if (p.waitFor() != 0) throw new IOException(new String(out.toByteArray(), "UTF-8"));
            return out.toByteArray();
        } finally {
            untrack(p);
            if (p.isAlive()) p.destroyForcibly();
        }
    }
    public static List<Entry> readSystemHistory(String apkPath) throws Exception {
        if (!apkPath.matches("/data/app/[-A-Za-z0-9_./=~]+\\.apk"))
            throw new IOException("Invalid APK path");
        Process process = new ProcessBuilder("su", "-c", "CLASSPATH=" + apkPath
                + " app_process /system/bin app.sewolon.notificationhistoryviewer.SystemHistoryDump").start();
        track(process);
        HistoryBuffer output = new HistoryBuffer();
        try {
            byte[] buffer = new byte[8192];
            int count;
            try (InputStream input = process.getInputStream()) {
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > 64 * 1024 * 1024) {
                        process.destroyForcibly();
                        throw new IOException("System history exceeds 64 MB");
                    }
                    output.write(buffer, 0, count);
                }
            }
            int exit = process.waitFor();
            if (exit != 0) throw new IOException("System history query failed: "
                    + new String(process.getErrorStream().readAllBytes(), "UTF-8"));
            List<Entry> entries = parse(output.data(), output.size());
            for (Entry entry : entries) entry.source = "@system-memory";
            return entries;
        } finally {
            untrack(process);
            if (process.isAlive()) process.destroyForcibly();
        }
    }
    public static boolean backupIfMissing(String name, File directory) throws Exception {
        if (!name.matches("[0-9]{10,20}")) throw new IllegalArgumentException("Invalid history filename");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create backup directory");
        File target = new File(directory, name);
        if (target.exists()) return false;
        File temporary = File.createTempFile(name + "-", ".tmp", directory);
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", "cat " + DIR + name).start();
            track(process);
            try (InputStream input = process.getInputStream(); FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                output.getFD().sync();
            }
            if (process.waitFor() != 0) throw new IOException("Root copy failed for " + name);
            if (target.exists()) return false;
            if (!temporary.renameTo(target)) throw new IOException("Cannot save backup " + name);
            return true;
        } finally {
            if (process != null) untrack(process);
            if (process != null && process.isAlive()) process.destroyForcibly();
            if (temporary.exists()) temporary.delete();
        }
    }
    public static void backupMissingBatch(List<String> names, File directory) throws Exception {
        if (names.isEmpty()) return;
        for (String name : names) if (!name.matches("[0-9]{10,20}")) throw new IllegalArgumentException("Invalid history filename");
        StringBuilder command = new StringBuilder("for n in");
        for (String name : names) command.append(' ').append(name);
        command.append("; do f=").append(shellQuote(DIR)).append("$n; ")
                .append("[ -f \"$f\" ] || continue; s=$(wc -c < \"$f\") || continue; ")
                .append("printf '%s %s\\n' \"$n\" \"$s\"; cat \"$f\" || exit 1; done");
        Process process = new ProcessBuilder("su", "-c", command.toString()).start();
        track(process);
        try (InputStream input = new BufferedInputStream(process.getInputStream())) {
            Set<String> expected = new HashSet<>(names);
            String header;
            while ((header = readHeader(input)) != null) {
                String[] parts = header.split(" ", 2);
                if (parts.length != 2 || !expected.remove(parts[0])) throw new IOException("Invalid backup stream header");
                long remaining = Long.parseLong(parts[1]);
                if (remaining < 0) throw new IOException("Invalid backup size");
                File target = new File(directory, parts[0]);
                File temporary = File.createTempFile(parts[0] + "-", ".tmp", directory);
                try {
                    try (FileOutputStream output = new FileOutputStream(temporary)) {
                        byte[] buffer = new byte[8192];
                        while (remaining > 0) {
                            int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                            if (count < 0) throw new EOFException("Truncated backup stream");
                            output.write(buffer, 0, count);
                            remaining -= count;
                        }
                        output.getFD().sync();
                    }
                    if (!target.exists() && !temporary.renameTo(target)) throw new IOException("Cannot save backup " + parts[0]);
                } finally {
                    temporary.delete();
                }
            }
            if (process.waitFor() != 0) throw new IOException("Batch root copy failed");
        } finally {
            untrack(process);
            if (process.isAlive()) process.destroyForcibly();
        }
    }
    private static String shellQuote(String value) { return "'" + value.replace("'", "'\\''") + "'"; }
    private static String readHeader(InputStream input) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = input.read()) != -1) {
            if (b == '\n') return line.toString("UTF-8");
            if (line.size() >= 64) throw new IOException("Backup stream header too long");
            line.write(b);
        }
        if (line.size() != 0) throw new EOFException("Truncated backup header");
        return null;
    }
    public static class Entry {
        public long time, userId = -1;
        public int iconType = -1, iconResourceId = 0;
        public String pkg="", title="", text="", channelName="", channelId="", conversationId="", iconPackage="", iconUri="", source="";
        public byte[] iconData;
        public boolean matchesFile(Entry file) {
            return time == file.time && pkg.equals(file.pkg)
                    && (title.equals(file.title) || title.isBlank() || file.title.isBlank())
                    && (text.equals(file.text) || text.isBlank() || file.text.isBlank());
        }
        public Entry mergeMissingFrom(Entry file) {
            Entry copy = new Entry();
            copy.time = time;
            copy.userId = userId >= 0 ? userId : file.userId;
            copy.iconType = iconType >= 0 ? iconType : file.iconType;
            copy.iconResourceId = iconResourceId != 0 ? iconResourceId : file.iconResourceId;
            copy.pkg = pkg;
            copy.title = title.isBlank() ? file.title : title;
            copy.text = text.isBlank() ? file.text : text;
            copy.channelName = channelName.isBlank() ? file.channelName : channelName;
            copy.channelId = channelId.isBlank() ? file.channelId : channelId;
            copy.conversationId = conversationId.isBlank() ? file.conversationId : conversationId;
            copy.iconPackage = iconPackage.isBlank() ? file.iconPackage : iconPackage;
            copy.iconUri = iconUri.isBlank() ? file.iconUri : iconUri;
            copy.iconData = iconData != null ? iconData : file.iconData;
            copy.source = source.equals("@system-memory") ? source + "\n" + file.source : source;
            return copy;
        }
    }
    static class Field { int number, wire, start, length; long value; byte[] data; }
    static class Reader {
        final byte[] data; int pos, end;
        Reader(byte[] d, int length) { data=d; end=length; }
        Reader(Field f) { data=f.data; pos=f.start; end=f.start+f.length; }
        long num() throws IOException {
            long value=0; for (int i=0;i<10;i++) { if (pos>=end) throw new EOFException(); int b=data[pos++]&255; value |= (long)(b&127) << (7*i); if ((b&128)==0) return value; }
            throw new IOException("无效 varint");
        }
        Field next() throws IOException {
            if (pos>=end) return null; long tag=num(); Field f=new Field(); f.number=(int)(tag>>>3); f.wire=(int)(tag&7);
            if (f.number==0) throw new IOException("无效字段");
            if (f.wire==0) f.value=num();
            else if (f.wire==2) { long len=num(); if (len<0 || len>end-pos) throw new IOException("无效长度"); f.data=data; f.start=pos; f.length=(int)len; pos+=(int)len; }
            else if (f.wire==1 || f.wire==5) { int n=f.wire==1?8:4; if (n>end-pos) throw new IOException("字段截断"); pos+=n; }
            else throw new IOException("不支持的字段类型");
            return f;
        }
    }
    static String str(Field f) throws Exception { return new String(f.data,f.start,f.length,"UTF-8"); }
    static String pool(List<String> p, long index) { return index>0 && index<=p.size()?p.get((int)index-1):""; }
    public static List<Entry> parse(byte[] data) throws Exception { return parse(data, data.length); }
    private static List<Entry> parse(byte[] data, int length) throws Exception {
        Reader r=new Reader(data,length); List<String> pool=new ArrayList<>(); List<Field> raw=new ArrayList<>(); Field f;
        while ((f=r.next())!=null) {
            if (f.number==1 && f.wire==2) { Reader q=new Reader(f); Field g; while ((g=q.next())!=null) if (g.number==2 && g.wire==2) pool.add(str(g)); }
            else if (f.number==3 && f.wire==2) raw.add(f);
        }
        List<Entry> result=new ArrayList<>();
        for (Field record:raw) {
            Reader q=new Reader(record); Entry e=new Entry();
            long pkgIndex=0, channelNameIndex=0, channelIdIndex=0, conversationIndex=0;
            Field iconMessage=null; Field g;
            while ((g=q.next())!=null) {
                if (g.wire==2) {
                    if (g.number==1) e.pkg=str(g);
                    else if (g.number==3) e.channelName=str(g);
                    else if (g.number==4) channelNameIndex=g.value;
                    else if (g.number==5) e.channelId=str(g);
                    else if (g.number==6) channelIdIndex=g.value;
                    else if (g.number==10) e.title=str(g);
                    else if (g.number==11) e.text=str(g);
                    else if (g.number==12) iconMessage=g;
                    else if (g.number==13) e.conversationId=str(g);
                    else if (g.number==14) conversationIndex=g.value;
                } else if (g.wire==0) {
                    if (g.number==2) pkgIndex=g.value;
                    else if (g.number==7) e.userId=g.value;
                    else if (g.number==8) e.userId=g.value;
                    else if (g.number==9) e.time=g.value;
                }
            }
            if (e.pkg.isEmpty()) e.pkg=pool(pool,pkgIndex);
            if (e.channelName.isEmpty()) e.channelName=pool(pool,channelNameIndex);
            if (e.channelId.isEmpty()) e.channelId=pool(pool,channelIdIndex);
            if (e.conversationId.isEmpty()) e.conversationId=pool(pool,conversationIndex);
            if (iconMessage!=null) {
                Reader iconReader=new Reader(iconMessage); Field iconField;
                while ((iconField=iconReader.next())!=null) {
                    if (iconField.number==1 && iconField.wire==0) e.iconType=(int)iconField.value;
                    else if (iconField.number==2 && iconField.wire==2) e.iconUri=str(iconField);
                    else if (iconField.number==3 && iconField.wire==0) e.iconResourceId=(int)iconField.value;
                    else if (iconField.number==4 && iconField.wire==2) e.iconPackage=str(iconField);
                    else if (iconField.number==5 && iconField.wire==2) e.iconData=Arrays.copyOfRange(iconField.data,iconField.start,iconField.start+iconField.length);
                }
            }
            result.add(e);
        }
        return result;
    }
}

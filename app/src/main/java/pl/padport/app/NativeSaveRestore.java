package pl.padport.app;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Restores old native save ZIPs without replacing anything in the destination game. */
final class NativeSaveRestore {
    static final class Conflict extends IOException {}
    private static final long MAX_TOTAL = 512L << 20;
    private static final long MAX_ENTRY = 256L << 20;
    private static final int MAX_FILES = 4096;

    static int apply(InputStream input, File base, File saves, File game, Set<String> originals) throws IOException {
        Files.createDirectories(base.toPath());
        File scratch = Files.createTempDirectory(base.toPath(), "restore-").toFile();
        List<File> temporary = new ArrayList<>();
        List<Path> created = new ArrayList<>();
        Map<Path, File> pending = new LinkedHashMap<>();
        Set<Path> seen = new HashSet<>();
        long total = 0;
        byte[] buffer = new byte[64 << 10];
        try {
            try (ZipInputStream zip = new ZipInputStream(input)) {
                int entries = 0;
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                    if (++entries > MAX_FILES) throw new IOException("Too many entries in save backup");
                    String name = entry.getName();
                    if (entry.isDirectory() && entry.getSize() == 0) continue;
                    boolean inGame = name.startsWith("game/");
                    if (entry.isDirectory() || (!inGame && !name.startsWith("saves/"))) throw new IOException("Unrecognized save backup entry");
                    String relative = name.substring(inGame ? 5 : 6);
                    if (relative.isEmpty() || relative.contains("\\") || Arrays.stream(relative.split("/", -1)).anyMatch(p -> p.isEmpty() || p.equals(".") || p.equals("..")))
                        throw new IOException("Invalid path in save backup");
                    if (inGame && originals.contains(relative)) throw new Conflict();
                    File root = inGame ? game : saves;
                    File target = new File(root, relative).getCanonicalFile();
                    if (!target.toPath().startsWith(root.getCanonicalFile().toPath())) throw new IOException("Invalid path in save backup");
                    Path path = target.toPath();
                    if (!seen.add(path)) throw new IOException("Duplicate path in save backup");
                    File staged = new File(scratch, Integer.toString(temporary.size()));
                    temporary.add(staged);
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(staged))) {
                        long size = 0;
                        for (int n; (n = zip.read(buffer)) != -1;) {
                            size += n; total += n;
                            if (size > MAX_ENTRY || total > MAX_TOTAL) throw new IOException("Save backup is too large");
                            out.write(buffer, 0, n);
                        }
                    }
                    if (target.exists()) {
                        if (!target.isFile() || !equal(target, staged)) throw new Conflict();
                    } else pending.put(path, staged);
                }
            }
            for (Path path : pending.keySet()) {
                for (Path parent = path.getParent(); parent != null; parent = parent.getParent()) {
                    if (seen.contains(parent) || (Files.exists(parent) && !Files.isDirectory(parent))) throw new Conflict();
                }
            }
            for (Map.Entry<Path, File> item : pending.entrySet()) {
                Path target = item.getKey();
                Files.createDirectories(target.getParent());
                try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    created.add(target);
                    Files.copy(item.getValue().toPath(), out);
                } catch (FileAlreadyExistsException e) { throw new Conflict(); }
            }
            return created.size();
        } catch (IOException | RuntimeException e) {
            for (Path path : created) {
                try { Files.deleteIfExists(path); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            }
            throw e;
        } finally {
            for (File file : temporary) file.delete();
            scratch.delete();
        }
    }

    private static boolean equal(File one, File two) throws IOException {
        if (one.length() != two.length()) return false;
        try (DataInputStream a = new DataInputStream(new BufferedInputStream(new FileInputStream(one)));
             DataInputStream b = new DataInputStream(new BufferedInputStream(new FileInputStream(two)))) {
            byte[] x = new byte[8192], y = new byte[8192];
            for (long remaining = one.length(); remaining > 0;) {
                int n = (int)Math.min(x.length, remaining);
                a.readFully(x, 0, n); b.readFully(y, 0, n);
                for (int i = 0; i < n; i++) if (x[i] != y[i]) return false;
                remaining -= n;
            }
            return a.read() == -1 && b.read() == -1;
        }
    }
}

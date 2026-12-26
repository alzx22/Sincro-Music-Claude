import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.stream.Stream;

/**
 * Precarga de canciones de otros dispositivos: las descarga a una carpeta temporal para
 * reproducirlas desde el disco (sin cortes aunque falle el Wi-Fi), y también descarga
 * canciones de forma permanente a una carpeta elegida. No usa JavaFX.
 */
public final class RemoteCache {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final Path dir;
    private final Map<String, CompletableFuture<Path>> inflight = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "precarga");
        t.setDaemon(true);
        return t;
    });

    public RemoteCache(Path dir) {
        this.dir = dir;
    }

    /** Archivo ya descargado por completo, o null. */
    public Path cached(String url) {
        String h = hash(url);
        if (!Files.isDirectory(dir)) return null;
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString();
                if (n.startsWith(h + ".") && !n.endsWith(".part")) {
                    try {
                        Files.setLastModifiedTime(p, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
                    } catch (IOException ignored) {
                    }
                    return p;
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    /** Descarga la canción (o se une a la descarga en curso) y entrega la ruta local. */
    public CompletableFuture<Path> fetch(String url) {
        Path c = cached(url);
        if (c != null) return CompletableFuture.completedFuture(c);
        CompletableFuture<Path> f = inflight.computeIfAbsent(url, u -> CompletableFuture.supplyAsync(() -> {
            try {
                Path p = downloadTo(u, dir, hash(u), true, () -> false, null);
                trim(2L * 1024 * 1024 * 1024, 30 * 60 * 1000L);
                return p;
            } catch (IOException | InterruptedException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }, pool));
        f.whenComplete((r, e) -> inflight.remove(url, f));
        return f;
    }

    /** Borra lo más antiguo si la caché supera {@code maxBytes}; no toca archivos recientes. */
    public void trim(long maxBytes, long minAgeMillis) {
        if (!Files.isDirectory(dir)) return;
        List<Path> files = new ArrayList<>();
        long total = 0;
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (p.getFileName().toString().endsWith(".part")) continue;
                files.add(p);
                total += Files.size(p);
            }
        } catch (IOException e) {
            return;
        }
        if (total <= maxBytes) return;
        files.sort((a, b) -> {
            try {
                return Files.getLastModifiedTime(a).compareTo(Files.getLastModifiedTime(b));
            } catch (IOException e) {
                return 0;
            }
        });
        long now = System.currentTimeMillis();
        for (Path p : files) {
            if (total <= maxBytes) break;
            try {
                if (now - Files.getLastModifiedTime(p).toMillis() < minAgeMillis) continue;
                long size = Files.size(p);
                Files.deleteIfExists(p);
                total -= size;
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * Descarga {@code url} a {@code dirDestino/baseName + extensión} (la extensión se deduce del
     * tipo de contenido). Con replace=false, si el nombre existe agrega " (2)", " (3)"...
     */
    public static Path downloadTo(String url, Path destDir, String baseName, boolean replace,
                                  BooleanSupplier cancelled, LongConsumer progress)
            throws IOException, InterruptedException {
        Files.createDirectories(destDir);
        Path part = destDir.resolve(baseName + ".part");
        HttpRequest rq = HttpRequest.newBuilder(URI.create(url))
                .timeout(java.time.Duration.ofSeconds(30)).GET().build();
        HttpResponse<InputStream> rs = HTTP.send(rq, HttpResponse.BodyHandlers.ofInputStream());
        String ctype = rs.headers().firstValue("Content-Type").orElse("");
        try (InputStream in = rs.body()) {
            if (rs.statusCode() >= 400) throw new IOException("Error HTTP " + rs.statusCode());
            long expected = rs.headers().firstValueAsLong("Content-Length").orElse(-1);
            long total = 0;
            try (OutputStream out = Files.newOutputStream(part, StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelled.getAsBoolean()) throw new CancellationException("Cancelado");
                    out.write(buf, 0, n);
                    total += n;
                    if (progress != null) progress.accept(total);
                }
            }
            if (expected >= 0 && total != expected) throw new IOException("Descarga incompleta");
            if (total == 0) throw new IOException("Archivo vacío");
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(part);
            throw e;
        }
        String ext = extFor(ctype, url);
        Path fin = destDir.resolve(baseName + ext);
        if (!replace) {
            int i = 2;
            while (Files.exists(fin)) fin = destDir.resolve(baseName + " (" + i++ + ")" + ext);
        }
        Files.move(part, fin, StandardCopyOption.REPLACE_EXISTING);
        return fin;
    }

    /** Extensión de audio según el tipo de contenido (o la URL); por defecto .mp3. */
    static String extFor(String contentType, String url) {
        String c = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (c.contains("audio/mpeg") || c.contains("audio/mp3")) return ".mp3";
        if (c.contains("audio/mp4") || c.contains("audio/x-m4a") || c.contains("audio/m4a")) return ".m4a";
        if (c.contains("audio/aac") || c.contains("audio/x-aac") || c.contains("audio/aacp")) return ".aac";
        if (c.contains("wav")) return ".wav";
        if (c.contains("aiff")) return ".aiff";
        String path = url;
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        path = path.toLowerCase(Locale.ROOT);
        for (String e : new String[]{".mp3", ".m4a", ".aac", ".wav", ".aiff", ".aif"}) {
            if (path.endsWith(e)) return e;
        }
        return ".mp3";
    }

    static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

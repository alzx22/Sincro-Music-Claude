import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.StringReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Acceso a música de otros dispositivos de la red, sin JavaFX:
 *  - Descubrimiento automático de servidores multimedia DLNA/UPnP (SSDP).
 *  - Exploración de su contenido (ContentDirectory / Browse).
 *  - Servidores HTTP simples con listado de carpetas (p. ej. "python -m http.server").
 */
public final class RemoteSources {

    private RemoteSources() {
    }

    private static final int LIMIT = 20000; // máximo de canciones por importación
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(java.time.Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // ---------- Tipos ----------
    public record RemoteTrack(String url, String title, String artist, String album, String cover) {
    }

    public record Entry(String id, String title, boolean container, RemoteTrack track) {
    }

    /** Fuente guardada: sirve para reconectar sola la próxima vez. */
    public record Source(String type, String udn, String container, String url, String name) {
        public String startId() {
            return "upnp".equals(type) ? container : url;
        }
    }

    public static final class Device {
        public String name, location, udn, controlUrl, serviceType, ip;

        @Override
        public String toString() {
            return name;
        }
    }

    public interface Provider {
        String name();

        String rootId();

        List<Entry> list(String id) throws Exception;

        /** Recorre una carpeta y todas sus subcarpetas entregando cada canción. */
        void collect(String id, Consumer<RemoteTrack> sink, BooleanSupplier cancelled) throws Exception;

        Source source(String id, String title);

        /** Canciones omitidas por formato no compatible (FLAC, OGG...). */
        int skipped();
    }

    public static Provider upnp(Device d) {
        return new UpnpProvider(d);
    }

    public static Provider http(String url) {
        String u = url.trim();
        if (!u.matches("(?i)^https?://.*")) u = "http://" + u;
        if (!u.endsWith("/")) u += "/";
        return new HttpProvider(u);
    }

    /** Reconstruye el proveedor de una fuente guardada (null si el dispositivo no está en la red). */
    public static Provider providerFor(Source s, List<Device> found) {
        if ("http".equals(s.type())) return http(s.url());
        if ("upnp".equals(s.type())) {
            for (Device d : found) {
                if (d.udn != null && d.udn.equals(s.udn())) return upnp(d);
            }
        }
        return null;
    }

    // =====================================================================
    //  Descubrimiento SSDP
    // =====================================================================
    private static final String[] SEARCH_TARGETS = {
            "urn:schemas-upnp-org:device:MediaServer:1",
            "urn:schemas-upnp-org:service:ContentDirectory:1"
    };

    public static List<Device> discover(int timeoutMs) {
        Set<String> locations = ConcurrentHashMap.newKeySet();
        List<Thread> threads = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            while (en != null && en.hasMoreElements()) {
                NetworkInterface ni = en.nextElement();
                try {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                } catch (IOException e) {
                    continue;
                }
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) {
                        Thread t = new Thread(() -> ssdpSearch(a, timeoutMs, locations),
                                "ssdp-" + a.getHostAddress());
                        t.setDaemon(true);
                        t.start();
                        threads.add(t);
                    }
                }
            }
        } catch (IOException ignored) {
        }
        for (Thread t : threads) {
            try {
                t.join(timeoutMs + 1500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        ExecutorService ex = Executors.newFixedThreadPool(6, r -> {
            Thread t = new Thread(r, "ssdp-describe");
            t.setDaemon(true);
            return t;
        });
        List<Future<Device>> futures = new ArrayList<>();
        for (String loc : locations) futures.add(ex.submit(() -> describe(loc)));
        Map<String, Device> byUdn = new LinkedHashMap<>();
        for (Future<Device> f : futures) {
            try {
                Device d = f.get(8, TimeUnit.SECONDS);
                if (d != null) byUdn.putIfAbsent(d.udn != null ? d.udn : d.location, d);
            } catch (Exception ignored) {
            }
        }
        ex.shutdownNow();
        return new ArrayList<>(byUdn.values());
    }

    private static void ssdpSearch(InetAddress local, int timeoutMs, Set<String> locations) {
        try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(local, 0))) {
            s.setSoTimeout(300);
            InetSocketAddress group = new InetSocketAddress("239.255.255.250", 1900);
            long end = System.currentTimeMillis() + timeoutMs;
            long nextSend = 0;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < end) {
                if (System.currentTimeMillis() >= nextSend) {
                    for (String st : SEARCH_TARGETS) {
                        byte[] msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
                                + "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + st + "\r\n\r\n")
                                .getBytes(StandardCharsets.US_ASCII);
                        s.send(new DatagramPacket(msg, msg.length, group));
                    }
                    nextSend = System.currentTimeMillis() + 1200;
                }
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    String resp = new String(p.getData(), 0, p.getLength(), StandardCharsets.ISO_8859_1);
                    for (String line : resp.split("\r\n")) {
                        if (line.regionMatches(true, 0, "LOCATION:", 0, 9)) {
                            String loc = line.substring(9).trim();
                            if (!loc.isEmpty()) locations.add(loc);
                        }
                    }
                } catch (SocketTimeoutException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
    }

    /** Lee la descripción del dispositivo; devuelve null si no ofrece ContentDirectory. */
    public static Device describe(String location) throws Exception {
        Document doc = parse(get(location, 4));
        String urlBase = firstText(doc, "URLBase");
        String ctrl = null, type = null;
        for (Node n : nodes(doc.getElementsByTagNameNS("*", "service"))) {
            if (!(n instanceof Element s)) continue;
            String t = childText(s, "serviceType");
            if (t != null && t.contains("ContentDirectory")) {
                type = t;
                ctrl = childText(s, "controlURL");
                break;
            }
        }
        if (ctrl == null) return null;
        URI base = URI.create(urlBase != null ? urlBase : location);
        Device d = new Device();
        d.location = location;
        d.ip = URI.create(location).getHost();
        d.udn = firstText(doc, "UDN");
        d.name = firstText(doc, "friendlyName");
        if (d.name == null) d.name = d.ip;
        d.serviceType = type;
        d.controlUrl = base.resolve(ctrl).toString();
        return d;
    }

    // =====================================================================
    //  UPnP: explorar contenido
    // =====================================================================
    private static final class UpnpProvider implements Provider {
        private final Device d;
        private final AtomicInteger skipped = new AtomicInteger();

        UpnpProvider(Device d) {
            this.d = d;
        }

        public String name() {
            return d.name;
        }

        public String rootId() {
            return "0";
        }

        public int skipped() {
            return skipped.get();
        }

        public List<Entry> list(String id) throws Exception {
            List<Entry> out = new ArrayList<>();
            int start = 0;
            for (int page = 0; page < 400; page++) {
                Document soap = parse(soapBrowse(d, id, start, 200));
                Node r = soap.getElementsByTagNameNS("*", "Result").item(0);
                out.addAll(parseDidl(r == null ? "" : r.getTextContent(), skipped));
                int returned = toInt(firstText(soap, "NumberReturned"));
                int totalMatches = toInt(firstText(soap, "TotalMatches"));
                if (returned <= 0) break;
                start += returned;
                if (totalMatches > 0 && start >= totalMatches) break;
            }
            return out;
        }

        public void collect(String id, Consumer<RemoteTrack> sink, BooleanSupplier cancelled) throws Exception {
            collectRec(this, id, 0, sink, cancelled, new HashSet<>(), new int[1]);
        }

        public Source source(String id, String title) {
            String n = "0".equals(id) ? d.name : d.name + " · " + title;
            return new Source("upnp", d.udn == null ? "" : d.udn, id, "", n);
        }
    }

    private static String soapBrowse(Device d, String id, int start, int count) throws Exception {
        String body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\""
                + " s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                + "<u:Browse xmlns:u=\"" + d.serviceType + "\"><ObjectID>" + esc(id) + "</ObjectID>"
                + "<BrowseFlag>BrowseDirectChildren</BrowseFlag><Filter>*</Filter>"
                + "<StartingIndex>" + start + "</StartingIndex><RequestedCount>" + count + "</RequestedCount>"
                + "<SortCriteria></SortCriteria></u:Browse></s:Body></s:Envelope>";
        HttpRequest rq = HttpRequest.newBuilder(URI.create(d.controlUrl))
                .timeout(java.time.Duration.ofSeconds(15))
                .header("Content-Type", "text/xml; charset=\"utf-8\"")
                .header("SOAPACTION", "\"" + d.serviceType + "#Browse\"")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<byte[]> rs = HTTP.send(rq, HttpResponse.BodyHandlers.ofByteArray());
        if (rs.statusCode() >= 400) {
            throw new IOException("El dispositivo respondió con el error " + rs.statusCode());
        }
        return new String(rs.body(), StandardCharsets.UTF_8);
    }

    static List<Entry> parseDidl(String didl, AtomicInteger skipped) throws Exception {
        List<Entry> out = new ArrayList<>();
        if (didl == null || didl.isBlank()) return out;
        Element root = parse(didl).getDocumentElement();
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element el)) continue;
            String kind = el.getLocalName();
            String id = el.getAttribute("id");
            String title = childText(el, "title");
            if ("container".equals(kind)) {
                out.add(new Entry(id, title == null ? id : title, true, null));
            } else if ("item".equals(kind)) {
                String cls = childText(el, "class");
                if (cls != null && !cls.startsWith("object.item.audioItem")) continue;
                String url = null;
                for (Element res : children(el, "res")) {
                    String u = res.getTextContent() == null ? "" : res.getTextContent().trim();
                    if (!u.isEmpty() && playable(res.getAttribute("protocolInfo"), u)) {
                        url = u;
                        break;
                    }
                }
                if (url == null) {
                    skipped.incrementAndGet();
                    continue;
                }
                String artist = childText(el, "artist");
                if (artist == null) artist = childText(el, "creator");
                out.add(new Entry(id, title == null ? "Sin título" : title, false,
                        new RemoteTrack(url, title == null ? "Sin título" : title, artist,
                                childText(el, "album"), childText(el, "albumArtURI"))));
            }
        }
        return out;
    }

    /** JavaFX Media reproduce MP3, AAC/M4A, WAV y AIFF. */
    private static boolean playable(String protocolInfo, String url) {
        if (protocolInfo == null || protocolInfo.isBlank()) return hasAudioExt(url);
        String[] p = protocolInfo.split(":");
        if (p.length < 3) return hasAudioExt(url);
        String m = p[2].toLowerCase(Locale.ROOT);
        return m.equals("audio/mpeg") || m.equals("audio/mp3") || m.equals("audio/mp4")
                || m.equals("audio/x-m4a") || m.equals("audio/m4a") || m.equals("audio/aac")
                || m.equals("audio/x-aac") || m.equals("audio/aacp") || m.equals("audio/wav")
                || m.equals("audio/x-wav") || m.equals("audio/vnd.wav") || m.equals("audio/aiff")
                || m.equals("audio/x-aiff");
    }

    // =====================================================================
    //  Servidor HTTP simple (listado de carpetas)
    // =====================================================================
    private static final Pattern HREF = Pattern.compile("href\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final String[] AUDIO_EXT = {".mp3", ".m4a", ".aac", ".wav", ".aif", ".aiff"};
    private static final String[] OTHER_EXT = {".flac", ".ogg", ".opus", ".wma"};

    private static final class HttpProvider implements Provider {
        private final String root;
        private final AtomicInteger skipped = new AtomicInteger();

        HttpProvider(String root) {
            this.root = root;
        }

        public String name() {
            URI u = URI.create(root);
            return "Servidor " + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        }

        public String rootId() {
            return root;
        }

        public int skipped() {
            return skipped.get();
        }

        public List<Entry> list(String url) throws Exception {
            List<Entry> out = new ArrayList<>();
            URI base = URI.create(url);
            String basePath = base.getRawPath() == null ? "/" : base.getRawPath();
            Set<String> seen = new HashSet<>();
            Matcher m = HREF.matcher(get(url, 10));
            while (m.find()) {
                String h = m.group(1).trim();
                if (h.startsWith("#") || h.startsWith("?") || h.toLowerCase(Locale.ROOT).startsWith("javascript:")) {
                    continue;
                }
                URI u;
                try {
                    u = base.resolve(h);
                } catch (IllegalArgumentException e) {
                    continue;
                }
                if (u.getHost() == null || !u.getHost().equalsIgnoreCase(base.getHost())) continue;
                String raw = u.getRawPath();
                if (raw == null || !raw.startsWith(basePath) || raw.length() <= basePath.length()) continue;
                if (!seen.add(u.toString())) continue;
                String decoded = u.getPath();
                String last = decoded.endsWith("/")
                        ? decoded.substring(decoded.lastIndexOf('/', decoded.length() - 2) + 1, decoded.length() - 1)
                        : decoded.substring(decoded.lastIndexOf('/') + 1);
                if (decoded.endsWith("/")) {
                    out.add(new Entry(u.toString(), last, true, null));
                } else if (hasAudioExt(decoded)) {
                    int dot = last.lastIndexOf('.');
                    String title = dot > 0 ? last.substring(0, dot) : last;
                    String parent = decoded.substring(0, decoded.length() - last.length() - 1);
                    String album = parent.substring(parent.lastIndexOf('/') + 1);
                    out.add(new Entry(u.toString(), title, false,
                            new RemoteTrack(u.toString(), title, null, album, null)));
                } else if (hasExt(decoded, OTHER_EXT)) {
                    skipped.incrementAndGet();
                }
            }
            return out;
        }

        public void collect(String id, Consumer<RemoteTrack> sink, BooleanSupplier cancelled) throws Exception {
            collectRec(this, id, 0, sink, cancelled, new HashSet<>(), new int[1]);
        }

        public Source source(String id, String title) {
            return new Source("http", "", "", id, id.equals(root) ? name() : name() + " · " + title);
        }
    }

    // =====================================================================
    //  Utilidades
    // =====================================================================
    private static void collectRec(Provider p, String id, int depth, Consumer<RemoteTrack> sink,
                                   BooleanSupplier cancelled, Set<String> seen, int[] count) throws Exception {
        if (depth > 8) return;
        for (Entry e : p.list(id)) {
            if (cancelled.getAsBoolean() || count[0] >= LIMIT) return;
            if (e.container()) {
                collectRec(p, e.id(), depth + 1, sink, cancelled, seen, count);
            } else if (e.track() != null && seen.add(e.track().url())) {
                sink.accept(e.track());
                count[0]++;
            }
        }
    }

    private static boolean hasAudioExt(String s) {
        return hasExt(s, AUDIO_EXT);
    }

    private static boolean hasExt(String s, String[] exts) {
        String path = s;
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        path = path.toLowerCase(Locale.ROOT);
        for (String e : exts) if (path.endsWith(e)) return true;
        return false;
    }

    private static String get(String url, int secs) throws IOException, InterruptedException {
        HttpRequest rq = HttpRequest.newBuilder(URI.create(url))
                .timeout(java.time.Duration.ofSeconds(secs)).GET().build();
        HttpResponse<byte[]> rs = HTTP.send(rq, HttpResponse.BodyHandlers.ofByteArray());
        if (rs.statusCode() >= 400) throw new IOException("Error HTTP " + rs.statusCode());
        return new String(rs.body(), StandardCharsets.UTF_8);
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setXIncludeAware(false);
        f.setExpandEntityReferences(false);
        return f.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private static List<Node> nodes(org.w3c.dom.NodeList l) {
        List<Node> out = new ArrayList<>();
        for (int i = 0; i < l.getLength(); i++) out.add(l.item(i));
        return out;
    }

    private static List<Element> children(Element e, String local) {
        List<Element> out = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element c && local.equals(c.getLocalName())) out.add(c);
        }
        return out;
    }

    private static String childText(Element e, String local) {
        for (Element c : children(e, local)) {
            String t = c.getTextContent();
            if (t != null && !t.isBlank()) return t.trim();
        }
        return null;
    }

    private static String firstText(Document d, String local) {
        Node n = d.getElementsByTagNameNS("*", local).item(0);
        if (n == null) return null;
        String t = n.getTextContent();
        return t == null || t.isBlank() ? null : t.trim();
    }

    private static int toInt(String s) {
        try {
            return s == null ? 0 : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}

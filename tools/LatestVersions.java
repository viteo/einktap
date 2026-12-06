import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Queries Google Maven and the Android SDK repository XML to print the latest
 * stable tool versions and matching platform zip for Makefile.
 *
 * Usage: java tools/LatestVersions.java [target_sdk]
 */
public final class LatestVersions {
    private static final String MAVEN_BASE = "https://dl.google.com/dl/android/maven2";
    private static final String SDK_XML = "https://dl.google.com/android/repository/repository2-3.xml";
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && ("-h".equals(args[0]) || "--help".equals(args[0]))) {
            printUsage();
            return;
        }
        if (args.length > 1) {
            System.err.println("Error: expected at most 1 argument.");
            printUsage();
            System.exit(2);
        }

        String wantedApi = args.length == 1 ? args[0] : null;

        String aapt2 = latestMavenStable("com/android/tools/build/aapt2");
        String r8 = latestMavenStable("com/android/tools/r8");
        String apksig = latestMavenStable("com/android/tools/build/apksig");
        String[] platform = latestPlatformZip(wantedApi);

        System.out.println("AAPT2_VER    := " + aapt2);
        System.out.println("R8_VER       := " + r8);
        System.out.println("APKSIG_VER   := " + apksig);
        System.out.println("TARGET_SDK   := " + platform[0]);
        System.out.println("PLATFORM_ZIP := " + platform[1]);
    }

    private static void printUsage() {
        System.out.println(
            "Usage: java tools/LatestVersions.java [-h] [target_sdk]\n\n"
                + "Queries Google Maven and Android SDK repository XML for the latest\n"
                + "stable versions of aapt2, r8, apksig, and matching platform zip.\n\n"
                + "Options:\n"
                + "  -h, --help    Show this help message and exit\n"
                + "  target_sdk    Optional API level filter (e.g. 35 or 36)");
    }

    private static String latestMavenStable(String path) throws Exception {
        Document doc = fetchXml(MAVEN_BASE + "/" + path + "/maven-metadata.xml");
        NodeList nodes = doc.getElementsByTagName("version");
        String latest = null;
        for (int i = 0; i < nodes.getLength(); i++) {
            String ver = nodes.item(i).getTextContent().trim();
            if (ver.matches("\\d+(\\.\\d+)+(-\\d+)?")) {
                latest = ver;
            }
        }
        if (latest == null) {
            throw new IllegalStateException("No stable version found for " + path);
        }
        return latest;
    }

    private static String[] latestPlatformZip(String wantedApi) throws Exception {
        Document doc = fetchXml(SDK_XML);
        NodeList pkgs = doc.getElementsByTagName("remotePackage");
        String bestApi = null;
        String bestUrl = null;

        for (int i = 0; i < pkgs.getLength(); i++) {
            Element pkg = (Element) pkgs.item(i);
            String path = pkg.getAttribute("path");
            if (!path.startsWith("platforms;android-")) {
                continue;
            }
            String api = path.substring("platforms;android-".length());
            if (!api.matches("\\d+(\\.\\d+)?")) {
                continue;
            }
            if (wantedApi != null && !api.equals(wantedApi)) {
                continue;
            }

            NodeList urls = pkg.getElementsByTagName("url");
            if (urls.getLength() == 0) {
                continue;
            }
            String url = urls.item(0).getTextContent().trim();
            if (bestApi == null || compareApi(api, bestApi) > 0) {
                bestApi = api;
                bestUrl = url;
            }
        }
        if (bestUrl == null) {
            throw new IllegalStateException("No matching platform zip found" +
                (wantedApi != null ? " for API " + wantedApi : ""));
        }
        return new String[] { bestApi, bestUrl };
    }

    private static int compareApi(String a, String b) {
        String[] pa = a.split("\\.");
        String[] pb = b.split("\\.");
        int max = Math.max(pa.length, pb.length);
        for (int i = 0; i < max; i++) {
            int va = i < pa.length ? Integer.parseInt(pa[i]) : 0;
            int vb = i < pb.length ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    private static Document fetchXml(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).GET().build();
        HttpResponse<InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + res.statusCode() + " fetching " + url);
        }
        try (InputStream in = res.body()) {
            return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
        }
    }
}

package openmsme.refund.app;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Clock;

/**
 * GST Export Refund Reconciler: ties each export invoice to its GSTR-1 Table 6A
 * row and its shipping bill, names the mismatch blocking each refund, and tracks RFD-01 claims.
 * Serves a small web interface on the loopback address and keeps everything in
 * one JSON file. Makes no outbound network connection.
 *
 * <pre>java -jar gst-export-refund-reconciler-6a-rfd.jar [-addr 127.0.0.1:8080] [-data ./gst-export-refund-reconciler-6a-rfd-data.json]</pre>
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        String addr = "127.0.0.1:8080";
        String data = "./gst-export-refund-reconciler-6a-rfd-data.json";
        for (int i = 0; i < args.length; i++) {
            String a = args[i].replaceFirst("^--", "-");
            if ((a.equals("-addr") || a.equals("-data")) && i + 1 < args.length) {
                if (a.equals("-addr")) {
                    addr = args[++i];
                } else {
                    data = args[++i];
                }
            } else if (a.equals("-h") || a.equals("-help")) {
                System.out.println("usage: java -jar gst-export-refund-reconciler-6a-rfd.jar [-addr host:port] [-data file.json]");
                return;
            } else {
                System.err.println("unknown argument " + args[i] + " (try -help)");
                System.exit(2);
            }
        }
        try {
            int colon = addr.lastIndexOf(':');
            if (colon < 0) {
                throw new IllegalArgumentException("-addr must be host:port, e.g. 127.0.0.1:8080");
            }
            InetSocketAddress socket = new InetSocketAddress(addr.substring(0, colon),
                    Integer.parseInt(addr.substring(colon + 1)));
            Store store = Store.open(Path.of(data));
            Server server = new Server(store, Clock.systemDefaultZone(), socket);
            server.start();
            InetSocketAddress bound = server.address();
            System.out.println("GST Export Refund Reconciler (6A/RFD-01)");
            System.out.println("  open      http://" + bound.getHostString() + ":" + bound.getPort() + "/");
            System.out.println("  data file " + store.path());
            System.out.println("  offline   nothing is sent anywhere; stop with Ctrl-C");
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("gst-export-refund-reconciler-6a-rfd: " + e.getMessage());
            System.exit(1);
        }
    }
}

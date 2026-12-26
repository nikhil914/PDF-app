import java.io.*; import java.net.*; import java.nio.channels.*; import java.nio.file.*;
public class Probe {
  static PrintWriter out;
  static void unix(String label, Path folder) {
    try {
      Files.createDirectories(folder);
      Path file = folder.resolve("probe.txt"); Files.writeString(file, "x");
      out.println(label + " " + folder + " real=" + file.toRealPath());
      Path sock = folder.resolve("probe.sock"); Files.deleteIfExists(sock);
      var s = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
      s.bind(UnixDomainSocketAddress.of(sock));
      out.println("  bound, exists=" + Files.exists(sock));
      var c = SocketChannel.open(UnixDomainSocketAddress.of(sock)); s.accept().close(); c.close();
      out.println("  connected");
      s.close();
    } catch (Throwable e) { out.println("  " + label + " failed: " + e); }
  }
  public static void main(String[] a) throws Exception {
    out = new PrintWriter(new FileWriter(a[0]), true);
    out.println("tmpdir " + System.getProperty("java.io.tmpdir"));
    unix("roaming", Path.of(System.getenv("APPDATA"), "PDF App Probe"));
    unix("local", Path.of(System.getenv("LOCALAPPDATA"), "PDF App Probe"));
    unix("temp", Path.of(System.getProperty("java.io.tmpdir"), "PDF App Probe"));
    unix("home", Path.of(System.getProperty("user.home"), "PDF App Probe"));
    var s = ServerSocketChannel.open(); s.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
    var c = SocketChannel.open(s.getLocalAddress()); s.accept().close(); out.println("loopback ok");
    out.println("done");
  }
}

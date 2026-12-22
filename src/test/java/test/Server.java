package test;

// Stand-in for the FishLoader entry point when running generated startup scripts.
public final class Server {
    public static void main(String[] args) {
        if (!Boolean.getBoolean("java.awt.headless") || !"server".equals(System.getProperty("log.file.prefix")))
            throw new IllegalStateException("Missing server JVM options");
        System.out.println(String.join("|", args));
    }
}

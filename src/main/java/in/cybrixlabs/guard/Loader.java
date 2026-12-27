package in.cybrixlabs.guard;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Starts the newest released Guard: from GitHub, else the last one downloaded, else the one in this jar. Only code signed
 * with the release key (see Release.java) ever runs, so taking over the GitHub account is not enough to reach a server.
 * The platform classes and this one stay as installed; a change to those needs a new jar in the plugins folder.
 */
final class Loader {
    private static final String LATEST = "https://github.com/cybrixguard/plugin/releases/latest/download/CybrixGuard.jar";
    private static final String KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAECnpqQs5PJfLjOI2sUVZak9kx/cppiSc9qKaoWFT/g4RKoab/0ZXWz3WMdZGXyXjqXUzikzHrQsrTTK+Ns2/3og==";
    private static final int MAX_BYTES = 5_000_000;
    private static final int STEP_MS = 5_000;
    private static final int TOTAL_MS = 15_000;

    private Loader() {
    }

    /** Waits for GitHub: a second or two, or some 5 when it cannot be reached. Never fails: there is always the version in this jar. */
    static Core start(File folder, Consumer<String> info, Consumer<String> warn) {
        String installed = "0";
        try {
            installed = version(read(Loader.class.getResourceAsStream("/bungee.yml"), Long.MAX_VALUE));
            byte[] jar = enabled(folder) ? newest(folder, warn) : null;
            if (jar != null) {
                Map<String, byte[]> files = unzip(jar);
                String version = version(files.get("bungee.yml"));
                if (newer(version, installed)) {
                    Core core = (Core) Class.forName("in.cybrixlabs.guard.Guard", true, new Memory(files))
                        .getConstructor(File.class, Consumer.class, Consumer.class).newInstance(folder, info, warn);
                    info.accept("Running version " + version + ", loaded over the installed " + installed);
                    return core;
                }
            }
        } catch (Exception | LinkageError e) {
            warn.accept("Could not load the update, running the installed version " + installed + " (" + e + ")");
        }
        return new Guard(folder, info, warn);
    }

    private static boolean enabled(File folder) throws IOException {
        File config = new File(folder, "config.yml");
        return !config.exists() || !"false".equalsIgnoreCase(Guard.parse(Files.readAllLines(config.toPath(), StandardCharsets.UTF_8)).get("auto-update"));
    }

    /** The signed jar of the latest release, or the saved one when GitHub gives none. Null when there is neither. */
    private static byte[] newest(File folder, Consumer<String> warn) {
        File jarFile = new File(folder, "update.jar");
        File sigFile = new File(folder, "update.jar.sig");
        try {
            long deadline = System.currentTimeMillis() + TOTAL_MS;
            byte[] jar = download(LATEST, deadline);
            byte[] sig = download(LATEST + ".sig", deadline);
            if (!signed(jar, sig)) throw new IOException("the signature is wrong");
            try {
                Files.createDirectories(folder.toPath());
                Files.write(jarFile.toPath(), jar);
                Files.write(sigFile.toPath(), sig);
            } catch (IOException e) {
                warn.accept("Could not save the update for later: " + e);
            }
            return jar;
        } catch (Exception e) {
            warn.accept("Could not get updates from GitHub: " + e.getMessage());
        }
        try { // the files may have been changed, so the signature counts here too
            byte[] jar = Files.readAllBytes(jarFile.toPath());
            return signed(jar, Files.readAllBytes(sigFile.toPath())) ? jar : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] download(String url, long deadline) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        int wait = (int) Math.max(1, Math.min(STEP_MS, deadline - System.currentTimeMillis()));
        http.setConnectTimeout(wait);
        http.setReadTimeout(wait);
        http.setRequestProperty("User-Agent", "CybrixGuard-Plugin");
        try {
            int status = http.getResponseCode();
            if (status != 200) throw new IOException("HTTP " + status);
            return read(http.getInputStream(), deadline);
        } finally {
            http.disconnect();
        }
    }

    private static byte[] read(InputStream in, long deadline) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) {
            out.write(buffer, 0, n);
            if (out.size() > MAX_BYTES) throw new IOException("the file is too large");
            if (System.currentTimeMillis() > deadline) throw new IOException("the download is too slow");
        }
        return out.toByteArray();
    }

    private static boolean signed(byte[] jar, byte[] sig) throws Exception {
        Signature check = Signature.getInstance("SHA256withECDSA");
        check.initVerify(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(KEY))));
        check.update(jar);
        return check.verify(sig);
    }

    private static Map<String, byte[]> unzip(byte[] jar) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) files.put(e.getName(), read(zip, Long.MAX_VALUE));
        }
        return files;
    }

    private static String version(byte[] bungeeYml) throws IOException {
        Matcher m = Pattern.compile("(?m)^version: '([0-9]{1,6}(\\.[0-9]{1,6})*)'").matcher(new String(bungeeYml, StandardCharsets.UTF_8));
        if (!m.find()) throw new IOException("no version number");
        return m.group(1);
    }

    static boolean newer(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = (i < x.length ? Integer.parseInt(x[i]) : 0) - (i < y.length ? Integer.parseInt(y[i]) : 0);
            if (d != 0) return d > 0;
        }
        return false;
    }

    /** Classes of the downloaded jar come before the installed ones. In memory, so no file stays locked on Windows. */
    private static final class Memory extends ClassLoader {
        private final Map<String, byte[]> files;

        Memory(Map<String, byte[]> files) {
            super(Loader.class.getClassLoader());
            this.files = files;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            byte[] code = files.get(name.replace('.', '/') + ".class");
            // Core has to be the same class on both sides, or the cast above fails.
            if (code == null || name.equals(Core.class.getName())) return super.loadClass(name, resolve);
            synchronized (getClassLoadingLock(name)) {
                Class<?> known = findLoadedClass(name);
                return known != null ? known : defineClass(name, code, 0, code.length, Loader.class.getProtectionDomain());
            }
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            byte[] file = files.get(name);
            return file != null ? new ByteArrayInputStream(file) : super.getResourceAsStream(name);
        }
    }
}

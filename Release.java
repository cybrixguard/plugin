import java.nio.file.*;
import java.security.*;
import java.security.spec.*;
import java.util.Base64;

/** Signs target/CybrixGuard.jar for a release: java Release.java. The key stays on this computer and never goes into Git. */
class Release {
    public static void main(String[] args) throws Exception {
        Path home = Paths.get(System.getProperty("user.home"), ".cybrixguard"), secret = home.resolve("release.key"), open = home.resolve("release.pub");
        KeyFactory ec = KeyFactory.getInstance("EC");
        String loader = new String(Files.readAllBytes(Paths.get("src/main/java/in/cybrixlabs/guard/Loader.java")), "UTF-8");
        if (!Files.exists(secret)) {
            // A second key would lock every installed plugin out of updates, so only make one while the plugin has none.
            if (!loader.contains("@PUBLIC_KEY@")) throw new IllegalStateException("The release key is missing. Put your backup at " + secret);
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair pair = g.generateKeyPair();
            Files.createDirectories(home);
            Files.write(open, Base64.getEncoder().encode(pair.getPublic().getEncoded()), StandardOpenOption.CREATE_NEW);
            Files.write(secret, Base64.getEncoder().encode(pair.getPrivate().getEncoded()), StandardOpenOption.CREATE_NEW);
            System.out.println("Made a release key: " + secret + "\nPublic key for Loader.java: " + new String(Files.readAllBytes(open)));
            return;
        }
        String pub = new String(Files.readAllBytes(open)).trim();
        if (!loader.contains(pub)) throw new IllegalStateException("Loader.java has another public key than " + open);
        Path jar = Paths.get("target/CybrixGuard.jar"), sig = Paths.get("target/CybrixGuard.jar.sig");
        byte[] code = Files.readAllBytes(jar);
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(ec.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(new String(Files.readAllBytes(secret)).trim()))));
        s.update(code);
        byte[] signature = s.sign();
        s.initVerify(ec.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pub))));
        s.update(code);
        if (!s.verify(signature)) throw new IllegalStateException("The two halves of the key do not belong together");
        Files.write(sig, signature);
        System.out.println("Signed. Upload both files to the GitHub release:\n  " + jar.toAbsolutePath() + "\n  " + sig.toAbsolutePath());
    }
}

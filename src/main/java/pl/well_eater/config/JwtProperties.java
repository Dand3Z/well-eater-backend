package pl.well_eater.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECKey;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/** ES256 key pair (Base64 DER: PKCS#8 private, X.509 public) and token lifetime. */
@ConfigurationProperties("jwt")
public record JwtProperties(String privateKey, String publicKey, Duration expirationTime) {

    private static final String PRIVATE_VARIABLE = "WELL_EATER_JWT_PRIVATE_KEY";
    private static final String PUBLIC_VARIABLE = "WELL_EATER_JWT_PUBLIC_KEY";
    private static final BigInteger P256_ORDER =
            new BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16);
    /** The private half of this pair was committed to the public repository. */
    private static final byte[] LEAKED_PUBLIC_KEY = Base64.getDecoder().decode(
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEh+rjdJXaMWbLxGCAjCiyahNjRr72VQQeIUVKMGRbUpwATSr6zYxBQlkIWskdmFgRkvGNp89Z/zmKF6ncch7v6w");

    public ECPrivateKey signingKey() {
        try {
            return (ECPrivateKey) requireP256(KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(decode(privateKey))));
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            // Without the cause: its message may quote parts of the key.
            throw new IllegalStateException(PRIVATE_VARIABLE + " is not a Base64-encoded PKCS#8 private key for the P-256 curve");
        }
    }

    public ECPublicKey verificationKey() {
        try {
            return (ECPublicKey) requireP256(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(decode(publicKey))));
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new IllegalStateException(PUBLIC_VARIABLE + " is not a Base64-encoded X.509 public key for the P-256 curve");
        }
    }

    List<String> problems() {
        List<String> problems = new ArrayList<>();
        ConfigurationCheck.requireValue(problems, PRIVATE_VARIABLE, privateKey);
        ConfigurationCheck.requireValue(problems, PUBLIC_VARIABLE, publicKey);
        if (expirationTime == null || expirationTime.isZero() || expirationTime.isNegative()) {
            problems.add("jwt.expiration-time must be a positive duration, e.g. 12h");
        }
        PrivateKey signingKey = null;
        PublicKey verificationKey = null;
        try {
            signingKey = isBlank(privateKey) ? null : signingKey();
        } catch (IllegalStateException exception) {
            problems.add(exception.getMessage());
        }
        try {
            verificationKey = isBlank(publicKey) ? null : verificationKey();
        } catch (IllegalStateException exception) {
            problems.add(exception.getMessage());
        }
        if (verificationKey != null && Arrays.equals(verificationKey.getEncoded(), LEAKED_PUBLIC_KEY)) {
            problems.add(PUBLIC_VARIABLE + " belongs to the key pair leaked in the repository; generate a new pair");
        } else if (signingKey != null && verificationKey != null && !isPair(signingKey, verificationKey)) {
            problems.add(PRIVATE_VARIABLE + " and " + PUBLIC_VARIABLE
                    + " are not a pair; also check JWT_PUBLICKEY, which overrides the public key when set");
        }
        return problems;
    }

    private static boolean isPair(PrivateKey signingKey, PublicKey verificationKey) {
        try {
            byte[] sample = "well-eater".getBytes(StandardCharsets.UTF_8);
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initSign(signingKey);
            signature.update(sample);
            byte[] signed = signature.sign();
            signature.initVerify(verificationKey);
            signature.update(sample);
            return signature.verify(signed);
        } catch (GeneralSecurityException exception) {
            return false;
        }
    }

    private static <K> K requireP256(K key) {
        if (key instanceof ECKey ecKey && ecKey.getParams().getOrder().equals(P256_ORDER)) {
            return key;
        }
        throw new IllegalArgumentException("Not a P-256 key");
    }

    private static byte[] decode(String key) {
        return Base64.getDecoder().decode(key);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Override
    public String toString() {
        return "JwtProperties[expirationTime=%s]".formatted(expirationTime);
    }
}

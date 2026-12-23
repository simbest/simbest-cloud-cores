package com.simbest.cloud.cores.utils.encrypt;

import javax.crypto.Cipher;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Shared RSA key parsing and pair validation without exposing key material in logs. */
public final class RsaKeySupport {

    private RsaKeySupport() {
    }

    public static RSAPublicKey parsePublicKey(String value) {
        try {
            byte[] encoded = Base64.getDecoder().decode(normalizeKey(value));
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(encoded));
        } catch (Exception e) {
            throw new RsaConfigurationFailureException("RSA public key is invalid", e);
        }
    }

    public static RSAPrivateKey parsePrivateKey(String value) {
        try {
            byte[] encoded = Base64.getDecoder().decode(normalizeKey(value));
            return (RSAPrivateKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(encoded));
        } catch (Exception e) {
            throw new RsaConfigurationFailureException("RSA private key is invalid", e);
        }
    }

    public static String normalizeKey(String value) {
        if (value == null) {
            throw new RsaConfigurationFailureException("RSA key is missing");
        }
        String normalized = value.replaceAll("-----BEGIN [^-]+-----|-----END [^-]+-----|\\s", "");
        if (normalized.isEmpty() || !normalized.matches("[A-Za-z0-9+/]+={0,2}")) {
            throw new RsaConfigurationFailureException("RSA key encoding is invalid");
        }
        return normalized;
    }

    public static void validateKeyPair(String publicKey, String privateKey) {
        RSAPublicKey publicKeyObject = parsePublicKey(publicKey);
        RSAPrivateKey privateKeyObject = parsePrivateKey(privateKey);
        if (!publicKeyObject.getModulus().equals(privateKeyObject.getModulus())) {
            throw new RsaConfigurationFailureException("RSA key pair does not match");
        }
        try {
            byte[] challenge = "cloud-rsa-key-validation".getBytes(StandardCharsets.UTF_8);
            Cipher encryptor = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            encryptor.init(Cipher.ENCRYPT_MODE, publicKeyObject);
            byte[] encrypted = encryptor.doFinal(challenge);
            Cipher decryptor = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            decryptor.init(Cipher.DECRYPT_MODE, privateKeyObject);
            if (!java.util.Arrays.equals(challenge, decryptor.doFinal(encrypted))) {
                throw new RsaConfigurationFailureException("RSA key pair does not match");
            }
        } catch (RsaConfigurationFailureException e) {
            throw e;
        } catch (Exception e) {
            throw new RsaConfigurationFailureException("RSA key pair validation failed", e);
        }
    }
}

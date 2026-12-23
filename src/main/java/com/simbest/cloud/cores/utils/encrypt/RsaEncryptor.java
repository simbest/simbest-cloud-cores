package com.simbest.cloud.cores.utils.encrypt;

import com.simbest.cloud.cores.config.AppConfig;
import com.simbest.cloud.cores.sys.model.AppRsaKeyConfig;
import com.simbest.cloud.cores.sys.service.IAppRsaKeyConfigService;
import com.simbest.cloud.cores.utils.BootAppFileReader;
import com.simbest.cloud.cores.utils.Rsa1024Util;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

/** RSA encryption with optional per-application key pairs and legacy PEM fallback. */
@Slf4j
@Component
public class RsaEncryptor extends AbstractEncryptor {

    private final IAppRsaKeyConfigService keyConfigService;
    private final AppConfig appConfig;
    private RSAPrivateKey legacyPrivateKey;
    private RSAPublicKey legacyPublicKey;

    /** Kept for small standalone examples and backward source compatibility. */
    public RsaEncryptor() {
        this(null, null);
    }

    @Autowired
    public RsaEncryptor(IAppRsaKeyConfigService keyConfigService, AppConfig appConfig) {
        this.keyConfigService = keyConfigService;
        this.appConfig = appConfig;
    }

    @PostConstruct
    public void init() {
        try {
            legacyPublicKey = RsaKeySupport.parsePublicKey(
                    BootAppFileReader.getClasspathFileToString(Rsa1024Util.RSA1024_PUBLIC_KEY_PATH));
            legacyPrivateKey = RsaKeySupport.parsePrivateKey(
                    BootAppFileReader.getClasspathFileToString(Rsa1024Util.RSA1024_PRIVATE_KEY_PATH));
        } catch (RuntimeException e) {
            throw new RsaConfigurationFailureException("Unable to load legacy RSA key pair", e);
        }
    }

    @Override
    public String encrypt(String source) {
        return encrypt(source, runtimeAppcode());
    }

    public String encrypt(String source, String requestAppcode) {
        RSAPublicKey key = resolvePublicKey(requestAppcode);
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] input = source == null ? new byte[0] : source.getBytes(StandardCharsets.UTF_8);
            return Base64.getEncoder().encodeToString(cipher.doFinal(input));
        } catch (GeneralSecurityException e) {
            throw new CryptoFailureException("RSA encryption failed", e);
        }
    }

    @Override
    public String decrypt(String code) {
        return decrypt(code, runtimeAppcode());
    }

    public String decrypt(String code, String requestAppcode) {
        if (code == null || code.isEmpty()) {
            return null;
        }
        AppRsaKeyConfig config = findConfig(requestAppcode);
        if (config != null) {
            try {
                return decryptWithKey(code, RsaKeySupport.parsePrivateKey(config.getPrivateKey()));
            } catch (DecryptFailureException e) {
                log.debug("RSA decrypt attempt failed: algorithm=RSA, ciphertextLength={}, category=appcode-key-miss",
                        code.length());
            }
        }
        try {
            return decryptWithKey(code, legacyPrivateKey);
        } catch (DecryptFailureException e) {
            log.warn("RSA decrypt failed: algorithm=RSA, ciphertextLength={}, category=invalid-ciphertext", code.length());
            return null;
        }
    }

    @Override
    protected String encryptSource(String source) {
        return encrypt(source, runtimeAppcode());
    }

    @Override
    protected String decryptCode(String code) {
        return decrypt(code, runtimeAppcode());
    }

    private RSAPublicKey resolvePublicKey(String appcode) {
        AppRsaKeyConfig config = findConfig(appcode);
        return config == null ? requireLegacyPublicKey() : RsaKeySupport.parsePublicKey(config.getPublicKey());
    }

    private AppRsaKeyConfig findConfig(String appcode) {
        if (keyConfigService == null || appcode == null || appcode.isBlank()) {
            return null;
        }
        return keyConfigService.findByAppcode(appcode);
    }

    private String decryptWithKey(String code, RSAPrivateKey key) {
        if (key == null) {
            throw new DecryptFailureException("RSA private key is unavailable");
        }
        try {
            String normalizedCode = code.replace(' ', '+');
            byte[] encrypted = Base64.getMimeDecoder().decode(normalizedCode);
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.DECRYPT_MODE, key);
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new DecryptFailureException("RSA ciphertext could not be decrypted", e);
        }
    }

    private RSAPublicKey requireLegacyPublicKey() {
        if (legacyPublicKey == null) {
            throw new RsaConfigurationFailureException("RSA public key is unavailable");
        }
        return legacyPublicKey;
    }

    private String runtimeAppcode() {
        return appConfig == null ? null : appConfig.getRsaAppcode();
    }
}

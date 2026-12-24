package com.simbest.cloud.cores.utils.encrypt;

import com.simbest.cloud.cores.config.AppConfig;
import com.simbest.cloud.cores.sys.model.SysSsoConfig;
import com.simbest.cloud.cores.sys.service.ISysSsoConfigService;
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

/** Spring 管理的加解密只使用指定应用密钥。 */
@Slf4j
@Component
public class RsaEncryptor extends AbstractEncryptor {

    private final ISysSsoConfigService keyConfigService;
    private final AppConfig appConfig;
    private RSAPrivateKey legacyPrivateKey;
    private RSAPublicKey legacyPublicKey;

    /** Kept for small standalone examples and backward source compatibility. */
    public RsaEncryptor() {
        this(null, null);
    }

    @Autowired
    public RsaEncryptor(ISysSsoConfigService keyConfigService, AppConfig appConfig) {
        this.keyConfigService = keyConfigService;
        this.appConfig = appConfig;
    }

    @PostConstruct
    public void init() {
        if (keyConfigService != null) {
            return;
        }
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
        if (keyConfigService == null && requestAppcode == null && legacyPublicKey != null) {
            return encryptWithKey(source, legacyPublicKey);
        }
        return encryptForApp(source, requestAppcode);
    }

    public String encryptForApp(String source, String appcode) {
        if (source == null) {
            throw new CryptoFailureException("RSA input is required");
        }
        return encryptWithKey(source, RsaKeySupport.parsePublicKey(requireConfig(appcode).getPublicKey()));
    }

    private String encryptWithKey(String source, RSAPublicKey key) {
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
        try {
            if (keyConfigService == null && requestAppcode == null && legacyPrivateKey != null) {
                return decryptWithKey(code, legacyPrivateKey);
            }
            return decryptForApp(code, requestAppcode);
        } catch (DecryptFailureException e) {
            log.debug("RSA decrypt failed: ciphertextLength={}", code.length());
            return null;
        }
    }

    /** 认证入口必须显式选钥，解密失败时终止认证。 */
    public String decryptForApp(String code, String appcode) {
        if (code == null || code.isBlank()) {
            throw new DecryptFailureException("RSA ciphertext is required");
        }
        return decryptWithKey(code, RsaKeySupport.parsePrivateKey(requireConfig(appcode).getPrivateKey()));
    }

    @Override
    protected String encryptSource(String source) {
        return encrypt(source, runtimeAppcode());
    }

    @Override
    protected String decryptCode(String code) {
        return decrypt(code, runtimeAppcode());
    }

    private SysSsoConfig requireConfig(String appcode) {
        if (keyConfigService == null || appcode == null || appcode.isBlank()) {
            throw new RsaConfigurationFailureException("RSA appcode is required");
        }
        return keyConfigService.getRsaConfig(appcode);
    }

    private String decryptWithKey(String code, RSAPrivateKey key) {
        if (key == null) {
            throw new DecryptFailureException("RSA private key is unavailable");
        }
        try {
            String normalizedCode = code.replace(' ', '+');
            byte[] encrypted = Base64.getDecoder().decode(normalizedCode);
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.DECRYPT_MODE, key);
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new DecryptFailureException("RSA ciphertext could not be decrypted", e);
        }
    }

    private String runtimeAppcode() {
        return appConfig == null ? null : appConfig.getRsaAppcode();
    }
}

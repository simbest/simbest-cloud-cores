package com.simbest.cloud.cores.utils.encrypt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Tries the supported legacy encryption formats in an order inferred from the ciphertext. */
@Slf4j
@Component
public class GeneralDecryptUtil {

    private static final int[] RSA_BLOCK_LENGTHS = {128, 256, 384, 512};

    private final MochaEncryptor mochaEncryptor;
    private final Des3Encryptor des3Encryptor;
    private final RsaEncryptor rsaEncryptor;

    public GeneralDecryptUtil(MochaEncryptor mochaEncryptor,
                              Des3Encryptor des3Encryptor,
                              RsaEncryptor rsaEncryptor) {
        this.mochaEncryptor = mochaEncryptor;
        this.des3Encryptor = des3Encryptor;
        this.rsaEncryptor = rsaEncryptor;
    }

    public String decrypt(String code) {
        if (code == null || code.isEmpty()) {
            return null;
        }
        for (EncryptorHolder holder : resolveDecryptOrder(code)) {
            try {
                String plaintext = holder.encryptor.decrypt(code);
                if (plaintext != null && !plaintext.isEmpty()) {
                    return plaintext;
                }
                log.debug("Decrypt attempt failed: algorithm={}, ciphertextLength={}, category=empty-result",
                        holder.name, code.length());
            } catch (RuntimeException e) {
                log.debug("Decrypt attempt failed: algorithm={}, ciphertextLength={}, category={}",
                        holder.name, code.length(), e.getClass().getSimpleName());
            }
        }
        return null;
    }

    private List<EncryptorHolder> resolveDecryptOrder(String code) {
        List<EncryptorHolder> holders = new ArrayList<>(3);
        EncryptorHolder preferred = preferredEncryptor(code);
        if (preferred != null) {
            holders.add(preferred);
        }
        addIfAbsent(holders, new EncryptorHolder("MochaEncryptor", mochaEncryptor));
        addIfAbsent(holders, new EncryptorHolder("Des3Encryptor", des3Encryptor));
        addIfAbsent(holders, new EncryptorHolder("RsaEncryptor", rsaEncryptor));
        return holders;
    }

    private EncryptorHolder preferredEncryptor(String code) {
        if (isHex(code)) {
            return new EncryptorHolder("MochaEncryptor", mochaEncryptor);
        }
        try {
            byte[] decoded = Base64.getMimeDecoder().decode(code.replace(' ', '+'));
            return isRsaBlockLength(decoded.length)
                    ? new EncryptorHolder("RsaEncryptor", rsaEncryptor)
                    : new EncryptorHolder("Des3Encryptor", des3Encryptor);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private boolean isRsaBlockLength(int length) {
        for (int blockLength : RSA_BLOCK_LENGTHS) {
            if (length == blockLength) {
                return true;
            }
        }
        return false;
    }

    private boolean isHex(String value) {
        if (value.isEmpty() || (value.length() & 1) != 0) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!((ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F') || (ch >= 'a' && ch <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    private void addIfAbsent(List<EncryptorHolder> holders, EncryptorHolder candidate) {
        if (holders.stream().noneMatch(holder -> holder.encryptor == candidate.encryptor)) {
            holders.add(candidate);
        }
    }

    private static final class EncryptorHolder {
        private final String name;
        private final AbstractEncryptor encryptor;

        private EncryptorHolder(String name, AbstractEncryptor encryptor) {
            this.name = name;
            this.encryptor = encryptor;
        }
    }
}

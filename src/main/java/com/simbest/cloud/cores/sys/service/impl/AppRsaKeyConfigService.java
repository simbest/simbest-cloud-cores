package com.simbest.cloud.cores.sys.service.impl;

import com.simbest.cloud.cores.sys.model.AppRsaKeyConfig;
import com.simbest.cloud.cores.sys.repository.AppRsaKeyConfigRepository;
import com.simbest.cloud.cores.sys.service.IAppRsaKeyConfigService;
import com.simbest.cloud.cores.utils.encrypt.RsaConfigurationFailureException;
import com.simbest.cloud.cores.utils.encrypt.RsaKeySupport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Slf4j
@Service
public class AppRsaKeyConfigService implements IAppRsaKeyConfigService {

    private final AppRsaKeyConfigRepository repository;
    private final ConcurrentMap<String, Optional<AppRsaKeyConfig>> cache = new ConcurrentHashMap<>();

    public AppRsaKeyConfigService(AppRsaKeyConfigRepository repository) {
        this.repository = repository;
    }

    @Override
    public AppRsaKeyConfig findByAppcode(String appcode) {
        String normalizedAppcode = normalizeAppcode(appcode);
        return cache.computeIfAbsent(normalizedAppcode, key -> {
            AppRsaKeyConfig config = repository.findByAppcode(key);
            if (config != null) {
                validate(config);
            }
            return Optional.ofNullable(config);
        }).orElse(null);
    }

    @Override
    public String getPublicKey(String appcode) {
        AppRsaKeyConfig config = findByAppcode(appcode);
        if (config == null) {
            throw new RsaConfigurationFailureException("RSA public key is not configured for appcode");
        }
        return config.getPublicKey();
    }

    @Override
    @Transactional
    public AppRsaKeyConfig saveOrUpdate(AppRsaKeyConfig config) {
        validate(config);
        AppRsaKeyConfig existing = repository.findByAppcode(config.getAppcode());
        if (existing != null) {
            existing.setPublicKey(config.getPublicKey());
            existing.setPrivateKey(config.getPrivateKey());
            config = existing;
        }
        AppRsaKeyConfig saved = repository.save(config);
        clearCache(saved.getAppcode());
        return saved;
    }

    @Override
    public void clearCache(String appcode) {
        cache.remove(normalizeAppcode(appcode));
    }

    private void validate(AppRsaKeyConfig config) {
        if (config == null || !StringUtils.hasText(config.getAppcode())) {
            throw new RsaConfigurationFailureException("RSA key configuration appcode is required");
        }
        String appcode = normalizeAppcode(config.getAppcode());
        if (appcode.length() > 100 || !appcode.matches("[A-Za-z0-9._-]+")) {
            throw new RsaConfigurationFailureException("RSA key configuration appcode is invalid");
        }
        try {
            RsaKeySupport.validateKeyPair(config.getPublicKey(), config.getPrivateKey());
        } catch (RuntimeException e) {
            throw new RsaConfigurationFailureException("RSA key pair is invalid", e);
        }
        config.setAppcode(appcode);
        config.setPublicKey(RsaKeySupport.normalizeKey(config.getPublicKey()));
        config.setPrivateKey(RsaKeySupport.normalizeKey(config.getPrivateKey()));
    }

    private String normalizeAppcode(String appcode) {
        if (!StringUtils.hasText(appcode)) {
            throw new RsaConfigurationFailureException("RSA key configuration appcode is required");
        }
        return appcode.trim().toLowerCase(Locale.ROOT);
    }

}

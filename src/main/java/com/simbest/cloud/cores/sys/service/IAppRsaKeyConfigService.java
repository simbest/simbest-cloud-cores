package com.simbest.cloud.cores.sys.service;

import com.simbest.cloud.cores.sys.model.AppRsaKeyConfig;

public interface IAppRsaKeyConfigService {
    AppRsaKeyConfig findByAppcode(String appcode);

    String getPublicKey(String appcode);

    AppRsaKeyConfig saveOrUpdate(AppRsaKeyConfig config);

    void clearCache(String appcode);
}

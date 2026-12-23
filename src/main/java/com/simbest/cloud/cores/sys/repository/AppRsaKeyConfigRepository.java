package com.simbest.cloud.cores.sys.repository;

import com.simbest.cloud.cores.base.repository.GenericRepository;
import com.simbest.cloud.cores.sys.model.AppRsaKeyConfig;
import org.springframework.stereotype.Repository;

@Repository
public interface AppRsaKeyConfigRepository extends GenericRepository<AppRsaKeyConfig, String> {
    AppRsaKeyConfig findByAppcode(String appcode);
}

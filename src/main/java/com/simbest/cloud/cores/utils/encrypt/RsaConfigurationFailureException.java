package com.simbest.cloud.cores.utils.encrypt;

public class RsaConfigurationFailureException extends CryptoFailureException {
    public RsaConfigurationFailureException(String message) {
        super(message);
    }

    public RsaConfigurationFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}

package com.simbest.cloud.cores.utils.encrypt;

public class CryptoFailureException extends RuntimeException {
    public CryptoFailureException(String message) {
        super(message);
    }

    public CryptoFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}

package com.simbest.cloud.cores.utils.encrypt;

public class DecryptFailureException extends CryptoFailureException {
    public DecryptFailureException(String message) {
        super(message);
    }

    public DecryptFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}

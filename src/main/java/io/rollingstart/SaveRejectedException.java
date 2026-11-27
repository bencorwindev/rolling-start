package io.rollingstart;

import java.io.IOException;

// A save that exists but must not load: edited, damaged, inconsistent or made by a newer version
public class SaveRejectedException extends IOException {
    public SaveRejectedException(String message){
        super(message);
    }

    public SaveRejectedException(String message, Throwable cause){
        super(message, cause);
    }
}

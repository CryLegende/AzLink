package com.azuriom.azlink.common.http.client;

import java.io.IOException;

/**
 * An HTTP error returned by the website, with its status code.
 */
public class HttpStatusException extends IOException {

    private final int status;

    public HttpStatusException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return this.status;
    }

    /**
     * Find the HTTP status of a failed request, or -1 when it did not fail with an HTTP error.
     */
    public static int statusOf(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof HttpStatusException) {
                return ((HttpStatusException) t).getStatus();
            }
        }

        return -1;
    }
}

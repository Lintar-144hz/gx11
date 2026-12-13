package com.termux.x11.sysint;

public enum SysIntStatus {
    OK(200),
    INVALID_ARGUMENT(400),
    UNAUTHORIZED(401),
    PERMISSION_REQUIRED(403),
    RESTRICTED_BY_OS(403),
    UNSUPPORTED(501),
    TIMEOUT(504),
    ERROR(500);

    public final int httpCode;

    SysIntStatus(int httpCode) {
        this.httpCode = httpCode;
    }
}

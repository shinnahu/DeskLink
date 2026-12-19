package com.desklink.core;

import java.io.IOException;

/** The host answered AUTH / PAIR / STATUS with a non-OK status. */
public final class AuthException extends IOException {
    public final int status;
    public final String hostMessage;
    /** BUSY from a PC that can be taken over (Protocol.BUSY_TAKEOVER; host 2.14+). */
    public final boolean canTakeOver;
    /** BUSY: the device controlling the PC, as the PC names it ("" from PCs before 2.14). */
    public final String activeDevice;

    public AuthException(int status, String hostMessage) {
        this(status, hostMessage, false, "");
    }

    public AuthException(int status, String hostMessage, boolean canTakeOver, String activeDevice) {
        super(Protocol.statusName(status) + (hostMessage == null || hostMessage.isEmpty() ? "" : ": " + hostMessage));
        this.status = status;
        this.hostMessage = hostMessage == null ? "" : hostMessage;
        this.canTakeOver = canTakeOver;
        this.activeDevice = activeDevice == null ? "" : activeDevice;
    }
}

package com.frontline.tickets.web;

import com.frontline.tickets.exception.UnauthorizedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Who may see buyer details. Staff send the X-Staff-Token header with the token set in
 * frontline.staff-token (the STAFF_TOKEN environment variable). Staff can read the claim history,
 * look claims up by email, cancel claims, and see phones and emails in full. Everyone else sees
 * them masked.
 *
 * If no token is configured, staff access is switched off: nobody counts as staff.
 * This is one shared secret, not real user accounts; see Known limits in the README.
 */
@Component
public class StaffAccess {

    public static final String HEADER = "X-Staff-Token";

    private final byte[] staffToken;

    public StaffAccess(@Value("${frontline.staff-token:}") String staffToken) {
        this.staffToken = staffToken.trim().getBytes(StandardCharsets.UTF_8);
    }

    /** True only when staff access is switched on and the caller sent the right token. */
    public boolean isStaff(String token) {
        if (staffToken.length == 0 || token == null) {
            return false;
        }
        // MessageDigest.isEqual takes the same time however many characters match, so the token
        // cannot be guessed one character at a time by timing the answers.
        return MessageDigest.isEqual(staffToken, token.getBytes(StandardCharsets.UTF_8));
    }

    /** Throws 401 unless the caller is staff. */
    public void requireStaff(String token) {
        if (!isStaff(token)) {
            throw new UnauthorizedException("Staff only: send a valid " + HEADER + " header");
        }
    }
}

package com.frontline.tickets.web;

import com.frontline.tickets.exception.UnauthorizedException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Who counts as staff.
class StaffAccessTest {

    private final StaffAccess staff = new StaffAccess("box-office", false);

    @Test
    void onlyTheRightTokenIsStaff() {
        assertTrue(staff.isStaff("box-office"));
        assertFalse(staff.isStaff("box-offic"));
        assertFalse(staff.isStaff(""));
        assertFalse(staff.isStaff(null));
    }

    @Test
    void withNoTokenConfiguredNobodyIsStaff() {
        StaffAccess switchedOff = new StaffAccess("", false);

        assertFalse(switchedOff.isStaff(""));
        assertThrows(UnauthorizedException.class, () -> switchedOff.requireStaff(""));
    }

    @Test
    void requireStaffThrowsOnlyForNonStaff() {
        assertDoesNotThrow(() -> staff.requireStaff("box-office"));
        assertThrows(UnauthorizedException.class, () -> staff.requireStaff("guess"));
    }

    @Test
    void theAdminSwitchDecidesWhetherEventChangesNeedStaff() {
        StaffAccess open = new StaffAccess("box-office", false);
        StaffAccess locked = new StaffAccess("box-office", true);

        assertDoesNotThrow(() -> open.requireStaffForAdmin(null));
        assertThrows(UnauthorizedException.class, () -> locked.requireStaffForAdmin(null));
        assertDoesNotThrow(() -> locked.requireStaffForAdmin("box-office"));
    }
}

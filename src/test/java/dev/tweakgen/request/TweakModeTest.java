package dev.tweakgen.request;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TweakModeTest {

    @Test
    void everyoneAllowsAllAndAutoQueues() {
        assertTrue(TweakMode.EVERYONE.canSubmit(false, false));
        assertFalse(TweakMode.EVERYONE.requiresAdminApproval(false));
    }

    @Test
    void opsOnlyRestrictsNonOps() {
        assertFalse(TweakMode.OPS_ONLY.canSubmit(false, true));
        assertTrue(TweakMode.OPS_ONLY.canSubmit(true, false));
    }

    @Test
    void adminApprovedAutoApprovesOpsOnly() {
        assertTrue(TweakMode.ADMIN_APPROVED.canSubmit(false, false));
        assertTrue(TweakMode.ADMIN_APPROVED.requiresAdminApproval(false));
        assertFalse(TweakMode.ADMIN_APPROVED.requiresAdminApproval(true));
    }

    @Test
    void permissionAndOpsChecksPermissionOrOp() {
        assertFalse(TweakMode.PERMISSION_AND_OPS.canSubmit(false, false));
        assertTrue(TweakMode.PERMISSION_AND_OPS.canSubmit(false, true));
        assertTrue(TweakMode.PERMISSION_AND_OPS.canSubmit(true, false));
    }

    @Test
    void aiDecidesAllowsSubmitWithoutAdminApproval() {
        assertTrue(TweakMode.AI_DECIDES.canSubmit(false, false));
        assertFalse(TweakMode.AI_DECIDES.requiresAdminApproval(false));
    }
}

package io.github.duxanator.whocalls;

import android.Manifest;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.pm.PackageManager;

final class Access {
    static boolean has(Context c, String permission) {
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean phone(Context c) { return has(c, Manifest.permission.READ_PHONE_STATE); }
    static boolean contacts(Context c) { return has(c, Manifest.permission.READ_CONTACTS); }
    static boolean bluetooth(Context c) { return has(c, Manifest.permission.BLUETOOTH_CONNECT); }
    static boolean callLog(Context c) { return has(c, Manifest.permission.READ_CALL_LOG); }

    static boolean screening(Context c) {
        RoleManager roles = c.getSystemService(RoleManager.class);
        return roles != null && roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)
                && roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING);
    }

    static boolean number(Context c) { return callLog(c) || screening(c); }

    static boolean ready(Context c) {
        return phone(c) && contacts(c) && number(c) && bluetooth(c);
    }
}

package io.github.duxanator.whocalls;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.ContactsContract.PhoneLookup;
import java.util.LinkedHashSet;
import java.util.Set;

final class Contacts {
    static String lookup(Context context, String number) {
        if (number == null || number.isEmpty() || !Access.contacts(context)) return null;
        // PhoneLookup may use the SIM's country. Roaming and some firmwares return
        // 8XXXXXXXXXX or 7XXXXXXXXXX even when the contact is stored with +7.
        Set<String> alternatives = new LinkedHashSet<>();
        alternatives.add(number);
        String d = CallerText.identity(number);
        if (d.length() == 11 && d.startsWith("7") && (!number.startsWith("+") || number.startsWith("+7"))) {
            alternatives.add("+" + d);
            alternatives.add("8" + d.substring(1));
            alternatives.add(d);
        }
        for (String candidate : alternatives) {
            String name = query(context, candidate);
            if (name != null && !name.trim().isEmpty()) return name;
        }
        return null;
    }

    private static String query(Context context, String number) {
        Uri uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{PhoneLookup.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        }
        return null;
    }

    static Set<String> names(Context c) {
        Set<String> result = new LinkedHashSet<>();
        if (!Access.contacts(c)) return result;
        try (Cursor cursor = c.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI,
                new String[]{ContactsContract.Contacts.DISPLAY_NAME_PRIMARY},
                ContactsContract.Contacts.HAS_PHONE_NUMBER + "=1",
                null, ContactsContract.Contacts.STARRED + " DESC, " + ContactsContract.Contacts.SORT_KEY_PRIMARY)) {
            while (cursor != null && cursor.moveToNext()) {
                String name = cursor.getString(0);
                if (name != null && !name.trim().isEmpty()) result.add(name);
            }
        }
        return result;
    }
}

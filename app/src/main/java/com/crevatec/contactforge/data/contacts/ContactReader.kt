package com.crevatec.contactforge.data.contacts

import android.content.ContentResolver
import android.provider.ContactsContract
import com.crevatec.contactforge.data.models.Contact
import com.crevatec.contactforge.data.models.ContactSource

class ContactReader(private val resolver: ContentResolver) {

    fun readAll(): List<Contact> {
        val phonesByRaw = readPhones()
        val contacts = mutableListOf<Contact>()

        val projection = arrayOf(
            ContactsContract.RawContacts._ID,
            ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.RawContacts.ACCOUNT_TYPE,
            ContactsContract.RawContacts.ACCOUNT_NAME
        )
        val selection = "${ContactsContract.RawContacts.DELETED} = 0"

        resolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            projection, selection, null,
            "${ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(ContactsContract.RawContacts._ID)
            val nameCol = c.getColumnIndexOrThrow(ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY)
            val typeCol = c.getColumnIndexOrThrow(ContactsContract.RawContacts.ACCOUNT_TYPE)
            val acctCol = c.getColumnIndexOrThrow(ContactsContract.RawContacts.ACCOUNT_NAME)

            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                contacts += Contact(
                    rawId = id,
                    name = c.getString(nameCol) ?: "(no name)",
                    phones = phonesByRaw[id].orEmpty(),
                    source = sourceOf(c.getString(typeCol)),
                    accountName = c.getString(acctCol),
                    accountType = c.getString(typeCol)
                )
            }
        }
        return contacts
    }

    private fun readPhones(): Map<Long, List<String>> {
        val map = mutableMapOf<Long, MutableList<String>>()
        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val number = c.getString(1) ?: continue
                map.getOrPut(id) { mutableListOf() }.add(number)
            }
        }
        return map
    }

    private fun sourceOf(accountType: String?): ContactSource = when {
        accountType == null -> ContactSource.DEVICE
        accountType == "com.google" -> ContactSource.GOOGLE
        accountType.contains("sim", ignoreCase = true) -> ContactSource.SIM
        accountType in APP_ACCOUNTS -> ContactSource.APP
        else -> ContactSource.OTHER
    }

    companion object {
        // Mirror contacts created by messaging apps - never edit these directly
        private val APP_ACCOUNTS = setOf(
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger",
            "org.thoughtcrime.securesms", "com.facebook.messenger", "com.viber.voip"
        )
    }
}

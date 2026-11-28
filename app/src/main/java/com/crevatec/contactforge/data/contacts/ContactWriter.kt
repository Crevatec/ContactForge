package com.crevatec.contactforge.data.contacts

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName

/** Same number written in different formats -> same key (last 10 digits). */
fun phoneKey(number: String): String = number.filter { it.isDigit() }.takeLast(10)

class ContactWriter(private val resolver: ContentResolver) {

    private fun nameOp(rawId: Long, newName: String): ContentProviderOperation {
        val where =
            "${ContactsContract.Data.RAW_CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE}=?"
        val args = arrayOf(rawId.toString(), StructuredName.CONTENT_ITEM_TYPE)
        val exists = resolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID),
            where, args, null
        )?.use { it.moveToFirst() } ?: false

        return if (exists) {
            ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                .withSelection(where, args)
                .withValue(StructuredName.DISPLAY_NAME, newName)
                .build()
        } else {
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                .withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .withValue(StructuredName.DISPLAY_NAME, newName)
                .build()
        }
    }

    /** Renames ONE raw contact. Only the name row is touched. */
    fun rename(rawId: Long, newName: String): Boolean = try {
        resolver.applyBatch(ContactsContract.AUTHORITY, arrayListOf(nameOp(rawId, newName)))
        true
    } catch (e: Exception) {
        false
    }

    /** Deletes the given raw contacts. Returns how many were deleted. */
    fun delete(rawIds: List<Long>): Int {
        var ok = 0
        rawIds.chunked(50).forEach { chunk ->
            val ops = ArrayList<ContentProviderOperation>()
            chunk.forEach { id ->
                ops += ContentProviderOperation
                    .newDelete(ContactsContract.RawContacts.CONTENT_URI)
                    .withSelection("${ContactsContract.RawContacts._ID}=?", arrayOf(id.toString()))
                    .build()
            }
            try {
                resolver.applyBatch(ContactsContract.AUTHORITY, ops)
                ok += chunk.size
            } catch (e: Exception) {
                chunk.forEach { id ->
                    try {
                        val n = resolver.delete(
                            ContactsContract.RawContacts.CONTENT_URI,
                            "${ContactsContract.RawContacts._ID}=?",
                            arrayOf(id.toString())
                        )
                        if (n > 0) ok++
                    } catch (e2: Exception) {
                        // skip this one
                    }
                }
            }
        }
        return ok
    }

    /**
     * Manual merge: copies numbers + emails from [otherIds] into [masterRawId]
     * (skipping duplicates), sets the final name, then deletes the others.
     * Everything runs in ONE batch.
     */
    fun merge(masterRawId: Long, otherIds: List<Long>, finalName: String): Boolean {
        if (otherIds.isEmpty()) return false
        val idList = (otherIds + masterRawId).joinToString(",")

        // ---- phones ----
        val phoneRows = mutableListOf<Pair<Long, String>>()
        resolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.RAW_CONTACT_ID, Phone.NUMBER),
            "${Phone.RAW_CONTACT_ID} IN ($idList)", null, null
        )?.use { c ->
            while (c.moveToNext()) phoneRows += c.getLong(0) to (c.getString(1) ?: "")
        }
        val havePhones = mutableSetOf<String>()
        phoneRows.filter { it.first == masterRawId }.forEach { havePhones += phoneKey(it.second) }
        val newPhones = mutableListOf<String>()
        phoneRows.filter { it.first != masterRawId }.forEach {
            val k = phoneKey(it.second)
            if (k.isNotEmpty() && havePhones.add(k)) newPhones += it.second
        }

        // ---- emails ----
        val emailRows = mutableListOf<Pair<Long, String>>()
        resolver.query(
            Email.CONTENT_URI,
            arrayOf(Email.RAW_CONTACT_ID, Email.ADDRESS),
            "${Email.RAW_CONTACT_ID} IN ($idList)", null, null
        )?.use { c ->
            while (c.moveToNext()) emailRows += c.getLong(0) to (c.getString(1) ?: "")
        }
        val haveEmails = mutableSetOf<String>()
        emailRows.filter { it.first == masterRawId }.forEach { haveEmails += it.second.trim().lowercase() }
        val newEmails = mutableListOf<String>()
        emailRows.filter { it.first != masterRawId }.forEach {
            val k = it.second.trim().lowercase()
            if (k.isNotEmpty() && haveEmails.add(k)) newEmails += it.second.trim()
        }

        // ---- build ONE batch ----
        val ops = ArrayList<ContentProviderOperation>()
        ops += nameOp(masterRawId, finalName)
        newPhones.forEach { n ->
            ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValue(ContactsContract.Data.RAW_CONTACT_ID, masterRawId)
                .withValue(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                .withValue(Phone.NUMBER, n)
                .withValue(Phone.TYPE, Phone.TYPE_MOBILE)
                .build()
        }
        newEmails.forEach { e ->
            ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValue(ContactsContract.Data.RAW_CONTACT_ID, masterRawId)
                .withValue(ContactsContract.Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                .withValue(Email.ADDRESS, e)
                .withValue(Email.TYPE, Email.TYPE_HOME)
                .build()
        }
        otherIds.forEach { id ->
            ops += ContentProviderOperation.newDelete(ContactsContract.RawContacts.CONTENT_URI)
                .withSelection("${ContactsContract.RawContacts._ID}=?", arrayOf(id.toString()))
                .build()
        }

        return try {
            resolver.applyBatch(ContactsContract.AUTHORITY, ops)
            true
        } catch (e: Exception) {
            false
        }
    }
}

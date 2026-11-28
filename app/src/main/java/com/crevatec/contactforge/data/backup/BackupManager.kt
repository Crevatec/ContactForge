package com.crevatec.contactforge.data.backup

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import com.crevatec.contactforge.data.models.Contact

class BackupManager(private val context: Context) {

    /** Full-fidelity backup using Android's own vCard export (all fields). */
    fun writeVcf(uri: Uri): Int {
        val resolver = context.contentResolver
        val keys = mutableListOf<String>()
        resolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts.LOOKUP_KEY),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { keys += it }
        }

        var written = 0
        resolver.openOutputStream(uri, "wt")?.use { out ->
            keys.chunked(20).forEach { chunk ->
                val vcardUri = Uri.withAppendedPath(
                    ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI,
                    Uri.encode(chunk.joinToString(":"))
                )
                resolver.openAssetFileDescriptor(vcardUri, "r")?.use { afd ->
                    afd.createInputStream().use { it.copyTo(out) }
                }
                written += chunk.size
            }
        }
        return written
    }

    /** Simple readable list (opens in Excel). */
    fun writeCsv(uri: Uri, contacts: List<Contact>): Int {
        fun esc(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { w ->
            w.write("\uFEFF")
            w.write("Name,Phones,Source,Account\n")
            contacts.forEach { c ->
                w.write(
                    listOf(
                        esc(c.name),
                        esc(c.phones.joinToString(" | ")),
                        esc(c.source.name),
                        esc(c.accountName ?: "")
                    ).joinToString(",") + "\n"
                )
            }
        }
        return contacts.size
    }
}

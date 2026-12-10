package com.example.actions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.diagnostics.PipelineLogger

data class ContactMatch(
    val id: String,
    val displayName: String,
    val phoneNumber: String,
)

sealed interface ContactLookupResult {
    data object PermissionRequired : ContactLookupResult
    data class NotFound(val query: String) : ContactLookupResult
    data class SingleMatch(val contact: ContactMatch) : ContactLookupResult
    data class MultipleMatches(val query: String, val matches: List<ContactMatch>) : ContactLookupResult
    data class Failure(val message: String) : ContactLookupResult
}

class ContactService(
    private val context: Context,
) {
    companion object {
        private const val TAG = "ContactService"
    }

    fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun findContactsByName(queryName: String): ContactLookupResult {
        val trimmed = queryName.trim()
        if (trimmed.isEmpty()) {
            return ContactLookupResult.Failure("Contact name cannot be empty")
        }
        if (!hasContactsPermission()) {
            PipelineLogger.warn(TAG, "READ_CONTACTS permission required to search '$trimmed'")
            return ContactLookupResult.PermissionRequired
        }

        return try {
            val matchesByNameAndNumber = linkedMapOf<String, ContactMatch>()
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%$trimmed%")

            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)

                while (cursor.moveToNext()) {
                    val contactId = cursor.getString(idIdx).orEmpty()
                    val displayName = cursor.getString(nameIdx).orEmpty().trim()
                    val rawNumber = cursor.getString(numIdx).orEmpty().trim()
                    val normalizedNumber = rawNumber.replace(Regex("[\\s()-]"), "")
                    if (displayName.isNotEmpty() && normalizedNumber.isNotEmpty()) {
                        val dedupeKey = "$contactId::$normalizedNumber"
                        if (!matchesByNameAndNumber.containsKey(dedupeKey)) {
                            matchesByNameAndNumber[dedupeKey] = ContactMatch(
                                id = contactId,
                                displayName = displayName,
                                phoneNumber = rawNumber,
                            )
                        }
                    }
                }
            }

            val allMatches = matchesByNameAndNumber.values.toList()
            when {
                allMatches.isEmpty() -> {
                    PipelineLogger.info(TAG, "No contact found matching '$trimmed'")
                    ContactLookupResult.NotFound(trimmed)
                }
                allMatches.size == 1 -> {
                    val match = allMatches.first()
                    PipelineLogger.info(TAG, "Single contact match found: ${match.displayName}")
                    ContactLookupResult.SingleMatch(match)
                }
                else -> {
                    // Check if all entries belong to the exact same contact with identical normalized number
                    val distinctContacts = allMatches.distinctBy { it.id }
                    if (distinctContacts.size == 1 && allMatches.distinctBy { it.phoneNumber.replace(Regex("[^+\\d]"), "") }.size == 1) {
                        ContactLookupResult.SingleMatch(allMatches.first())
                    } else {
                        PipelineLogger.info(TAG, "Multiple contacts (${allMatches.size}) matched '$trimmed'")
                        ContactLookupResult.MultipleMatches(trimmed, allMatches.take(6))
                    }
                }
            }
        } catch (e: Exception) {
            PipelineLogger.error(TAG, "Contacts query failed for '$trimmed'", e)
            ContactLookupResult.Failure(e.localizedMessage ?: "Failed to search contacts")
        }
    }
}
